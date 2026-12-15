package ar.utn.donatrack.logistica.grpc;

import ar.utn.donatrack.logistica.eventos.EntregaEvento;
import ar.utn.donatrack.logistica.eventos.UbicacionRegistrada;
import ar.utn.donatrack.logistica.grpc.generado.ActualizacionRuta;
import ar.utn.donatrack.logistica.grpc.generado.TipoActualizacion;
import ar.utn.donatrack.logistica.interfaces.repositories.RutaRepositoryInterface;
import ar.utn.donatrack.logistica.models.planificacion.EstadoRuta;
import ar.utn.donatrack.logistica.models.planificacion.Ruta;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Entrega 7 · el "tiempo real": quién está siguiendo cada ruta y qué hay que empujarle.
 *
 * Cada flujo de SeguirRuta queda registrado con su ruta. Cuando algo cambia en Logística
 * llega un evento (la ubicación que informó el chofer, el inicio de la ruta, una entrega
 * confirmada o no recibida); este registro lee la ruta UNA vez, arma el mensaje y lo
 * manda por todos los flujos de esa ruta. El cliente no pregunta: se entera.
 *
 * Los eventos se reciben con @TransactionalEventListener, o sea recién cuando la
 * transacción de Mongo se confirmó: nunca se empuja un cambio que después se revierte,
 * y al leer la ruta ya se ve todo (por ejemplo, que la última entrega la dio por terminada).
 *
 * Decisiones:
 * - Límites: {@code flujos-por-usuario} abiertos a la vez por persona y
 *   {@code flujos-maximos} en total. Cada flujo ocupa memoria y una conexión: sin tope,
 *   alguien podría abrir miles. Pasado el límite, RESOURCE_EXHAUSTED.
 * - Un flujo vive como máximo {@code duracion-maxima-flujo-minutos} (55, menos que la
 *   hora del JWT): el token se verificó al abrirlo y no puede seguir dando acceso
 *   después de vencido. El cliente se reconecta y se vuelve a autenticar.
 * - Cuando la ruta termina se manda el último estado y se cierran sus flujos.
 * - Un cliente lento no frena al resto ni acumula memoria: si su canal no está listo,
 *   ese mensaje se descarta para él (logistica_grpc_descartadas_total). Como cada mensaje
 *   trae el estado completo, el próximo lo pone al día.
 * - Nunca deja salir una excepción: la operación del chofer ya se guardó y no puede
 *   fallar por un problema del seguimiento.
 */
@Component
public class RegistroDeSeguimientos {

    private static final Logger log = LoggerFactory.getLogger(RegistroDeSeguimientos.class);

    /** Un flujo abierto: qué ruta sigue y de quién es. */
    public static final class Seguimiento {
        private final UUID rutaId;
        private final String usuario;
        private final ServerCallStreamObserver<ActualizacionRuta> flujo;

        Seguimiento(UUID rutaId, String usuario, ServerCallStreamObserver<ActualizacionRuta> flujo) {
            this.rutaId = rutaId;
            this.usuario = usuario;
            this.flujo = flujo;
        }

        public UUID rutaId() {
            return rutaId;
        }
    }

    private final Map<UUID, Set<Seguimiento>> porRuta = new ConcurrentHashMap<>();
    private final RutaRepositoryInterface rutas;
    private final ConstructorDeActualizaciones constructor;
    private final Counter descartadas;
    private final int flujosPorUsuario;
    private final int flujosMaximos;
    private final long duracionMaximaMinutos;
    private final ScheduledExecutorService reloj = Executors.newSingleThreadScheduledExecutor(tarea -> {
        Thread hilo = new Thread(tarea, "grpc-vencimiento-de-seguimientos");
        hilo.setDaemon(true);
        return hilo;
    });
    private int activos;

    public RegistroDeSeguimientos(RutaRepositoryInterface rutas, ConstructorDeActualizaciones constructor,
                                  MeterRegistry metricas,
                                  @Value("${logistica.grpc.flujos-por-usuario:3}") int flujosPorUsuario,
                                  @Value("${logistica.grpc.flujos-maximos:200}") int flujosMaximos,
                                  @Value("${logistica.grpc.duracion-maxima-flujo-minutos:55}") long duracionMaximaMinutos) {
        this.rutas = rutas;
        this.constructor = constructor;
        this.flujosPorUsuario = flujosPorUsuario;
        this.flujosMaximos = flujosMaximos;
        this.duracionMaximaMinutos = duracionMaximaMinutos;
        Gauge.builder("logistica.grpc.seguimientos", this, RegistroDeSeguimientos::cantidad)
                .description("Flujos de seguimiento de rutas abiertos")
                .register(metricas);
        this.descartadas = Counter.builder("logistica.grpc.descartadas")
                .description("Actualizaciones no enviadas a un cliente porque su canal no estaba listo")
                .register(metricas);
    }

    /**
     * Registra el flujo y le manda la foto inicial, en ese orden y sin que se cuele
     * otro mensaje antes (todo envío a un flujo se hace con su lock).
     */
    public Seguimiento agregar(UUID rutaId, String usuario, ServerCallStreamObserver<ActualizacionRuta> flujo,
                               ActualizacionRuta fotoInicial) {
        Seguimiento seguimiento = new Seguimiento(rutaId, usuario, flujo);
        synchronized (flujo) {
            reservarLugar(seguimiento);
            flujo.setOnCancelHandler(() -> quitar(seguimiento));
            flujo.onNext(fotoInicial);
        }
        reloj.schedule(() -> vencer(seguimiento), duracionMaximaMinutos, TimeUnit.MINUTES);
        return seguimiento;
    }

    private synchronized void reservarLugar(Seguimiento nuevo) {
        if (activos >= flujosMaximos) {
            throw Status.RESOURCE_EXHAUSTED
                    .withDescription("El seguimiento en vivo está al máximo de conexiones. Probá en unos minutos.")
                    .asRuntimeException();
        }
        long delUsuario = porRuta.values().stream()
                .flatMap(Set::stream)
                .filter(s -> s.usuario.equals(nuevo.usuario))
                .count();
        if (delUsuario >= flujosPorUsuario) {
            throw Status.RESOURCE_EXHAUSTED
                    .withDescription("Ya tenés " + flujosPorUsuario + " seguimientos abiertos. Cerrá alguno para abrir otro.")
                    .asRuntimeException();
        }
        porRuta.computeIfAbsent(nuevo.rutaId, id -> ConcurrentHashMap.newKeySet()).add(nuevo);
        activos++;
    }

    public synchronized void quitar(Seguimiento seguimiento) {
        Set<Seguimiento> deLaRuta = porRuta.get(seguimiento.rutaId);
        if (deLaRuta != null && deLaRuta.remove(seguimiento)) {
            activos--;
            if (deLaRuta.isEmpty()) {
                porRuta.remove(seguimiento.rutaId);
            }
        }
    }

    public synchronized int cantidad() {
        return activos;
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alPublicarseEvento(EntregaEvento evento) {
        try {
            TipoActualizacion tipo = switch (evento.getTipo()) {
                case INICIO_RUTA -> TipoActualizacion.TIPO_ESTADO_RUTA;
                case ENTREGA_CONFIRMADA, ENTREGA_NO_RECIBIDA -> TipoActualizacion.TIPO_ENTREGA;
                // Devolverla al depósito pasa con la ruta ya terminada: no hay nadie siguiéndola.
                case REGRESO_DEPOSITO -> null;
            };
            if (tipo != null && evento.getRutaId() != null) {
                publicar(evento.getRutaId(), tipo);
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo actualizar el seguimiento en vivo por el evento {}: {}", evento.getTipo(), e.getMessage());
        }
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alRegistrarseUbicacion(UbicacionRegistrada evento) {
        try {
            if (porRuta.isEmpty()) {
                // Nadie está mirando ningún mapa: ni siquiera se consulta la base.
                return;
            }
            List<Ruta> delCamion = rutas.buscarPorCamionId(evento.camionId());
            delCamion.stream()
                    .filter(ruta -> ruta.getEstado() == EstadoRuta.INICIADA)
                    .filter(ruta -> porRuta.containsKey(ruta.getId()))
                    .forEach(ruta -> difundir(ruta, TipoActualizacion.TIPO_POSICION));
        } catch (RuntimeException e) {
            log.warn("No se pudo actualizar el seguimiento en vivo del camión {}: {}", evento.camionId(), e.getMessage());
        }
    }

    void publicar(UUID rutaId, TipoActualizacion tipo) {
        if (!porRuta.containsKey(rutaId)) {
            return;
        }
        Ruta ruta = rutas.buscarPorId(rutaId);
        if (ruta != null) {
            difundir(ruta, tipo);
        }
    }

    private void difundir(Ruta ruta, TipoActualizacion tipo) {
        Set<Seguimiento> seguidores = porRuta.get(ruta.getId());
        if (seguidores == null || seguidores.isEmpty()) {
            return;
        }
        ActualizacionRuta mensaje = constructor.construir(ruta, tipo);
        boolean termino = ruta.getEstado() == EstadoRuta.FINALIZADA;
        for (Seguimiento seguimiento : List.copyOf(seguidores)) {
            entregar(seguimiento, mensaje, termino);
        }
    }

    private void entregar(Seguimiento seguimiento, ActualizacionRuta mensaje, boolean cerrarDespues) {
        // Los StreamObserver no admiten onNext concurrentes: se serializa por flujo.
        synchronized (seguimiento.flujo) {
            if (seguimiento.flujo.isCancelled()) {
                quitar(seguimiento);
                return;
            }
            try {
                if (cerrarDespues || seguimiento.flujo.isReady()) {
                    // El último mensaje (ruta terminada) se manda aunque el canal esté lento.
                    seguimiento.flujo.onNext(mensaje);
                } else {
                    descartadas.increment();
                }
                if (cerrarDespues) {
                    quitar(seguimiento);
                    seguimiento.flujo.onCompleted();
                }
            } catch (RuntimeException e) {
                // El cliente se fue en el medio: se lo saca del registro.
                quitar(seguimiento);
            }
        }
    }

    private void vencer(Seguimiento seguimiento) {
        boolean seguia;
        synchronized (this) {
            Set<Seguimiento> deLaRuta = porRuta.get(seguimiento.rutaId);
            seguia = deLaRuta != null && deLaRuta.contains(seguimiento);
        }
        if (!seguia) {
            return;
        }
        quitar(seguimiento);
        synchronized (seguimiento.flujo) {
            try {
                seguimiento.flujo.onCompleted();
            } catch (RuntimeException e) {
                // El cliente ya cortó: no hay nada más que cerrar.
            }
        }
    }

    @PreDestroy
    void cerrar() {
        reloj.shutdownNow();
    }
}
