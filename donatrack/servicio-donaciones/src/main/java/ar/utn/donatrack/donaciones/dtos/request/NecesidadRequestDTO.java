package ar.utn.donatrack.donaciones.dtos.request;

import ar.utn.donatrack.donaciones.exceptions.entidadesExceptions.CambioTipoNecesidadException;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import ar.utn.donatrack.donaciones.models.categoria.Subcategoria;
import ar.utn.donatrack.donaciones.models.entidad.necesidad.Necesidad;
import ar.utn.donatrack.donaciones.models.entidad.necesidad.TipoNecesidad;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Alta o modificación de una necesidad. Cada subtipo sabe crear su necesidad y
 * aplicarse sobre una existente: sumar un tipo de necesidad no obliga a tocar el
 * service ni el mapper (antes había parejas de instanceof DTO/modelo).
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "tipo")
@JsonSubTypes({
        @JsonSubTypes.Type(value = NecesidadExtraordinariaRequestDTO.class, name = "EXTRAORDINARIA"),
        @JsonSubTypes.Type(value = NecesidadRecurrenteRequestDTO.class, name = "RECURRENTE")
})
@SuperBuilder
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public abstract class NecesidadRequestDTO {
    @NotBlank(message = "El nombre de la necesidad es obligatorio")
    private String nombre;

    private String descripcion;

    /** Lo que se necesita (sillas, ropa de abrigo, arroz…). Opcional. */
    private String subcategoria;

    /**
     * Opcional: la categoría que se eligió en el formulario (código o nombre). Igual que
     * al donar: manda sobre la deducida, y una subcategoría nueva queda agregada al
     * catálogo (ver CatalogoSubcategoriasService).
     */
    private String categoria;

    /** Entrega 7: con decimales si se mide en kilos o litros (12,5 litros), con hasta 2. */
    @NotNull(message = "La cantidad objetivo es obligatoria")
    @DecimalMin(value = "0", inclusive = false, message = "La cantidad objetivo debe ser mayor a 0")
    @Digits(integer = 10, fraction = 2, message = "La cantidad objetivo admite hasta 2 decimales")
    private BigDecimal cantidadObjetivo;

    /** Entrega 6: en qué se mide la cantidad (kg, unidades, litros…). Opcional. */
    @jakarta.validation.constraints.Size(max = 30, message = "La unidad tiene hasta 30 caracteres")
    private String unidad;

    /**
     * Si se indica la unidad, tiene que ir con lo que se necesita: los alimentos en kg,
     * las bebidas y líquidos en litros, la ropa en unidades (ver Categoria).
     */
    @JsonIgnore
    @AssertTrue(message = "la unidad no corresponde a lo que se necesita: los alimentos van en kg, las bebidas y "
            + "otros líquidos en litros, y la ropa, los muebles, los juguetes, los útiles, la higiene y los "
            + "medicamentos en unidades")
    public boolean isUnidadAcordeALaCategoria() {
        return unidad == null || unidad.isBlank() || categoriaResuelta().admite(unidad);
    }

    @JsonIgnore
    @AssertTrue(message = "la categoría no existe: usá un código de GET /publico/categorias (ALIMENTOS, BEBIDAS, "
            + "MEDICAMENTOS, ROPA, UTILES_ESCOLARES, HIGIENE, JUGUETES, MUEBLES u OTROS)")
    public boolean isCategoriaConocida() {
        return categoria == null || categoria.isBlank() || Categoria.buscar(categoria).isPresent();
    }

    /** La categoría que se eligió, o null si no se indicó. */
    @JsonIgnore
    public Categoria categoriaIndicada() {
        return categoria == null || categoria.isBlank() ? null : Categoria.buscar(categoria).orElse(null);
    }

    /** La categoría que se eligió o, si no se indicó, la de la subcategoría. */
    @JsonIgnore
    public Categoria categoriaResuelta() {
        Categoria indicada = categoriaIndicada();
        return indicada != null ? indicada : Categoria.de(subcategoria);
    }

    /**
     * Lo que se mide en unidades se pide en números enteros; solo los kilos y los
     * litros llevan decimales. Sin unidad, la necesidad se toma como de unidades.
     */
    @JsonIgnore
    @AssertTrue(message = "la cantidad objetivo tiene que ser un número entero: solo los kilos y los litros llevan "
            + "decimales")
    public boolean isCantidadEnteraSiSeMideEnUnidades() {
        return cantidadObjetivo == null || Categoria.Unidades.aceptaCantidad(unidad, cantidadObjetivo);
    }

    public abstract TipoNecesidad tipo();

    /** La necesidad nueva, registrada en esa fecha y con lo recibido en cero. */
    public abstract Necesidad crear(LocalDate hoy);

    /**
     * Aplica los datos sobre una necesidad existente (PUT). No permite cambiar el
     * tipo ni toca lo recibido, que lo registran las entregas.
     */
    public void aplicarEn(Necesidad necesidad) {
        if (necesidad.tipo() != tipo()) {
            throw new CambioTipoNecesidadException(necesidad.tipo().name(), tipo().name());
        }
        necesidad.actualizarDatos(nombre, descripcion, cantidadObjetivo, subcategoriaDelModelo());
        necesidad.setUnidad(unidadLimpia());
    }

    private String unidadLimpia() {
        return unidad == null || unidad.isBlank() ? null : unidad.strip();
    }

    protected <N extends Necesidad> N completar(N necesidad, LocalDate hoy) {
        necesidad.actualizarDatos(nombre, descripcion, cantidadObjetivo, subcategoriaDelModelo());
        necesidad.setUnidad(unidadLimpia());
        necesidad.setCantidadRecibida(BigDecimal.ZERO);
        necesidad.setFechaRegistro(hoy);
        return necesidad;
    }

    private Subcategoria subcategoriaDelModelo() {
        return subcategoria == null || subcategoria.isBlank() ? null : new Subcategoria(subcategoria);
    }
}
