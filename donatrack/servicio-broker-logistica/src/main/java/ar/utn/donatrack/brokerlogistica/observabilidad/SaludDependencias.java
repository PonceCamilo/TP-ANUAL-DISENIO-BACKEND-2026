package ar.utn.donatrack.brokerlogistica.observabilidad;

import ar.utn.donatrack.brokerlogistica.adapters.ProveedorLogisticaAdapter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.health.Status;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Entrega 7 · Monitoreo: el estado de lo que el broker necesita para trabajar.
 *
 *   proveedores   cada proveedor de logística con su health check. UP si al menos uno
 *                 está disponible (con uno alcanza para asignar envíos); DEGRADED si
 *                 ninguno, porque los pedidos de Donaciones van a responder 503.
 *   donaciones    si Donaciones responde. DEGRADED si no: los eventos de entrega no
 *                 se pueden reenviar (el proveedor recibe 502 y lo reintenta).
 *
 * DEGRADED y no DOWN a propósito: el broker en sí está bien, y reiniciarlo no levanta a
 * nadie más. Por eso tampoco forman parte de liveness (el autorestart) ni de readiness.
 * Se ven en /actuator/health del puerto interno y alimentan las alertas.
 */
@Configuration
public class SaludDependencias {

    static final Status DEGRADADO = new Status("DEGRADED");

    @Bean("proveedores")
    HealthIndicator saludDeProveedores(List<ProveedorLogisticaAdapter> proveedores) {
        return () -> {
            Map<String, Object> estado = new LinkedHashMap<>();
            boolean alguno = false;
            for (ProveedorLogisticaAdapter proveedor : proveedores) {
                boolean disponible = proveedor.disponible();
                alguno |= disponible;
                estado.put(proveedor.nombre(), disponible ? "UP" : "DOWN");
            }
            return (alguno ? Health.up() : Health.status(DEGRADADO)).withDetails(estado).build();
        };
    }

    @Bean("donaciones")
    HealthIndicator saludDeDonaciones(RestClient.Builder builder, @Value("${broker.donaciones.url}") String url) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(1000);
        fabrica.setReadTimeout(2000);
        RestClient cliente = builder.clone().baseUrl(url).requestFactory(fabrica).build();
        return () -> {
            try {
                cliente.get().uri("/actuator/health").retrieve().toBodilessEntity();
                return Health.up().withDetail("url", url).build();
            } catch (RuntimeException e) {
                return Health.status(DEGRADADO).withDetail("url", url).withDetail("error", e.getMessage()).build();
            }
        };
    }
}
