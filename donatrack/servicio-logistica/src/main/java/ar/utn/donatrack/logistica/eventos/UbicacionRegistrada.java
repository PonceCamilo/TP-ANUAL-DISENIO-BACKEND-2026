package ar.utn.donatrack.logistica.eventos;

import java.util.UUID;

/**
 * Entrega 7 · el chofer informó dónde está su camión.
 *
 * Es un evento interno de Logística (no viaja al broker): lo escuchan las métricas
 * y el seguimiento en vivo por gRPC, después de que la ubicación queda guardada.
 */
public record UbicacionRegistrada(UUID camionId) {
}
