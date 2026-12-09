package ar.utn.donatrack.donaciones.dtos.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Entrega 6: cuánto de cada bien pasa a la donación nueva, por id de bien. Los
 * bienes que no figuran quedan enteros en la donación original.
 *
 * Entrega 7: de kilos y litros se separan decimales (2,25 kg), con hasta 2; que lo
 * que se mide en unidades se separe en enteros lo controla Donacion.dividir, que
 * conoce la unidad de cada bien.
 */
public record DivisionRequestDTO(
        @NotEmpty Map<UUID, @Positive @Digits(integer = 10, fraction = 2) BigDecimal> cantidades) {
}
