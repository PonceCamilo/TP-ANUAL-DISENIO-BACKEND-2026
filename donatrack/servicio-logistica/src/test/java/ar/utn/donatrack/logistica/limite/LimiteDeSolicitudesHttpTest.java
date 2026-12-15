package ar.utn.donatrack.logistica.limite;

import ar.utn.donatrack.logistica.config.SeguridadConfig;
import ar.utn.donatrack.logistica.controllers.CamionController;
import ar.utn.donatrack.logistica.controllers.PlanificacionController;
import ar.utn.donatrack.logistica.interfaces.services.CamionServiceInterface;
import ar.utn.donatrack.logistica.interfaces.services.PlanificacionServiceInterface;
import ar.utn.donatrack.logistica.seguridad.ClaveDeServicioFilter;
import ar.utn.donatrack.logistica.seguridad.ControlDeAcceso;
import ar.utn.donatrack.logistica.seguridad.Roles;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Entrega 7 · rate limiting sobre la API REST real (el filtro dentro de la cadena de
 * Spring Security, después de validar el token). Con cubetas chiquitas y reposición
 * casi nula, se ve enseguida quién comparte cubeta con quién.
 */
@WebMvcTest(controllers = {CamionController.class, PlanificacionController.class}, properties = {
        "logistica.limite.lectura.capacidad=2",
        "logistica.limite.lectura.reposicion-por-minuto=0.001",
        "logistica.limite.ubicacion.capacidad=1",
        "logistica.limite.ubicacion.reposicion-por-minuto=0.001",
        "logistica.limite.servicio.capacidad=1",
        "logistica.limite.servicio.reposicion-por-minuto=0.001",
        "logistica.limite.anonimo.capacidad=1",
        "logistica.limite.anonimo.reposicion-por-minuto=0.001"
})
@Import({SeguridadConfig.class, ControlDeAcceso.class, LimitesDeSolicitudes.class,
        LimiteDeSolicitudesHttpTest.Metricas.class})
@DisplayName("Rate limiting de la API REST de Logística")
class LimiteDeSolicitudesHttpTest {

    static final String CLAVE_SERVICIOS = "clave-de-servicios-solo-para-las-pruebas";

    @TestConfiguration
    @EnableConfigurationProperties(LimiteProperties.class)
    static class Metricas {
        @Bean
        MeterRegistry registro() {
            return new SimpleMeterRegistry();
        }
    }

    @Autowired MockMvc http;
    @Autowired MeterRegistry metricas;
    @MockitoBean CamionServiceInterface camiones;
    @MockitoBean PlanificacionServiceInterface planificacion;

    private static RequestPostProcessor usuario(String sub, String rol) {
        return jwt().jwt(datos -> datos.subject(sub).claim("rol", rol))
                .authorities(SeguridadConfig.autoridadesDelToken());
    }

    private static String ubicacion() {
        return "{\"latitud\": -34.6, \"longitud\": -58.4}";
    }

    @Test
    @DisplayName("Pasado el límite, el mismo usuario recibe 429 con Retry-After y el formato de error de la API")
    void elMismoUsuarioSeQuedaSinFichas() throws Exception {
        when(camiones.obtenerTodos()).thenReturn(List.of());

        for (int i = 0; i < 2; i++) {
            http.perform(get("/api/logistica/camiones").with(usuario("ana", Roles.ADMINISTRADOR)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-RateLimit-Limit", "2"));
        }
        http.perform(get("/api/logistica/camiones").with(usuario("ana", Roles.ADMINISTRADOR)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"))
                .andExpect(jsonPath("$.message").exists());

        assertThat(metricas.find("logistica.limite.rechazadas").tag("categoria", "lectura").counter())
                .isNotNull()
                .satisfies(c -> assertThat(c.count()).isEqualTo(1));
    }

    @Test
    @DisplayName("Cada usuario tiene su cubeta, aunque todos lleguen desde la IP del front")
    void otroUsuarioNoSeVeAfectado() throws Exception {
        when(camiones.obtenerTodos()).thenReturn(List.of());
        for (int i = 0; i < 3; i++) {
            http.perform(get("/api/logistica/camiones").with(usuario("beto", Roles.ADMINISTRADOR)));
        }

        http.perform(get("/api/logistica/camiones").with(usuario("carla", Roles.ADMINISTRADOR)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("La ubicación se limita por camión: otro chofer no puede mandar más por el mismo camión")
    void ubicacionPorCamion() throws Exception {
        UUID camion = UUID.randomUUID();
        UUID otroCamion = UUID.randomUUID();
        when(camiones.registrarUbicacion(any(), any())).thenReturn(null);

        http.perform(post("/api/logistica/camiones/{id}/ubicacion", camion).with(usuario("chofer-1", Roles.CHOFER))
                        .contentType(MediaType.APPLICATION_JSON).content(ubicacion()))
                .andExpect(status().isOk());
        http.perform(post("/api/logistica/camiones/{id}/ubicacion", camion).with(usuario("chofer-2", Roles.CHOFER))
                        .contentType(MediaType.APPLICATION_JSON).content(ubicacion()))
                .andExpect(status().isTooManyRequests());
        http.perform(post("/api/logistica/camiones/{id}/ubicacion", otroCamion).with(usuario("chofer-1", Roles.CHOFER))
                        .contentType(MediaType.APPLICATION_JSON).content(ubicacion()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("El broker (clave entre servicios) tiene su propia cubeta")
    void elBrokerTieneSuCubeta() throws Exception {
        String cuerpo = "{\"donaciones\": []}";
        http.perform(post("/api/logistica/planificaciones")
                        .header(ClaveDeServicioFilter.CABECERA, CLAVE_SERVICIOS)
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(header().string("X-RateLimit-Limit", "1"));
        http.perform(post("/api/logistica/planificaciones")
                        .header(ClaveDeServicioFilter.CABECERA, CLAVE_SERVICIOS)
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("Sin token se limita por IP, y el 401 igual consume la ficha")
    void anonimoPorIp() throws Exception {
        http.perform(get("/api/logistica/camiones")).andExpect(status().isUnauthorized());
        http.perform(get("/api/logistica/camiones"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }
}
