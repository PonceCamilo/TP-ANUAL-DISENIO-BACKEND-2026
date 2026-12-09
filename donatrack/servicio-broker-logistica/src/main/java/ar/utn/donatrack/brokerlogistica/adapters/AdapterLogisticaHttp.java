package ar.utn.donatrack.brokerlogistica.adapters;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * Base de los adapters que hablan HTTP con un proveedor que expone
 * /actuator/health. Comparte solo el health check; la traducción del pedido
 * queda en cada adapter concreto.
 *
 * Entrega 7: la URL de salud se puede configurar aparte. servicio-logistica publica
 * Actuator en un puerto interno (8090 en Docker) y su readiness dice si de verdad puede
 * planificar (base y proveedor de ruteo arriba), no solo si el proceso responde. Sin
 * URL propia se usa {baseUrl}/actuator/health, como antes (local y Railway).
 */
public abstract class AdapterLogisticaHttp implements ProveedorLogisticaAdapter {

    private static final Logger log = LoggerFactory.getLogger(AdapterLogisticaHttp.class);
    private static final String SALUD_POR_DEFECTO = "/actuator/health";

    protected final RestClient restClient;
    private final String urlSalud;

    protected AdapterLogisticaHttp(RestClient.Builder builder, String baseUrl) {
        this(builder, baseUrl, null);
    }

    protected AdapterLogisticaHttp(RestClient.Builder builder, String baseUrl, String urlSalud) {
        this.restClient = builder.clone().baseUrl(baseUrl).build();
        this.urlSalud = urlSalud == null || urlSalud.isBlank() ? SALUD_POR_DEFECTO : urlSalud;
    }

    @Override
    public boolean disponible() {
        try {
            // Una URL absoluta reemplaza a la baseUrl del cliente.
            Map<?, ?> salud = restClient.get().uri(urlSalud).retrieve().body(Map.class);
            return salud != null && "UP".equals(salud.get("status"));
        } catch (Exception e) {
            log.warn("[Broker] Proveedor {} no disponible: {}", nombre(), e.getMessage());
            return false;
        }
    }
}
