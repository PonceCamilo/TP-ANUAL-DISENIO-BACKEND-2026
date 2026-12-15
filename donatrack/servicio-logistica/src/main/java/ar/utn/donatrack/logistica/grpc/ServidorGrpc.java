package ar.utn.donatrack.logistica.grpc;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerInterceptors;
import io.grpc.health.v1.HealthCheckResponse;
import io.grpc.protobuf.services.HealthStatusManager;
import io.grpc.protobuf.services.ProtoReflectionService;
import io.micrometer.core.instrument.binder.grpc.ObservationGrpcServerInterceptor;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Entrega 7 · arranca y detiene el servidor gRPC junto con la aplicación (mismo
 * esquema que servicio-notificaciones).
 *
 * Corre en su propio puerto (9095 por defecto): gRPC habla HTTP/2 binario y no comparte
 * el puerto de Tomcat. Se integra al ciclo de vida de Spring con SmartLifecycle: arranca
 * cuando el contexto ya está listo y se detiene primero, dejando terminar las llamadas.
 *
 * Interceptores, del primero al último que ve una llamada:
 * 1. Observación de Micrometer: la llamada genera su span y continúa la traza que manda
 *    el front en la metadata (traceparent / b3). Así una traza va del navegador al front
 *    y del front a Logística aunque el último tramo no sea HTTP.
 * 2. InterceptorGrpc: token, rate limiting y métricas propias.
 *
 * Además expone dos servicios estándar de gRPC:
 * - Health (grpc.health.v1): lo usan los orquestadores y grpc_health_probe.
 * - Reflection: permite explorarlo con grpcurl o Postman sin tener el .proto a mano.
 *
 * logistica.grpc.habilitado=false lo apaga (así lo usan los tests de contexto).
 */
@Component
public class ServidorGrpc implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ServidorGrpc.class);
    private static final int MAXIMO_MENSAJE_BYTES = 16 * 1024;

    private final SeguimientoLogisticaGrpcImpl servicio;
    private final InterceptorGrpc interceptor;
    private final ObservationRegistry observaciones;
    private final boolean habilitado;
    private final int puerto;

    private Server servidor;
    private HealthStatusManager salud;

    @Autowired
    public ServidorGrpc(SeguimientoLogisticaGrpcImpl servicio, InterceptorGrpc interceptor,
                        ObjectProvider<ObservationRegistry> observaciones,
                        @Value("${logistica.grpc.habilitado:true}") boolean habilitado,
                        @Value("${logistica.grpc.puerto:9095}") int puerto) {
        this(servicio, interceptor, observaciones.getIfAvailable(() -> ObservationRegistry.NOOP), habilitado, puerto);
    }

    ServidorGrpc(SeguimientoLogisticaGrpcImpl servicio, InterceptorGrpc interceptor,
                 ObservationRegistry observaciones, boolean habilitado, int puerto) {
        this.servicio = servicio;
        this.interceptor = interceptor;
        this.observaciones = observaciones;
        this.habilitado = habilitado;
        this.puerto = puerto;
    }

    @Override
    public synchronized void start() {
        if (!habilitado || servidor != null) {
            return;
        }
        try {
            salud = new HealthStatusManager();
            servidor = ServerBuilder.forPort(puerto)
                    // ServerInterceptors aplica el ÚLTIMO de la lista primero: la observación
                    // envuelve todo, incluidas las llamadas que el interceptor rechaza.
                    // El health check y la reflexión no gastan fichas ni ensucian las métricas.
                    .addService(ServerInterceptors.intercept(servicio, interceptor,
                            new ObservationGrpcServerInterceptor(observaciones)))
                    .addService(salud.getHealthService())
                    .addService(ProtoReflectionService.newInstance())
                    // El único pedido es un id de ruta: no hace falta aceptar mensajes grandes.
                    .maxInboundMessageSize(MAXIMO_MENSAJE_BYTES)
                    // Cierra conexiones que quedaron colgadas (el cliente desapareció sin avisar).
                    .keepAliveTime(60, TimeUnit.SECONDS)
                    .keepAliveTimeout(20, TimeUnit.SECONDS)
                    .build()
                    .start();
            salud.setStatus("", HealthCheckResponse.ServingStatus.SERVING);
            log.info("Servidor gRPC de logística escuchando en el puerto {}", servidor.getPort());
        } catch (IOException e) {
            // Si el puerto está ocupado la API REST sigue funcionando (el mapa vuelve a
            // consultar cada 15 segundos): se avisa fuerte, no se aborta.
            servidor = null;
            log.error("No se pudo iniciar el servidor gRPC en el puerto {}: {}", puerto, e.getMessage());
        }
    }

    @Override
    public synchronized void stop() {
        if (servidor == null) {
            return;
        }
        salud.enterTerminalState();
        servidor.shutdown();
        try {
            if (!servidor.awaitTermination(10, TimeUnit.SECONDS)) {
                servidor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            servidor.shutdownNow();
        }
        log.info("Servidor gRPC de logística detenido");
        servidor = null;
    }

    @Override
    public synchronized boolean isRunning() {
        return servidor != null && !servidor.isShutdown();
    }

    /** Puerto en el que quedó escuchando (útil cuando se configuró 0 = uno libre). */
    public synchronized int puertoActual() {
        return servidor == null ? -1 : servidor.getPort();
    }

    /** Se inicia tarde y se detiene temprano: depende de que todo lo demás ya esté listo. */
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 100;
    }
}
