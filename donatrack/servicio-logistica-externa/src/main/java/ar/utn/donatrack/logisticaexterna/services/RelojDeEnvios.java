package ar.utn.donatrack.logisticaexterna.services;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Pasa a En camino los envíos que siguen aceptados. Llama al mismo método que
 * el endpoint de despacho: el aviso al broker sale por ahí.
 */
@Component
public class RelojDeEnvios {

    static final String VEHICULO = "EXTERNO";

    private final EnvioService envios;
    private final int esperaSegundos;

    public RelojDeEnvios(EnvioService envios,
                         @Value("${logistica-externa.reloj.espera-segundos:20}") int esperaSegundos) {
        this.envios = envios;
        this.esperaSegundos = esperaSegundos;
    }

    @Scheduled(fixedDelayString = "${logistica-externa.reloj.cada-ms:15000}")
    public void despacharLosQueEsperan() {
        envios.despacharVencidos(Duration.ofSeconds(esperaSegundos), VEHICULO);
    }
}
