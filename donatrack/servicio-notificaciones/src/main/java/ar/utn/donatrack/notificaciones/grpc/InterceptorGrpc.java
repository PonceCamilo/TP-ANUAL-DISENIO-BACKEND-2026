package ar.utn.donatrack.notificaciones.grpc;

import ar.utn.donatrack.notificaciones.limite.LimitadorDeSolicitudes;
import ar.utn.donatrack.notificaciones.limite.LimitesDeSolicitudes;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.ForwardingServerCall;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.concurrent.TimeUnit;

/**
 * Entrega 7 · lo que en REST hacen el filtro de límite, el de observabilidad y los
 * headers, en gRPC lo hace un interceptor: una sola pieza que se ejecuta antes del servicio.
 *
 * 1. Rate limiting: la misma política que la API REST (LimitesDeSolicitudes), con
 *    RESOURCE_EXHAUSTED en lugar de 429.
 * 2. Credenciales: copia la metadata de la llamada (authorization, x-donatrack-servicio,
 *    x-donatrack-frontend) a un Context, para que el servicio la lea y aplique las reglas
 *    de ControlDeAcceso sin conocer el transporte.
 * 3. Métricas: notificaciones_grpc_llamadas_total{metodo,estado} y duración por método.
 */
@Component
public class InterceptorGrpc implements ServerInterceptor {

    /** Lo que mandó quien llama, en la metadata de la llamada (los "headers" de gRPC). */
    public record Credenciales(String authorization, String servicio, String frontend) {}

    public static final Context.Key<Credenciales> CREDENCIALES = Context.key("donatrack-credenciales");

    private static final Metadata.Key<String> AUTORIZACION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> SERVICIO =
            Metadata.Key.of("x-donatrack-servicio", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> FRONTEND =
            Metadata.Key.of("x-donatrack-frontend", Metadata.ASCII_STRING_MARSHALLER);

    private final LimitesDeSolicitudes limites;
    private final MeterRegistry metricas;

    public InterceptorGrpc(LimitesDeSolicitudes limites, MeterRegistry metricas) {
        this.limites = limites;
        this.metricas = metricas;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> llamada, Metadata cabeceras,
                                                       ServerCallHandler<Q, R> siguiente) {
        String metodo = llamada.getMethodDescriptor().getBareMethodName();
        long inicio = System.nanoTime();

        if (limites.habilitado()) {
            LimitesDeSolicitudes.Categoria categoria = "Enviar".equals(metodo)
                    ? LimitesDeSolicitudes.Categoria.ENVIO : LimitesDeSolicitudes.Categoria.LECTURA;
            LimitadorDeSolicitudes.Resultado resultado =
                    limites.intentar(categoria, "grpc:" + origen(llamada), "grpc");
            if (!resultado.permitido()) {
                registrar(metodo, Status.Code.RESOURCE_EXHAUSTED, inicio);
                llamada.close(Status.RESOURCE_EXHAUSTED.withDescription("Superaste el límite de solicitudes. Reintentá en "
                        + resultado.segundosParaReintentar() + " segundos."), new Metadata());
                return new ServerCall.Listener<Q>() {
                };
            }
        }

        Credenciales credenciales = new Credenciales(
                cabeceras.get(AUTORIZACION), cabeceras.get(SERVICIO), cabeceras.get(FRONTEND));

        ServerCall<Q, R> medida = new ForwardingServerCall.SimpleForwardingServerCall<Q, R>(llamada) {
            @Override
            public void close(Status estado, Metadata cola) {
                registrar(metodo, estado.getCode(), inicio);
                super.close(estado, cola);
            }
        };
        return Contexts.interceptCall(Context.current().withValue(CREDENCIALES, credenciales),
                medida, cabeceras, siguiente);
    }

    private void registrar(String metodo, Status.Code codigo, long inicioNanos) {
        Counter.builder("notificaciones.grpc.llamadas")
                .description("Llamadas gRPC por método y código de estado")
                .tag("metodo", metodo)
                .tag("estado", codigo.name())
                .register(metricas)
                .increment();
        Timer.builder("notificaciones.grpc.duracion")
                .description("Duración de las llamadas gRPC (en Suscribir, lo que dura el flujo)")
                .tag("metodo", metodo)
                .publishPercentileHistogram()
                .register(metricas)
                .record(System.nanoTime() - inicioNanos, TimeUnit.NANOSECONDS);
    }

    /** IP de la conexión (no un header, que cualquiera puede escribir). */
    private static String origen(ServerCall<?, ?> llamada) {
        SocketAddress direccion = llamada.getAttributes().get(Grpc.TRANSPORT_ATTR_REMOTE_ADDR);
        if (direccion instanceof InetSocketAddress ip && ip.getAddress() != null) {
            return ip.getAddress().getHostAddress();
        }
        return String.valueOf(direccion);
    }
}
