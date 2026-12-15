package ar.utn.donatrack.donaciones.models.donacion.eventos;

import java.util.UUID;

/**
 * Entrega 7: la persona administradora corrigió los datos de la donación en el
 * depósito (subcategoría o bienes). Las candidatas calculadas con los datos viejos
 * ya no sirven.
 */
public record DonacionCorregida(UUID idDonacion, UUID idDonante) {
}
