package ar.utn.donatrack.notificaciones.observabilidad;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("VentanaDeEnvios - últimos resultados")
class VentanaDeEnviosTest {

    @Test
    @DisplayName("Cuenta los envíos y las fallas")
    void cuenta() {
        VentanaDeEnvios ventana = new VentanaDeEnvios(10);
        ventana.registrar(true);
        ventana.registrar(false);
        ventana.registrar(false);

        VentanaDeEnvios.Resumen resumen = ventana.resumen();

        assertThat(resumen.total()).isEqualTo(3);
        assertThat(resumen.fallidas()).isEqualTo(2);
        assertThat(resumen.proporcionDeFallas()).isEqualTo(2.0 / 3.0);
    }

    @Test
    @DisplayName("Al llenarse descarta el resultado más viejo: una falla de hace rato deja de contar")
    void descartaLosViejos() {
        VentanaDeEnvios ventana = new VentanaDeEnvios(3);
        ventana.registrar(false);
        ventana.registrar(true);
        ventana.registrar(true);
        ventana.registrar(true); // sale la falla

        assertThat(ventana.resumen().total()).isEqualTo(3);
        assertThat(ventana.resumen().fallidas()).isZero();
    }

    @Test
    @DisplayName("Vacía no tiene proporción de fallas (evita dividir por cero)")
    void vaciaEsCero() {
        assertThat(new VentanaDeEnvios(5).resumen().proporcionDeFallas()).isZero();
    }

    @Test
    @DisplayName("Rechaza una ventana sin lugares")
    void validaElTamanio() {
        assertThatThrownBy(() -> new VentanaDeEnvios(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
