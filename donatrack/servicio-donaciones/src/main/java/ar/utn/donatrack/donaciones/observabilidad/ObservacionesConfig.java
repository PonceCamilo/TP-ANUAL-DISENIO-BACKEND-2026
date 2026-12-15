package ar.utn.donatrack.donaciones.observabilidad;

import ar.utn.donatrack.donaciones.salida.RelayProgramado;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.scheduling.support.ScheduledTaskObservationContext;

/**
 * Qué no se observa (Entrega 7), para que en Zipkin queden las operaciones del
 * sistema y no el ruido de operarlo:
 *  - los pedidos a Actuator, que Prometheus hace cada 15 segundos;
 *  - cada corrida del relay, que se repite cada 5 segundos. Los envíos que hace sí
 *    se ven, y cuántos esperan se mide en MetricasDeSalida;
 *  - los pasos internos de Spring Security, una docena por pedido.
 *
 * Los procesos nocturnos quedan observados: cuánto tardan y si fallan sale en
 * tasks_scheduled_execution_seconds.
 */
@Configuration
public class ObservacionesConfig {

    @Bean
    public ObservationPredicate sinRuido() {
        return (nombre, contexto) -> !esRuido(nombre, contexto);
    }

    static boolean esRuido(String nombre, Observation.Context contexto) {
        if (contexto instanceof ServerRequestObservationContext pedido) {
            return pedido.getCarrier().getRequestURI().startsWith("/actuator");
        }
        if (contexto instanceof ScheduledTaskObservationContext tarea) {
            return RelayProgramado.class.isAssignableFrom(tarea.getTargetClass())
                    && "enviarPendientes".equals(tarea.getMethod().getName());
        }
        return nombre != null && nombre.startsWith("spring.security.");
    }
}
