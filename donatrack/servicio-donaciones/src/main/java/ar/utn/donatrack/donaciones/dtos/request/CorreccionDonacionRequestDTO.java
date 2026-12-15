package ar.utn.donatrack.donaciones.dtos.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/**
 * Entrega 7: los datos corregidos de una donación en depósito (PUT /donaciones/{id}/datos).
 *
 * Trae la lista completa de bienes, como quedan: reemplaza a los que tenía. Cada
 * bien se valida igual que al registrar la donación (unidad, decimales, fecha o
 * condición según la categoría), así que un Abrigo corregido a Bebidas tiene que
 * venir en litros y con fecha de vencimiento. El motivo es obligatorio: queda en
 * el historial.
 */
@Getter
@Setter
@NoArgsConstructor
public class CorreccionDonacionRequestDTO {

    @NotEmpty(message = "Indicá al menos un bien")
    @Valid
    private List<BienRequestDTO> bienes;

    @NotBlank(message = "Indicá el motivo de la corrección")
    @Size(max = 500, message = "El motivo no puede superar los 500 caracteres")
    private String motivo;
}
