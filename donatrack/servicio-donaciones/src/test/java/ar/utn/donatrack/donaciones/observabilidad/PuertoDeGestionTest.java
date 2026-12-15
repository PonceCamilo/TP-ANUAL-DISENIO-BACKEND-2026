package ar.utn.donatrack.donaciones.observabilidad;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;

/** Con Actuator en su propio puerto, como en docker-compose.observabilidad.yml. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "management.endpoint.health.probes.enabled=true",
        "management.health.rabbit.enabled=false",
        "management.endpoints.web.exposure.include=health,info,metrics,prometheus",
        "spring.datasource.url=jdbc:h2:mem:puerto_gestion;DB_CLOSE_DELAY=-1;MODE=PostgreSQL"})
@AutoConfigureObservability(tracing = false)
@DirtiesContext
@DisplayName("Actuator en un puerto aparte")
class PuertoDeGestionTest {

    @LocalServerPort private int api;
    @LocalManagementPort private int gestion;
    @Autowired private TestRestTemplate http;

    private ResponseEntity<String> pedir(int puerto, String ruta) {
        return http.getForEntity("http://localhost:" + puerto + ruta, String.class);
    }

    @Test
    @DisplayName("La salud sigue en el puerto de la API, sin detalles: la usan el broker y el healthcheck")
    void saludEnLaApi() {
        for (String ruta : new String[]{"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"}) {
            ResponseEntity<String> respuesta = pedir(api, ruta);
            assertThat(respuesta.getStatusCode().value()).as(ruta).isEqualTo(200);
            assertThat(respuesta.getBody()).isEqualTo("{\"status\":\"UP\"}");
        }
    }

    @Test
    @DisplayName("Las métricas están solo en el puerto interno")
    void metricasSoloEnGestion() {
        assertThat(pedir(api, "/actuator/prometheus").getStatusCode().value()).isEqualTo(404);
        assertThat(pedir(api, "/actuator/metrics").getStatusCode().value()).isEqualTo(401);
        assertThat(pedir(gestion, "/actuator/prometheus").getStatusCode().value()).isEqualTo(200);
        assertThat(pedir(gestion, "/actuator/metrics").getStatusCode().value()).isEqualTo(401);
    }
}
