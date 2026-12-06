package ar.utn.donatrack.donaciones.models.categoria;

import ar.utn.donatrack.donaciones.util.NormalizadorTexto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Una subcategoría que se ofrece para elegir al donar o al cargar una necesidad
 * (Arroz, Aguas, Camperas…), con la categoría a la que pertenece.
 *
 * El catálogo arranca con las del formulario (migración V10). Cuando una persona
 * donante o una entidad elige "Otro" dentro de una categoría y escribe la subcategoría,
 * queda acá como PROPUESTA: no se ofrece a nadie hasta que la administración decida si
 * la agrega a la lista (APROBADA) o si es la misma que una existente (UNIFICADA, con su
 * reemplazo). Lo que escribe la administración con "Otro" se agrega directamente.
 * Se compara normalizada (sin acentos ni mayúsculas): "AGUAS" y "aguas" son la misma;
 * "Agua" y "Aguas" no.
 *
 * Ninguna se elimina: aunque no se ofrezca, se sigue conociendo su categoría, que es la
 * de las donaciones y necesidades que la usan (ver EstadoSubcategoria).
 */
@Entity
@Table(name = "subcategoria_catalogo",
        uniqueConstraints = @UniqueConstraint(name = "uk_subcategoria_catalogo_nombre",
                columnNames = "nombre_normalizado"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SubcategoriaDelCatalogo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Como se escribió la primera vez: "Analgésicos", "Juegos de mesa". */
    @Column(name = "nombre", nullable = false, length = 255)
    private String nombre;

    @Column(name = "nombre_normalizado", nullable = false, length = 255)
    private String nombreNormalizado;

    @Enumerated(EnumType.STRING)
    @Column(name = "categoria", nullable = false, length = 30)
    private Categoria categoria;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false, length = 20)
    private EstadoSubcategoria estado;

    /** Si está UNIFICADA: la subcategoría por la que se reemplaza ("Aguas" para "Agua"). */
    @Column(name = "reemplazo", length = 255)
    private String reemplazo;

    @Column(name = "creada", nullable = false)
    private LocalDateTime creada;

    /** Una que agrega la administración: se ofrece desde ya. */
    public static SubcategoriaDelCatalogo nueva(String nombre, Categoria categoria, LocalDateTime ahora) {
        return con(nombre, categoria, EstadoSubcategoria.APROBADA, ahora);
    }

    /** Una que escribió una persona donante o una entidad: espera la decisión de la administración. */
    public static SubcategoriaDelCatalogo propuesta(String nombre, Categoria categoria, LocalDateTime ahora) {
        return con(nombre, categoria, EstadoSubcategoria.PROPUESTA, ahora);
    }

    private static SubcategoriaDelCatalogo con(String nombre, Categoria categoria, EstadoSubcategoria estado,
                                               LocalDateTime ahora) {
        SubcategoriaDelCatalogo subcategoria = new SubcategoriaDelCatalogo();
        subcategoria.nombre = nombre.strip().replaceAll("\\s+", " ");
        subcategoria.nombreNormalizado = NormalizadorTexto.normalizar(nombre);
        subcategoria.categoria = categoria;
        subcategoria.estado = estado;
        subcategoria.creada = ahora;
        return subcategoria;
    }

    /** Si se ofrece para elegir. */
    public boolean seOfrece() {
        return estado == EstadoSubcategoria.APROBADA;
    }

    public boolean estaPropuesta() {
        return estado == EstadoSubcategoria.PROPUESTA;
    }

    public boolean estaUnificada() {
        return estado == EstadoSubcategoria.UNIFICADA;
    }

    /** La administración la agrega a la lista. */
    public void aprobar() {
        estado = EstadoSubcategoria.APROBADA;
        reemplazo = null;
    }

    /** Una borrada que alguien volvió a escribir: vuelve a quedar pendiente. */
    public void proponerDeNuevo() {
        estado = EstadoSubcategoria.PROPUESTA;
    }

    /** La administración la borra: deja de ofrecerse. */
    public void ocultar() {
        estado = EstadoSubcategoria.BORRADA;
    }

    /** La administración decide que es la misma que esa otra: desde ahora se reemplaza por ella. */
    public void unificarCon(SubcategoriaDelCatalogo existente) {
        estado = EstadoSubcategoria.UNIFICADA;
        reemplazo = existente.getNombre();
    }
}
