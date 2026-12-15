package ar.utn.donatrack.donaciones.salida;

import ar.utn.donatrack.donaciones.integracion.incentivos.EnviadorIncentivos;
import ar.utn.donatrack.donaciones.repositories.jpa.MensajeSalienteJpaRepository;
import ar.utn.donatrack.donaciones.util.FechaHoraArgentina;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

/**
 * La traza atraviesa la bandeja de salida (Entrega 7): el aviso guarda la traza
 * del pedido que lo originó y el relay lo envía dentro de un tramo hijo de ella.
 * Corre con trazas reales (Brave), sin exportarlas a Zipkin. Se muestrea todo, como
 * en el servicio: el application.properties de los tests reemplaza al principal y,
 * sin esto, Spring Boot muestrea solo el 10%.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:traza_salida;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "management.tracing.sampling.probability=1.0"})
@AutoConfigureObservability
@DirtiesContext
@DisplayName("Trazas: el envío desde la bandeja sigue la traza del pedido")
class TrazaDeSalidaTest {

    @Autowired private Tracer tracer;
    @Autowired private BandejaDeSalida bandeja;
    @Autowired private RelayDeMensajes relay;
    @Autowired private TrazaDeSalida traza;
    @Autowired private MensajeSalienteJpaRepository mensajes;

    /** Espía del enviador real: solo se simula el envío HTTP. */
    @MockitoSpyBean private EnviadorIncentivos enviadorIncentivos;

    /** La traza que había mientras se enviaba el aviso. */
    private final AtomicReference<TraceContext> duranteElEnvio = new AtomicReference<>();

    @BeforeEach
    void preparar() throws Exception {
        mensajes.deleteAll();
        duranteElEnvio.set(null);
        doAnswer(invocacion -> {
            Span actual = tracer.currentSpan();
            duranteElEnvio.set(actual == null ? null : actual.context());
            return null;
        }).when(enviadorIncentivos).enviar(anyString(), anyString());
    }

    /** Encola un aviso dentro de un tramo, como lo haría un pedido HTTP. */
    private TraceContext encolarDentroDeUnPedido() {
        Span pedido = tracer.nextSpan().name("pedido de prueba").start();
        try (Tracer.SpanInScope alcance = tracer.withSpan(pedido)) {
            bandeja.encolar(Destinos.INCENTIVOS_DONACION_REGISTRADA, Map.of("prueba", true));
        } finally {
            pedido.end();
        }
        return pedido.context();
    }

    /** El relay corre con el reloj un segundo adelantado (ver BandejaDeSalidaIntegracionTest). */
    private void enviarPendientes() {
        FechaHoraArgentina.usarReloj(Clock.offset(Clock.systemUTC(), Duration.ofSeconds(1)));
        try {
            relay.enviarPendientes(Duration.ofSeconds(30));
        } finally {
            FechaHoraArgentina.restablecerReloj();
        }
    }

    @Test
    @DisplayName("El aviso guarda la traza del pedido en formato W3C")
    void guardaLaTraza() {
        TraceContext pedido = encolarDentroDeUnPedido();

        assertThat(mensajes.findByDestino(Destinos.INCENTIVOS_DONACION_REGISTRADA)).singleElement()
                .satisfies(m -> assertThat(m.getTraceparent())
                        .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01")
                        .contains(pedido.traceId())
                        .contains("-" + pedido.spanId() + "-"));
    }

    @Test
    @DisplayName("El envío sale en un tramo hijo del pedido, con la misma traza")
    void enviaDentroDeLaTraza() {
        TraceContext pedido = encolarDentroDeUnPedido();

        enviarPendientes();

        TraceContext envio = duranteElEnvio.get();
        assertThat(envio).isNotNull();
        assertThat(envio.traceId()).isEqualTo(pedido.traceId());
        assertThat(envio.parentId()).isEqualTo(pedido.spanId());
        assertThat(envio.spanId()).isNotEqualTo(pedido.spanId());
        assertThat(mensajes.countByEstado(EstadoMensaje.ENVIADO)).isEqualTo(1);
    }

    @Test
    @DisplayName("Un aviso sin traza (de un proceso nocturno o anterior a la V7) se envía igual")
    void sinTrazaSeEnviaIgual() {
        bandeja.encolar(Destinos.INCENTIVOS_DONACION_REGISTRADA, Map.of("prueba", true));
        assertThat(mensajes.findByDestino(Destinos.INCENTIVOS_DONACION_REGISTRADA)).singleElement()
                .satisfies(m -> assertThat(m.getTraceparent()).isNull());

        enviarPendientes();

        assertThat(mensajes.countByEstado(EstadoMensaje.ENVIADO)).isEqualTo(1);
    }

    @Test
    @DisplayName("Una traza con otra forma no impide el envío")
    void trazaInvalida() throws Exception {
        AtomicReference<Boolean> enviado = new AtomicReference<>(false);

        traza.enviarDentroDe("cualquier cosa", Destinos.NOTIFICACION, () -> enviado.set(true));

        assertThat(enviado.get()).isTrue();
    }
}
