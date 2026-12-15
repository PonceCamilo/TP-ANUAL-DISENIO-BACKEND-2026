package ar.utn.donatrack.logistica.observabilidad;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entrega 7 · habilita las tareas programadas: EstadoDeFlota recalcula cada 30
 * segundos las métricas de la flota (camiones por estado, rutas abiertas y hace
 * cuánto no reporta cada camión en ruta).
 */
@Configuration
@EnableScheduling
public class ObservabilidadConfig {
}
