package ar.utn.donatrack.incentivos.integracion.notificaciones;

import ar.utn.donatrack.notificaciones.grpc.generado.EnviarRequest;
import ar.utn.donatrack.notificaciones.grpc.generado.EstadoEnvio;
import ar.utn.donatrack.notificaciones.grpc.generado.ServicioNotificacionesGrpc;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name = "notificaciones.transporte", havingValue = "grpc")
public class NotificacionTransportGrpc implements NotificacionTransport {
    private static final Logger log = LoggerFactory.getLogger(NotificacionTransportGrpc.class);
    private final ManagedChannel canal;
    private final String clave;
    private final long timeout;
    private final MeterRegistry metricas;
    private final ObservationRegistry observaciones;
    private final Tracer tracer;
    private final Propagator propagador;

    public NotificacionTransportGrpc(ManagedChannel canal,
            @Value("${servicios.clave-servicios:}") String clave,
            @Value("${notificaciones.grpc.timeout-segundos:5}") long timeout,
            MeterRegistry metricas, ObservationRegistry observaciones, Tracer tracer, Propagator propagador) {
        if (timeout < 1) throw new IllegalArgumentException("El timeout gRPC debe ser positivo");
        this.canal = canal;
        this.clave = clave;
        this.timeout = timeout;
        this.metricas = metricas;
        this.observaciones = observaciones;
        this.tracer = tracer;
        this.propagador = propagador;
    }

    @Override
    public void enviar(SolicitudNotificacionMensaje solicitud) {
        Observation observacion = Observation.createNotStarted("incentivos.notificaciones.grpc", observaciones).lowCardinalityKeyValue("rpc.method", "Enviar").start();
        
        String resultado = "error";
        try (Observation.Scope scope = observacion.openScope()) {
            Metadata cabeceras = new Metadata();
            cabeceras.put(Metadata.Key.of("x-donatrack-servicio", Metadata.ASCII_STRING_MARSHALLER), clave);
            if (tracer.currentSpan() != null) {
                propagador.inject(tracer.currentSpan().context(), cabeceras,
                        (metadata, nombre, valor) -> metadata.put(Metadata.Key.of(nombre, Metadata.ASCII_STRING_MARSHALLER), valor));
            }

            var stub = ServicioNotificacionesGrpc.newBlockingStub(canal)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(cabeceras))
                    .withDeadlineAfter(timeout, TimeUnit.SECONDS);

            var respuesta = stub.enviar(EnviarRequest.newBuilder()
                    .setDestinatario(solicitud.destinatario()).setMensaje(solicitud.mensaje())
                    .setMedio(solicitud.medio()).setEvento(solicitud.evento() == null ? "" : solicitud.evento()).build());

            resultado = respuesta.getEstado() == EstadoEnvio.ESTADO_ENVIADA ? "enviada" : "fallida";

            if (!"enviada".equals(resultado)) {
                observacion.error(new IllegalStateException("Notificaciones devolvio un envio no exitoso"));
            }

            log.info("Solicitud a Notificaciones completada: transporte=grpc resultado={}", resultado);

        } catch (StatusRuntimeException error) {
            observacion.error(error);
            log.warn("No se pudo contactar Notificaciones: transporte=grpc estado={}", error.getStatus().getCode());
            
        } finally {
            try {
                metricas.counter("incentivos.notificaciones", "transporte", "grpc", "resultado", resultado).increment();
            } catch (RuntimeException error) {
                log.warn("No se pudo registrar la metrica del cliente gRPC");
            } finally {
                observacion.stop();
            }
        }
    }

    @Override public String nombre() { return "gRPC (sincronico)"; }
}
