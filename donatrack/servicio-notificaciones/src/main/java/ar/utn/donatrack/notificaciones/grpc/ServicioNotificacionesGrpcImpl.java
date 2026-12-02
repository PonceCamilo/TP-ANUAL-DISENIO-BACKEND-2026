package ar.utn.donatrack.notificaciones.grpc;

import ar.utn.donatrack.notificaciones.dto.SolicitudNotificacionDto;
import ar.utn.donatrack.notificaciones.grpc.generado.ActualizacionNotificacion;
import ar.utn.donatrack.notificaciones.grpc.generado.EnviarRequest;
import ar.utn.donatrack.notificaciones.grpc.generado.EnviarResponse;
import ar.utn.donatrack.notificaciones.grpc.generado.EstadoEnvio;
import ar.utn.donatrack.notificaciones.grpc.generado.ServicioNotificacionesGrpc;
import ar.utn.donatrack.notificaciones.grpc.generado.SuscripcionRequest;
import ar.utn.donatrack.notificaciones.interfaces.services.NotificacionServiceInterface;
import ar.utn.donatrack.notificaciones.model.Notificacion;
import ar.utn.donatrack.notificaciones.observabilidad.NotificacionProcesada;
import ar.utn.donatrack.notificaciones.seguridad.ControlDeAcceso;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Entrega 7 · el Servicio de Notificaciones por gRPC.
 *
 * Es una "tercera puerta" al mismo componente notificador: REST (NotificacionController),
 * RabbitMQ (NotificacionListener) y ahora gRPC. Las tres terminan en NotificacionService y
 * las tres aplican las mismas reglas de ControlDeAcceso, así que un cambio de política se
 * hace en un solo lugar. Lo único propio de esta clase es traducir: mensajes protobuf a
 * DTO, y errores de dominio a códigos de estado gRPC.
 */
@Component
public class ServicioNotificacionesGrpcImpl extends ServicioNotificacionesGrpc.ServicioNotificacionesImplBase {

    private static final Logger log = LoggerFactory.getLogger(ServicioNotificacionesGrpcImpl.class);

    private final NotificacionServiceInterface servicio;
    private final ControlDeAcceso acceso;
    private final RegistroDeSuscriptores registro;

    public ServicioNotificacionesGrpcImpl(NotificacionServiceInterface servicio, ControlDeAcceso acceso,
                                          RegistroDeSuscriptores registro) {
        this.servicio = servicio;
        this.acceso = acceso;
        this.registro = registro;
    }

    /** Equivale a POST /notificaciones: solo los servicios de DonaTrack, con su clave. */
    @Override
    public void enviar(EnviarRequest pedido, StreamObserver<EnviarResponse> respuesta) {
        try {
            acceso.exigirServicio(credenciales().servicio());
            if (pedido.getDestinatario().isBlank() || pedido.getMensaje().isBlank() || pedido.getMedio().isBlank()) {
                throw Status.INVALID_ARGUMENT
                        .withDescription("destinatario, mensaje y medio son obligatorios.").asRuntimeException();
            }
            SolicitudNotificacionDto solicitud = new SolicitudNotificacionDto(
                    pedido.getDestinatario(), pedido.getMensaje(), pedido.getMedio(),
                    pedido.getEvento().isBlank() ? null : pedido.getEvento());

            Notificacion notificacion = servicio.procesar(solicitud);

            respuesta.onNext(EnviarResponse.newBuilder()
                    .setId(String.valueOf(notificacion.getId()))
                    .setEstado(RegistroDeSuscriptores.estado(NotificacionProcesada.de(notificacion, 0)))
                    .setMotivoFallo(notificacion.getMotivoFallo() == null ? "" : notificacion.getMotivoFallo())
                    .build());
            respuesta.onCompleted();
        } catch (RuntimeException e) {
            respuesta.onError(aEstado(e));
        }
    }

    /**
     * Equivale a GET /notificaciones pero como flujo: abre el canal y el servidor empuja cada
     * cambio de estado de las notificaciones que le corresponden a quien se suscribe.
     */
    @Override
    public void suscribir(SuscripcionRequest pedido, StreamObserver<ActualizacionNotificacion> respuesta) {
        try {
            InterceptorGrpc.Credenciales c = credenciales();
            ControlDeAcceso.Lector lector = acceso.lector(c.authorization());
            // Mismas reglas que la API REST: la persona ve lo suyo; la administración, lo que pida o todo.
            List<String> permitidos = acceso.destinatariosPermitidos(lector, c.frontend(), pedido.getDestinatariosList());
            Set<String> destinatarios = permitidos == null ? null : new HashSet<>(permitidos);

            registro.agregar(destinatarios, (ServerCallStreamObserver<ActualizacionNotificacion>) respuesta);
            // No se llama a onCompleted: el flujo queda abierto hasta que el cliente cancela,
            // el servidor se apaga o vence el tiempo máximo (ver RegistroDeSuscriptores).
        } catch (RuntimeException e) {
            respuesta.onError(aEstado(e));
        }
    }

    private static InterceptorGrpc.Credenciales credenciales() {
        InterceptorGrpc.Credenciales credenciales = InterceptorGrpc.CREDENCIALES.get();
        // Sin interceptor (una prueba que llama al servicio directo) no hay metadata: se trata como vacía.
        return credenciales != null ? credenciales : new InterceptorGrpc.Credenciales(null, null, null);
    }

    /** Traduce los errores de dominio y de acceso a códigos de estado de gRPC. */
    static StatusRuntimeException aEstado(RuntimeException e) {
        if (e instanceof StatusRuntimeException estado) {
            return estado;
        }
        if (e instanceof ResponseStatusException rse) {
            int http = rse.getStatusCode().value();
            Status estado = http == 401 ? Status.UNAUTHENTICATED
                    : http == 403 ? Status.PERMISSION_DENIED
                    : http == 404 ? Status.NOT_FOUND
                    : Status.INTERNAL;
            return estado.withDescription(rse.getReason()).asRuntimeException();
        }
        if (e instanceof IllegalArgumentException) {
            return Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException();
        }
        // Un error inesperado se registra completo acá y al cliente solo se le dice que falló.
        log.error("Error inesperado en una llamada gRPC", e);
        return Status.INTERNAL.withDescription("Error interno del servicio de notificaciones.").asRuntimeException();
    }
}
