package ar.utn.donatrack.donaciones.exceptions.donacionesExceptions;

import ar.utn.donatrack.donaciones.exceptions.ReglaDeNegocioException;

import java.util.UUID;

/**
 * Entrega 7: se pidió pasar a VENCIDA una donación sin ningún bien vencido (una
 * campera, o fideos que vencen en marzo). Marcarla así registraría algo falso; si el
 * bien no sirve por otro motivo (está roto o en mal estado), se da de baja.
 */
public class DonacionSinBienesVencidosException extends ReglaDeNegocioException {

    public DonacionSinBienesVencidosException(UUID idDonacion) {
        super("La donación " + idDonacion + " no tiene bienes vencidos: solo se marca como VENCIDA si algún "
                + "alimento, bebida o medicamento ya pasó su fecha de vencimiento.");
    }
}
