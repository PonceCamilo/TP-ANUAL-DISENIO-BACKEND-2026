package ar.utn.donatrack.donaciones.dtos.response.publico;

import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import ar.utn.donatrack.donaciones.models.donacion.bien.TipoBien;

import java.util.List;

/**
 * Una categoría del catálogo: con qué código se filtra, cómo se llama, qué tipo de
 * bien es (y por lo tanto qué dato lleva cada bien: fecha de vencimiento, si es
 * nuevo, o ninguno), en qué unidades se mide y qué subcategorías agrupa
 * (normalizadas, sin acentos).
 *
 * opciones son las subcategorías que se ofrecen para elegir en los formularios, como
 * se escriben y en orden alfabético: las del catálogo que no se borraron, incluidas
 * las que se agregaron eligiendo "Otro".
 */
public record CategoriaPublicaDTO(String codigo, String nombre, TipoBien tipoDeBien, List<String> unidades,
                                  List<String> subcategorias, List<String> opciones) {

    public static CategoriaPublicaDTO de(Categoria categoria, List<String> opciones) {
        return new CategoriaPublicaDTO(categoria.name(), categoria.getNombre(), categoria.getTipoDeBien(),
                categoria.getUnidades(), categoria.getSubcategorias().stream().sorted().toList(), opciones);
    }
}
