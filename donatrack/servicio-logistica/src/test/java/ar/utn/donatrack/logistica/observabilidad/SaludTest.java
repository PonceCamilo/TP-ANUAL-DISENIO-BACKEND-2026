package ar.utn.donatrack.logistica.observabilidad;

import ar.utn.donatrack.logistica.integracion.BrokerEventosListener;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;

import java.net.ServerSocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Indicadores de salud propios de Logística")
class SaludTest {

    @Nested
    @DisplayName("VentanaDeResultados")
    class Ventana {

        @Test
        @DisplayName("Guarda solo los últimos N resultados")
        void soloLosUltimos() {
            VentanaDeResultados ventana = new VentanaDeResultados(3);
            ventana.registrar(false);
            ventana.registrar(false);
            ventana.registrar(true);
            ventana.registrar(true);
            ventana.registrar(true);

            assertThat(ventana.cantidad()).isEqualTo(3);
            assertThat(ventana.fallas()).isZero();
        }

        @Test
        @DisplayName("Sin resultados, la proporción de fallas es cero")
        void vacia() {
            assertThat(new VentanaDeResultados(5).proporcionDeFallas()).isZero();
        }
    }

    @Nested
    @DisplayName("eventosBroker")
    class EventosBroker {

        private final VentanaDeResultados ventana = new VentanaDeResultados(20);

        private Health salud() {
            BrokerEventosListener broker = mock(BrokerEventosListener.class);
            when(broker.ventana()).thenReturn(ventana);
            return new SaludEventosBroker(broker, 5, 0.5).health();
        }

        @Test
        @DisplayName("UP mientras no haya una muestra suficiente, aunque las pocas hayan fallado")
        void pocasMuestras() {
            ventana.registrar(false);
            ventana.registrar(false);

            assertThat(salud().getStatus()).isEqualTo(Status.UP);
        }

        @Test
        @DisplayName("DEGRADED si falla la mitad o más de los últimos envíos")
        void degradado() {
            for (int i = 0; i < 6; i++) {
                ventana.registrar(i % 2 == 0);
            }

            Health salud = salud();
            assertThat(salud.getStatus().getCode()).isEqualTo("DEGRADED");
            assertThat(salud.getDetails()).containsEntry("fallas", 3);
        }

        @Test
        @DisplayName("UP si la mayoría llega bien")
        void sano() {
            for (int i = 0; i < 10; i++) {
                ventana.registrar(i != 0);
            }

            assertThat(salud().getStatus()).isEqualTo(Status.UP);
        }
    }

    @Nested
    @DisplayName("proveedorRuteo")
    class ProveedorRuteo {

        @Test
        @DisplayName("UP si el puerto del proveedor acepta conexiones")
        void alcanzable() throws Exception {
            try (ServerSocket proveedor = new ServerSocket(0)) {
                SaludProveedorRuteo salud = new SaludProveedorRuteo(
                        "http://127.0.0.1:" + proveedor.getLocalPort() + "/ruteo/planificar");

                assertThat(salud.health().getStatus()).isEqualTo(Status.UP);
            }
        }

        @Test
        @DisplayName("DOWN si nadie escucha en ese puerto")
        void caido() throws Exception {
            int libre;
            try (ServerSocket socket = new ServerSocket(0)) {
                libre = socket.getLocalPort();
            }
            SaludProveedorRuteo salud = new SaludProveedorRuteo("http://127.0.0.1:" + libre + "/ruteo/planificar");

            Health resultado = salud.health();
            assertThat(resultado.getStatus()).isEqualTo(Status.DOWN);
            assertThat(resultado.getDetails()).containsKey("error");
        }
    }
}
