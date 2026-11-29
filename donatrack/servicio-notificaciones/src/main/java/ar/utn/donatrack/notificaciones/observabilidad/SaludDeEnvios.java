package ar.utn.donatrack.notificaciones.observabilidad;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.health.Status;
import org.springframework.stereotype.Component;

/**
 * Entrega 7 · Monitoreo proactivo: ¿los envíos están saliendo?
 *
 * El servicio puede estar "vivo" (responde HTTP, la base y RabbitMQ andan) y aun así
 * no entregar nada porque un proveedor rechaza las credenciales. Este indicador mira
 * los últimos envíos y, si fallan en una proporción alta, informa DEGRADED.
 *
 * DEGRADED NO reinicia el contenedor a propósito: reiniciar no arregla una credencial
 * vencida. Está fuera de los grupos liveness/readiness (ver application.properties) y
 * lo recoge Prometheus para alertar.
 */
@Component("saludDeEnvios")
public class SaludDeEnvios implements HealthIndicator {

    public static final Status DEGRADED = new Status("DEGRADED");

    private final MetricasDeEnvios metricas;
    private final double umbral;
    private final int muestraMinima;

    public SaludDeEnvios(MetricasDeEnvios metricas,
                         @Value("${notificaciones.salud.umbral-fallas:0.5}") double umbral,
                         @Value("${notificaciones.salud.muestra-minima:10}") int muestraMinima) {
        this.metricas = metricas;
        this.umbral = umbral;
        this.muestraMinima = muestraMinima;
    }

    @Override
    public Health health() {
        VentanaDeEnvios.Resumen resumen = metricas.ventana().resumen();
        // Con pocos envíos no se opina: una sola falla sobre dos intentos no es una tendencia.
        boolean degradado = resumen.total() >= muestraMinima && resumen.proporcionDeFallas() >= umbral;
        return Health.status(degradado ? DEGRADED : Status.UP)
                .withDetail("enviosEvaluados", resumen.total())
                .withDetail("fallidos", resumen.fallidas())
                .withDetail("proporcionDeFallas", Math.round(resumen.proporcionDeFallas() * 100) / 100.0)
                .withDetail("umbral", umbral)
                .build();
    }
}
