package ar.utn.donatrack.donaciones.repositories.jpa;

import ar.utn.donatrack.donaciones.models.categoria.SubcategoriaDelCatalogo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** Acceso JPA al catálogo de subcategorías. */
public interface SubcategoriaCatalogoJpaRepository extends JpaRepository<SubcategoriaDelCatalogo, Long> {

    Optional<SubcategoriaDelCatalogo> findByNombreNormalizado(String nombreNormalizado);
}
