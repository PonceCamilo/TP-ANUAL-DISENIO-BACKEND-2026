package ar.utn.donatrack.logistica.observabilidad;

import ar.utn.donatrack.logistica.interfaces.repositories.CamionRepositoryInterface;
import ar.utn.donatrack.logistica.interfaces.repositories.RutaRepositoryInterface;
import ar.utn.donatrack.logistica.models.flota.Camion;
import ar.utn.donatrack.logistica.models.flota.EstadoCamion;
import ar.utn.donatrack.logistica.models.planificacion.EstadoRuta;
import ar.utn.donatrack.logistica.models.planificacion.Ruta;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("EstadoDeFlota - foto de la flota para las métricas y las alertas")
class EstadoDeFlotaTest {

    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 11, 30, 12, 0);
    private static final ZoneId ZONA = ZoneId.of("America/Argentina/Buenos_Aires");

    private final CamionRepositoryInterface camiones = mock(CamionRepositoryInterface.class);
    private final RutaRepositoryInterface rutas = mock(RutaRepositoryInterface.class);
    private final SimpleMeterRegistry registro = new SimpleMeterRegistry();
    private final EstadoDeFlota estado = new EstadoDeFlota(camiones, rutas, registro,
            Clock.fixed(AHORA.atZone(ZONA).toInstant(), ZONA));

    private static Camion camion(String patente, EstadoCamion estado, LocalDateTime ultimaUbicacion) {
        return Camion.builder().id(UUID.randomUUID()).patente(patente).estado(estado)
                .ubicacionActualizadaEn(ultimaUbicacion).build();
    }

    private double camionesEn(EstadoCamion estado) {
        return registro.get("logistica.camiones").tag("estado", estado.name()).gauge().value();
    }

    private double sinUbicacion(String patente) {
        return registro.get("logistica.camion.sin.ubicacion").tag("patente", patente).gauge().value();
    }

    @Test
    @DisplayName("Cuenta los camiones por estado y las rutas abiertas")
    void cuentaPorEstado() {
        when(camiones.buscarTodos()).thenReturn(List.of(
                camion("AAA111", EstadoCamion.DISPONIBLE, null),
                camion("BBB222", EstadoCamion.DISPONIBLE, null),
                camion("CCC333", EstadoCamion.MANTENIMIENTO, null)));
        when(rutas.buscarPorEstado(EstadoRuta.PLANIFICADA)).thenReturn(List.of(Ruta.builder().build()));
        when(rutas.buscarPorEstado(EstadoRuta.INICIADA)).thenReturn(List.of());

        estado.actualizar();

        assertThat(camionesEn(EstadoCamion.DISPONIBLE)).isEqualTo(2);
        assertThat(camionesEn(EstadoCamion.MANTENIMIENTO)).isEqualTo(1);
        assertThat(camionesEn(EstadoCamion.EN_RUTA)).isZero();
        assertThat(registro.get("logistica.rutas.abiertas").tag("estado", "PLANIFICADA").gauge().value()).isEqualTo(1);
    }

    @Test
    @DisplayName("Mide hace cuánto no reporta cada camión en ruta (desde el inicio si todavía no reportó)")
    void segundosSinUbicacion() {
        Camion reporto = camion("AAA111", EstadoCamion.EN_RUTA, AHORA.minusMinutes(3));
        Camion nuncaReporto = camion("BBB222", EstadoCamion.EN_RUTA, null);
        when(camiones.buscarTodos()).thenReturn(List.of(reporto, nuncaReporto,
                camion("CCC333", EstadoCamion.DISPONIBLE, AHORA.minusDays(1))));
        when(rutas.buscarPorEstado(EstadoRuta.PLANIFICADA)).thenReturn(List.of());
        when(rutas.buscarPorEstado(EstadoRuta.INICIADA)).thenReturn(List.of(
                Ruta.builder().id(UUID.randomUUID()).camionId(nuncaReporto.getId())
                        .fechaInicio(AHORA.minusMinutes(12)).build()));

        estado.actualizar();

        assertThat(sinUbicacion("AAA111")).isEqualTo(180);
        assertThat(sinUbicacion("BBB222")).isEqualTo(720);
        assertThat(registro.find("logistica.camion.sin.ubicacion").tag("patente", "CCC333").gauge())
                .as("un camión que no está en ruta no aparece").isNull();
    }

    @Test
    @DisplayName("Si Mongo no responde, no rompe: conserva los últimos valores")
    void toleraLaBaseCaida() {
        when(camiones.buscarTodos()).thenReturn(List.of(camion("AAA111", EstadoCamion.DISPONIBLE, null)));
        when(rutas.buscarPorEstado(EstadoRuta.PLANIFICADA)).thenReturn(List.of());
        when(rutas.buscarPorEstado(EstadoRuta.INICIADA)).thenReturn(List.of());
        estado.actualizar();

        when(camiones.buscarTodos()).thenThrow(new IllegalStateException("Mongo no responde"));
        estado.actualizar();

        assertThat(camionesEn(EstadoCamion.DISPONIBLE)).isEqualTo(1);
    }
}
