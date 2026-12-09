package ar.utn.donatrack.logistica.integracion;

import ar.utn.donatrack.logistica.eventos.EntregaEvento;
import ar.utn.donatrack.logistica.interfaces.integracion.EntregaEventListener;
import ar.utn.donatrack.logistica.observabilidad.VentanaDeResultados;
import io.micrometer.context.ContextExecutorService;
import io.micrometer.context.ContextSnapshotFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Observer concreto: traduce un EntregaEvento en un webhook al broker de
 * logística (servicio-broker-logistica).
 *
 * Esto es lo que permite cumplir la restricción "logística no debe invocar
 * directamente a Donaciones ni a Notificaciones": logística solo le avisa al
 * broker que ocurrió un hecho. El broker lo reenvía al endpoint de Donaciones
 * que corresponde según `tipo`, y es Donaciones quien resuelve los contactos
 * y dispara las notificaciones (Diseño A).
 *
 * Entrega 7:
 * - Usa el RestClient de Spring, así que el aviso al broker aparece en la misma traza
 *   que el pedido del chofer o la entidad. El envío sigue siendo asíncrono: el hilo que
 *   lo manda recibe una copia del contexto (ContextExecutorService) y la traza continúa.
 * - Cuenta cada envío en logistica_eventos_broker_total{tipo,resultado} y guarda los
 *   últimos resultados para el indicador de salud eventosBroker. Antes, si el broker
 *   estaba caído, solo quedaba una línea en el log.
 */
@Component
public class BrokerEventosListener implements EntregaEventListener {

    private static final Logger log = LoggerFactory.getLogger(BrokerEventosListener.class);
    private static final int TAMANIO_VENTANA = 20;

    private final RestClient cliente;
    private final String webhookUrl;
    private final MeterRegistry metricas;
    private final ExecutorService hilos;
    private final ExecutorService hilosConContexto;
    private final VentanaDeResultados ventana = new VentanaDeResultados(TAMANIO_VENTANA);

    @Autowired
    public BrokerEventosListener(
            @Value("${integraciones.broker.eventos.url}") String webhookUrl,
            RestClient.Builder builder,
            MeterRegistry metricas) {
        this(webhookUrl, builder, metricas, Executors.newFixedThreadPool(2, new HilosConNombre()));
    }

    BrokerEventosListener(String webhookUrl, RestClient.Builder builder, MeterRegistry metricas,
                          ExecutorService hilos) {
        this.webhookUrl = webhookUrl;
        this.metricas = metricas;
        this.hilos = hilos;
        this.hilosConContexto = ContextExecutorService.wrap(hilos, ContextSnapshotFactory.builder().build()::captureAll);
        // Se fuerza HTTP/1.1 (lo que usan curl y Postman) para no depender de la
        // negociación de HTTP/2 con el servidor del otro lado.
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build());
        fabrica.setReadTimeout(Duration.ofSeconds(15));
        this.cliente = builder.requestFactory(fabrica).build();
    }

    @Override
    public void onEvento(EntregaEvento evento) {
        // El broker reenvía este body tal cual al endpoint de Donaciones que
        // corresponda según `tipo`. Los nombres de campo coinciden con los
        // DTOs de Donaciones para no tener que transformar nada.
        Map<String, Object> payload;
        try {
            payload = construirPayload(evento);
        } catch (RuntimeException e) {
            log.error("[BrokerEventosListener] No se pudo preparar el evento {} para la entrega {}: {}",
                    evento.getTipo(), evento.getEntregaId(), e.getMessage());
            registrar(evento, false);
            return;
        }
        try {
            // Fire and forget de verdad: el hilo que atiende la petición no espera al
            // broker (ni se cuelga si está caído o lento).
            hilosConContexto.execute(() -> enviar(evento, payload));
        } catch (RejectedExecutionException e) {
            log.error("[BrokerEventosListener] El servicio se está apagando: no se mandó el evento {} de la entrega {}",
                    evento.getTipo(), evento.getEntregaId());
            registrar(evento, false);
        }
    }

    private void enviar(EntregaEvento evento, Map<String, Object> payload) {
        try {
            cliente.post()
                    .uri(webhookUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.info("[BrokerEventosListener] Evento {} disparado para entrega {}",
                    evento.getTipo(), evento.getEntregaId());
            registrar(evento, true);
        } catch (RuntimeException e) {
            log.error("[BrokerEventosListener] No se pudo disparar el evento {} para la entrega {}: {}",
                    evento.getTipo(), evento.getEntregaId(), e.getMessage());
            registrar(evento, false);
        }
    }

    private void registrar(EntregaEvento evento, boolean exito) {
        ventana.registrar(exito);
        Counter.builder("logistica.eventos.broker")
                .description("Eventos de logística enviados al broker, por tipo y resultado")
                .tag("tipo", evento.getTipo() == null ? "desconocido" : evento.getTipo().name())
                .tag("resultado", exito ? "enviado" : "fallido")
                .register(metricas)
                .increment();
    }

    /** Los últimos resultados de envío, para el indicador de salud. */
    public VentanaDeResultados ventana() {
        return ventana;
    }

    /** Al apagar, deja unos segundos para que salgan los eventos que quedaron en cola. */
    @PreDestroy
    void cerrar() {
        hilos.shutdown();
        try {
            if (!hilos.awaitTermination(5, TimeUnit.SECONDS)) {
                hilos.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            hilos.shutdownNow();
        }
    }

    private Map<String, Object> construirPayload(EntregaEvento evento) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("tipo", evento.getTipo().name());

        switch (evento.getTipo()) {
            case INICIO_RUTA -> {
                payload.put("idRuta", evento.getRutaId());
                payload.put("idsDonaciones", evento.getIdsDonaciones());
                payload.put("urlMapaInteractivo", evento.getUrlMapaInteractivo());
            }
            case ENTREGA_CONFIRMADA -> {
                payload.put("rutaId", evento.getRutaId());
                payload.put("idDonacion", evento.getIdDonacion());
                payload.put("idCamion", evento.getIdCamion());
                payload.put("patenteCamion", evento.getPatenteCamion());
                // Texto ISO (2026-11-12T10:30:00), como lo espera Donaciones, sin depender
                // de cómo esté configurado el ObjectMapper del cliente HTTP.
                payload.put("fechaHoraEntrega", evento.getFechaHoraEntrega() == null
                        ? null : DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(evento.getFechaHoraEntrega()));
                // Entrega 6: las URLs de las fotos de la recepción, con el nombre de
                // campo de Donaciones (las muestra en la landing).
                payload.put("fotos", evento.getFotosComprobante() == null ? List.of() : evento.getFotosComprobante());
            }
            case ENTREGA_NO_RECIBIDA -> {
                payload.put("rutaId", evento.getRutaId());
                payload.put("idDonacion", evento.getIdDonacion());
                payload.put("idCamion", evento.getIdCamion());
                payload.put("patenteCamion", evento.getPatenteCamion());
                payload.put("motivoFallo", evento.getMotivoFallo());
                payload.put("replanificable", evento.getReplanificable());
            }
            case REGRESO_DEPOSITO -> payload.put("idDonacion", evento.getIdDonacion());
        }

        return payload;
    }

    /** Nombres legibles en los logs y en un volcado de hilos. */
    private static final class HilosConNombre implements java.util.concurrent.ThreadFactory {
        private final AtomicInteger numero = new AtomicInteger();

        @Override
        public Thread newThread(Runnable tarea) {
            Thread hilo = new Thread(tarea, "eventos-broker-" + numero.incrementAndGet());
            hilo.setDaemon(true);
            return hilo;
        }
    }
}
