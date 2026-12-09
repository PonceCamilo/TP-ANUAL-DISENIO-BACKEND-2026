package ar.utn.donatrack.donaciones.dtos.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Entrega 7: por qué se da de baja una donación (POST /donaciones/{id}/baja). Es
 * obligatorio y queda guardado con la donación.
 */
public record BajaDonacionRequestDTO(
        @NotBlank(message = "Indicá por qué se da de baja la donación")
        @Size(max = 500, message = "El motivo no puede superar los 500 caracteres")
        String motivo) {
}
