package ar.utn.donatrack.logistica.grpc;

import ar.utn.donatrack.logistica.grpc.generado.ActualizacionRuta;
import ar.utn.donatrack.logistica.grpc.generado.EstadoRuta;
import ar.utn.donatrack.logistica.grpc.generado.Posicion;
import ar.utn.donatrack.logistica.grpc.generado.TipoActualizacion;
import ar.utn.donatrack.logistica.models.entrega.Entrega;
import ar.utn.donatrack.logistica.models.entrega.EstadoEntrega;
import ar.utn.donatrack.logistica.models.flota.Camion;
import ar.utn.donatrack.logistica.models.planificacion.Ruta;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Entrega 7 · traduce una Ruta (con su camión) al mensaje gRPC ActualizacionRuta.
 *
 * Cada mensaje trae el estado COMPLETO de la ruta (no solo lo que cambió): si un cliente
 * se pierde un mensaje, el siguiente lo pone al día. Lleva el avance de las entregas en
 * números, sin datos de cada entidad: quien sigue el camión no necesita saber a quién
 * más le lleva cosas.
 */
@Component
public class ConstructorDeActualizaciones {

    private final Clock reloj;

    public ConstructorDeActualizaciones() {
        this(Clock.systemDefaultZone());
    }

    ConstructorDeActualizaciones(Clock reloj) {
        this.reloj = reloj;
    }

    public ActualizacionRuta construir(Ruta ruta, TipoActualizacion tipo) {
        ActualizacionRuta.Builder mensaje = ActualizacionRuta.newBuilder()
                .setTipo(tipo)
                .setRutaId(String.valueOf(ruta.getId()))
                .setEstado(estado(ruta.getEstado()))
                .setGeneradaEn(LocalDateTime.now(reloj).toString());

        Camion camion = ruta.getCamion();
        if (camion != null) {
            mensaje.setPatente(texto(camion.getPatente()));
            if (camion.getLatitud() != null && camion.getLongitud() != null) {
                mensaje.setPosicion(Posicion.newBuilder()
                        .setLatitud(camion.getLatitud())
                        .setLongitud(camion.getLongitud())
                        .setActualizadaEn(camion.getUbicacionActualizadaEn() == null
                                ? "" : camion.getUbicacionActualizadaEn().toString()));
            }
        }

        List<Entrega> entregas = ruta.obtenerEntregas();
        mensaje.setEntregasTotal(entregas.size())
                .setEntregasEntregadas((int) entregas.stream()
                        .filter(e -> e.getEstado() == EstadoEntrega.ENTREGADA).count())
                .setEntregasNoRecibidas((int) entregas.stream()
                        .filter(e -> e.getEstado() == EstadoEntrega.NO_RECIBIDA).count());
        return mensaje.build();
    }

    static EstadoRuta estado(ar.utn.donatrack.logistica.models.planificacion.EstadoRuta estado) {
        if (estado == null) {
            return EstadoRuta.ESTADO_RUTA_NO_ESPECIFICADO;
        }
        return switch (estado) {
            case PLANIFICADA -> EstadoRuta.ESTADO_RUTA_PLANIFICADA;
            case INICIADA -> EstadoRuta.ESTADO_RUTA_INICIADA;
            case FINALIZADA -> EstadoRuta.ESTADO_RUTA_FINALIZADA;
        };
    }

    private static String texto(String valor) {
        return valor == null ? "" : valor;
    }
}
