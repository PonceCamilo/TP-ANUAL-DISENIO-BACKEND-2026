package ar.utn.donatrack.logistica.grpc;

import ar.utn.donatrack.logistica.limite.FiltroLimiteSolicitudes;
import ar.utn.donatrack.logistica.limite.LimitadorDeSolicitudes;
import ar.utn.donatrack.logistica.limite.LimitesDeSolicitudes;
import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.ForwardingServerCall;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Entrega 7 · lo que en REST hacen la validación del JWT, el filtro de límite y las
 * métricas HTTP, en gRPC lo hace este interceptor, antes de llegar al servicio:
 *
 * 1. Autenticación: el JWT viaja en la metadata (authorization: Bearer ...). Se valida
 *    con el MISMO JwtDecoder que la API REST (firma, emisor, audiencia y vigencia). Sin
 *    token válido la llamada termina con UNAUTHENTICATED y no llega al servicio.
 * 2. Rate limiting: la misma cubeta de lectura que la API REST, por usuario (claim sub),
 *    con RESOURCE_EXHAUSTED en lugar de 429.
 * 3. Métricas: logistica_grpc_llamadas_total{metodo,estado} y la duración de cada llamada
 *    (en SeguirRuta, lo que estuvo abierto el flujo).
 *
 * El token validado queda en el Context de gRPC (TOKEN) para que el servicio aplique los
 * permisos de cada rol sin volver a leer la metadata.
 */
@Component
public class InterceptorGrpc implements ServerInterceptor {

    public static final Context.Key<Jwt> TOKEN = Context.key("donatrack-token");

    static final String SIN_TOKEN = "Falta el token de acceso o no es válido. Iniciá sesión de nuevo.";

    private static final Metadata.Key<String> AUTORIZACION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
    private static final String PREFIJO = "Bearer ";

    private final ObjectProvider<JwtDecoder> decodificador;
    private final LimitesDeSolicitudes limites;
    private final MeterRegistry metricas;

    public InterceptorGrpc(ObjectProvider<JwtDecoder> decodificador, LimitesDeSolicitudes limites,
                           MeterRegistry metricas) {
        this.decodificador = decodificador;
        this.limites = limites;
        this.metricas = metricas;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> llamada, Metadata cabeceras,
                                                       ServerCallHandler<Q, R> siguiente) {
        String metodo = llamada.getMethodDescriptor().getBareMethodName();
        long inicio = System.nanoTime();

        Jwt token;
        try {
            token = autenticar(cabeceras.get(AUTORIZACION));
        } catch (StatusRuntimeException e) {
            return rechazar(llamada, metodo, inicio, e.getStatus());
        }

        if (limites.habilitado()) {
            LimitadorDeSolicitudes.Resultado resultado = limites.intentar(
                    LimitesDeSolicitudes.Categoria.LECTURA, "usuario:" + token.getSubject(), "grpc");
            if (!resultado.permitido()) {
                return rechazar(llamada, metodo, inicio, Status.RESOURCE_EXHAUSTED.withDescription(
                        FiltroLimiteSolicitudes.mensaje(resultado.segundosParaReintentar())));
            }
        }

        ServerCall<Q, R> medida = new ForwardingServerCall.SimpleForwardingServerCall<>(llamada) {
            @Override
            public void close(Status estado, Metadata cola) {
                registrar(metodo, estado.getCode(), inicio);
                super.close(estado, cola);
            }
        };
        return Contexts.interceptCall(Context.current().withValue(TOKEN, token), medida, cabeceras, siguiente);
    }

    private Jwt autenticar(String autorizacion) {
        if (autorizacion == null || !autorizacion.regionMatches(true, 0, PREFIJO, 0, PREFIJO.length())) {
            throw Status.UNAUTHENTICATED.withDescription(SIN_TOKEN).asRuntimeException();
        }
        JwtDecoder decoder = decodificador.getIfAvailable();
        if (decoder == null) {
            throw Status.UNAUTHENTICATED.withDescription(SIN_TOKEN).asRuntimeException();
        }
        try {
            return decoder.decode(autorizacion.substring(PREFIJO.length()).trim());
        } catch (JwtException e) {
            throw Status.UNAUTHENTICATED.withDescription(SIN_TOKEN).asRuntimeException();
        }
    }

    private <Q, R> ServerCall.Listener<Q> rechazar(ServerCall<Q, R> llamada, String metodo, long inicio,
                                                   Status estado) {
        registrar(metodo, estado.getCode(), inicio);
        llamada.close(estado, new Metadata());
        return new ServerCall.Listener<>() {
        };
    }

    private void registrar(String metodo, Status.Code codigo, long inicioNanos) {
        Counter.builder("logistica.grpc.llamadas")
                .description("Llamadas gRPC por método y código de estado")
                .tag("metodo", metodo)
                .tag("estado", codigo.name())
                .register(metricas)
                .increment();
        Timer.builder("logistica.grpc.duracion")
                .description("Duración de las llamadas gRPC (en SeguirRuta, lo que estuvo abierto el flujo)")
                .tag("metodo", metodo)
                .register(metricas)
                .record(System.nanoTime() - inicioNanos, TimeUnit.NANOSECONDS);
    }
}
