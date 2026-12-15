package ar.utn.donatrack.incentivos.observabilidad;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class OperacionesObservadasTest {
    @Test void cuentaOperacionExitosaYDuracion() throws Throwable {
        var metricas = new SimpleMeterRegistry();
        var aspecto = new OperacionesObservadas(metricas, ObservationRegistry.NOOP);
        var llamada = llamada("procesarDonacion");
        when(llamada.proceed()).thenReturn("ok");
        assertThat(aspecto.observar(llamada)).isEqualTo("ok");
        assertThat(metricas.get("incentivos.operaciones").tag("resultado","exito").counter().count()).isEqualTo(1);
        assertThat(metricas.get("incentivos.operacion.duracion").timer().count()).isEqualTo(1);
    }
    @Test void registraErrorYConservaLaExcepcionOriginal() throws Throwable {
        var metricas = new SimpleMeterRegistry();
        var aspecto = new OperacionesObservadas(metricas, ObservationRegistry.NOOP);
        var llamada = llamada("obtenerRankingMensualActual");
        var error = new IllegalStateException("fallo de prueba");
        when(llamada.proceed()).thenThrow(error);
        assertThatThrownBy(() -> aspecto.observar(llamada)).isSameAs(error);
        assertThat(metricas.get("incentivos.operaciones").tag("resultado","error").counter().count()).isEqualTo(1);
    }
    private ProceedingJoinPoint llamada(String nombre) {
        var llamada = mock(ProceedingJoinPoint.class);
        var firma = mock(Signature.class);
        when(firma.getName()).thenReturn(nombre);
        when(llamada.getSignature()).thenReturn(firma);
        return llamada;
    }
}
