package ar.utn.donatrack.donaciones.dtos.response;

/**
 * Cómo quedó una unificación: qué subcategoría pasó a cuál y cuántas donaciones y
 * necesidades cambiaron.
 */
public record UnificacionSubcategoriaResponseDTO(String unificada, String existente, long donaciones,
                                                 long necesidades) {
}
