package ar.utn.donatrack.donaciones.interfaces.repositories;

import ar.utn.donatrack.donaciones.models.categoria.SubcategoriaDelCatalogo;

import java.util.List;
import java.util.Optional;

/** Persistencia del catálogo de subcategorías (ver SubcategoriaDelCatalogo). */
public interface RepositorioCatalogoSubcategorias {

    /** Todas, también las borradas (ocultas). */
    List<SubcategoriaDelCatalogo> todas();

    Optional<SubcategoriaDelCatalogo> buscarPorId(Long id);

    /** Por su nombre normalizado (ver NormalizadorTexto). */
    Optional<SubcategoriaDelCatalogo> buscarPorNombre(String nombreNormalizado);

    void guardar(SubcategoriaDelCatalogo subcategoria);
}
