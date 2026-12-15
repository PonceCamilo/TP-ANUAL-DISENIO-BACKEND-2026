package ar.utn.donatrack.notificaciones.observabilidad;

import ar.utn.donatrack.notificaciones.model.EstadoNotificacion;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("MetricasDeEnvios - métricas de negocio")
class MetricasDeEnviosTest {

    private MeterRegistry registro;
    private MetricasDeEnvios metricas;

    @BeforeEach
    void preparar() {
        registro = new SimpleMeterRegistry();
        metricas = new MetricasDeEnvios(registro, 20);
    }

    private NotificacionProcesada evento(String medio, EstadoNotificacion estado, long milisegundos) {
        return new NotificacionProcesada(UUID.randomUUID(), "ana@mail.com", medio, estado, null,
                estado == EstadoNotificacion.FALLIDA ? "credencial inválida" : null,
                LocalDateTime.now(), TimeUnit.MILLISECONDS.toNanos(milisegundos));
    }

    @Test
    @DisplayName("Cuenta los envíos por medio y resultado")
    void cuentaPorMedioYResultado() {
        metricas.alProcesarse(evento("EMAIL", EstadoNotificacion.ENVIADA, 10));
        metricas.alProcesarse(evento("EMAIL", EstadoNotificacion.ENVIADA, 10));
        metricas.alProcesarse(evento("EMAIL", EstadoNotificacion.FALLIDA, 10));
        metricas.alProcesarse(evento("SMS", EstadoNotificacion.ENVIADA, 10));

        assertThat(registro.get("notificaciones.enviadas").tag("medio", "EMAIL").tag("resultado", "enviada")
                .counter().count()).isEqualTo(2);
        assertThat(registro.get("notificaciones.enviadas").tag("medio", "EMAIL").tag("resultado", "fallida")
                .counter().count()).isEqualTo(1);
        assertThat(registro.get("notificaciones.enviadas").tag("medio", "SMS").tag("resultado", "enviada")
                .counter().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Mide cuánto tarda cada medio")
    void midelaDuracion() {
        metricas.alProcesarse(evento("DISCORD", EstadoNotificacion.ENVIADA, 200));
        metricas.alProcesarse(evento("DISCORD", EstadoNotificacion.ENVIADA, 400));

        var tiempo = registro.get("notificaciones.envio.duracion").tag("medio", "DISCORD").timer();

        assertThat(tiempo.count()).isEqualTo(2);
        assertThat(tiempo.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(600);
    }

    @Test
    @DisplayName("Alimenta la ventana que usa el indicador de salud")
    void alimentaLaVentana() {
        metricas.alProcesarse(evento("EMAIL", EstadoNotificacion.ENVIADA, 1));
        metricas.alProcesarse(evento("EMAIL", EstadoNotificacion.FALLIDA, 1));

        assertThat(metricas.ventana().resumen().total()).isEqualTo(2);
        assertThat(metricas.ventana().resumen().fallidas()).isEqualTo(1);
    }

    @Test
    @DisplayName("Un evento incompleto no lanza excepción: la métrica nunca rompe un envío")
    void noLanzaExcepciones() {
        metricas.alProcesarse(new NotificacionProcesada(null, null, null, null, null, null, null, 0));
    }
}
