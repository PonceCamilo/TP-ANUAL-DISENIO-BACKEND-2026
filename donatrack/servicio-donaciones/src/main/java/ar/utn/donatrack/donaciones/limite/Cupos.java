package ar.utn.donatrack.donaciones.limite;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Cubeta de fichas (token bucket) por cliente: cada solicitud gasta una ficha y se
 * reponen de a poco, hasta el máximo por minuto. Permite ráfagas cortas sin que el
 * promedio pase del límite.
 *
 * Recuerda una cantidad acotada de clientes: al llegar al tope olvida al que hace
 * más que no pide, así el propio limitador no se puede usar para agotar la memoria.
 * El estado es de esta instancia: con varias, el límite efectivo se multiplica.
 */
public class Cupos {

    static final int MAXIMO_DE_CLIENTES = 10_000;
    private static final double NANOS_POR_MINUTO = 60e9;

    private final int porMinuto;
    private final LongSupplier reloj;
    private final Map<String, Cubeta> cubetas = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Cubeta> masVieja) {
            return size() > MAXIMO_DE_CLIENTES;
        }
    };

    public Cupos(int porMinuto) {
        this(porMinuto, System::nanoTime);
    }

    Cupos(int porMinuto, LongSupplier reloj) {
        this.porMinuto = porMinuto;
        this.reloj = reloj;
    }

    /** Gasta una ficha del cliente. Devuelve 0 si pudo, o cuántos segundos faltan para la próxima. */
    public synchronized long segundosDeEspera(String cliente) {
        long ahora = reloj.getAsLong();
        Cubeta cubeta = cubetas.computeIfAbsent(cliente, nuevo -> new Cubeta(porMinuto, ahora));
        double repuestas = (ahora - cubeta.actualizada) * porMinuto / NANOS_POR_MINUTO;
        cubeta.fichas = Math.min(porMinuto, cubeta.fichas + repuestas);
        cubeta.actualizada = ahora;
        if (cubeta.fichas >= 1) {
            cubeta.fichas--;
            return 0;
        }
        return Math.max(1, (long) Math.ceil((1 - cubeta.fichas) * 60 / porMinuto));
    }

    synchronized int clientes() {
        return cubetas.size();
    }

    private static final class Cubeta {
        private double fichas;
        private long actualizada;

        private Cubeta(double fichas, long actualizada) {
            this.fichas = fichas;
            this.actualizada = actualizada;
        }
    }
}
