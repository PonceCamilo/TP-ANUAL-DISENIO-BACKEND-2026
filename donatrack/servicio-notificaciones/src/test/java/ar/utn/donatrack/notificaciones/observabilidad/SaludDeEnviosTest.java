package ar.utn.donatrack.notificaciones.observabilidad;

import ar.utn.donatrack.notificaciones.model.EstadoNotificacion;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Indicadores de salud de notificaciones")
class SaludDeEnviosTest {

    private void enviar(MetricasDeEnvios metricas, EstadoNotificacion estado, int veces) {
        for (int i = 0; i < veces; i++) {
            metricas.alProcesarse(new NotificacionProcesada(UUID.randomUUID(), "a@b.com", "EMAIL", estado,
                    null, null, LocalDateTime.now(), 1));
        }
    }

    @Test
    @DisplayName("Sin envíos está UP: no hay de qué quejarse todavía")
    void sinEnviosEstaUp() {
        MetricasDeEnvios metricas = new MetricasDeEnvios(new SimpleMeterRegistry(), 50);

        assertThat(new SaludDeEnvios(metricas, 0.5, 10).health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    @DisplayName("Con pocos envíos no opina, aunque todos hayan fallado")
    void conPocaMuestraNoOpina() {
        MetricasDeEnvios metricas = new MetricasDeEnvios(new SimpleMeterRegistry(), 50);
        enviar(metricas, EstadoNotificacion.FALLIDA, 3);

        assertThat(new SaludDeEnvios(metricas, 0.5, 10).health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    @DisplayName("Pasa a DEGRADED cuando falla la mitad o más de una muestra suficiente")
    void sePoneDegradado() {
        MetricasDeEnvios metricas = new MetricasDeEnvios(new SimpleMeterRegistry(), 50);
        enviar(metricas, EstadoNotificacion.ENVIADA, 5);
        enviar(metricas, EstadoNotificacion.FALLIDA, 5);

        Health salud = new SaludDeEnvios(metricas, 0.5, 10).health();

        assertThat(salud.getStatus()).isEqualTo(SaludDeEnvios.DEGRADED);
        assertThat(salud.getDetails()).containsEntry("fallidos", 5).containsEntry("enviosEvaluados", 10);
    }

    @Test
    @DisplayName("Se recupera solo: al volver a enviar bien, sale de DEGRADED")
    void seRecupera() {
        MetricasDeEnvios metricas = new MetricasDeEnvios(new SimpleMeterRegistry(), 10);
        enviar(metricas, EstadoNotificacion.FALLIDA, 10);
        SaludDeEnvios indicador = new SaludDeEnvios(metricas, 0.5, 10);
        assertThat(indicador.health().getStatus()).isEqualTo(SaludDeEnvios.DEGRADED);

        enviar(metricas, EstadoNotificacion.ENVIADA, 10);

        assertThat(indicador.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    @DisplayName("Los canales: UP si alguno tiene credenciales, y nunca muestra los valores")
    void canalesConCredenciales() {
        SaludDeCanales canales = new SaludDeCanales("usuario@gmail.com", "clave-secreta", "", "", "", "", "");

        Health salud = canales.health();

        assertThat(salud.getStatus()).isEqualTo(Status.UP);
        assertThat(salud.getDetails()).containsEntry("EMAIL", "configurado")
                .containsEntry("DISCORD", "sin credenciales");
        assertThat(salud.getDetails().toString()).doesNotContain("clave-secreta").doesNotContain("usuario@gmail.com");
    }

    @Test
    @DisplayName("Los canales: DEGRADED si no hay ninguno configurado")
    void canalesSinCredenciales() {
        SaludDeCanales canales = new SaludDeCanales("", "", "", "", "", "", "");

        assertThat(canales.health().getStatus()).isEqualTo(SaludDeEnvios.DEGRADED);
    }

    @Test
    @DisplayName("SMS y WhatsApp piden SID, token y número")
    void twilioNecesitaTodo() {
        SaludDeCanales soloSid = new SaludDeCanales("", "", "", "AC123", "", "+1555", "+1555");
        SaludDeCanales completo = new SaludDeCanales("", "", "", "AC123", "token", "+1555", "");

        assertThat(soloSid.health().getDetails()).containsEntry("SMS", "sin credenciales");
        assertThat(completo.health().getDetails()).containsEntry("SMS", "configurado")
                .containsEntry("WHATSAPP", "sin credenciales");
    }
}
