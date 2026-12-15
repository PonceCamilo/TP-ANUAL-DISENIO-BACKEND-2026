package ar.utn.donatrack.logistica.observabilidad;

import ar.utn.donatrack.logistica.eventos.EntregaEvento;
import ar.utn.donatrack.logistica.eventos.UbicacionRegistrada;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Locale;

/**
 * Entrega 7 · Observabilidad: métricas de negocio de Logística.
 *
 * Además de las técnicas que da Actuator (JVM, HTTP, pool de conexiones de Mongo), se
 * miden los hechos que importan en este dominio:
 *
 *   logistica_rutas_iniciadas_total                  rutas que salieron del depósito
 *   logistica_entregas_total{resultado,motivo}       entregadas y no recibidas (con su motivo)
 *   logistica_entregas_devueltas_total               devueltas al depósito por la administración
 *   logistica_ubicaciones_registradas_total          posiciones que informaron los choferes
 *
 * Se cuentan cuando la transacción se confirma (@TransactionalEventListener): un pedido
 * que falla y se revierte no infla las métricas. Nunca deja salir una excepción: la
 * operación ya se guardó y una métrica no puede convertirla en un error.
 */
@Component
public class MetricasDeLogistica {

    private static final Logger log = LoggerFactory.getLogger(MetricasDeLogistica.class);

    static final String ENTREGADA = "entregada";
    static final String NO_RECIBIDA = "no_recibida";
    static final String SIN_MOTIVO = "ninguno";

    private final MeterRegistry registro;
    private final Counter rutasIniciadas;
    private final Counter devueltas;
    private final Counter ubicaciones;

    public MetricasDeLogistica(MeterRegistry registro) {
        this.registro = registro;
        this.rutasIniciadas = Counter.builder("logistica.rutas.iniciadas")
                .description("Rutas que el chofer inició")
                .register(registro);
        this.devueltas = Counter.builder("logistica.entregas.devueltas")
                .description("Entregas no recibidas que la administración devolvió al depósito")
                .register(registro);
        this.ubicaciones = Counter.builder("logistica.ubicaciones.registradas")
                .description("Posiciones de camiones informadas por los choferes")
                .register(registro);
        // Se registra en cero para que el tablero muestre 0 y no "sin datos" al arrancar.
        entregas(ENTREGADA, SIN_MOTIVO);
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alPublicarseEvento(EntregaEvento evento) {
        try {
            switch (evento.getTipo()) {
                case INICIO_RUTA -> rutasIniciadas.increment();
                case ENTREGA_CONFIRMADA -> entregas(ENTREGADA, SIN_MOTIVO).increment();
                case ENTREGA_NO_RECIBIDA -> entregas(NO_RECIBIDA, motivo(evento.getMotivoFallo())).increment();
                case REGRESO_DEPOSITO -> devueltas.increment();
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo registrar la métrica del evento {}: {}", evento.getTipo(), e.getMessage());
        }
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alRegistrarseUbicacion(UbicacionRegistrada evento) {
        try {
            ubicaciones.increment();
        } catch (RuntimeException e) {
            log.warn("No se pudo registrar la métrica de ubicación del camión {}: {}", evento.camionId(), e.getMessage());
        }
    }

    private Counter entregas(String resultado, String motivo) {
        return Counter.builder("logistica.entregas")
                .description("Entregas cerradas por el chofer o la entidad, por resultado y motivo de falla")
                .tag("resultado", resultado)
                .tag("motivo", motivo)
                .register(registro);
    }

    private static String motivo(String motivo) {
        return motivo == null || motivo.isBlank() ? "desconocido" : motivo.toLowerCase(Locale.ROOT);
    }
}
