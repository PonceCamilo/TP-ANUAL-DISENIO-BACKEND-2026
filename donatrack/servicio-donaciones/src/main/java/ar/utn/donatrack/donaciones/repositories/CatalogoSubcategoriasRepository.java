package ar.utn.donatrack.donaciones.repositories;

import ar.utn.donatrack.donaciones.interfaces.repositories.RepositorioCatalogoSubcategorias;
import ar.utn.donatrack.donaciones.models.categoria.SubcategoriaDelCatalogo;
import ar.utn.donatrack.donaciones.repositories.jpa.SubcategoriaCatalogoJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class CatalogoSubcategoriasRepository implements RepositorioCatalogoSubcategorias {

    private final SubcategoriaCatalogoJpaRepository jpa;

    @Override
    public List<SubcategoriaDelCatalogo> todas() {
        return jpa.findAll();
    }

    @Override
    public Optional<SubcategoriaDelCatalogo> buscarPorId(Long id) {
        return jpa.findById(id);
    }

    @Override
    public Optional<SubcategoriaDelCatalogo> buscarPorNombre(String nombreNormalizado) {
        return jpa.findByNombreNormalizado(nombreNormalizado);
    }

    @Override
    public void guardar(SubcategoriaDelCatalogo subcategoria) {
        jpa.saveAndFlush(subcategoria);
    }
}
