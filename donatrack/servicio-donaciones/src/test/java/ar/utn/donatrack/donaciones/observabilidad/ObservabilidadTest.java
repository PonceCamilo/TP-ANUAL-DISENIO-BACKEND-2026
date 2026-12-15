package ar.utn.donatrack.donaciones.observabilidad;

import ar.utn.donatrack.donaciones.models.donacion.Donacion;
import ar.utn.donatrack.donaciones.repositories.jpa.DonacionJpaRepository;
import ar.utn.donatrack.donaciones.repositories.jpa.MensajeSalienteJpaRepository;
import ar.utn.donatrack.donaciones.salida.Destinos;
import ar.utn.donatrack.donaciones.salida.MensajeSaliente;
import ar.utn.donatrack.donaciones.salida.MetricasDeSalida;
import ar.utn.donatrack.donaciones.salida.RelayProgramado;
import ar.utn.donatrack.donaciones.interfaces.repositories.RepositorioDonaciones;
import ar.utn.donatrack.donaciones.seguridad.SeguridadDePrueba;
import ar.utn.donatrack.donaciones.util.FechaHoraArgentina;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.support.ScheduledTaskObservationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "management.endpoints.web.exposure.include=health,prometheus",
        "spring.datasource.url=jdbc:h2:mem:observabilidad;DB_CLOSE_DELAY=-1;MODE=PostgreSQL"})
@AutoConfigureMockMvc
@AutoConfigureObservability(tracing = false)
@Import(SeguridadDePrueba.class)
@DirtiesContext
@DisplayName("Observabilidad: métricas propias y qué no se observa")
class ObservabilidadTest {

    @Autowired private MockMvc mvc;
    @Autowired private RepositorioDonaciones donaciones;
    @Autowired private DonacionJpaRepository donacionesJpa;
    @Autowired private MensajeSalienteJpaRepository mensajes;

    @AfterEach
    void limpiar() {
        donacionesJpa.deleteAll();
        mensajes.deleteAll();
    }

    @Test
    @DisplayName("Las donaciones se cuentan por estado, y un estado sin donaciones vale 0")
    void donacionesPorEstado() {
        donacionesJpa.save(new Donacion());
        Donacion vencida = new Donacion();
        vencida.cambiarEstado("VENCIDA", "vencimiento", "prueba");
        donacionesJpa.save(vencida);
        MeterRegistry registro = new SimpleMeterRegistry();

        new MetricasDeDonaciones(donaciones).bindTo(registro);

        await().untilAsserted(() -> assertThat(enEstado(registro, "EN_DEPOSITO")).isEqualTo(1));
        assertThat(enEstado(registro, "VENCIDA")).isEqualTo(1);
        assertThat(enEstado(registro, "ENTREGADA")).isZero();
    }

    private static double enEstado(MeterRegistry registro, String estado) {
        return registro.get(MetricasDeDonaciones.NOMBRE).tag("estado", estado).gauge().value();
    }

    @Test
    @DisplayName("La bandeja de salida informa pendientes, fallidos y cuánto espera el más viejo")
    void bandejaDeSalida() {
        MensajeSaliente viejo = MensajeSaliente.nuevo(Destinos.NOTIFICACION, "{}", FechaHoraArgentina.ahora().minusMinutes(5));
        MensajeSaliente fallido = MensajeSaliente.nuevo(Destinos.NOTIFICACION, "{}", FechaHoraArgentina.ahora());
        fallido.registrarFalla("caído", FechaHoraArgentina.ahora(), 1);
        MensajeSaliente enviado = MensajeSaliente.nuevo(Destinos.NOTIFICACION, "{}", FechaHoraArgentina.ahora().minusDays(1));
        enviado.marcarEnviado(FechaHoraArgentina.ahora());
        mensajes.save(viejo);
        mensajes.save(fallido);
        mensajes.save(enviado);
        MeterRegistry registro = new SimpleMeterRegistry();

        new MetricasDeSalida(mensajes).bindTo(registro);

        await().untilAsserted(() -> assertThat(registro.get(MetricasDeSalida.MENSAJES)
                .tag("destino", Destinos.NOTIFICACION).tag("estado", "PENDIENTE").gauge().value()).isEqualTo(1));
        assertThat(registro.get(MetricasDeSalida.MENSAJES).tag("destino", Destinos.NOTIFICACION).tag("estado", "FALLIDO")
                .gauge().value()).isEqualTo(1);
        assertThat(registro.get(MetricasDeSalida.ESPERA).tag("destino", Destinos.NOTIFICACION).gauge().value())
                .isBetween(299.0, 330.0);
        assertThat(registro.get(MetricasDeSalida.ESPERA).tag("destino", Destinos.AUTENTICACION_CUENTAS_IMPORTADAS)
                .gauge().value()).isZero();
    }

    @Test
    @DisplayName("/actuator/prometheus publica las métricas propias")
    void prometheus() throws Exception {
        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("donatrack_donaciones{")))
                .andExpect(content().string(containsString("donatrack_salida_mensajes{")))
                .andExpect(content().string(containsString("donatrack_salida_espera_seconds{")));
    }

    @Test
    @DisplayName("Una consulta se repite recién al pasar su período, y si falla no deja el valor viejo")
    void lecturaPeriodica() throws InterruptedException {
        AtomicInteger lecturas = new AtomicInteger();
        LecturaPeriodica<Integer> larga = new LecturaPeriodica<>(Duration.ofHours(1), lecturas::incrementAndGet, Runnable::run);
        larga.valor();
        assertThat(larga.valor()).contains(1);

        LecturaPeriodica<Integer> falla = new LecturaPeriodica<>(Duration.ofMillis(200), () -> {
            if (lecturas.incrementAndGet() > 2) {
                throw new IllegalStateException("base caída");
            }
            return 7;
        }, Runnable::run);
        assertThat(falla.valor()).contains(7);
        Thread.sleep(250);
        assertThat(falla.valor()).isEmpty();
    }

    @Test
    @DisplayName("Una consulta que no termina no demora a quien lee, no se repite y su valor viejo caduca")
    void consultaColgada() throws InterruptedException {
        CountDownLatch colgada = new CountDownLatch(1);
        AtomicInteger lecturas = new AtomicInteger();
        LecturaPeriodica<Integer> lectura = new LecturaPeriodica<>(Duration.ofMillis(200), () -> {
            if (lecturas.incrementAndGet() > 1) {
                try {
                    colgada.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return 7;
        });
        await().until(() -> lectura.valor().isPresent());
        await().until(() -> {
            lectura.valor();
            return lecturas.get() == 2;
        });
        long inicio = System.nanoTime();
        lectura.valor();
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofMillis(100));
        await().until(() -> lectura.valor().isEmpty());
        assertThat(lecturas).hasValue(2);

        colgada.countDown();
        await().until(() -> lectura.valor().isPresent());
    }

    @Test
    @DisplayName("No se observan Actuator, la corrida del relay ni los pasos de Spring Security; lo demás, sí")
    void ruido() throws Exception {
        assertThat(ObservacionesConfig.esRuido("http.server.requests", pedido("/actuator/prometheus"))).isTrue();
        assertThat(ObservacionesConfig.esRuido("http.server.requests", pedido("/donaciones"))).isFalse();
        assertThat(ObservacionesConfig.esRuido("tasks.scheduled.execution", tarea("enviarPendientes"))).isTrue();
        assertThat(ObservacionesConfig.esRuido("tasks.scheduled.execution", tarea("borrarEnviadosAntiguos"))).isFalse();
        assertThat(ObservacionesConfig.esRuido("spring.security.filterchains", new Observation.Context())).isTrue();
    }

    private static Observation.Context pedido(String ruta) {
        return new ServerRequestObservationContext(new MockHttpServletRequest("GET", ruta), new MockHttpServletResponse());
    }

    private static Observation.Context tarea(String metodo) throws NoSuchMethodException {
        return new ScheduledTaskObservationContext(new RelayProgramado(null), RelayProgramado.class.getMethod(metodo));
    }
}
