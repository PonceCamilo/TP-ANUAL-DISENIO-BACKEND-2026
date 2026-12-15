package ar.utn.donatrack.donaciones.exceptions.comunes;

import ar.utn.donatrack.donaciones.exceptions.SolicitudInvalidaException;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;

import java.util.Arrays;
import java.util.stream.Collectors;

/** Se filtró por una categoría que no existe. Se responde 400 con las que sí. */
public class CategoriaDesconocidaException extends SolicitudInvalidaException {

    public CategoriaDesconocidaException(String categoria) {
        super("La categoría '" + categoria + "' no existe. Las categorías son: "
                + Arrays.stream(Categoria.values()).map(Enum::name).collect(Collectors.joining(", ")));
    }
}
