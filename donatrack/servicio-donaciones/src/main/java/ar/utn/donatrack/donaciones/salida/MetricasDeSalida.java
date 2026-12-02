package ar.utn.donatrack.donaciones.salida;

import ar.utn.donatrack.donaciones.observabilidad.LecturaPeriodica;
import ar.utn.donatrack.donaciones.repositories.jpa.MensajeSalienteJpaRepository;
import ar.utn.donatrack.donaciones.util.FechaHoraArgentina;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Estado de la bandeja de salida, por destino (Entrega 7):
 *  - donatrack_salida_mensajes{estado="PENDIENTE"|"FALLIDO"}: cuántos avisos esperan
 *    y cuántos agotaron los reintentos;
 *  - donatrack_salida_espera_seconds: hace cuánto espera el pendiente más viejo. Una
 *    espera que crece indica que ese destino no está recibiendo avisos, aunque sean
 *    pocos.
 */
@Component
public class MetricasDeSalida implements MeterBinder {

    public static final String MENSAJES = "donatrack.salida.mensajes";
    public static final String ESPERA = "donatrack.salida.espera";

    private static final Duration PERIODO = Duration.ofSeconds(15);
    private static final List<String> DESTINOS = List.of(
            Destinos.NOTIFICACION, Destinos.INCENTIVOS_DONACION_REGISTRADA,
            Destinos.INCENTIVOS_DONACION_EXITOSA, Destinos.AUTENTICACION_CUENTAS_IMPORTADAS);

    private final LecturaPeriodica<List<ResumenDeSalida>> resumen;

    public MetricasDeSalida(MensajeSalienteJpaRepository mensajes) {
        this.resumen = new LecturaPeriodica<>(PERIODO, () -> mensajes.resumirSinEnviar(EstadoMensaje.ENVIADO));
    }

    @Override
    public void bindTo(MeterRegistry registro) {
        for (String destino : DESTINOS) {
            for (EstadoMensaje estado : List.of(EstadoMensaje.PENDIENTE, EstadoMensaje.FALLIDO)) {
                Gauge.builder(MENSAJES, resumen, lectura -> cantidad(lectura, destino, estado))
                        .tag("destino", destino)
                        .tag("estado", estado.name())
                        .description("Avisos sin enviar en la bandeja de salida")
                        .register(registro);
            }
            Gauge.builder(ESPERA, resumen, lectura -> espera(lectura, destino))
                    .tag("destino", destino)
                    .baseUnit("seconds")
                    .description("Hace cuánto espera el aviso pendiente más viejo")
                    .register(registro);
        }
    }

    private static double cantidad(LecturaPeriodica<List<ResumenDeSalida>> lectura, String destino, EstadoMensaje estado) {
        return lectura.valor()
                .map(filas -> buscar(filas, destino, estado).map(fila -> (double) fila.cantidad()).orElse(0.0))
                .orElse(Double.NaN);
    }

    private static double espera(LecturaPeriodica<List<ResumenDeSalida>> lectura, String destino) {
        return lectura.valor()
                .map(filas -> buscar(filas, destino, EstadoMensaje.PENDIENTE)
                        .map(fila -> Duration.between(fila.masViejo(), FechaHoraArgentina.ahora()).toMillis() / 1000.0)
                        .orElse(0.0))
                .orElse(Double.NaN);
    }

    private static Optional<ResumenDeSalida> buscar(List<ResumenDeSalida> filas, String destino, EstadoMensaje estado) {
        return filas.stream().filter(fila -> fila.destino().equals(destino) && fila.estado() == estado).findFirst();
    }
}
