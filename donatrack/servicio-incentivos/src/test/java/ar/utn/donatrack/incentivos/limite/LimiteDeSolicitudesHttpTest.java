package ar.utn.donatrack.incentivos.limite;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class LimiteDeSolicitudesHttpTest {
    private final SimpleMeterRegistry metricas = new SimpleMeterRegistry();
    private final LimiteProperties propiedades = new LimiteProperties();
    private FiltroLimiteSolicitudes filtro() {
        propiedades.setLectura(new LimiteProperties.Politica(1, 1));
        propiedades.setEscritura(new LimiteProperties.Politica(1, 1));
        propiedades.setIntegracion(new LimiteProperties.Politica(2, 1));
        return new FiltroLimiteSolicitudes(propiedades, metricas, new ObjectMapper());
    }
    private MockHttpServletResponse pedir(FiltroLimiteSolicitudes filtro, String metodo, String ruta, String ipFalsa, AtomicInteger controlador) throws Exception {
        var request = new MockHttpServletRequest(metodo, ruta);
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", ipFalsa);
        var respuesta = new MockHttpServletResponse();
        filtro.doFilter(request, respuesta, (req, res) -> controlador.incrementAndGet());
        return respuesta;
    }
    @Test void responde429() throws Exception {
        var filtro = filtro(); var llamadas = new AtomicInteger();
        pedir(filtro,"GET","/api/incentivos/rankings/podio","1.1.1.1",llamadas);
        var respuesta = pedir(filtro,"GET","/api/incentivos/rankings/podio","2.2.2.2",llamadas);
        assertThat(respuesta.getStatus()).isEqualTo(429);
        assertThat(respuesta.getHeader("Retry-After")).isNotBlank();
        assertThat(respuesta.getHeader("X-RateLimit-Remaining")).isEqualTo("0");
        assertThat(llamadas.get()).isEqualTo(1);
        assertThat(metricas.get("incentivos.limite.rechazadas").tag("categoria","lectura").counter().count()).isEqualTo(1);
    }
    @Test void separaEventosInternosDeLecturasYEscrituras() throws Exception {
        var filtro = filtro(); var llamadas = new AtomicInteger();
        pedir(filtro,"GET","/api/incentivos/rankings/podio","x",llamadas);
        pedir(filtro,"PATCH","/api/incentivos/donantes/1/insignias/1/visibilidad","x",llamadas);
        assertThat(pedir(filtro,"POST","/api/incentivos/donantes/donacion","x",llamadas).getStatus()).isEqualTo(200);
        assertThat(pedir(filtro,"POST","/api/incentivos/donantes/donacion-exitosa","x",llamadas).getStatus()).isEqualTo(200);
        assertThat(pedir(filtro,"POST","/api/incentivos/donantes/donacion","x",llamadas).getStatus()).isEqualTo(429);
        assertThat(llamadas.get()).isEqualTo(4);
    }
    @Test void noLimitaActuatorYPermiteDeshabilitarLaPolitica() throws Exception {
        var filtro = filtro(); var llamadas = new AtomicInteger();
        for (int i=0;i<3;i++) assertThat(pedir(filtro,"GET","/actuator/health/liveness","x",llamadas).getStatus()).isEqualTo(200);
        propiedades.setHabilitado(false);
        for (int i=0;i<3;i++) assertThat(pedir(filtro,"GET","/api/incentivos/rankings/podio","x",llamadas).getStatus()).isEqualTo(200);
    }
}
