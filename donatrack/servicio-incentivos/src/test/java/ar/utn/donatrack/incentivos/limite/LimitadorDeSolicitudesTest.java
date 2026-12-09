package ar.utn.donatrack.incentivos.limite;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;

class LimitadorDeSolicitudesTest {
    @Test void limitaYReponeConElPasoDelTiempo() {
        AtomicLong reloj = new AtomicLong();
        var limite = new LimitadorDeSolicitudes(2, 60, 10, reloj::get);
        assertThat(limite.intentar("a").permitido()).isTrue();
        assertThat(limite.intentar("a").permitido()).isTrue();
        assertThat(limite.intentar("a").permitido()).isFalse();
        assertThat(limite.intentar("a").segundosParaReintentar()).isEqualTo(1);
        reloj.set(1_000_000_000L);
        assertThat(limite.intentar("a").permitido()).isTrue();
    }
    @Test void clientesDistintosTienenCubetasIndependientes() {
        var limite = new LimitadorDeSolicitudes(1, 1, 10, () -> 0);
        limite.intentar("a");
        assertThat(limite.intentar("a").permitido()).isFalse();
        assertThat(limite.intentar("b").permitido()).isTrue();
    }
    @Test void mantieneMemoriaAcotadaYLimitaElDesborde() {
        var limite = new LimitadorDeSolicitudes(1, 1, 1, () -> 0);
        limite.intentar("a");
        assertThat(limite.intentar("b").permitido()).isTrue();
        assertThat(limite.intentar("c").permitido()).isFalse();
        assertThat(limite.clientesActivos()).isEqualTo(1);
    }
    @Test void noExcedeCapacidadConSolicitudesConcurrentes() {
        var limite = new LimitadorDeSolicitudes(20, 1, 10, () -> 0);
        long admitidos = IntStream.range(0, 200).parallel().filter(i -> limite.intentar("a").permitido()).count();
        assertThat(admitidos).isEqualTo(20);
    }
    @Test void rechazaConfiguracionInvalida() {
        assertThatIllegalArgumentException().isThrownBy(() -> new LimitadorDeSolicitudes(0, 1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new LimitadorDeSolicitudes(1, Double.NaN, 1));
    }
}
