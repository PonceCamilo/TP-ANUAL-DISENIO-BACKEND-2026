package ar.utn.donatrack.donaciones.exceptions.donacionesExceptions;

import ar.utn.donatrack.donaciones.exceptions.ReglaDeNegocioException;

/**
 * Entrega 7: los datos corregidos de una donación no forman una sola donación:
 * mezclan subcategorías, tipos, vencimientos o estados que la segmentación habría
 * separado (422).
 */
public class CorreccionInvalidaException extends ReglaDeNegocioException {
    public CorreccionInvalidaException(String mensaje) {
        super(mensaje);
    }
}
