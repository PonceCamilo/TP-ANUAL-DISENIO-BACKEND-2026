package ar.utn.donatrack.incentivos.limite;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.Map;

@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class FiltroLimiteSolicitudes extends OncePerRequestFilter implements Ordered {
    @Override public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 10; }
    private final LimiteProperties propiedades;
    private final Map<String, LimitadorDeSolicitudes> limites;
    private final MeterRegistry metricas;
    private final ObjectMapper json;

    public FiltroLimiteSolicitudes(LimiteProperties propiedades, MeterRegistry metricas, ObjectMapper json) {
        this.propiedades = propiedades;
        this.metricas = metricas;
        this.json = json;
        limites = Map.of("lectura", crear(propiedades.getLectura()), "escritura", crear(propiedades.getEscritura()),
                "integracion", crear(propiedades.getIntegracion()));
    }

    private LimitadorDeSolicitudes crear(LimiteProperties.Politica politica) {
        return new LimitadorDeSolicitudes(politica.getCapacidad(), politica.getReposicionPorMinuto(), propiedades.getMaximoClaves());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        return !propiedades.isHabilitado() || !ruta.startsWith("/api/incentivos/") || "OPTIONS".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        boolean integracion = "POST".equals(request.getMethod()) && (ruta.equals("/api/incentivos/donantes/donacion") || ruta.equals("/api/incentivos/donantes/donacion-exitosa"));
        String categoria = integracion ? "integracion" : ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) ? "lectura" : "escritura";
        var resultado = limites.get(categoria).intentar(request.getRemoteAddr());
        response.setHeader("X-RateLimit-Limit", String.valueOf(resultado.limite()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(resultado.restantes()));
        if (resultado.permitido()) {
            chain.doFilter(request, response);
            return;
        }
        metricas.counter("incentivos.limite.rechazadas", "categoria", categoria).increment();
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(resultado.segundosParaReintentar()));
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getWriter(), Map.of("status", 429, "error", "Too Many Requests", "message", "Superaste el limite de solicitudes. Reintenta mas tarde."));
    }
}
