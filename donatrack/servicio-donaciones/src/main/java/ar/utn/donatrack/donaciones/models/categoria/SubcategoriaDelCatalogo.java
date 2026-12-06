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
 * El catálogo arranca con las del formulario (migración V10) y crece solo: cuando
 * alguien elige "Otro" dentro de una categoría y escribe la subcategoría, queda
 * guardada acá y la próxima vez aparece en la lista. Se compara normalizada (sin
 * acentos ni mayúsculas), así "AGUAS" y "aguas" son la misma; "Agua" y "Aguas" no.
 *
 * Borrarla la oculta (visible = false) pero no la elimina: las donaciones y las
 * necesidades que ya la usan conservan su categoría. Si alguien la vuelve a escribir en
 * la misma categoría, vuelve a aparecer.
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

    /** False si la administración la borró: ya no se ofrece, pero se sigue conociendo. */
    @Column(name = "visible", nullable = false)
    private boolean visible;

    @Column(name = "creada", nullable = false)
    private LocalDateTime creada;

    public static SubcategoriaDelCatalogo nueva(String nombre, Categoria categoria, LocalDateTime ahora) {
        SubcategoriaDelCatalogo subcategoria = new SubcategoriaDelCatalogo();
        subcategoria.nombre = nombre.strip().replaceAll("\\s+", " ");
        subcategoria.nombreNormalizado = NormalizadorTexto.normalizar(nombre);
        subcategoria.categoria = categoria;
        subcategoria.visible = true;
        subcategoria.creada = ahora;
        return subcategoria;
    }

    /** La administración la borra: deja de ofrecerse. */
    public void ocultar() {
        visible = false;
    }

    /** Alguien la volvió a escribir en su categoría: se ofrece otra vez. */
    public void mostrar() {
        visible = true;
    }
}
