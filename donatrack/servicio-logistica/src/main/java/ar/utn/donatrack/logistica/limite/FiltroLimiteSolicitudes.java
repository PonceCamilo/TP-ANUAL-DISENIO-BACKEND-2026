package ar.utn.donatrack.logistica.limite;

import ar.utn.donatrack.logistica.seguridad.Roles;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Entrega 7 · Rate limiting de la API REST de Logística.
 *
 * La diferencia con Notificaciones es QUIÉN es el cliente. Al navegador nunca le pega
 * directo a Logística: todos los pedidos de las personas pasan por el servidor del
 * front, así que llegan desde la MISMA IP. Con un límite por IP, todos los usuarios
 * compartirían una sola cubeta y uno que abuse dejaría sin servicio al resto. Por eso:
 *
 *   con JWT                 la clave es el usuario (claim sub)
 *   con la clave del broker la clave es "servicio" (su propia cubeta y su propio límite)
 *   sin autenticar          la IP de la conexión (no un header, que cualquiera escribe)
 *
 * y la ubicación del camión se cuenta por camión, sin importar quién la mande.
 *
 * Por eso este filtro va DENTRO de la cadena de Spring Security, después de que se
 * validó el token (BearerTokenAuthenticationFilter) y antes de decidir permisos. No es
 * un @Component a propósito: Spring Boot lo registraría también como filtro de servlet,
 * se ejecutaría antes que la seguridad y vería a todos como anónimos.
 *
 * Responde 429 con Retry-After y el mismo formato de error que el resto de la API. En
 * toda respuesta informa X-RateLimit-Limit y X-RateLimit-Remaining, para que el cliente
 * se regule solo.
 */
public class FiltroLimiteSolicitudes extends OncePerRequestFilter {

    private static final Pattern UBICACION = Pattern.compile("^/api/logistica/camiones/([^/]+)/ubicacion/?$");

    private final LimitesDeSolicitudes limites;
    private final ObjectMapper json;

    public FiltroLimiteSolicitudes(LimitesDeSolicitudes limites, ObjectMapper json) {
        this.limites = limites;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest pedido) {
        return !limites.habilitado() || pedido.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest pedido, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        Clave clave = claveDe(pedido, SecurityContextHolder.getContext().getAuthentication());
        LimitadorDeSolicitudes.Resultado resultado = limites.intentar(clave.categoria(), clave.cliente(), "http");

        respuesta.setHeader("X-RateLimit-Limit", String.valueOf(resultado.limite()));
        respuesta.setHeader("X-RateLimit-Remaining", String.valueOf(resultado.restantes()));

        if (resultado.permitido()) {
            cadena.doFilter(pedido, respuesta);
            return;
        }

        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("timestamp", LocalDateTime.now().toString());
        cuerpo.put("status", HttpStatus.TOO_MANY_REQUESTS.value());
        cuerpo.put("error", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase());
        cuerpo.put("message", mensaje(resultado.segundosParaReintentar()));
        respuesta.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        respuesta.setHeader("Retry-After", String.valueOf(resultado.segundosParaReintentar()));
        respuesta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        json.writeValue(respuesta.getOutputStream(), cuerpo);
    }

    /** El mismo texto para REST y gRPC. */
    public static String mensaje(long segundos) {
        return "Superaste el límite de solicitudes. Reintentá en " + segundos
                + (segundos == 1 ? " segundo." : " segundos.");
    }

    /** A quién se le cobra la ficha y de qué cubeta. */
    record Clave(LimitesDeSolicitudes.Categoria categoria, String cliente) {}

    static Clave claveDe(HttpServletRequest pedido, Authentication autenticacion) {
        Matcher ubicacion = UBICACION.matcher(pedido.getRequestURI());
        if (HttpMethod.POST.matches(pedido.getMethod()) && ubicacion.matches() && autenticado(autenticacion)) {
            return new Clave(LimitesDeSolicitudes.Categoria.UBICACION, "camion:" + ubicacion.group(1));
        }
        if (autenticacion instanceof JwtAuthenticationToken token) {
            LimitesDeSolicitudes.Categoria categoria = HttpMethod.GET.matches(pedido.getMethod())
                    || HttpMethod.HEAD.matches(pedido.getMethod())
                    ? LimitesDeSolicitudes.Categoria.LECTURA
                    : LimitesDeSolicitudes.Categoria.ESCRITURA;
            return new Clave(categoria, "usuario:" + token.getName());
        }
        if (esServicio(autenticacion)) {
            return new Clave(LimitesDeSolicitudes.Categoria.SERVICIO, "servicio");
        }
        return new Clave(LimitesDeSolicitudes.Categoria.ANONIMO, "ip:" + pedido.getRemoteAddr());
    }

    private static boolean autenticado(Authentication autenticacion) {
        return autenticacion instanceof JwtAuthenticationToken || esServicio(autenticacion);
    }

    private static boolean esServicio(Authentication autenticacion) {
        return autenticacion != null && autenticacion.isAuthenticated() && autenticacion.getAuthorities().stream()
                .anyMatch(a -> ("ROLE_" + Roles.SERVICIO).equals(a.getAuthority()));
    }
}
