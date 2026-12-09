package ar.utn.donatrack.logistica.observabilidad;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;

/**
 * Entrega 7 · ¿se puede llegar al proveedor de ruteo?
 *
 * Sin él Logística no puede planificar: el broker tiene que mandarle los envíos al otro
 * proveedor. Por eso forma parte de READINESS (el broker consulta readiness para elegir
 * proveedor) y no de LIVENESS: si el proveedor se cae, reiniciar Logística no lo levanta.
 *
 * Solo abre una conexión TCP al host y puerto del proveedor (sin mandar un pedido de
 * planificación, que tiene costo). Con 1 segundo de espera como máximo, para que el
 * health check responda rápido aunque el proveedor no conteste.
 */
@Component("proveedorRuteo")
public class SaludProveedorRuteo implements HealthIndicator {

    private static final int ESPERA_MS = 1000;

    private final String host;
    private final int puerto;

    public SaludProveedorRuteo(@Value("${integraciones.proveedor-ruteo.url}") String url) {
        URI uri = URI.create(url);
        this.host = uri.getHost();
        int puertoUrl = uri.getPort();
        this.puerto = puertoUrl != -1 ? puertoUrl : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }

    @Override
    public Health health() {
        String destino = host + ":" + puerto;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, puerto), ESPERA_MS);
            return Health.up().withDetail("destino", destino).build();
        } catch (IOException | IllegalArgumentException e) {
            return Health.down().withDetail("destino", destino).withDetail("error", e.getMessage()).build();
        }
    }
}
