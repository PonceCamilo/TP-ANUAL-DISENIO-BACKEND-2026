package ar.utn.donatrack.notificaciones.observabilidad;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Entrega 7: los últimos N resultados de envío (acierto o falla), en memoria.
 *
 * Alimenta el indicador de salud de los envíos: una ráfaga de fallas (por ejemplo,
 * una credencial vencida de Twilio) no tumba el servicio, pero tiene que verse
 * como "degradado" sin esperar a que alguien mire los logs.
 */
public class VentanaDeEnvios {

    public record Resumen(int total, int fallidas) {
        public double proporcionDeFallas() {
            return total == 0 ? 0 : (double) fallidas / total;
        }
    }

    private final int tamanio;
    private final Deque<Boolean> resultados;

    public VentanaDeEnvios(int tamanio) {
        if (tamanio < 1) {
            throw new IllegalArgumentException("La ventana tiene que tener al menos un lugar.");
        }
        this.tamanio = tamanio;
        this.resultados = new ArrayDeque<>(tamanio);
    }

    /** Registra un resultado; true = se envió, false = falló. Descarta el más viejo si está llena. */
    public synchronized void registrar(boolean exitoso) {
        if (resultados.size() == tamanio) {
            resultados.removeFirst();
        }
        resultados.addLast(exitoso);
    }

    public synchronized Resumen resumen() {
        int fallidas = 0;
        for (boolean exitoso : resultados) {
            if (!exitoso) {
                fallidas++;
            }
        }
        return new Resumen(resultados.size(), fallidas);
    }
}
