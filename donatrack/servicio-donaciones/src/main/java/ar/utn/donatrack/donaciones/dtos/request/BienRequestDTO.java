package ar.utn.donatrack.donaciones.dtos.request;

import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import ar.utn.donatrack.donaciones.util.FechaHoraArgentina;
import ar.utn.donatrack.donaciones.models.donacion.bien.TipoBien;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Un bien de una carga de donación.
 *
 * El tipo (PERECIBLE, CON_ESTADO o GENERICO) lo define la categoría de la
 * subcategoría (ver Categoria): los alimentos, las bebidas y los medicamentos
 * llevan fechaVencimiento, la higiene no lleva ningún dato propio y el resto lleva
 * esNuevo. Se puede mandar "tipo", pero tiene que ser el de la categoría. Antes el
 * tipo se deducía del dato presente, y un alimento sin fecha quedaba guardado como
 * "alimento nuevo" o un mueble con fecha como "mueble perecedero".
 *
 * La cantidad lleva decimales solo si se mide en kilos o litros (4,5 kg), con
 * hasta 2; en unidades tiene que ser entera: 3,4 mesas responde 400.
 */
@Getter
@Setter
@NoArgsConstructor
public class BienRequestDTO {
    private TipoBien tipo;
    @NotBlank
    private String subcategoria;
    private String descripcion;
    /**
     * Opcional. URL pública de una foto del bien (Entrega 6): la imagen vive en
     * otro lado y Donaciones guarda solo la dirección. La landing la muestra.
     */
    @Size(max = 2048, message = "La URL de la foto no puede superar los 2048 caracteres")
    @Pattern(regexp = "https?://\\S+", message = "La foto tiene que ser una URL que empiece con http:// o https://")
    private String foto;
    @NotNull(message = "La cantidad es obligatoria")
    @DecimalMin(value = "0", inclusive = false, message = "La cantidad tiene que ser mayor que 0")
    @Digits(integer = 10, fraction = 2, message = "La cantidad admite hasta 2 decimales")
    private BigDecimal cantidad;
    @NotBlank
    private String unidad;
    private Boolean esNuevo;
    private LocalDate fechaVencimiento;

    /**
     * Opcional: la categoría que se eligió en el formulario, por código (BEBIDAS) o por
     * nombre ("Bebidas y líquidos"). Si viene, manda sobre la que se deduce de la
     * subcategoría: así una subcategoría nueva ("Agua saborizada" dentro de Bebidas)
     * lleva los datos de su categoría y queda agregada al catálogo para la próxima vez
     * (ver CatalogoSubcategoriasService). Si la subcategoría ya es de otra categoría,
     * se rechaza. Sin categoría, se deduce de la subcategoría como antes.
     */
    private String categoria;

    /** La categoría que se eligió, o null si no se indicó (o no existe: ver isCategoriaConocida). */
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

    /** El tipo indicado o, si no se indicó, el de la categoría (elegida o deducida). */
    @JsonIgnore
    public TipoBien tipoResuelto() {
        return tipo != null ? tipo : categoriaResuelta().getTipoDeBien();
    }

    @JsonIgnore
    @AssertTrue(message = "la categoría no existe: usá un código de GET /publico/categorias (ALIMENTOS, BEBIDAS, "
            + "MEDICAMENTOS, ROPA, UTILES_ESCOLARES, HIGIENE, JUGUETES, MUEBLES u OTROS)")
    public boolean isCategoriaConocida() {
        return categoria == null || categoria.isBlank() || Categoria.buscar(categoria).isPresent();
    }

    /**
     * Si se indica el tipo, tiene que ser el de la categoría: no hay alimentos con
     * estado ni muebles perecederos. Sin subcategoría no se evalúa (@NotBlank).
     */
    @JsonIgnore
    @AssertTrue(message = "el tipo de bien no corresponde a lo que se dona: los alimentos, las bebidas y los "
            + "medicamentos son PERECIBLE, la higiene es GENERICO y el resto es CON_ESTADO")
    public boolean isTipoAcordeALaCategoria() {
        return tipo == null || subcategoria == null || subcategoria.isBlank()
                || tipo == categoriaResuelta().getTipoDeBien();
    }

    /**
     * Un perecedero ya vencido no se registra: no podría asignarse a ninguna
     * entidad. Vencer hoy está permitido. La fecha de referencia es la de
     * Argentina, no la del servidor.
     */
    @JsonIgnore
    @AssertTrue(message = "la fecha de vencimiento ya pasó: no se puede registrar un bien vencido")
    public boolean isVencimientoVigente() {
        return fechaVencimiento == null || !fechaVencimiento.isBefore(FechaHoraArgentina.hoy());
    }

    /**
     * La unidad tiene que tener sentido para lo que se dona: los alimentos en kg,
     * las bebidas y líquidos en litros, la ropa en unidades (ver Categoria). Sin
     * subcategoría o sin unidad no se evalúa: de eso se ocupan @NotBlank.
     */
    @JsonIgnore
    @AssertTrue(message = "la unidad no corresponde a lo que se dona: los alimentos van en kg, las bebidas y "
            + "otros líquidos en litros, y la ropa, los muebles, los juguetes, los útiles, la higiene y los "
            + "medicamentos en unidades")
    public boolean isUnidadAcordeALaCategoria() {
        return subcategoria == null || subcategoria.isBlank() || unidad == null || unidad.isBlank()
                || categoriaResuelta().admite(unidad);
    }

    /**
     * Lo que se mide en unidades se cuenta con números enteros: no hay 3,4 mesas ni
     * 2,5 camperas. Kilos y litros sí admiten decimales. Sin cantidad o sin unidad
     * no se evalúa (de eso se ocupan @NotNull y @NotBlank).
     */
    @JsonIgnore
    @AssertTrue(message = "la cantidad tiene que ser un número entero: solo los kilos y los litros llevan decimales")
    public boolean isCantidadEnteraSiSeMideEnUnidades() {
        return cantidad == null || unidad == null || unidad.isBlank()
                || Categoria.Unidades.aceptaCantidad(unidad, cantidad);
    }

    /**
     * Cada tipo trae exactamente su dato propio: el perecedero la fecha de
     * vencimiento (obligatoria), el bien con estado si es nuevo, y el genérico
     * ninguno. Como el tipo sale de la categoría, un alimento sin fecha o con
     * esNuevo no pasa.
     */
    @JsonIgnore
    @AssertTrue(message = "los datos no corresponden a lo que se dona: los alimentos, las bebidas y los "
            + "medicamentos llevan fechaVencimiento (y no esNuevo); la higiene no lleva ni fechaVencimiento ni "
            + "esNuevo; la ropa, los muebles, los juguetes, los útiles y lo demás llevan esNuevo (y no "
            + "fechaVencimiento)")
    public boolean isDatosCoherentesConElTipo() {
        return switch (tipoResuelto()) {
            case PERECIBLE -> fechaVencimiento != null && esNuevo == null;
            case CON_ESTADO -> esNuevo != null && fechaVencimiento == null;
            case GENERICO -> esNuevo == null && fechaVencimiento == null;
        };
    }
}
