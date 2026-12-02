package ar.utn.donatrack.donaciones.dtos.response.publico;

import ar.utn.donatrack.donaciones.models.categoria.Categoria;

import java.util.List;

/**
 * Una categoría del catálogo: con qué código se filtra, cómo se llama, en qué
 * unidades se mide y qué subcategorías agrupa (normalizadas, sin acentos).
 */
public record CategoriaPublicaDTO(String codigo, String nombre, List<String> unidades, List<String> subcategorias) {

    public static CategoriaPublicaDTO de(Categoria categoria) {
        return new CategoriaPublicaDTO(categoria.name(), categoria.getNombre(), categoria.getUnidades(),
                categoria.getSubcategorias().stream().sorted().toList());
    }
}
