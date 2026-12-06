package ar.utn.donatrack.donaciones.exceptions.comunes;

import ar.utn.donatrack.donaciones.exceptions.NoEncontradoException;

/** Se quiso borrar una subcategoría del catálogo que no existe o que ya se borró (404). */
public class SubcategoriaNoEncontradaException extends NoEncontradoException {
    public SubcategoriaNoEncontradaException(Long id) {
        super("No existe la subcategoría " + id + " en el catálogo, o ya se borró.");
    }
}
