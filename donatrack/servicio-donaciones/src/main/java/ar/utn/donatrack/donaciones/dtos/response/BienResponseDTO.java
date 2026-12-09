package ar.utn.donatrack.donaciones.dtos.response;

import ar.utn.donatrack.donaciones.models.donacion.bien.TipoBien;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Builder
public class BienResponseDTO {
    private final UUID id;
    private final TipoBien tipo;
    private final String subcategoria;
    /** Categoría deducida de la subcategoría (ver GET /publico/categorias): ALIMENTOS, ROPA, OTROS… */
    private final String categoria;
    private final String descripcion;
    private final String foto;
    /** Sin ceros de más: 4.5, 20 (Entrega 7: kilos y litros con decimales). */
    private final BigDecimal cantidad;
    private final String unidad;

    // Solo presente si el bien es BienConEstado
    private final Boolean esNuevo;

    // Solo presente si el bien es BienPerecible
    private final LocalDate fechaVencimiento;
}
