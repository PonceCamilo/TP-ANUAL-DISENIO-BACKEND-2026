package ar.utn.donatrack.logistica.grpc;

import ar.utn.donatrack.logistica.config.SeguridadConfig;
import ar.utn.donatrack.logistica.dtos.response.RutaResponseDTO;
import ar.utn.donatrack.logistica.exceptions.AccesoDenegadoException;
import ar.utn.donatrack.logistica.exceptions.RutaNoEncontradaException;
import ar.utn.donatrack.logistica.grpc.generado.ActualizacionRuta;
import ar.utn.donatrack.logistica.grpc.generado.SeguimientoLogisticaGrpc;
import ar.utn.donatrack.logistica.grpc.generado.SeguirRutaRequest;
import ar.utn.donatrack.logistica.grpc.generado.TipoActualizacion;
import ar.utn.donatrack.logistica.interfaces.repositories.RutaRepositoryInterface;
import ar.utn.donatrack.logistica.models.planificacion.EstadoRuta;
import ar.utn.donatrack.logistica.models.planificacion.Ruta;
import ar.utn.donatrack.logistica.seguridad.ControlDeAcceso;
import ar.utn.donatrack.logistica.seguridad.Roles;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Entrega 7 · el Servicio de Logística por gRPC: el seguimiento de una ruta en vivo.
 *
 * Aplica las MISMAS reglas que GET /api/logistica/rutas/{id}: pueden seguirla la
 * administración, el chofer, la persona donante y la entidad beneficiaria, esta última
 * solo si la ruta pasa por ella (ControlDeAcceso, el mismo que usa la API REST). Lo
 * único propio de esta clase es traducir: de Ruta al mensaje protobuf y de los errores
 * de dominio a códigos de estado gRPC.
 */
@Component
public class SeguimientoLogisticaGrpcImpl extends SeguimientoLogisticaGrpc.SeguimientoLogisticaImplBase {

    private static final Logger log = LoggerFactory.getLogger(SeguimientoLogisticaGrpcImpl.class);

    private static final Set<String> PUEDEN_SEGUIR = Set.of(
            "ROLE_" + Roles.ADMINISTRADOR,
            "ROLE_" + Roles.CHOFER,
            "ROLE_" + Roles.ENTIDAD_BENEFICIARIA,
            "ROLE_" + Roles.DONANTE);

    private final RutaRepositoryInterface rutas;
    private final ControlDeAcceso acceso;
    private final ConstructorDeActualizaciones constructor;
    private final RegistroDeSeguimientos registro;

    public SeguimientoLogisticaGrpcImpl(RutaRepositoryInterface rutas, ControlDeAcceso acceso,
                                        ConstructorDeActualizaciones constructor, RegistroDeSeguimientos registro) {
        this.rutas = rutas;
        this.acceso = acceso;
        this.constructor = constructor;
        this.registro = registro;
    }

    @Override
    public void seguirRuta(SeguirRutaRequest pedido, StreamObserver<ActualizacionRuta> respuesta) {
        try {
            Jwt token = InterceptorGrpc.TOKEN.get();
            if (token == null) {
                throw Status.UNAUTHENTICATED.withDescription(InterceptorGrpc.SIN_TOKEN).asRuntimeException();
            }
            UUID rutaId = rutaId(pedido.getRutaId());
            Ruta ruta = rutas.buscarPorId(rutaId);
            if (ruta == null) {
                throw new RutaNoEncontradaException(rutaId);
            }
            autorizar(token, RutaResponseDTO.desde(ruta));

            ActualizacionRuta foto = constructor.construir(ruta, TipoActualizacion.TIPO_ESTADO_INICIAL);
            if (ruta.getEstado() == EstadoRuta.FINALIZADA) {
                // Ya no va a cambiar: se manda cómo terminó y se cierra.
                respuesta.onNext(foto);
                respuesta.onCompleted();
                return;
            }
            registro.agregar(rutaId, token.getSubject(), (ServerCallStreamObserver<ActualizacionRuta>) respuesta, foto);
            // No se llama a onCompleted: el flujo queda abierto hasta que la ruta termina,
            // el cliente cancela o vence el tiempo máximo (ver RegistroDeSeguimientos).
        } catch (RuntimeException e) {
            respuesta.onError(aEstado(e));
        }
    }

    /** Rol permitido y, si es una entidad, que la ruta pase por ella. */
    private void autorizar(Jwt token, RutaResponseDTO ruta) {
        Collection<GrantedAuthority> autoridades = SeguridadConfig.autoridadesDelToken().convert(token);
        boolean rolPermitido = autoridades != null && autoridades.stream()
                .anyMatch(a -> PUEDEN_SEGUIR.contains(a.getAuthority()));
        if (!rolPermitido) {
            throw Status.PERMISSION_DENIED.withDescription("No tenés permiso para seguir esta ruta.").asRuntimeException();
        }
        // ControlDeAcceso lee el usuario del SecurityContext, como en la API REST.
        SecurityContext anterior = SecurityContextHolder.getContext();
        SecurityContext contexto = SecurityContextHolder.createEmptyContext();
        contexto.setAuthentication(new JwtAuthenticationToken(token, autoridades));
        SecurityContextHolder.setContext(contexto);
        try {
            acceso.exigirRutaVisible(ruta);
        } finally {
            SecurityContextHolder.setContext(anterior);
        }
    }

    private static UUID rutaId(String texto) {
        try {
            return UUID.fromString(texto);
        } catch (IllegalArgumentException e) {
            throw Status.INVALID_ARGUMENT.withDescription("ruta_id no es un id de ruta válido.").asRuntimeException();
        }
    }

    /** Traduce los errores de dominio y de acceso a códigos de estado de gRPC. */
    static StatusRuntimeException aEstado(RuntimeException e) {
        if (e instanceof StatusRuntimeException estado) {
            return estado;
        }
        if (e instanceof RutaNoEncontradaException) {
            return Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException();
        }
        if (e instanceof AccesoDenegadoException) {
            return Status.PERMISSION_DENIED.withDescription(e.getMessage()).asRuntimeException();
        }
        if (e instanceof IllegalArgumentException) {
            return Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException();
        }
        // Un error inesperado se registra completo acá y al cliente solo se le dice que falló.
        log.error("Error inesperado en una llamada gRPC", e);
        return Status.INTERNAL.withDescription("Error interno del servicio de logística.").asRuntimeException();
    }
}
