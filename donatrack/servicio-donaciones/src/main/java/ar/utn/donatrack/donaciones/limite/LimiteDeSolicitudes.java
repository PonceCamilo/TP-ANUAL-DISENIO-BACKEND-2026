package ar.utn.donatrack.donaciones.limite;

import ar.utn.donatrack.donaciones.config.DonacionesProperties;
import ar.utn.donatrack.donaciones.dtos.response.ErrorResponseDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * Límite de solicitudes (Entrega 7), en dos pasos de la cadena de seguridad:
 *
 *  1. porIp, antes de validar el token: frena una avalancha sin gastar en verificar
 *     firmas. Es holgado porque todas las personas que usan el front llegan con la
 *     IP del servidor del front: limitarlas más por IP sería darles un cupo común.
 *  2. porCuenta, después: cada cuenta tiene su cupo, según lo que cuesta el pedido
 *     (leer, escribir, importar un CSV). Los datos públicos no tienen cuenta y van
 *     por IP. La cuenta sale del token ya validado, así que no se puede inventar.
 *
 * Los avisos del broker y la salud solo pasan por el primero: perder un aviso de
 * entrega es peor que atenderlo.
 *
 * Responde 429 con Retry-After y el mismo ErrorResponseDTO que los demás errores. La
 * IP es la de la conexión y no X-Forwarded-For, que lo escribe quien llama.
 */
public class LimiteDeSolicitudes {

    public static final String RECHAZADAS = "donatrack.limite.rechazadas";

    /** Qué cupo gasta un pedido. */
    enum Politica { IP, PUBLICO, LECTURA, ESCRITURA, IMPORTACION }

    private final DonacionesProperties.Limite configuracion;
    private final ObjectMapper json;
    private final MeterRegistry metricas;
    private final Map<Politica, Cupos> cupos = new EnumMap<>(Politica.class);

    public LimiteDeSolicitudes(DonacionesProperties.Limite configuracion, ObjectMapper json, MeterRegistry metricas) {
        this.configuracion = configuracion;
        this.json = json;
        this.metricas = metricas;
        cupos.put(Politica.IP, new Cupos(configuracion.ipPorMinuto()));
        cupos.put(Politica.PUBLICO, new Cupos(configuracion.publicoPorMinuto()));
        cupos.put(Politica.LECTURA, new Cupos(configuracion.lecturaPorMinuto()));
        cupos.put(Politica.ESCRITURA, new Cupos(configuracion.escrituraPorMinuto()));
        cupos.put(Politica.IMPORTACION, new Cupos(configuracion.importacionPorMinuto()));
        for (Politica politica : Politica.values()) {
            metricas.counter(RECHAZADAS, "politica", politica.name());
        }
    }

    public Filter porIp() {
        return filtro(pedido -> Optional.of(new Cupo(Politica.IP, pedido.getRemoteAddr())));
    }

    public Filter porCuenta() {
        return filtro(LimiteDeSolicitudes::cupoDe);
    }

    private static Optional<Cupo> cupoDe(HttpServletRequest pedido) {
        String ruta = UrlPathHelper.defaultInstance.getPathWithinApplication(pedido);
        if (ruta.startsWith("/publico/")) {
            return Optional.of(new Cupo(Politica.PUBLICO, pedido.getRemoteAddr()));
        }
        Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (!(autenticacion instanceof JwtAuthenticationToken cuenta) || ruta.startsWith("/actuator")) {
            return Optional.empty();
        }
        return Optional.of(new Cupo(politicaDe(pedido.getMethod(), ruta), cuenta.getToken().getSubject()));
    }

    static Politica politicaDe(String metodo, String ruta) {
        return switch (metodo) {
            case "GET", "HEAD", "OPTIONS" -> Politica.LECTURA;
            default -> ruta.equals("/donantes/import") ? Politica.IMPORTACION : Politica.ESCRITURA;
        };
    }

    private Filter filtro(SelectorDeCupo selector) {
        return new OncePerRequestFilter() {
            @Override
            protected String getAlreadyFilteredAttributeName() {
                // Los dos filtros son de la misma clase: con el nombre por defecto, el
                // segundo creería que ya corrió.
                return LimiteDeSolicitudes.class.getName() + "." + System.identityHashCode(this);
            }

            @Override
            protected boolean shouldNotFilter(HttpServletRequest pedido) {
                return !configuracion.habilitado();
            }

            @Override
            protected void doFilterInternal(HttpServletRequest pedido, HttpServletResponse respuesta, FilterChain cadena)
                    throws ServletException, IOException {
                Optional<Cupo> cupo = selector.elegir(pedido);
                long espera = cupo.map(c -> cupos.get(c.politica()).segundosDeEspera(c.cliente())).orElse(0L);
                if (espera == 0) {
                    cadena.doFilter(pedido, respuesta);
                    return;
                }
                metricas.counter(RECHAZADAS, "politica", cupo.get().politica().name()).increment();
                rechazar(respuesta, espera);
            }
        };
    }

    private void rechazar(HttpServletResponse respuesta, long espera) throws IOException {
        respuesta.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        respuesta.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(espera));
        respuesta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        json.writeValue(respuesta.getOutputStream(), ErrorResponseDTO.de(HttpStatus.TOO_MANY_REQUESTS,
                "Hiciste demasiados pedidos seguidos. Probá de nuevo en " + segundos(espera) + "."));
    }

    static String segundos(long cantidad) {
        return cantidad == 1 ? "1 segundo" : cantidad + " segundos";
    }

    private record Cupo(Politica politica, String cliente) {
    }

    @FunctionalInterface
    private interface SelectorDeCupo {
        Optional<Cupo> elegir(HttpServletRequest pedido);
    }
}
