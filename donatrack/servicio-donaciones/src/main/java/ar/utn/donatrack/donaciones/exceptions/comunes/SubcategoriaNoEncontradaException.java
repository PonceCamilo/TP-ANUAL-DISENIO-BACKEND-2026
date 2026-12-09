package ar.utn.donatrack.donaciones.exceptions.comunes;

import ar.utn.donatrack.donaciones.exceptions.NoEncontradoException;

/**
 * La subcategoría del catálogo no existe o no está en el estado que pide la acción: borrar
 * o unificar una que ya no se ofrece, o aprobar una que no está propuesta (404).
 */
public class SubcategoriaNoEncontradaException extends NoEncontradoException {
    public SubcategoriaNoEncontradaException(Long id) {
        super("No existe la subcategoría " + id + " en el catálogo, o ya se resolvió.");
    }
}
