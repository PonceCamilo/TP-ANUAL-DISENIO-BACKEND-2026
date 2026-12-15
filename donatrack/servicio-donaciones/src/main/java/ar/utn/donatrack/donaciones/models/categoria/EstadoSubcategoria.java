package ar.utn.donatrack.donaciones.models.categoria;

/**
 * En qué estado está una subcategoría del catálogo (ver SubcategoriaDelCatalogo).
 *
 * Solo las APROBADAS se ofrecen para elegir. Las demás se siguen conociendo (para
 * saber de qué categoría es una donación que la usa), pero no aparecen en la lista.
 */
public enum EstadoSubcategoria {

    /** Se ofrece para elegir: las del catálogo inicial y las que agregó la administración. */
    APROBADA,

    /**
     * La escribió una persona donante o una entidad con "Otro": queda pendiente hasta que
     * la administración la apruebe o la unifique con una existente.
     */
    PROPUESTA,

    /** La administración la sacó de la lista. Las donaciones que la usan no cambian. */
    BORRADA,

    /**
     * La administración decidió que es la misma que otra (reemplazo): sus donaciones y
     * necesidades pasaron a esa, y si alguien la vuelve a escribir se cambia sola.
     */
    UNIFICADA
}
