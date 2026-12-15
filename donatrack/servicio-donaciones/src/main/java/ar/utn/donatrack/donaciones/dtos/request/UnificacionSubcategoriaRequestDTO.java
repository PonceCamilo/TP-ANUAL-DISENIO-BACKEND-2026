package ar.utn.donatrack.donaciones.dtos.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * La subcategoría existente (de la lista y de la misma categoría) por la que se
 * reemplaza una propuesta o una repetida: "Aguas" para "Agua de coco".
 */
@Getter
@Setter
@NoArgsConstructor
public class UnificacionSubcategoriaRequestDTO {
    @NotBlank
    private String subcategoria;
}
