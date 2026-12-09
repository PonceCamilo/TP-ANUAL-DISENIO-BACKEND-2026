package ar.utn.donatrack.notificaciones.grpc;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerInterceptors;
import io.grpc.protobuf.services.HealthStatusManager;
import io.grpc.protobuf.services.ProtoReflectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Entrega 7 · arranca y detiene el servidor gRPC junto con la aplicación.
 *
 * Corre en su propio puerto (9094 por defecto): gRPC habla HTTP/2 binario y no comparte
 * el puerto de Tomcat. Se integra al ciclo de vida de Spring con SmartLifecycle: arranca
 * cuando el contexto ya está listo (para no recibir llamadas antes de tener beans) y se
 * detiene primero, dejando terminar las llamadas en curso (apagado ordenado).
 *
 * Además del servicio expone dos servicios estándar de gRPC:
 * - Health (grpc.health.v1): lo usan los orquestadores y grpc_health_probe.
 * - Reflection: permite explorarlo con grpcurl sin tener el .proto a mano.
 *
 * notificaciones.grpc.habilitado=false lo apaga (así lo usan los tests de contexto).
 */
@Component
public class ServidorGrpc implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ServidorGrpc.class);
    private static final int MAXIMO_MENSAJE_BYTES = 64 * 1024;

    private final ServicioNotificacionesGrpcImpl servicio;
    private final InterceptorGrpc interceptor;
    private final boolean habilitado;
    private final int puerto;

    private Server servidor;
    private HealthStatusManager salud;

    public ServidorGrpc(ServicioNotificacionesGrpcImpl servicio, InterceptorGrpc interceptor,
                        @Value("${notificaciones.grpc.habilitado:true}") boolean habilitado,
                        @Value("${notificaciones.grpc.puerto:9094}") int puerto) {
        this.servicio = servicio;
        this.interceptor = interceptor;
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
                    // Solo el servicio de negocio pasa por el interceptor: el health check y la
                    // reflexión no deben gastar fichas del límite ni ensuciar las métricas.
                    .addService(ServerInterceptors.intercept(servicio, interceptor))
                    .addService(salud.getHealthService())
                    .addService(ProtoReflectionService.newInstance())
                    // Un mensaje de notificación es chico (mensaje de hasta 2000 caracteres).
                    .maxInboundMessageSize(MAXIMO_MENSAJE_BYTES)
                    .build()
                    .start();
            salud.setStatus("", io.grpc.health.v1.HealthCheckResponse.ServingStatus.SERVING);
            log.info("Servidor gRPC escuchando en el puerto {}", servidor.getPort());
        } catch (IOException e) {
            // Si el puerto está ocupado el servicio REST y la cola siguen funcionando: se avisa fuerte, no se aborta.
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
        log.info("Servidor gRPC detenido");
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
