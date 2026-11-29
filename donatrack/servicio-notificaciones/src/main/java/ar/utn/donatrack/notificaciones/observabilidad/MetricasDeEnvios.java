package ar.utn.donatrack.notificaciones.observabilidad;

import ar.utn.donatrack.notificaciones.model.EstadoNotificacion;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Entrega 7 · Observabilidad: métricas de negocio del servicio.
 *
 * Además de las técnicas que da Actuator (JVM, HTTP, pool de conexiones, RabbitMQ),
 * se miden las que importan en este dominio:
 *
 *   notificaciones_enviadas_total{medio,resultado}   cuántas se enviaron o fallaron, por canal
 *   notificaciones_envio_duracion_seconds{medio}     cuánto tarda cada canal (con histograma
 *                                                    para calcular percentiles en Prometheus)
 *
 * Es un listener del evento NotificacionProcesada. Nunca deja salir una excepción:
 * si la métrica falla, el envío ya hecho no puede verse afectado.
 */
@Component
public class MetricasDeEnvios {

    private static final Logger log = LoggerFactory.getLogger(MetricasDeEnvios.class);

    private final MeterRegistry registro;
    private final VentanaDeEnvios ventana;

    public MetricasDeEnvios(MeterRegistry registro,
                            @Value("${notificaciones.salud.ventana:50}") int tamanioVentana) {
        this.registro = registro;
        this.ventana = new VentanaDeEnvios(tamanioVentana);
    }

    @EventListener
    public void alProcesarse(NotificacionProcesada evento) {
        try {
            String medio = evento.medio() == null ? "desconocido" : evento.medio();
            boolean exitoso = evento.estado() == EstadoNotificacion.ENVIADA;

            Counter.builder("notificaciones.enviadas")
                    .description("Notificaciones procesadas, por medio y resultado")
                    .tag("medio", medio)
                    .tag("resultado", exitoso ? "enviada" : "fallida")
                    .register(registro)
                    .increment();

            Timer.builder("notificaciones.envio.duracion")
                    .description("Tiempo que tarda el canal en despachar una notificación")
                    .tag("medio", medio)
                    .publishPercentileHistogram()
                    .register(registro)
                    .record(evento.duracionNanos(), TimeUnit.NANOSECONDS);

            ventana.registrar(exitoso);
        } catch (RuntimeException e) {
            log.warn("No se pudo registrar la métrica de la notificación {}: {}", evento.id(), e.getMessage());
        }
    }

    /** Los últimos resultados, para el indicador de salud. */
    public VentanaDeEnvios ventana() {
        return ventana;
    }
}
