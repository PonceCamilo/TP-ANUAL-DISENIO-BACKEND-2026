package ar.utn.donatrack.notificaciones.observabilidad;

import ar.utn.donatrack.notificaciones.model.EstadoNotificacion;
import ar.utn.donatrack.notificaciones.model.Notificacion;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entrega 7: hecho de dominio "una notificación terminó de procesarse" (ya quedó
 * ENVIADA o FALLIDA y guardada).
 *
 * NotificacionService lo publica y no sabe quién lo escucha. Lo escuchan las
 * métricas (observabilidad) y el registro de suscriptores gRPC (tiempo real). Así el
 * servicio no se acopla a Micrometer ni a gRPC: agregar un tercer interesado no lo
 * modifica.
 */
public record NotificacionProcesada(UUID id,
                                    String destinatario,
                                    String medio,
                                    EstadoNotificacion estado,
                                    String evento,
                                    String motivoFallo,
                                    LocalDateTime fecha,
                                    long duracionNanos) {

    public static NotificacionProcesada de(Notificacion notificacion, long duracionNanos) {
        return new NotificacionProcesada(
                notificacion.getId(),
                notificacion.getDestinatario(),
                notificacion.getMedioNombre(),
                notificacion.getEstado(),
                notificacion.getEvento(),
                notificacion.getMotivoFallo(),
                notificacion.getFechaCreacion(),
                duracionNanos);
    }
}
