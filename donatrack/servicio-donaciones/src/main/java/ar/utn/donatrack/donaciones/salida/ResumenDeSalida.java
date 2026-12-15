package ar.utn.donatrack.donaciones.salida;

import java.time.LocalDateTime;

/** Cuántos mensajes de un destino están en un estado y cuándo se creó el más viejo. */
public record ResumenDeSalida(String destino, EstadoMensaje estado, long cantidad, LocalDateTime masViejo) {
}
