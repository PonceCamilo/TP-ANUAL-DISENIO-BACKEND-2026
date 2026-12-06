package ar.utn.donatrack.donaciones.dtos.response;

import ar.utn.donatrack.donaciones.models.categoria.SubcategoriaDelCatalogo;

/**
 * Una subcategoría del catálogo para la administración: su categoría y cuántas
 * donaciones la usan, para decidir si se puede borrar (por ejemplo, "Agua" repetida
 * de "Aguas": primero se corrigen sus donaciones y después se borra).
 */
public record SubcategoriaDelCatalogoResponseDTO(Long id, String nombre, String categoria,
                                                 String nombreCategoria, long donaciones) {

    public static SubcategoriaDelCatalogoResponseDTO de(SubcategoriaDelCatalogo subcategoria, long donaciones) {
        return new SubcategoriaDelCatalogoResponseDTO(subcategoria.getId(), subcategoria.getNombre(),
                subcategoria.getCategoria().name(), subcategoria.getCategoria().getNombre(), donaciones);
    }
}
