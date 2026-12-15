package ar.utn.donatrack.logistica.observabilidad;

import ar.utn.donatrack.logistica.eventos.EntregaEvento;
import ar.utn.donatrack.logistica.eventos.TipoEventoLogistica;
import ar.utn.donatrack.logistica.eventos.UbicacionRegistrada;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("MetricasDeLogistica - hechos de negocio contados para Prometheus")
class MetricasDeLogisticaTest {

    private final SimpleMeterRegistry registro = new SimpleMeterRegistry();
    private final MetricasDeLogistica metricas = new MetricasDeLogistica(registro);

    private static EntregaEvento evento(TipoEventoLogistica tipo, String motivo) {
        return EntregaEvento.builder().tipo(tipo).rutaId(UUID.randomUUID()).motivoFallo(motivo).build();
    }

    private double entregas(String resultado, String motivo) {
        var contador = registro.find("logistica.entregas").tag("resultado", resultado).tag("motivo", motivo).counter();
        return contador == null ? 0 : contador.count();
    }

    @Test
    @DisplayName("Arranca en cero: el tablero muestra 0 y no 'sin datos'")
    void arrancaEnCero() {
        assertThat(registro.get("logistica.rutas.iniciadas").counter().count()).isZero();
        assertThat(entregas("entregada", "ninguno")).isZero();
    }

    @Test
    @DisplayName("Cuenta las rutas iniciadas, las entregas por resultado y las devueltas al depósito")
    void cuentaCadaTipoDeEvento() {
        metricas.alPublicarseEvento(evento(TipoEventoLogistica.INICIO_RUTA, null));
        metricas.alPublicarseEvento(evento(TipoEventoLogistica.ENTREGA_CONFIRMADA, null));
        metricas.alPublicarseEvento(evento(TipoEventoLogistica.ENTREGA_CONFIRMADA, null));
        metricas.alPublicarseEvento(evento(TipoEventoLogistica.ENTREGA_NO_RECIBIDA, "ENTIDAD_AUSENTE"));
        metricas.alPublicarseEvento(evento(TipoEventoLogistica.REGRESO_DEPOSITO, null));

        assertThat(registro.get("logistica.rutas.iniciadas").counter().count()).isEqualTo(1);
        assertThat(entregas("entregada", "ninguno")).isEqualTo(2);
        assertThat(entregas("no_recibida", "entidad_ausente")).isEqualTo(1);
        assertThat(registro.get("logistica.entregas.devueltas").counter().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Cuenta las ubicaciones que informan los choferes")
    void cuentaUbicaciones() {
        metricas.alRegistrarseUbicacion(new UbicacionRegistrada(UUID.randomUUID()));
        metricas.alRegistrarseUbicacion(new UbicacionRegistrada(UUID.randomUUID()));

        assertThat(registro.get("logistica.ubicaciones.registradas").counter().count()).isEqualTo(2);
    }

    @Test
    @DisplayName("Una no recibida sin motivo se cuenta igual, como 'desconocido'")
    void sinMotivo() {
        metricas.alPublicarseEvento(evento(TipoEventoLogistica.ENTREGA_NO_RECIBIDA, null));

        assertThat(entregas("no_recibida", "desconocido")).isEqualTo(1);
    }
}
