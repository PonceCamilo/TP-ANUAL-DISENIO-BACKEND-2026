package ar.utn.donatrack.donaciones.salida;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Une el envío de un aviso con la traza del pedido que lo originó (Entrega 7).
 *
 * Sin esto la traza se cortaba en la bandeja de salida: el pedido que registra una
 * donación termina al guardar el aviso, y el relay lo envía segundos después, en
 * otro hilo y sin traza. En Zipkin quedaban dos trazas sueltas, y la llamada a
 * Incentivos o Notificaciones no aparecía junto al pedido que la provocó.
 *
 * Ahora, al encolar, se guarda con el aviso la traza en curso en el formato W3C
 * (traceparent, el mismo que viaja entre servicios). Al enviarlo, el relay abre un
 * tramo hijo de esa traza y la llamada HTTP o el mensaje a RabbitMQ salen dentro de
 * él, así que el otro servicio también la continúa. El tramo empieza más tarde que
 * el pedido: muestra cuánto esperó el aviso en la bandeja.
 *
 * Sin trazas configuradas (Tracer.NOOP) no guarda nada y envía igual.
 */
@Component
public class TrazaDeSalida {

    private static final Pattern TRACEPARENT =
            Pattern.compile("00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})");
    private static final String CEROS = "0".repeat(16);

    private final Tracer tracer;

    @Autowired
    public TrazaDeSalida(ObjectProvider<Tracer> tracer) {
        this(tracer.getIfAvailable(() -> Tracer.NOOP));
    }

    TrazaDeSalida(Tracer tracer) {
        this.tracer = tracer;
    }

    /** Para quien envía sin trazas (los tests del relay). */
    public static TrazaDeSalida sinTrazas() {
        return new TrazaDeSalida(Tracer.NOOP);
    }

    /** La traza en curso como traceparent de W3C, o null si no hay ninguna. */
    public String actual() {
        Span span = tracer.currentSpan();
        if (span == null || span.context() == null || span.context().traceId().isBlank()) {
            return null;
        }
        TraceContext contexto = span.context();
        // Un traceId de 64 bits se completa a 128 con ceros, como pide el formato.
        String traceId = contexto.traceId().length() == 16 ? CEROS + contexto.traceId() : contexto.traceId();
        String marcas = Boolean.TRUE.equals(contexto.sampled()) ? "01" : "00";
        return "00-" + traceId + "-" + contexto.spanId() + "-" + marcas;
    }

    /**
     * Hace el envío dentro de un tramo hijo de la traza guardada. Sin traza, o con
     * una que no tiene la forma esperada, envía igual, sin tramo.
     */
    public void enviarDentroDe(String traceparent, String destino, Envio envio) throws Exception {
        Matcher partes = traceparent == null ? null : TRACEPARENT.matcher(traceparent);
        if (partes == null || !partes.matches()) {
            envio.ejecutar();
            return;
        }
        TraceContext padre = tracer.traceContextBuilder()
                .traceId(partes.group(1))
                .spanId(partes.group(2))
                .sampled((Integer.parseInt(partes.group(3), 16) & 1) == 1)
                .build();
        Span span = tracer.spanBuilder()
                .setParent(padre)
                .name("salida " + destino.toLowerCase(Locale.ROOT))
                .tag("destino", destino)
                .start();
        try (Tracer.SpanInScope alcance = tracer.withSpan(span)) {
            envio.ejecutar();
        } catch (Exception e) {
            span.error(e);
            throw e;
        } finally {
            span.end();
        }
    }

    /** El envío de un aviso: puede fallar, y el relay lo reintenta. */
    @FunctionalInterface
    public interface Envio {
        void ejecutar() throws Exception;
    }
}
