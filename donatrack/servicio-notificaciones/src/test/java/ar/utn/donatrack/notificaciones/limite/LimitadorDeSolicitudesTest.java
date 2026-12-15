package ar.utn.donatrack.notificaciones.limite;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Entrega 7 · el limitador es Java puro con reloj inyectado: se prueba sin Spring y sin
 * esperar tiempo real (se "avanza" el reloj a mano).
 */
@DisplayName("LimitadorDeSolicitudes - cubeta de fichas")
class LimitadorDeSolicitudesTest {

    private static final long SEGUNDO = 1_000_000_000L;

    private final AtomicLong reloj = new AtomicLong();

    private LimitadorDeSolicitudes limitador(int capacidad, double porMinuto) {
        return new LimitadorDeSolicitudes(capacidad, porMinuto, 100, reloj::get);
    }

    @Test
    @DisplayName("Deja pasar hasta la capacidad y después rechaza")
    void rechazaAlAgotarLasFichas() {
        LimitadorDeSolicitudes limitador = limitador(3, 60);

        assertThat(limitador.intentar("1.1.1.1").restantes()).isEqualTo(2);
        assertThat(limitador.intentar("1.1.1.1").restantes()).isEqualTo(1);
        assertThat(limitador.intentar("1.1.1.1").restantes()).isZero();

        LimitadorDeSolicitudes.Resultado cuarta = limitador.intentar("1.1.1.1");
        assertThat(cuarta.permitido()).isFalse();
        assertThat(cuarta.limite()).isEqualTo(3);
        assertThat(cuarta.segundosParaReintentar()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("Repone fichas con el tiempo: 60 por minuto es una por segundo")
    void reponeConElTiempo() {
        LimitadorDeSolicitudes limitador = limitador(2, 60);
        limitador.intentar("a");
        limitador.intentar("a");
        assertThat(limitador.intentar("a").permitido()).isFalse();

        reloj.addAndGet(SEGUNDO);
        assertThat(limitador.intentar("a").permitido()).isTrue();
        assertThat(limitador.intentar("a").permitido()).isFalse();
    }

    @Test
    @DisplayName("Media ficha todavía no alcanza para pasar")
    void laReposicionParcialNoAlcanza() {
        LimitadorDeSolicitudes limitador = limitador(1, 60);
        limitador.intentar("a");

        reloj.addAndGet(SEGUNDO / 2);

        assertThat(limitador.intentar("a").permitido()).isFalse();
    }

    @Test
    @DisplayName("Informa cuánto esperar: con 6 por minuto, 10 segundos por ficha")
    void informaElTiempoDeEspera() {
        LimitadorDeSolicitudes limitador = limitador(1, 6);
        limitador.intentar("a");

        assertThat(limitador.intentar("a").segundosParaReintentar()).isEqualTo(10);
    }

    @Test
    @DisplayName("Nunca acumula más fichas que la capacidad, por mucho que pase el tiempo")
    void noSuperaLaCapacidad() {
        LimitadorDeSolicitudes limitador = limitador(3, 60);
        limitador.intentar("a");
        reloj.addAndGet(3600 * SEGUNDO);

        int permitidas = 0;
        for (int i = 0; i < 10; i++) {
            if (limitador.intentar("a").permitido()) {
                permitidas++;
            }
        }

        assertThat(permitidas).isEqualTo(3);
    }

    @Test
    @DisplayName("Cada cliente tiene su propia cubeta")
    void losClientesSonIndependientes() {
        LimitadorDeSolicitudes limitador = limitador(1, 60);

        assertThat(limitador.intentar("a").permitido()).isTrue();
        assertThat(limitador.intentar("a").permitido()).isFalse();
        assertThat(limitador.intentar("b").permitido()).isTrue();
    }

    @Test
    @DisplayName("Con el tope de clientes alcanzado descarta los inactivos para hacer lugar")
    void purgaLosInactivos() {
        LimitadorDeSolicitudes limitador = new LimitadorDeSolicitudes(2, 60, 2, reloj::get);
        limitador.intentar("a");
        limitador.intentar("b");
        assertThat(limitador.clientesActivos()).isEqualTo(2);

        reloj.addAndGet(3600 * SEGUNDO); // a y b ya se llenaron de nuevo: no hay nada que recordar de ellos
        limitador.intentar("c");

        assertThat(limitador.clientesActivos()).isEqualTo(1);
    }

    @Test
    @DisplayName("Si no hay lugar ni inactivos, deja pasar sin guardar estado (la memoria no crece)")
    void alLlenarseLaMemoriaNoCrece() {
        LimitadorDeSolicitudes limitador = new LimitadorDeSolicitudes(1, 60, 1, reloj::get);
        limitador.intentar("a"); // la cubeta de "a" queda vacía: está activa, no se puede purgar

        LimitadorDeSolicitudes.Resultado deB = limitador.intentar("b");

        assertThat(deB.permitido()).isTrue();
        assertThat(limitador.clientesActivos()).isEqualTo(1);
    }

    @Test
    @DisplayName("Bajo concurrencia nunca deja pasar más que la capacidad")
    void esSeguroEntreHilos() throws Exception {
        LimitadorDeSolicitudes limitador = limitador(100, 0.001);
        AtomicInteger permitidas = new AtomicInteger();
        ExecutorService hilos = Executors.newFixedThreadPool(16);
        try {
            Future<?>[] tareas = new Future<?>[50];
            for (int i = 0; i < tareas.length; i++) {
                tareas[i] = hilos.submit(() -> {
                    for (int j = 0; j < 10; j++) {
                        if (limitador.intentar("mismo-cliente").permitido()) {
                            permitidas.incrementAndGet();
                        }
                    }
                });
            }
            for (Future<?> tarea : tareas) {
                tarea.get(10, TimeUnit.SECONDS);
            }
        } finally {
            hilos.shutdownNow();
        }

        // 500 pedidos sobre una cubeta de 100 y sin reposición: pasan exactamente 100.
        assertThat(permitidas.get()).isEqualTo(100);
    }

    @Test
    @DisplayName("Rechaza una configuración inválida")
    void validaLaConfiguracion() {
        assertThatThrownBy(() -> new LimitadorDeSolicitudes(0, 60, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LimitadorDeSolicitudes(10, 0, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
