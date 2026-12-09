package ar.utn.donatrack.donaciones.dtos.response;

import ar.utn.donatrack.donaciones.models.categoria.SubcategoriaDelCatalogo;

/**
 * Una subcategoría del catálogo para la administración: su categoría, si está en la
 * lista o propuesta (estado) y cuántas donaciones y necesidades la usan, para decidir
 * si se agrega, se unifica con otra o se borra.
 */
public record SubcategoriaDelCatalogoResponseDTO(Long id, String nombre, String categoria, String nombreCategoria,
                                                 String estado, long donaciones, long necesidades) {

    public static SubcategoriaDelCatalogoResponseDTO de(SubcategoriaDelCatalogo subcategoria, long donaciones,
                                                        long necesidades) {
        return new SubcategoriaDelCatalogoResponseDTO(subcategoria.getId(), subcategoria.getNombre(),
                subcategoria.getCategoria().name(), subcategoria.getCategoria().getNombre(),
                subcategoria.getEstado().name(), donaciones, necesidades);
    }
}
