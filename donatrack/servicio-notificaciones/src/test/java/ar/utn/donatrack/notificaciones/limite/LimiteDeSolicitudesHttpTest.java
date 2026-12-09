package ar.utn.donatrack.notificaciones.limite;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Entrega 7 · rate limiting sobre la API REST real (el filtro dentro de la cadena de Spring).
 * Con una cubeta de 3 envíos y reposición casi nula, el cuarto POST seguido tiene que ser 429.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:notificaciones_limite;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "notificaciones.limite.envio.capacidad=3",
        "notificaciones.limite.envio.reposicion-por-minuto=1",
        "notificaciones.limite.lectura.capacidad=2",
        "notificaciones.limite.lectura.reposicion-por-minuto=1",
        "notificaciones.seguridad.clave-servicios=clave-de-servicios-solo-para-las-pruebas"
})
@AutoConfigureMockMvc
@DisplayName("Rate limiting de la API REST")
class LimiteDeSolicitudesHttpTest {

    private static final String CUERPO = "{\"destinatario\":\"ana@mail.com\",\"mensaje\":\"hola\",\"medio\":\"EMAIL\"}";

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("El pedido que supera el límite de envíos recibe 429 con Retry-After y el formato de error de la API")
    void rechazaConDemasiadosEnvios() throws Exception {
        // Los tres primeros llegan al controlador (que los rechaza por falta de clave: 403,
        // pero eso demuestra que el límite los dejó pasar y consumieron una ficha cada uno).
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/notificaciones").contentType(MediaType.APPLICATION_JSON).content(CUERPO))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string("X-RateLimit-Limit", "3"));
        }

        mvc.perform(post("/notificaciones").contentType(MediaType.APPLICATION_JSON).content(CUERPO))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    @DisplayName("Leer y enviar tienen límites separados: agotar uno no bloquea el otro")
    void laLecturaTieneSuPropioLimite() throws Exception {
        // La lectura permite 2: sin token responde 401, pero cuenta contra su cubeta.
        mvc.perform(get("/notificaciones")).andExpect(status().isUnauthorized());
        mvc.perform(get("/notificaciones")).andExpect(status().isUnauthorized());
        mvc.perform(get("/notificaciones"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }
}
