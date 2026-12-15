package ar.utn.donatrack.logistica.integracion;

import ar.utn.donatrack.logistica.eventos.EntregaEvento;
import ar.utn.donatrack.logistica.interfaces.integracion.EntregaEventListener;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Entrega 7 · Observer concreto: pasa cada hecho de logística a los eventos de Spring.
 *
 * Es el punto de extensión que ya preveía EntregaEventPublisher ("agregar un nuevo canal
 * no requiere tocar esta clase"): las métricas y el seguimiento en vivo por gRPC se
 * enganchan acá sin que EntregaService ni PlanificacionRutasService cambien.
 *
 * Por qué no escuchan directo el EntregaEventListener: el evento se publica ADENTRO de la
 * transacción de Mongo. Los que lo reciben por Spring usan @TransactionalEventListener y
 * se ejecutan recién cuando la transacción se confirma, así que:
 * - una métrica no cuenta una entrega que al final no se guardó, y
 * - el seguimiento en vivo lee la ruta ya actualizada (incluido el fin de la ruta, que
 *   se decide después de publicar el evento).
 */
@Component
public class EventosInternosListener implements EntregaEventListener {

    private final ApplicationEventPublisher eventos;

    public EventosInternosListener(ApplicationEventPublisher eventos) {
        this.eventos = eventos;
    }

    @Override
    public void onEvento(EntregaEvento evento) {
        eventos.publishEvent(evento);
    }
}
