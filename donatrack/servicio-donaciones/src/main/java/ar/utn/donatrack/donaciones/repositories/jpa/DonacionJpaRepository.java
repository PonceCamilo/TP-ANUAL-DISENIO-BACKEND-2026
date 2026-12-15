package ar.utn.donatrack.donaciones.repositories.jpa;

import ar.utn.donatrack.donaciones.models.donacion.Donacion;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Acceso JPA a la tabla donacion.
 *
 * Es deliberadamente un detalle interno del paquete repositories: los services
 * dependen de RepositorioDonaciones, no de esta interfaz. Así el día que
 * cambie la tecnología de persistencia, el cambio no sale de este paquete.
 *
 * Las consultas se derivan del nombre del método; el estado se filtra por la
 * columna `estado`, que guarda el NOMBRE del objeto de estado. Los filtros
 * combinables del listado se arman con Specification (JpaSpecificationExecutor).
 */
public interface DonacionJpaRepository extends JpaRepository<Donacion, UUID>, JpaSpecificationExecutor<Donacion> {

    List<Donacion> findByEstadoNombre(String estadoNombre, Pageable lote);

    List<Donacion> findByEstadoNombreAndIdGreaterThan(String estadoNombre, UUID id, Pageable lote);

    @Query("SELECT d.estadoNombre AS estado, COUNT(d) AS total FROM Donacion d GROUP BY d.estadoNombre")
    List<TotalPorEstado> contarPorEstado();

    interface TotalPorEstado {
        String getEstado();

        long getTotal();
    }

    boolean existsByIdDonante(UUID idDonante);

    boolean existsByIdEntidadBeneficiaria(UUID idEntidadBeneficiaria);

    /**
     * Una forma escrita por cada subcategoría normalizada (la menor, para que el
     * resultado no dependa del orden de las filas), ordenadas alfabéticamente.
     */
    @Query("select min(d.subcategoria.tipo) from Donacion d "
            + "where d.subcategoria.tipoNormalizado is not null and d.subcategoria.tipoNormalizado <> '' "
            + "group by d.subcategoria.tipoNormalizado order by min(d.subcategoria.tipo)")
    List<String> subcategoriasUsadas();

    /** Cuántas donaciones hay por subcategoría normalizada (las dadas de baja no cuentan: @SQLRestriction). */
    interface TotalPorSubcategoria {
        String getSubcategoria();
        Long getTotal();
    }

    @Query("select d.subcategoria.tipoNormalizado as subcategoria, count(d) as total from Donacion d "
            + "where d.subcategoria.tipoNormalizado is not null group by d.subcategoria.tipoNormalizado")
    List<TotalPorSubcategoria> totalesPorSubcategoria();

    @Query("select d from Donacion d where d.subcategoria.tipoNormalizado = :subcategoria")
    List<Donacion> conSubcategoria(@Param("subcategoria") String subcategoria);
}
