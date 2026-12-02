package ar.utn.donatrack.logistica.limite;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * Entrega 7 · Rate limiting: un limitador por categoría, compartido por el filtro HTTP
 * y el interceptor gRPC. Así hay una sola política y una sola métrica
 * (logistica_limite_rechazadas_total{protocolo,categoria}), llegue el pedido por donde llegue.
 */
@Component
public class LimitesDeSolicitudes {

    /** Qué se está pidiendo (ver LimiteProperties). */
    public enum Categoria { LECTURA, ESCRITURA, UBICACION, SERVICIO, ANONIMO }

    private final LimiteProperties propiedades;
    private final MeterRegistry metricas;
    private final Map<Categoria, LimitadorDeSolicitudes> limitadores = new EnumMap<>(Categoria.class);

    public LimitesDeSolicitudes(LimiteProperties propiedades, MeterRegistry metricas) {
        this.propiedades = propiedades;
        this.metricas = metricas;
        limitadores.put(Categoria.LECTURA, crear(propiedades.getLectura()));
        limitadores.put(Categoria.ESCRITURA, crear(propiedades.getEscritura()));
        limitadores.put(Categoria.UBICACION, crear(propiedades.getUbicacion()));
        limitadores.put(Categoria.SERVICIO, crear(propiedades.getServicio()));
        limitadores.put(Categoria.ANONIMO, crear(propiedades.getAnonimo()));
    }

    private LimitadorDeSolicitudes crear(LimiteProperties.Politica politica) {
        return new LimitadorDeSolicitudes(politica.getCapacidad(), politica.getReposicionPorMinuto(),
                propiedades.getMaximoClaves());
    }

    public boolean habilitado() {
        return propiedades.isHabilitado();
    }

    /** Pide paso para ese cliente; si se rechaza, lo cuenta (protocolo: "http" o "grpc"). */
    public LimitadorDeSolicitudes.Resultado intentar(Categoria categoria, String cliente, String protocolo) {
        LimitadorDeSolicitudes.Resultado resultado = limitadores.get(categoria).intentar(cliente);
        if (!resultado.permitido()) {
            Counter.builder("logistica.limite.rechazadas")
                    .description("Solicitudes rechazadas por superar el límite de tráfico")
                    .tag("protocolo", protocolo)
                    .tag("categoria", categoria.name().toLowerCase(Locale.ROOT))
                    .register(metricas)
                    .increment();
        }
        return resultado;
    }
}
