package ar.utn.donatrack.incentivos.observabilidad;

import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:logros_confirmados;MODE=PostgreSQL")
class LogrosConfirmadosTest {
    @Autowired ApplicationEventPublisher eventos;
    @Autowired MeterRegistry metricas;
    @Autowired PlatformTransactionManager transacciones;

    @Test void soloCuentaLogrosConfirmadosYNoCuentaUnRollback() {
        var tipo = EventoIncentivo.Tipo.INSIGNIA_OTORGADA;
        var contador = metricas.counter("incentivos.logros", "tipo", tipo.name());
        double inicial = contador.count();
        var tx = new TransactionTemplate(transacciones);
        tx.executeWithoutResult(estado -> {
            eventos.publishEvent(new EventoIncentivo(tipo));
            assertThat(contador.count()).isEqualTo(inicial);
            estado.setRollbackOnly();
        });
        assertThat(contador.count()).isEqualTo(inicial);
        tx.executeWithoutResult(estado -> eventos.publishEvent(new EventoIncentivo(tipo)));
        assertThat(contador.count()).isEqualTo(inicial + 1);
    }
}
