package ar.utn.donatrack.logistica.observabilidad;

import ar.utn.donatrack.logistica.integracion.BrokerEventosListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.health.Status;
import org.springframework.stereotype.Component;

/**
 * Entrega 7 · ¿le están llegando al broker los eventos de Logística?
 *
 * Los eventos (inicio de ruta, entrega confirmada o no recibida) se mandan "fire and
 * forget": si el broker está caído, el chofer igual puede seguir trabajando, pero
 * Donaciones no se entera y nadie recibe el aviso. Antes eso solo quedaba en el log.
 *
 * DEGRADED (no DOWN) si de los últimos envíos falló la mitad o más: Logística sigue
 * funcionando y reiniciarla no arregla al broker, así que no tiene que salir de
 * servicio ni disparar el autorestart. Se ve en /actuator/health y en la alerta
 * EventosAlBrokerFallando. No forma parte de readiness ni de liveness.
 */
@Component("eventosBroker")
public class SaludEventosBroker implements HealthIndicator {

    static final Status DEGRADADO = new Status("DEGRADED", "Fallan los eventos al broker de logística");

    private final VentanaDeResultados ventana;
    private final int muestraMinima;
    private final double umbral;

    public SaludEventosBroker(BrokerEventosListener broker,
                              @Value("${logistica.salud.eventos-broker.muestra-minima:5}") int muestraMinima,
                              @Value("${logistica.salud.eventos-broker.umbral-fallas:0.5}") double umbral) {
        this.ventana = broker.ventana();
        this.muestraMinima = muestraMinima;
        this.umbral = umbral;
    }

    @Override
    public Health health() {
        int enviados = ventana.cantidad();
        int fallas = ventana.fallas();
        Health.Builder salud = enviados >= muestraMinima && ventana.proporcionDeFallas() >= umbral
                ? Health.status(DEGRADADO)
                : Health.up();
        return salud.withDetail("ultimosEnvios", enviados)
                .withDetail("fallas", fallas)
                .build();
    }
}
