package ar.utn.donatrack.logistica.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.util.matcher.RequestMatcher;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Entrega 7 · las métricas y la salud detallada se abren sin token SOLO en el puerto de
 * gestión, y solo cuando ese puerto es distinto del de la API.
 */
@DisplayName("Actuator en el puerto de gestión")
class PuertoDeGestionTest {

    private static MockHttpServletRequest pedido(int puerto, String uri) {
        MockHttpServletRequest pedido = new MockHttpServletRequest("GET", uri);
        pedido.setLocalPort(puerto);
        return pedido;
    }

    @Test
    @DisplayName("Con puerto propio (Docker), las métricas por ese puerto no piden token")
    void puertoSeparado() {
        RequestMatcher interno = SeguridadConfig.puertoDeGestion(8085, 8090);

        assertThat(interno.matches(pedido(8090, "/actuator/prometheus"))).isTrue();
        assertThat(interno.matches(pedido(8085, "/actuator/prometheus")))
                .as("por el puerto de la API, las métricas siguen cerradas").isFalse();
        assertThat(interno.matches(pedido(8090, "/api/logistica/camiones")))
                .as("el puerto de gestión no abre la API").isFalse();
    }

    @Test
    @DisplayName("Con el mismo puerto (local, Railway), no abre nada: solo /health, como antes")
    void mismoPuerto() {
        RequestMatcher interno = SeguridadConfig.puertoDeGestion(8085, 8085);

        assertThat(interno.matches(pedido(8085, "/actuator/prometheus"))).isFalse();
    }
}
