package ar.utn.donatrack.donaciones.controllers;

import io.swagger.v3.oas.annotations.Hidden;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.autoconfigure.web.server.ConditionalOnManagementPort;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.boot.actuate.health.HealthComponent;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * La salud en el puerto de la API cuando Actuator se separa en otro (Entrega 7).
 *
 * Hace falta por dos motivos: el broker de logística consulta ahí si Donaciones
 * responde, y el healthcheck del contenedor tiene que pasar por los mismos hilos
 * que atienden los pedidos. Si mirara el puerto de Actuator, que tiene los suyos,
 * una API colgada seguiría figurando sana y no se reiniciaría.
 *
 * Responde solo el estado, sin detalles internos.
 */
@Hidden
@RestController
@RequiredArgsConstructor
@ConditionalOnManagementPort(ManagementPortType.DIFFERENT)
public class SaludController {

    private final HealthEndpoint salud;

    @GetMapping("/actuator/health")
    public ResponseEntity<Map<String, String>> general() {
        return responder(salud.health());
    }

    @GetMapping("/actuator/health/{grupo:liveness|readiness}")
    public ResponseEntity<Map<String, String>> grupo(@PathVariable String grupo) {
        return responder(salud.healthForPath(grupo));
    }

    private static ResponseEntity<Map<String, String>> responder(HealthComponent componente) {
        Status estado = componente == null ? Status.UNKNOWN : componente.getStatus();
        return ResponseEntity.status(Status.UP.equals(estado) ? 200 : 503).body(Map.of("status", estado.getCode()));
    }
}
