package ar.utn.donatrack.incentivos.observabilidad;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import java.util.Set;

@Aspect
@Component
@Order(0)
public class OperacionesObservadas {
    private static final Logger log = LoggerFactory.getLogger(OperacionesObservadas.class);
    private static final Set<String> OPERACIONES = Set.of("procesarDonacion", "procesarDonacionExitosa",
            "cambiarVisibilidadInsignia", "obtenerRankingMensualActual", "revisarRachas");
    private final MeterRegistry metricas;
    private final ObservationRegistry observaciones;

    public OperacionesObservadas(MeterRegistry metricas, ObservationRegistry observaciones) {
        this.metricas = metricas;
        this.observaciones = observaciones;
    }

    @Around("execution(public * ar.utn.donatrack.incentivos.services.IncentivosService.*(..))")
    public Object observar(ProceedingJoinPoint llamada) throws Throwable {
        String operacion = llamada.getSignature().getName();
        if (!OPERACIONES.contains(operacion)) return llamada.proceed();
        Observation observacion = Observation.createNotStarted("incentivos.operacion", observaciones).lowCardinalityKeyValue("operacion", operacion).start();
        Timer.Sample muestra = Timer.start();
        String resultado = "exito";
        try (Observation.Scope scope = observacion.openScope()) {
            Object respuesta = llamada.proceed();
            log.info("Operacion de incentivos completada: operacion={}", operacion);
            return respuesta;
        } catch (Throwable error) {
            resultado = "error";
            observacion.error(error);
            log.warn("Operacion de incentivos fallida: operacion={} tipo={}", operacion, error.getClass().getSimpleName());
            throw error;
        } finally {
            try {
                metricas.counter("incentivos.operaciones", "operacion", operacion, "resultado", resultado).increment();
                muestra.stop(Timer.builder("incentivos.operacion.duracion").tags("operacion", operacion,
                        "resultado", resultado).publishPercentileHistogram().register(metricas));
            } catch (RuntimeException error) {
                log.warn("No se pudo registrar la metrica de operacion={}", operacion);
            } finally {
                try {
                    observacion.stop();
                } catch (RuntimeException error) {
                    log.warn("No se pudo finalizar la observacion de operacion={}", operacion);
                }
            }
        }
    }
}
