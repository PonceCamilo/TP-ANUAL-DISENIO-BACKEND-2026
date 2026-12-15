package ar.utn.donatrack.logistica.observabilidad;

import ar.utn.donatrack.logistica.interfaces.repositories.CamionRepositoryInterface;
import ar.utn.donatrack.logistica.interfaces.repositories.RutaRepositoryInterface;
import ar.utn.donatrack.logistica.models.flota.Camion;
import ar.utn.donatrack.logistica.models.flota.EstadoCamion;
import ar.utn.donatrack.logistica.models.planificacion.EstadoRuta;
import ar.utn.donatrack.logistica.models.planificacion.Ruta;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Entrega 7 · Monitoreo proactivo: la foto de la flota, para Prometheus y las alertas.
 *
 *   logistica_camiones{estado}                         camiones DISPONIBLE, EN_RUTA, MANTENIMIENTO
 *   logistica_rutas_abiertas{estado}                   rutas PLANIFICADA e INICIADA
 *   logistica_camion_sin_ubicacion_seconds{patente}    hace cuánto no informa su posición
 *                                                      cada camión EN_RUTA
 *
 * La última es la que permite enterarse ANTES de que alguien lo note: un camión en
 * ruta que dejó de reportar (sin señal, el chofer cerró la app, el camión se detuvo)
 * dispara la alerta CamionEnRutaSinReportar. Si el chofer todavía no informó nada en
 * este viaje, se cuenta desde que inició la ruta.
 *
 * Se recalcula cada 30 segundos con dos consultas a Mongo, no en cada lectura de
 * Prometheus: así una base lenta no frena el scrape. Si Mongo no responde se conservan
 * los últimos valores y se avisa en el log (la caída de Mongo ya la muestra /health).
 */
@Component
public class EstadoDeFlota {

    private static final Logger log = LoggerFactory.getLogger(EstadoDeFlota.class);

    private final CamionRepositoryInterface camiones;
    private final RutaRepositoryInterface rutas;
    private final Clock reloj;

    private final Map<EstadoCamion, AtomicInteger> camionesPorEstado = new EnumMap<>(EstadoCamion.class);
    private final Map<EstadoRuta, AtomicInteger> rutasAbiertas = new EnumMap<>(EstadoRuta.class);
    private final MultiGauge sinUbicacion;

    @Autowired
    public EstadoDeFlota(CamionRepositoryInterface camiones, RutaRepositoryInterface rutas, MeterRegistry registro) {
        this(camiones, rutas, registro, Clock.systemDefaultZone());
    }

    EstadoDeFlota(CamionRepositoryInterface camiones, RutaRepositoryInterface rutas, MeterRegistry registro,
                  Clock reloj) {
        this.camiones = camiones;
        this.rutas = rutas;
        this.reloj = reloj;
        for (EstadoCamion estado : EstadoCamion.values()) {
            AtomicInteger valor = new AtomicInteger();
            camionesPorEstado.put(estado, valor);
            Gauge.builder("logistica.camiones", valor, AtomicInteger::get)
                    .description("Camiones de la flota por estado")
                    .tag("estado", estado.name())
                    .register(registro);
        }
        for (EstadoRuta estado : List.of(EstadoRuta.PLANIFICADA, EstadoRuta.INICIADA)) {
            AtomicInteger valor = new AtomicInteger();
            rutasAbiertas.put(estado, valor);
            Gauge.builder("logistica.rutas.abiertas", valor, AtomicInteger::get)
                    .description("Rutas que todavía no terminaron, por estado")
                    .tag("estado", estado.name())
                    .register(registro);
        }
        this.sinUbicacion = MultiGauge.builder("logistica.camion.sin.ubicacion")
                .description("Segundos desde la última posición informada por cada camión en ruta")
                .baseUnit("seconds")
                .register(registro);
    }

    @Scheduled(initialDelayString = "${logistica.observabilidad.flota.demora-inicial-ms:15000}",
            fixedDelayString = "${logistica.observabilidad.flota.intervalo-ms:30000}")
    public void actualizar() {
        try {
            List<Camion> flota = camiones.buscarTodos();
            Map<EstadoCamion, Integer> conteo = new EnumMap<>(EstadoCamion.class);
            for (Camion camion : flota) {
                conteo.merge(camion.getEstado(), 1, Integer::sum);
            }
            camionesPorEstado.forEach((estado, valor) -> valor.set(conteo.getOrDefault(estado, 0)));

            Map<UUID, LocalDateTime> inicioPorCamion = new HashMap<>();
            for (Map.Entry<EstadoRuta, AtomicInteger> entrada : rutasAbiertas.entrySet()) {
                List<Ruta> abiertas = rutas.buscarPorEstado(entrada.getKey());
                entrada.getValue().set(abiertas.size());
                if (entrada.getKey() == EstadoRuta.INICIADA) {
                    for (Ruta ruta : abiertas) {
                        if (ruta.getCamionId() != null && ruta.getFechaInicio() != null) {
                            inicioPorCamion.put(ruta.getCamionId(), ruta.getFechaInicio());
                        }
                    }
                }
            }

            LocalDateTime ahora = LocalDateTime.now(reloj);
            List<MultiGauge.Row<?>> filas = new ArrayList<>();
            for (Camion camion : flota) {
                if (camion.getEstado() != EstadoCamion.EN_RUTA) {
                    continue;
                }
                LocalDateTime desde = camion.getUbicacionActualizadaEn() != null
                        ? camion.getUbicacionActualizadaEn()
                        : inicioPorCamion.getOrDefault(camion.getId(), ahora);
                long segundos = Math.max(0, Duration.between(desde, ahora).toSeconds());
                filas.add(MultiGauge.Row.of(Tags.of("patente", camion.getPatente()), segundos));
            }
            // overwrite = true: un camión que terminó su ruta deja de aparecer en la métrica.
            sinUbicacion.register(filas, true);
        } catch (RuntimeException e) {
            log.warn("No se pudo actualizar el estado de la flota para las métricas: {}", e.getMessage());
        }
    }
}
