package ar.utn.donatrack.donaciones.limite;

import ar.utn.donatrack.donaciones.config.SeguridadConfig;
import ar.utn.donatrack.donaciones.controllers.LogisticaEventosController;
import ar.utn.donatrack.donaciones.controllers.PersonaDonanteController;
import ar.utn.donatrack.donaciones.controllers.PublicoController;
import ar.utn.donatrack.donaciones.seguridad.ControlDeAcceso;
import ar.utn.donatrack.donaciones.services.CatalogoSubcategoriasService;
import ar.utn.donatrack.donaciones.services.ConsultasPublicasService;
import ar.utn.donatrack.donaciones.services.CsvImportService;
import ar.utn.donatrack.donaciones.services.PersonaDonanteService;
import ar.utn.donatrack.donaciones.services.logistica.ManejadorEntregaExitosa;
import ar.utn.donatrack.donaciones.services.logistica.ManejadorEntregaFallida;
import ar.utn.donatrack.donaciones.services.logistica.ManejadorInicioDeRuta;
import ar.utn.donatrack.donaciones.services.logistica.ManejadorRegresoADeposito;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {PersonaDonanteController.class, PublicoController.class, LogisticaEventosController.class},
        properties = {"donaciones.limite.ip-por-minuto=8", "donaciones.limite.publico-por-minuto=2",
                "donaciones.limite.lectura-por-minuto=3", "donaciones.limite.escritura-por-minuto=2",
                "donaciones.limite.importacion-por-minuto=1"})
@Import({SeguridadConfig.class, ControlDeAcceso.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
@DisplayName("Límite de solicitudes en la API")
class LimiteDeSolicitudesHttpTest {

    @Autowired private MockMvc mvc;

    @MockitoBean private PersonaDonanteService donantes;
    @MockitoBean private CsvImportService importacion;
    @MockitoBean private ConsultasPublicasService publico;
    @MockitoBean private CatalogoSubcategoriasService catalogo;
    @MockitoBean private ManejadorInicioDeRuta inicioDeRuta;
    @MockitoBean private ManejadorEntregaExitosa entregaExitosa;
    @MockitoBean private ManejadorEntregaFallida entregaFallida;
    @MockitoBean private ManejadorRegresoADeposito regresoADeposito;

    private static JwtRequestPostProcessor cuenta(String id) {
        return jwt().jwt(token -> token.subject(id).claim("rol", "ADMINISTRADOR"))
                .authorities(SeguridadConfig.autoridadesDelToken());
    }

    private static RequestPostProcessor desde(String ip) {
        return pedido -> {
            pedido.setRemoteAddr(ip);
            return pedido;
        };
    }

    private int codigo(MockHttpServletRequestBuilder pedido) throws Exception {
        return mvc.perform(pedido).andReturn().getResponse().getStatus();
    }

    @Test
    @DisplayName("Pasado el cupo responde 429 con Retry-After y el formato de error de siempre")
    void respuesta() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/publico/subcategorias")).andExpect(status().isOk());
        }
        mvc.perform(get("/publico/subcategorias"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("30 segundos")));
    }

    @Test
    @DisplayName("El mensaje dice \"1 segundo\" en singular")
    void singular() {
        org.assertj.core.api.Assertions.assertThat(LimiteDeSolicitudes.segundos(1)).isEqualTo("1 segundo");
        org.assertj.core.api.Assertions.assertThat(LimiteDeSolicitudes.segundos(2)).isEqualTo("2 segundos");
    }

    @Test
    @DisplayName("Dos cuentas que llegan por el mismo front (misma IP) no comparten el cupo")
    void porCuenta() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(codigo(get("/donantes").with(cuenta("ana")))).isEqualTo(200);
        }
        assertThat(codigo(get("/donantes").with(cuenta("ana")))).isEqualTo(429);
        assertThat(codigo(get("/donantes").with(cuenta("beto")))).isEqualTo(200);
    }

    @Test
    @DisplayName("Leer, escribir e importar tienen cupos separados")
    void politicas() throws Exception {
        String id = UUID.randomUUID().toString();
        assertThat(codigo(delete("/donantes/" + id).with(cuenta("ana")))).isEqualTo(204);
        assertThat(codigo(delete("/donantes/" + id).with(cuenta("ana")))).isEqualTo(204);
        assertThat(codigo(delete("/donantes/" + id).with(cuenta("ana")))).isEqualTo(429);
        assertThat(codigo(get("/donantes").with(cuenta("ana")))).isEqualTo(200);

        assertThat(codigo(multipart("/donantes/import").file("file", "x".getBytes()).with(cuenta("ana")))).isEqualTo(200);
        assertThat(codigo(multipart("/donantes/import").file("file", "x".getBytes()).with(cuenta("ana")))).isEqualTo(429);
    }

    @Test
    @DisplayName("Escribir la ruta codificada no esquiva el cupo de la importación")
    void rutaCodificada() throws Exception {
        var directa = multipart("/donantes/import").file("file", "x".getBytes()).with(cuenta("ana"));
        mvc.perform(directa).andExpect(status().isOk());
        var codificada = multipart(java.net.URI.create("/donantes/%69mport")).file("file", "x".getBytes()).with(cuenta("ana"));
        mvc.perform(codificada).andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("El límite por IP corta antes de mirar el token, y es independiente por IP")
    void porIp() throws Exception {
        for (int i = 0; i < 8; i++) {
            assertThat(codigo(get("/donantes").with(desde("10.0.0.1")))).isEqualTo(401);
        }
        assertThat(codigo(get("/donantes").with(desde("10.0.0.1")))).isEqualTo(429);
        assertThat(codigo(get("/donantes").header("X-Forwarded-For", "1.2.3.4").with(desde("10.0.0.1")))).isEqualTo(429);
        assertThat(codigo(get("/donantes").with(desde("10.0.0.2")))).isEqualTo(401);
    }

    @Test
    @DisplayName("Los avisos del broker solo tienen el límite por IP")
    void avisosDelBroker() throws Exception {
        for (int i = 0; i < 7; i++) {
            assertThat(codigo(post("/logistica/eventos/inicio-ruta").contentType(MediaType.APPLICATION_JSON).content("""
                    {"idRuta":"%s","idsDonaciones":["%s"],"urlMapaInteractivo":"https://donatrack.org/mapa"}
                    """.formatted(UUID.randomUUID(), UUID.randomUUID())))).isEqualTo(200);
        }
    }
}
