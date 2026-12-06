package ar.utn.donatrack.donaciones.exceptions.comunes;

import ar.utn.donatrack.donaciones.exceptions.SolicitudInvalidaException;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;

/**
 * Se eligió una categoría y se escribió una subcategoría que ya es de otra ("Leche"
 * dentro de Alimentos). Se responde 400 diciendo dónde está: si se aceptara, la
 * donación quedaría con los datos de una categoría (fecha de vencimiento de alimento)
 * y se mostraría en otra.
 */
public class SubcategoriaDeOtraCategoriaException extends SolicitudInvalidaException {
    public SubcategoriaDeOtraCategoriaException(String subcategoria, Categoria suya) {
        super("«" + subcategoria.strip() + "» ya es una subcategoría de " + suya.getNombre()
                + ": elegila dentro de esa categoría.");
    }
}
