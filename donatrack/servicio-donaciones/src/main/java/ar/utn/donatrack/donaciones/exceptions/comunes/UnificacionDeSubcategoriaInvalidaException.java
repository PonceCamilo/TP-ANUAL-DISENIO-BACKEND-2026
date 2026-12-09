package ar.utn.donatrack.donaciones.exceptions.comunes;

import ar.utn.donatrack.donaciones.exceptions.SolicitudInvalidaException;

/**
 * Se quiso unificar una subcategoría con otra que no sirve de reemplazo: no está en la
 * lista, es de otra categoría o es la misma (400). Para pasar una donación a otra
 * categoría está "Corregir datos", porque cambia también el vencimiento o el estado.
 */
public class UnificacionDeSubcategoriaInvalidaException extends SolicitudInvalidaException {
    public UnificacionDeSubcategoriaInvalidaException(String mensaje) {
        super(mensaje);
    }
}
