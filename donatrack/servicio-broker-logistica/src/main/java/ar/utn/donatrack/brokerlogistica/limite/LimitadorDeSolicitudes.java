package ar.utn.donatrack.brokerlogistica.limite;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Entrega 7 · Rate limiting: algoritmo de cubeta de fichas (token bucket).
 *
 * Es la misma clase que usan servicio-notificaciones y servicio-logistica: un solo
 * algoritmo. Está copiada y no en un módulo común porque cada microservicio se
 * construye y se despliega por separado.
 *
 * Cada cliente tiene una cubeta con {@code capacidad} fichas. Cada solicitud gasta
 * una; las fichas se reponen de a poco ({@code reposicionPorMinuto}). Sin fichas, la
 * solicitud se rechaza. Así se permiten ráfagas cortas (la cubeta llena) pero el
 * promedio sostenido nunca pasa de la reposición, que es lo que protege al servicio.
 *
 * Elegido sobre "ventana fija" porque esa deja pasar el doble justo en el cambio de
 * ventana, y sobre una librería externa para no sumar una dependencia por cuarenta
 * líneas. Es una clase de Java puro, sin Spring, así que se prueba sin levantar nada.
 *
 * Seguridad en hilos: el mapa es concurrente y cada cubeta se modifica bajo su
 * propio lock, así que dos solicitudes del mismo cliente no se pisan y las de
 * clientes distintos no se bloquean entre sí.
 */
public class LimitadorDeSolicitudes {

    /** Resultado de pedir paso: si pasó, cuántas fichas quedan y cuánto esperar si no. */
    public record Resultado(boolean permitido, int limite, long restantes, long segundosParaReintentar) {}

    private final int capacidad;
    private final double fichasPorNano;
    private final LongSupplier reloj;
    private final int maximoClaves;
    private final Map<String, Cubeta> cubetas = new ConcurrentHashMap<>();

    public LimitadorDeSolicitudes(int capacidad, double reposicionPorMinuto, int maximoClaves, LongSupplier relojEnNanos) {
        if (capacidad < 1) {
            throw new IllegalArgumentException("La capacidad tiene que ser de al menos 1.");
        }
        if (reposicionPorMinuto <= 0) {
            throw new IllegalArgumentException("La reposición por minuto tiene que ser mayor que cero.");
        }
        this.capacidad = capacidad;
        this.fichasPorNano = reposicionPorMinuto / 60.0 / 1_000_000_000.0;
        this.maximoClaves = Math.max(1, maximoClaves);
        this.reloj = relojEnNanos;
    }

    public LimitadorDeSolicitudes(int capacidad, double reposicionPorMinuto, int maximoClaves) {
        this(capacidad, reposicionPorMinuto, maximoClaves, System::nanoTime);
    }

    /** Pide paso para ese cliente (por ejemplo, su IP). */
    public Resultado intentar(String cliente) {
        long ahora = reloj.getAsLong();
        Cubeta cubeta = cubetas.get(cliente);
        if (cubeta == null) {
            if (cubetas.size() >= maximoClaves) {
                purgarInactivas(ahora);
            }
            if (cubetas.size() >= maximoClaves) {
                // Demasiados clientes distintos y ninguno inactivo: no se guarda estado (la memoria
                // del limitador no puede ser un vector de ataque) y se deja pasar. Es una decisión
                // consciente: fallar cerrado dejaría sin servicio a todos por culpa de unos pocos.
                return new Resultado(true, capacidad, capacidad, 0);
            }
            cubeta = cubetas.computeIfAbsent(cliente, k -> new Cubeta(capacidad, ahora));
        }
        return cubeta.consumir(ahora);
    }

    /** Cantidad de clientes con estado en memoria (para métricas y pruebas). */
    public int clientesActivos() {
        return cubetas.size();
    }

    /** Elimina las cubetas que ya se llenaron de nuevo: no distinguen a ese cliente de uno nuevo. */
    private void purgarInactivas(long ahora) {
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
