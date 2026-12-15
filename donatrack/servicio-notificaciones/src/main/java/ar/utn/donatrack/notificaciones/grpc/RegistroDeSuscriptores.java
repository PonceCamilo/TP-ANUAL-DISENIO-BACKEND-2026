package ar.utn.donatrack.notificaciones.grpc;

import ar.utn.donatrack.notificaciones.grpc.generado.ActualizacionNotificacion;
import ar.utn.donatrack.notificaciones.grpc.generado.EstadoEnvio;
import ar.utn.donatrack.notificaciones.observabilidad.NotificacionProcesada;
import io.grpc.stub.ServerCallStreamObserver;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Entrega 7 · el "tiempo real" de gRPC: quién está escuchando y a quién le corresponde cada aviso.
 *
 * Cada cliente que llama a Suscribir queda registrado con los destinatarios que le
 * están permitidos. Cuando NotificacionService procesa una notificación publica el
 * evento NotificacionProcesada; este registro lo recibe y lo empuja por el flujo de
 * cada suscriptor que corresponda. El cliente no pregunta: se entera.
 *
 * Decisiones:
 * - Un flujo vive como máximo {@code notificaciones.grpc.duracion-maxima-flujo-minutos}
 *   (55 por defecto, menos que la hora del JWT): el token se verificó al abrirlo y no
 *   puede seguir dando acceso después de vencido. El cliente se reconecta y se vuelve
 *   a autenticar.
 * - Un cliente lento no frena al resto ni acumula memoria sin límite: si su canal no
 *   está listo para recibir, ese aviso se descarta para él y se cuenta en la métrica
 *   notificaciones_grpc_descartadas_total. El historial completo sigue en la API REST.
 * - Nunca deja salir una excepción: el envío ya se hizo y no se puede ver afectado.
 */
@Component
public class RegistroDeSuscriptores {

    private static final Logger log = LoggerFactory.getLogger(RegistroDeSuscriptores.class);

    /** Quién escucha: los destinatarios que puede ver (null = todos, solo la administración) y su flujo. */
    public static final class Suscriptor {
        private final Set<String> destinatarios;
        private final ServerCallStreamObserver<ActualizacionNotificacion> flujo;

        Suscriptor(Set<String> destinatarios, ServerCallStreamObserver<ActualizacionNotificacion> flujo) {
            this.destinatarios = destinatarios;
            this.flujo = flujo;
        }

        boolean lePertenece(String destinatario) {
            return destinatarios == null || destinatarios.contains(normalizar(destinatario));
        }
    }

    private final Set<Suscriptor> suscriptores = ConcurrentHashMap.newKeySet();
    private final AtomicInteger activos = new AtomicInteger();
    private final Counter descartadas;
    private final long duracionMaximaMinutos;
    private final ScheduledExecutorService reloj = Executors.newSingleThreadScheduledExecutor(tarea -> {
        Thread hilo = new Thread(tarea, "grpc-vencimiento-de-flujos");
        hilo.setDaemon(true);
        return hilo;
    });

    public RegistroDeSuscriptores(MeterRegistry metricas,
                                  @Value("${notificaciones.grpc.duracion-maxima-flujo-minutos:55}") long duracionMaximaMinutos) {
        this.duracionMaximaMinutos = duracionMaximaMinutos;
        Gauge.builder("notificaciones.grpc.suscriptores", activos, AtomicInteger::get)
                .description("Clientes con un flujo de actualizaciones abierto")
                .register(metricas);
        this.descartadas = Counter.builder("notificaciones.grpc.descartadas")
                .description("Avisos no entregados a un suscriptor porque su canal no estaba listo")
                .register(metricas);
    }

    /** Registra un flujo. destinatarios == null significa "todos" (solo la administración). */
    public Suscriptor agregar(Set<String> destinatarios, ServerCallStreamObserver<ActualizacionNotificacion> flujo) {
        Set<String> normalizados = null;
        if (destinatarios != null) {
            normalizados = ConcurrentHashMap.newKeySet();
            for (String destinatario : destinatarios) {
                normalizados.add(normalizar(destinatario));
            }
        }
        Suscriptor suscriptor = new Suscriptor(normalizados, flujo);
        suscriptores.add(suscriptor);
        activos.incrementAndGet();
        flujo.setOnCancelHandler(() -> quitar(suscriptor));
        reloj.schedule(() -> vencer(suscriptor), duracionMaximaMinutos, TimeUnit.MINUTES);
        return suscriptor;
    }

    public void quitar(Suscriptor suscriptor) {
        if (suscriptores.remove(suscriptor)) {
            activos.decrementAndGet();
        }
    }

    public int cantidad() {
        return activos.get();
    }

    @EventListener
    public void alProcesarse(NotificacionProcesada evento) {
        try {
            ActualizacionNotificacion mensaje = null;
            for (Suscriptor suscriptor : suscriptores) {
                if (!suscriptor.lePertenece(evento.destinatario())) {
                    continue;
                }
                if (mensaje == null) {
                    mensaje = aMensaje(evento);
                }
                entregar(suscriptor, mensaje);
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo publicar la notificación {} a los suscriptores: {}", evento.id(), e.getMessage());
        }
    }

    private void entregar(Suscriptor suscriptor, ActualizacionNotificacion mensaje) {
        // Los StreamObserver no admiten onNext concurrentes: se serializa por flujo.
        synchronized (suscriptor.flujo) {
            if (suscriptor.flujo.isCancelled()) {
                quitar(suscriptor);
                return;
            }
            if (!suscriptor.flujo.isReady()) {
                descartadas.increment();
                return;
            }
            try {
                suscriptor.flujo.onNext(mensaje);
            } catch (RuntimeException e) {
                quitar(suscriptor);
            }
        }
    }

    private void vencer(Suscriptor suscriptor) {
        if (!suscriptores.contains(suscriptor)) {
            return;
        }
        quitar(suscriptor);
        synchronized (suscriptor.flujo) {
            try {
                suscriptor.flujo.onCompleted();
            } catch (RuntimeException e) {
                // El cliente ya cortó: no hay nada más que cerrar.
            }
        }
    }

    static ActualizacionNotificacion aMensaje(NotificacionProcesada evento) {
        ActualizacionNotificacion.Builder mensaje = ActualizacionNotificacion.newBuilder()
                .setId(String.valueOf(evento.id()))
                .setDestinatario(texto(evento.destinatario()))
                .setMedio(texto(evento.medio()))
                .setEstado(estado(evento))
                .setEvento(texto(evento.evento()))
                .setMotivoFallo(texto(evento.motivoFallo()))
                .setFecha(evento.fecha() == null ? "" : evento.fecha().toString());
        return mensaje.build();
    }

    static EstadoEnvio estado(NotificacionProcesada evento) {
        if (evento.estado() == null) {
            return EstadoEnvio.ESTADO_NO_ESPECIFICADO;
        }
        return switch (evento.estado()) {
            case PENDIENTE -> EstadoEnvio.ESTADO_PENDIENTE;
            case ENVIADA -> EstadoEnvio.ESTADO_ENVIADA;
            case FALLIDA -> EstadoEnvio.ESTADO_FALLIDA;
        };
    }

    private static String texto(String valor) {
        return valor == null ? "" : valor;
    }

    private static String normalizar(String destinatario) {
        return destinatario == null ? "" : destinatario.strip().toLowerCase(Locale.ROOT);
    }

    @PreDestroy
    void cerrar() {
        reloj.shutdownNow();
    }
}
