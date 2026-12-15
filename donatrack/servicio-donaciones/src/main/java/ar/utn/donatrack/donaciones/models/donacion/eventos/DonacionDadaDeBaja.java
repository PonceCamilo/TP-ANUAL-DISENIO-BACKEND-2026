package ar.utn.donatrack.donaciones.models.donacion.eventos;

import java.util.UUID;

/** La donación se dio de baja, con el motivo (Entrega 7). */
public record DonacionDadaDeBaja(UUID idDonacion, String motivo) {
}
