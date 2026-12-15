package ar.utn.donatrack.donaciones.models.entidad.necesidad;

import ar.utn.donatrack.donaciones.models.categoria.Subcategoria;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Raíz de la jerarquía de necesidades de una EntidadBeneficiaria.
 *
 * MAPEO DE LA HERENCIA (Entrega 4): JOINED.
 *
 * NecesidadRecurrente agrega dos campos con significado propio (la periodicidad
 * y el inicio del período vigente) que NO aplican a una extraordinaria. Con
 * SINGLE_TABLE esas columnas quedarían nullable y nada impediría cargar una
 * extraordinaria con periodicidad, que es un estado imposible en el dominio.
 * JOINED hace que la base misma impida esa inconsistencia.
 *
 * CICLO DE CANTIDADES: lo recibido aumenta cuando se entrega una donación
 * compatible a la entidad (EntidadBeneficiaria.recibirDonacion). Las necesidades
 * satisfechas dejan de sumar puntaje en el matching.
 *
 * Entrega 7: las cantidades son decimales (12,5 litros de leche), migración V8.
 * Se comparan con compareTo: con BigDecimal, equals distingue 30 de 30.00.
 */
@Entity
@Table(name = "necesidad", indexes = @Index(name = "idx_necesidad_campania", columnList = "campania_id"))
@Inheritance(strategy = InheritanceType.JOINED)
@NoArgsConstructor
@Getter
@Setter
public abstract class Necesidad {

    @Id
    @Column(name = "id")
    protected UUID id = UUID.randomUUID();

    @Column(name = "nombre")
    protected String nombre;

    @Column(name = "descripcion", length = 1000)
    protected String descripcion;

    /**
     * Lo que la entidad necesita (sillas, ropa de abrigo, arroz…), como pide el
     * enunciado. Es opcional para no romper las necesidades ya cargadas: sin ella,
     * el matching busca la subcategoría en el nombre y la descripción.
     */
    @Embedded
    protected Subcategoria subcategoria;

    @Column(name = "fecha_registro")
    protected LocalDate fechaRegistro;

    @Column(name = "cantidad_objetivo", precision = 12, scale = 2)
    protected BigDecimal cantidadObjetivo;

    @Column(name = "cantidad_recibida", precision = 12, scale = 2)
    protected BigDecimal cantidadRecibida = BigDecimal.ZERO;

    /** Entrega 6: en qué se mide la cantidad (kg, unidades, litros…). Opcional. */
    @Column(name = "unidad", length = 30)
    protected String unidad;

    public abstract TipoNecesidad tipo();

    /** Datos que se pueden editar (PUT): no incluyen lo recibido ni el período en curso. */
    public void actualizarDatos(String nombre, String descripcion, BigDecimal cantidadObjetivo,
                                Subcategoria subcategoria) {
        this.nombre = nombre;
        this.descripcion = descripcion;
        this.cantidadObjetivo = cantidadObjetivo;
        this.subcategoria = subcategoria;
    }

    /** La administración unificó su subcategoría propuesta con otra existente. */
    public void cambiarSubcategoria(Subcategoria nueva) {
        this.subcategoria = nueva;
    }

    /** Suma lo recibido en esa fecha (la recurrente, antes, pasa al período que corresponda). */
    public void recibir(BigDecimal cantidad, LocalDate fecha) {
        this.cantidadRecibida = recibida().add(cantidad);
    }

    /** Lo que falta para el objetivo a esa fecha; 0 si ya se alcanzó. */
    public BigDecimal faltanteAl(LocalDate fecha) {
        return objetivo().subtract(cantidadRecibidaAl(fecha)).max(BigDecimal.ZERO);
    }

    /** Lo recibido que cuenta a esa fecha (en la recurrente, solo lo del período vigente). */
    public BigDecimal cantidadRecibidaAl(LocalDate fecha) {
        return recibida();
    }

    public boolean estaSatisfechaAl(LocalDate fecha) {
        return cantidadRecibidaAl(fecha).compareTo(objetivo()) >= 0;
    }

    /** Lo recibido, con cero si nunca se cargó (filas viejas o una necesidad recién armada). */
    protected BigDecimal recibida() {
        return cantidadRecibida == null ? BigDecimal.ZERO : cantidadRecibida;
    }

    private BigDecimal objetivo() {
        return cantidadObjetivo == null ? BigDecimal.ZERO : cantidadObjetivo;
    }

    /**
     * Si una donación de esa subcategoría sirve para esta necesidad. Si la
     * necesidad declara su subcategoría, se comparan las dos normalizadas; si no,
     * se busca la subcategoría en el nombre o la descripción, con la misma
     * normalización (sin acentos, mayúsculas ni espacios de más).
     */
    public boolean esCompatibleCon(Subcategoria buscada) {
        if (buscada == null || buscada.estaVacia()) {
            return false;
        }
        if (subcategoria != null && !subcategoria.estaVacia()) {
            return subcategoria.coincideCon(buscada);
        }
        return buscada.estaMencionadaEn(nombre) || buscada.estaMencionadaEn(descripcion);
    }
}
