package ar.utn.donatrack.notificaciones.limite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/**
 * Entrega 7 · Rate limiting para la API REST.
 *
 * Se ubica casi al principio de la cadena de filtros (justo después del de
 * observabilidad), así que una solicitud rechazada cuesta casi nada: no llega al
 * controlador, ni a la base, ni a un proveedor. Y como pasa DESPUÉS del filtro de
 * observabilidad, los rechazos igual aparecen en las métricas HTTP (código 429) y en
 * las trazas.
 *
 * Se limita por IP de origen (la de la conexión, no un header: X-Forwarded-For lo puede
 * escribir cualquiera y permitiría esquivar el límite). Detrás de un proxy hay que
 * habilitar forward-headers-strategy para que esa IP sea la real.
 *
 * Responde 429 con Retry-After y el mismo formato de error que el resto de la API. En
 * toda respuesta informa X-RateLimit-Limit y X-RateLimit-Remaining, para que un cliente
 * bien hecho se regule solo. Los endpoints de Actuator no pasan por acá: están en otro
 * puerto, que no se publica fuera de la red de Docker.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class FiltroLimiteSolicitudes extends OncePerRequestFilter {

    private final LimitesDeSolicitudes limites;

    public FiltroLimiteSolicitudes(LimitesDeSolicitudes limites) {
        this.limites = limites;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !limites.habilitado() || request.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        // POST es enviar (cuesta un proveedor externo); el resto, leer o marcar como leído.
        LimitesDeSolicitudes.Categoria categoria = HttpMethod.POST.matches(request.getMethod())
                ? LimitesDeSolicitudes.Categoria.ENVIO
                : LimitesDeSolicitudes.Categoria.LECTURA;

        LimitadorDeSolicitudes.Resultado resultado =
                limites.intentar(categoria, request.getRemoteAddr(), "http");

        respuesta.setHeader("X-RateLimit-Limit", String.valueOf(resultado.limite()));
        respuesta.setHeader("X-RateLimit-Remaining", String.valueOf(resultado.restantes()));

        if (resultado.permitido()) {
            cadena.doFilter(request, respuesta);
            return;
        }

        respuesta.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        respuesta.setHeader("Retry-After", String.valueOf(resultado.segundosParaReintentar()));
        respuesta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        // Mismo formato que GlobalExceptionHandler: timestamp, status, error, message.
        respuesta.getWriter().write("{\"timestamp\":\"" + LocalDateTime.now()
                + "\",\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Superaste el límite de solicitudes. "
                + "Reintentá en " + resultado.segundosParaReintentar() + " segundos.\"}");
    }
}
