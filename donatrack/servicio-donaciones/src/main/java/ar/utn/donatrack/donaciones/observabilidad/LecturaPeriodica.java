package ar.utn.donatrack.donaciones.observabilidad;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * El resultado de una consulta, releído a lo sumo una vez por período y siempre en
 * otro hilo: quien pide el valor recibe el último conocido y nunca espera.
 *
 * Esperar sería grave: con la base caída cada consulta tarda en fallar lo que se
 * espera una conexión (5 s, spring.datasource.hikari.connection-timeout); dos
 * lecturas ya suman los 10 s en que Prometheus corta, y se perderían todas las
 * métricas del servicio justo cuando más hacen falta.
 *
 * Si la consulta falla, o si el valor tiene más de tres períodos porque la consulta
 * no termina, no hay valor: una métrica sin dato es mejor que una vieja que parece
 * actual.
 */
public class LecturaPeriodica<T> {

    private static final Logger log = LoggerFactory.getLogger(LecturaPeriodica.class);
    private static final int PERIODOS_DE_VIGENCIA = 3;

    private final Supplier<T> consulta;
    private final long periodoEnNanos;
    private final Executor ejecutor;
    private T valor;
    private long leidoEn;
    private long pedidoEn;
    private boolean pedido;
    private boolean leyendo;

    public LecturaPeriodica(Duration periodo, Supplier<T> consulta) {
        this(periodo, consulta, Thread::startVirtualThread);
    }

    LecturaPeriodica(Duration periodo, Supplier<T> consulta, Executor ejecutor) {
        this.periodoEnNanos = periodo.toNanos();
        this.consulta = consulta;
        this.ejecutor = ejecutor;
    }

    public synchronized Optional<T> valor() {
        long ahora = System.nanoTime();
        if (!leyendo && (!pedido || ahora - pedidoEn >= periodoEnNanos)) {
            pedido = true;
            leyendo = true;
            pedidoEn = ahora;
            ejecutor.execute(this::leer);
        }
        boolean vigente = System.nanoTime() - leidoEn < PERIODOS_DE_VIGENCIA * periodoEnNanos;
        return vigente ? Optional.ofNullable(valor) : Optional.empty();
    }

    private void leer() {
        T leido = null;
        try {
            leido = consulta.get();
        } catch (RuntimeException e) {
            log.warn("[METRICAS] No se pudo leer la base: {}", e.getMessage());
        } finally {
            guardar(leido);
        }
    }

    private synchronized void guardar(T leido) {
        valor = leido;
        leidoEn = System.nanoTime();
        leyendo = false;
    }
}
