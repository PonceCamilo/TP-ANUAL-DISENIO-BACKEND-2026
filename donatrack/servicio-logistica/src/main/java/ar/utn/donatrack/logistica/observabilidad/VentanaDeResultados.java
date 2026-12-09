package ar.utn.donatrack.logistica.observabilidad;

/**
 * Entrega 7 · los últimos N resultados (éxito o falla) de algo que se repite, por
 * ejemplo los eventos enviados al broker. Alcanza para un indicador de salud "¿viene
 * fallando?" sin guardar historia ni depender de Prometheus.
 *
 * Es un buffer circular de tamaño fijo: memoria constante, sin importar cuántos
 * resultados se registren. Los métodos son synchronized porque registran hilos
 * distintos (los del envío asíncrono) y lee el de /actuator/health.
 */
public class VentanaDeResultados {

    private final boolean[] exitos;
    private int siguiente;
    private int cantidad;

    public VentanaDeResultados(int tamanio) {
        if (tamanio < 1) {
            throw new IllegalArgumentException("La ventana tiene que tener al menos un lugar.");
        }
        this.exitos = new boolean[tamanio];
    }

    public synchronized void registrar(boolean exito) {
        exitos[siguiente] = exito;
        siguiente = (siguiente + 1) % exitos.length;
        if (cantidad < exitos.length) {
            cantidad++;
        }
    }

    public synchronized int cantidad() {
        return cantidad;
    }

    public synchronized int fallas() {
        int fallas = 0;
        for (int i = 0; i < cantidad; i++) {
            if (!exitos[i]) {
                fallas++;
            }
        }
        return fallas;
    }

    /** Proporción de fallas entre los resultados guardados (0 si todavía no hay ninguno). */
    public synchronized double proporcionDeFallas() {
        return cantidad == 0 ? 0 : (double) fallas() / cantidad;
    }
}
