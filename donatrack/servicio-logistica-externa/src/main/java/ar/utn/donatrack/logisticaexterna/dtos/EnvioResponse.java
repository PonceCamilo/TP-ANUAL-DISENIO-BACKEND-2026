package ar.utn.donatrack.logisticaexterna.dtos;

import ar.utn.donatrack.logisticaexterna.models.CambioEstadoEnvio;
import ar.utn.donatrack.logisticaexterna.models.Envio;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record EnvioResponse(
        String trackingId,
        String shipmentRef,
        String destinatario,
        String domicilio,
        String estado,
        String vehiculo,
        String motivoFallo,
        String trackingUrl,
        LocalDate fechaEstimadaEntrega,
        List<CambioEstadoEnvio> historial,
        Double latitud,
        Double longitud,
        LocalDateTime ubicacionActualizadaEn,
        List<String> fotos) {

    public static EnvioResponse desde(Envio envio, String trackingUrl) {
        return new EnvioResponse(
                envio.getTrackingId(),
                envio.getShipmentRef(),
                envio.getDestinatario(),
                envio.getDomicilio(),
                envio.getEstado().name(),
                envio.getVehiculo(),
                envio.getMotivoFallo(),
                trackingUrl,
                envio.getFechaEstimadaEntrega(),
                List.copyOf(envio.getHistorial()),
                envio.getLatitud(),
                envio.getLongitud(),
                envio.getUbicacionActualizadaEn(),
                List.copyOf(envio.getFotos()));
    }
}
