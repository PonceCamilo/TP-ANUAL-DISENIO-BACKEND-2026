package ar.utn.donatrack.brokerlogistica.limite;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/**
 * Entrega 7 · Rate limiting del broker, por IP de origen.
 *
 * Acá sí alcanza la IP: al broker no le hablan personas sino otros servicios (Donaciones
 * pide envíos; Logística y el proveedor externo mandan eventos), cada uno desde su
 * contenedor. El webhook /api/broker/eventos/externa es el más expuesto: lo llama un
 * tercero. El límite es amplio (300 por minuto por servicio): no busca frenar el uso
 * normal, sino que un proveedor desbocado o un reintento en bucle no tumbe al broker ni,
 * a través de él, a Donaciones.
 *
 * Responde 429 con Retry-After y el mismo formato de error que el resto de la API.
 * No toca /actuator (healthcheck y Prometheus).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class FiltroLimiteSolicitudes extends OncePerRequestFilter {

    private final boolean habilitado;
    private final LimitadorDeSolicitudes limitador;
    private final MeterRegistry metricas;

    public FiltroLimiteSolicitudes(@Value("${broker.limite.habilitado:true}") boolean habilitado,
                                   @Value("${broker.limite.capacidad:300}") int capacidad,
                                   @Value("${broker.limite.reposicion-por-minuto:300}") double reposicionPorMinuto,
                                   ObjectProvider<MeterRegistry> metricas) {
        this.habilitado = habilitado;
        this.limitador = new LimitadorDeSolicitudes(capacidad, reposicionPorMinuto, 10_000);
        this.metricas = metricas.getIfAvailable();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest pedido) {
        return !habilitado || !pedido.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest pedido, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        LimitadorDeSolicitudes.Resultado resultado = limitador.intentar(pedido.getRemoteAddr());
        respuesta.setHeader("X-RateLimit-Limit", String.valueOf(resultado.limite()));
        respuesta.setHeader("X-RateLimit-Remaining", String.valueOf(resultado.restantes()));

        if (resultado.permitido()) {
            cadena.doFilter(pedido, respuesta);
            return;
        }

        if (metricas != null) {
            Counter.builder("broker.limite.rechazadas")
                    .description("Solicitudes rechazadas por superar el límite de tráfico")
                    .register(metricas)
                    .increment();
        }
        respuesta.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        respuesta.setHeader("Retry-After", String.valueOf(resultado.segundosParaReintentar()));
        respuesta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        long segundos = resultado.segundosParaReintentar();
        respuesta.getWriter().write("{\"timestamp\":\"" + LocalDateTime.now()
                + "\",\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Superaste el límite de solicitudes. "
                + "Reintentá en " + segundos + (segundos == 1 ? " segundo.\"}" : " segundos.\"}"));
    }
}
