package ar.utn.donatrack.donaciones.limite;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Cupos: cubeta de fichas por cliente")
class CuposTest {

    private final AtomicLong reloj = new AtomicLong();

    private void pasan(long segundos) {
        reloj.addAndGet(TimeUnit.SECONDS.toNanos(segundos));
    }

    @Test
    @DisplayName("Deja pasar la ráfaga, rechaza la siguiente y dice cuánto esperar")
    void rafaga() {
        Cupos cupos = new Cupos(6, reloj::get);
        IntStream.range(0, 6).forEach(i -> assertThat(cupos.segundosDeEspera("a")).isZero());

        assertThat(cupos.segundosDeEspera("a")).isEqualTo(10);
        pasan(4);
        assertThat(cupos.segundosDeEspera("a")).isEqualTo(6);
    }

    @Test
    @DisplayName("Repone de a poco y nunca acumula más que la ráfaga")
    void reposicion() {
        Cupos cupos = new Cupos(6, reloj::get);
        IntStream.range(0, 6).forEach(i -> cupos.segundosDeEspera("a"));
        pasan(10);
        assertThat(cupos.segundosDeEspera("a")).isZero();
        assertThat(cupos.segundosDeEspera("a")).isPositive();

        pasan(3600);
        assertThat(IntStream.range(0, 20).filter(i -> cupos.segundosDeEspera("a") == 0).count()).isEqualTo(6);
    }

    @Test
    @DisplayName("Cada cliente tiene su cupo")
    void independientes() {
        Cupos cupos = new Cupos(1, reloj::get);
        assertThat(cupos.segundosDeEspera("a")).isZero();
        assertThat(cupos.segundosDeEspera("a")).isPositive();
        assertThat(cupos.segundosDeEspera("b")).isZero();
    }

    @Test
    @DisplayName("No recuerda más clientes que el tope")
    void memoriaAcotada() {
        Cupos cupos = new Cupos(1, reloj::get);
        IntStream.range(0, Cupos.MAXIMO_DE_CLIENTES + 500).forEach(i -> cupos.segundosDeEspera("c" + i));
        assertThat(cupos.clientes()).isEqualTo(Cupos.MAXIMO_DE_CLIENTES);
    }

    @Test
    @DisplayName("Con pedidos simultáneos no deja pasar ninguno de más")
    void concurrencia() throws InterruptedException {
        Cupos cupos = new Cupos(100, reloj::get);
        AtomicInteger pasaron = new AtomicInteger();
        Thread[] hilos = IntStream.range(0, 16).mapToObj(h -> new Thread(() -> {
            for (int i = 0; i < 100; i++) {
                if (cupos.segundosDeEspera("a") == 0) {
                    pasaron.incrementAndGet();
                }
            }
        })).toArray(Thread[]::new);
        for (Thread hilo : hilos) {
            hilo.start();
        }
        for (Thread hilo : hilos) {
            hilo.join();
        }
        assertThat(pasaron).hasValue(100);
    }
}
