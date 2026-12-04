package ar.utn.donatrack.logisticaexterna.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Las fotos las carga la entidad al confirmar. Sin fotos la entrega no se cierra. */
public record EntregarRequest(
        @NotEmpty(message = "La entrega necesita al menos una foto")
        @Size(max = 10, message = "Se aceptan hasta 10 fotos")
        List<@NotBlank(message = "Cada foto tiene que ser una dirección") String> fotos) {
}
