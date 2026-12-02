package ar.utn.donatrack.incentivos.limite;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;


// Rate limiting por cantidad de intentos de un cliente (por ejemplo, su IP) en un minuto

public class LimitadorDeSolicitudes {

    public record Resultado(boolean permitido, int limite, long restantes, long segundosParaReintentar) {}

    private final int capacidad;
    private final double fichasPorNano;
    private final LongSupplier reloj;
    private final int maximoClaves;
    private final Cubeta desborde;
    private final Map<String, Cubeta> cubetas = new ConcurrentHashMap<>();

    public LimitadorDeSolicitudes(int capacidad, double reposicionPorMinuto, int maximoClaves, LongSupplier relojEnNanos) {
        if (capacidad < 1) {
            throw new IllegalArgumentException("La capacidad tiene que ser de al menos 1.");
        }
        if (!Double.isFinite(reposicionPorMinuto) || reposicionPorMinuto <= 0) {
            throw new IllegalArgumentException("La reposición por minuto tiene que ser mayor que cero.");
        }
        this.capacidad = capacidad;
        this.fichasPorNano = reposicionPorMinuto / 60.0 / 1_000_000_000.0;
        this.maximoClaves = Math.max(1, maximoClaves);
        this.reloj = relojEnNanos;
        this.desborde = new Cubeta(capacidad, relojEnNanos.getAsLong());
    }

    public LimitadorDeSolicitudes(int capacidad, double reposicionPorMinuto, int maximoClaves) {
        this(capacidad, reposicionPorMinuto, maximoClaves, System::nanoTime);
    }

    public synchronized Resultado intentar(String cliente) {
        long ahora = reloj.getAsLong();
        Cubeta cubeta = cubetas.get(cliente);
        if (cubeta == null) {
            if (cubetas.size() >= maximoClaves) {
                eliminarInactivas(ahora);
            }
            if (cubetas.size() >= maximoClaves) {
                return desborde.consumir(ahora);
            }
            cubeta = cubetas.computeIfAbsent(cliente, k -> new Cubeta(capacidad, ahora));
        }
        return cubeta.consumir(ahora);
    }

    //Cantidad de clientes con estado en memoria (para métricas y pruebas).
    public int clientesActivos() {
        return cubetas.size();
    }

    private void eliminarInactivas(long ahora) {
        Iterator<Map.Entry<String, Cubeta>> it = cubetas.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().estaLlena(ahora)) {
                it.remove();
            }
        }
    }

    private final class Cubeta {
        private double fichas;
        private long ultimaReposicion;

        Cubeta(double fichas, long ahora) {
            this.fichas = fichas;
            this.ultimaReposicion = ahora;
        }

        synchronized Resultado consumir(long ahora) {
            reponer(ahora);
            if (fichas >= 1) {
                fichas -= 1;
                return new Resultado(true, capacidad, (long) Math.floor(fichas), 0);
            }
            double faltan = 1 - fichas;
            long segundos = (long) Math.ceil(faltan / fichasPorNano / 1_000_000_000.0);
            return new Resultado(false, capacidad, 0, Math.max(1, segundos));
        }

        synchronized boolean estaLlena(long ahora) {
            reponer(ahora);
            return fichas >= capacidad;
        }

        private void reponer(long ahora) {
            long transcurrido = ahora - ultimaReposicion;
            if (transcurrido > 0) {
                fichas = Math.min(capacidad, fichas + transcurrido * fichasPorNano);
                ultimaReposicion = ahora;
            }
        }
    }
}
