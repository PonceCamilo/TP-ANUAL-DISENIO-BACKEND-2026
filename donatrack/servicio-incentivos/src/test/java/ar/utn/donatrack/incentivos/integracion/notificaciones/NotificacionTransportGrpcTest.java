package ar.utn.donatrack.incentivos.integracion.notificaciones;

import ar.utn.donatrack.notificaciones.grpc.generado.*;
import io.grpc.*;
import io.grpc.stub.StreamObserver;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class NotificacionTransportGrpcTest {
    private Server servidor;
    private ManagedChannel canal;
    private final SimpleMeterRegistry metricas = new SimpleMeterRegistry();
    private final AtomicReference<String> claveRecibida = new AtomicReference<>();
    private final AtomicReference<EnviarRequest> solicitudRecibida = new AtomicReference<>();

    private NotificacionTransportGrpc cliente(EstadoEnvio estado, boolean responder) throws Exception {
        var servicio = new ServicioNotificacionesGrpc.ServicioNotificacionesImplBase() {
            @Override public void enviar(EnviarRequest request, StreamObserver<EnviarResponse> salida) {
                solicitudRecibida.set(request);
                if (responder) {
                    salida.onNext(EnviarResponse.newBuilder().setId("prueba").setEstado(estado).build());
                    salida.onCompleted();
                }
            }
        };
        ServerInterceptor credenciales = new ServerInterceptor() {
            @Override public <Q,R> ServerCall.Listener<Q> interceptCall(ServerCall<Q,R> call, Metadata headers, ServerCallHandler<Q,R> next) {
                claveRecibida.set(headers.get(Metadata.Key.of("x-donatrack-servicio",Metadata.ASCII_STRING_MARSHALLER)));
                return next.startCall(call,headers);
            }
        };
        servidor = ServerBuilder.forPort(0).addService(ServerInterceptors.intercept(servicio,credenciales)).build().start();
        canal = ManagedChannelBuilder.forAddress("127.0.0.1",servidor.getPort()).usePlaintext().build();
        return new NotificacionTransportGrpc(canal,"clave-compartida-de-pruebas",1,metricas,ObservationRegistry.NOOP,
                Tracer.NOOP,mock(Propagator.class));
    }
    @AfterEach void cerrar() throws Exception {
        if (canal != null) canal.shutdownNow().awaitTermination(3,TimeUnit.SECONDS);
        if (servidor != null) servidor.shutdownNow().awaitTermination(3,TimeUnit.SECONDS);
    }
    @Test void enviaContratoYClaveDelServidorExistente() throws Exception {
        var cliente = cliente(EstadoEnvio.ESTADO_ENVIADA,true);
        cliente.enviar(new SolicitudNotificacionMensaje("persona@example.test","Mision cumplida","EMAIL","MISION_CUMPLIDA"));
        assertThat(claveRecibida.get()).isEqualTo("clave-compartida-de-pruebas");
        assertThat(solicitudRecibida.get().getEvento()).isEqualTo("MISION_CUMPLIDA");
        assertThat(metricas.get("incentivos.notificaciones").tag("resultado","enviada").counter().count()).isEqualTo(1);
    }
    @Test void registraUnaRespuestaFallida() throws Exception {
        var cliente = cliente(EstadoEnvio.ESTADO_FALLIDA,true);
        cliente.enviar(new SolicitudNotificacionMensaje("persona@example.test","mensaje","EMAIL",null));
        assertThat(metricas.get("incentivos.notificaciones").tag("resultado","fallida").counter().count()).isEqualTo(1);
    }
    @Test void aplicaDeadlineYNoInterrumpeElFlujoDeIncentivos() throws Exception {
        var cliente = cliente(EstadoEnvio.ESTADO_ENVIADA,false);
        assertThatCode(() -> cliente.enviar(new SolicitudNotificacionMensaje("persona@example.test","mensaje","EMAIL",null)))
                .doesNotThrowAnyException();
        assertThat(metricas.get("incentivos.notificaciones").tag("resultado","error").counter().count()).isEqualTo(1);
    }
}
