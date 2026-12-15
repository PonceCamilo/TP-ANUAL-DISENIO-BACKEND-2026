package ar.utn.donatrack.notificaciones.limite;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Entrega 7 · Rate limiting: los dos limitadores del servicio (lectura y envío),
 * compartidos por el filtro HTTP y el interceptor gRPC para que haya una sola política
 * y una sola métrica, sin importar por qué protocolo llegó el pedido.
 */
@Component
public class LimitesDeSolicitudes {

    /** Qué se está pidiendo: leer es barato, enviar dispara un proveedor externo. */
    public enum Categoria { LECTURA, ENVIO }

    private final LimiteProperties propiedades;
    private final LimitadorDeSolicitudes lectura;
    private final LimitadorDeSolicitudes envio;
    private final MeterRegistry metricas;

    public LimitesDeSolicitudes(LimiteProperties propiedades, MeterRegistry metricas) {
        this.propiedades = propiedades;
        this.metricas = metricas;
        this.lectura = new LimitadorDeSolicitudes(propiedades.getLectura().getCapacidad(),
                propiedades.getLectura().getReposicionPorMinuto(), propiedades.getMaximoClaves());
        this.envio = new LimitadorDeSolicitudes(propiedades.getEnvio().getCapacidad(),
                propiedades.getEnvio().getReposicionPorMinuto(), propiedades.getMaximoClaves());
    }

    public boolean habilitado() {
        return propiedades.isHabilitado();
    }

    /** Pide paso para ese cliente; si se rechaza, lo cuenta (protocolo: "http" o "grpc"). */
    public LimitadorDeSolicitudes.Resultado intentar(Categoria categoria, String cliente, String protocolo) {
        LimitadorDeSolicitudes.Resultado resultado =
                (categoria == Categoria.ENVIO ? envio : lectura).intentar(cliente);
        if (!resultado.permitido()) {
            Counter.builder("notificaciones.limite.rechazadas")
                    .description("Solicitudes rechazadas por superar el límite de tráfico")
                    .tag("protocolo", protocolo)
                    .tag("categoria", categoria.name().toLowerCase())
                    .register(metricas)
                    .increment();
        }
        return resultado;
    }
}
