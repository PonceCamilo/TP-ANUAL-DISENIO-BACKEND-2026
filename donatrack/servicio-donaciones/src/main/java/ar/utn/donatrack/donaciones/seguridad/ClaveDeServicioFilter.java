package ar.utn.donatrack.donaciones.seguridad;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Autentica al broker de logística por la clave entre servicios (Entrega 7): si
 * X-DonaTrack-Servicio trae la clave configurada, el pedido recibe el rol
 * SERVICIO. Mira solo /logistica/eventos, para que la clave no sirva para
 * ninguna otra ruta.
 *
 * Una clave equivocada no corta el pedido: sigue sin autenticar y termina en 401.
 */
public class ClaveDeServicioFilter extends OncePerRequestFilter {

    public static final String ENCABEZADO = "X-DonaTrack-Servicio";
    public static final String RUTA = "/logistica/eventos/";
    static final int LARGO_MINIMO = 32;

    private static final Logger log = LoggerFactory.getLogger(ClaveDeServicioFilter.class);

    private final byte[] clave;

    public ClaveDeServicioFilter(String clave) {
        if (clave.isBlank()) {
            log.warn("Sin donaciones.seguridad.clave-eventos: {} acepta avisos sin autenticar.", RUTA);
        } else if (clave.length() < LARGO_MINIMO) {
            throw new IllegalStateException(
                    "donaciones.seguridad.clave-eventos tiene menos de " + LARGO_MINIMO + " caracteres.");
        }
        this.clave = clave.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest pedido) {
        return clave.length == 0 || !pedido.getRequestURI().startsWith(pedido.getContextPath() + RUTA);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest pedido, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String recibida = pedido.getHeader(ENCABEZADO);
        if (recibida != null && MessageDigest.isEqual(clave, recibida.getBytes(StandardCharsets.UTF_8))) {
            SecurityContext contexto = SecurityContextHolder.createEmptyContext();
            contexto.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    "servicio", null, List.of(new SimpleGrantedAuthority("ROLE_" + Roles.SERVICIO))));
            SecurityContextHolder.setContext(contexto);
        }
        cadena.doFilter(pedido, respuesta);
    }
}
