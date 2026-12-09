package ar.utn.donatrack.donaciones.observabilidad;

import ar.utn.donatrack.donaciones.interfaces.repositories.RepositorioDonaciones;
import ar.utn.donatrack.donaciones.models.donacion.estado.EstadosDonacion;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Cuántas donaciones hay en cada estado (donatrack_donaciones{estado="..."}). Un
 * estado sin donaciones vale 0, así la serie existe desde el arranque.
 */
@Component
public class MetricasDeDonaciones implements MeterBinder {

    public static final String NOMBRE = "donatrack.donaciones";

    private static final Duration PERIODO = Duration.ofSeconds(30);
    private static final List<String> ESTADOS = List.of(
            EstadosDonacion.EN_DEPOSITO, EstadosDonacion.ASIGNACION_REALIZADA, EstadosDonacion.LISTA_PARA_ENTREGAR,
            EstadosDonacion.EN_TRASLADO, EstadosDonacion.ENTREGADA, EstadosDonacion.ENTREGA_FALLIDA,
            EstadosDonacion.VENCIDA);

    private final LecturaPeriodica<Map<String, Long>> porEstado;

    public MetricasDeDonaciones(RepositorioDonaciones donaciones) {
        this.porEstado = new LecturaPeriodica<>(PERIODO, donaciones::contarPorEstado);
    }

    @Override
    public void bindTo(MeterRegistry registro) {
        for (String estado : ESTADOS) {
            Gauge.builder(NOMBRE, porEstado, lectura -> cantidad(lectura, estado))
                    .tag("estado", estado)
                    .description("Donaciones en cada estado")
                    .register(registro);
        }
    }

    private static double cantidad(LecturaPeriodica<Map<String, Long>> lectura, String estado) {
        return lectura.valor().map(conteo -> conteo.getOrDefault(estado, 0L).doubleValue()).orElse(Double.NaN);
    }
}
