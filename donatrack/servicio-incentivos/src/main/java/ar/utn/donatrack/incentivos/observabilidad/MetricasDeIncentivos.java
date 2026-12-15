package ar.utn.donatrack.incentivos.observabilidad;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class MetricasDeIncentivos {
    private static final Logger log = LoggerFactory.getLogger(MetricasDeIncentivos.class);
    private final MeterRegistry metricas;
    public MetricasDeIncentivos(MeterRegistry metricas) { this.metricas = metricas; }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void registrar(EventoIncentivo evento) {
        try {
            metricas.counter("incentivos.logros", "tipo", evento.tipo().name()).increment();
            log.info("Logro confirmado: tipo={}", evento.tipo());
        } catch (RuntimeException error) {
            log.warn("No se pudo registrar la metrica de logros");
        }
    }
}
