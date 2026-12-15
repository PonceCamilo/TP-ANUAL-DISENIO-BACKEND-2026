package ar.utn.donatrack.brokerlogistica.limite;

import ar.utn.donatrack.brokerlogistica.controllers.EventosBrokerController;
import ar.utn.donatrack.brokerlogistica.services.BrokerEventosService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Entrega 7 · el webhook de eventos no acepta más de lo que el broker puede reenviar. */
@WebMvcTest(controllers = EventosBrokerController.class, properties = {
        "broker.limite.capacidad=2",
        "broker.limite.reposicion-por-minuto=0.001"
})
@DisplayName("Rate limiting del broker")
class LimiteDeSolicitudesHttpTest {

    private static final String EVENTO = "{\"tipo\":\"INICIO_RUTA\"}";

    @Autowired
    private MockMvc http;

    @MockitoBean
    private BrokerEventosService eventos;

    @Test
    @DisplayName("Pasado el límite responde 429 con Retry-After y el formato de error de la API")
    void rechazaElExceso() throws Exception {
        for (int i = 0; i < 2; i++) {
            http.perform(post("/api/broker/eventos/donatrack").contentType(MediaType.APPLICATION_JSON).content(EVENTO))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-RateLimit-Limit", "2"));
        }
        http.perform(post("/api/broker/eventos/donatrack").contentType(MediaType.APPLICATION_JSON).content(EVENTO))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").exists());
    }
}
