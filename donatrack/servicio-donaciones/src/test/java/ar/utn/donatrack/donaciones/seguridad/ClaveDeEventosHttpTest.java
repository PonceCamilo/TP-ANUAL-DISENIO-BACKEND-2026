package ar.utn.donatrack.donaciones.seguridad;

import ar.utn.donatrack.donaciones.config.SeguridadConfig;
import ar.utn.donatrack.donaciones.controllers.DonacionesController;
import ar.utn.donatrack.donaciones.controllers.LogisticaEventosController;
import ar.utn.donatrack.donaciones.services.DonacionComandosService;
import ar.utn.donatrack.donaciones.services.DonacionConsultasService;
import ar.utn.donatrack.donaciones.services.PlanificacionEntregasService;
import ar.utn.donatrack.donaciones.services.SegmentadorDonacionesService;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Con la clave entre servicios configurada (Entrega 7). Sin ella lo prueba SeguridadHttpTest. */
@WebMvcTest(controllers = {LogisticaEventosController.class, DonacionesController.class},
        properties = "donaciones.seguridad.clave-eventos=" + ClaveDeEventosHttpTest.CLAVE)
@Import({SeguridadConfig.class, ControlDeAcceso.class})
@DisplayName("Avisos de logística con la clave entre servicios")
class ClaveDeEventosHttpTest {

    static final String CLAVE = "clave-de-prueba-de-mas-de-32-caracteres";

    @Autowired private MockMvc mvc;

    @MockitoBean private ManejadorInicioDeRuta inicioDeRuta;
    @MockitoBean private ManejadorEntregaExitosa entregaExitosa;
    @MockitoBean private ManejadorEntregaFallida entregaFallida;
    @MockitoBean private ManejadorRegresoADeposito regresoADeposito;
    @MockitoBean private DonacionConsultasService consultas;
    @MockitoBean private DonacionComandosService comandos;
    @MockitoBean private SegmentadorDonacionesService segmentador;
    @MockitoBean private PlanificacionEntregasService planificacion;

    private MockHttpServletRequestBuilder aviso() {
        return post("/logistica/eventos/inicio-ruta").contentType(MediaType.APPLICATION_JSON).content("""
                {"idRuta":"%s","idsDonaciones":["%s"],"urlMapaInteractivo":"https://donatrack.org/mapa"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID()));
    }

    @Test
    @DisplayName("Con la clave correcta el aviso se procesa")
    void claveCorrecta() throws Exception {
        mvc.perform(aviso().header(ClaveDeServicioFilter.ENCABEZADO, CLAVE)).andExpect(status().isOk());
        verify(inicioDeRuta).procesar(any());
    }

    @Test
    @DisplayName("Sin clave, o con otra, responde 401 y no procesa nada")
    void sinClave() throws Exception {
        mvc.perform(aviso()).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        mvc.perform(aviso().header(ClaveDeServicioFilter.ENCABEZADO, CLAVE + "x")).andExpect(status().isUnauthorized());
        mvc.perform(aviso().header(ClaveDeServicioFilter.ENCABEZADO, "")).andExpect(status().isUnauthorized());
        verify(inicioDeRuta, never()).procesar(any());
    }

    @Test
    @DisplayName("El token de una persona no reemplaza a la clave, ni el de la administración")
    void tokenNoAlcanza() throws Exception {
        mvc.perform(aviso().with(TokensDePrueba.administrador())).andExpect(status().isForbidden());
        verify(inicioDeRuta, never()).procesar(any());
    }

    @Test
    @DisplayName("La clave no sirve para ninguna otra ruta")
    void soloEventos() throws Exception {
        mvc.perform(get("/donaciones").header(ClaveDeServicioFilter.ENCABEZADO, CLAVE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Una clave corta impide arrancar")
    void claveCorta() {
        assertThatThrownBy(() -> new ClaveDeServicioFilter("corta")).isInstanceOf(IllegalStateException.class);
    }
}
