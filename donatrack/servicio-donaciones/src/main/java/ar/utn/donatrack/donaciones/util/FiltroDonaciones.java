package ar.utn.donatrack.donaciones.util;

import ar.utn.donatrack.donaciones.exceptions.comunes.CategoriaDesconocidaException;
import ar.utn.donatrack.donaciones.exceptions.comunes.RangoDeFechasInvalidoException;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Criterios opcionales del listado de donaciones. Un campo nulo no filtra; los
 * textos en blanco se convierten en nulos al construir el filtro, así quien lo
 * usa solo pregunta por null. Los filtros se aplican en la base (Entrega 5):
 * antes se traían todas las donaciones y se filtraban en memoria.
 *
 * @param estado        nombre del estado, por ejemplo EN_DEPOSITO
 * @param idDonante     donaciones de una persona donante ("mis donaciones")
 * @param subcategorias una o más subcategorías, sin distinguir mayúsculas: trae
 *                      las de cualquiera de ellas (Entrega 6, requisito 5). Vacía
 *                      no filtra; los textos en blanco y los repetidos se descartan.
 * @param idEntidad     donaciones asignadas a una entidad beneficiaria
 * @param soloConBienesVencidos donaciones con algún perecedero ya vencido (las
 *                      que la persona administradora tiene que pasar a VENCIDA)
 * @param desde         donaciones hechas ese día o después
 * @param hasta         donaciones hechas ese día o antes; los dos extremos se incluyen
 * @param categorias    una o más categorías (ver Categoria): trae las de cualquiera de
 *                      ellas. Se combina con subcategorias (tienen que cumplirse las dos).
 *                      Vacía no filtra. Una categoría que no existe es un error (400).
 */
public record FiltroDonaciones(String estado, UUID idDonante, List<String> subcategorias, UUID idEntidad,
                               boolean soloConBienesVencidos, LocalDate desde, LocalDate hasta,
                               List<Categoria> categorias) {

    public FiltroDonaciones {
        estado = textoONulo(estado);
        subcategorias = subcategorias == null ? List.of() : subcategorias.stream()
                .map(FiltroDonaciones::textoONulo)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        categorias = categorias == null ? List.of() : categorias.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (desde != null && hasta != null && desde.isAfter(hasta)) {
            throw new RangoDeFechasInvalidoException(
                    "La fecha 'desde' (" + desde + ") no puede ser posterior a 'hasta' (" + hasta + ")");
        }
    }

    /** Sin filtro por categoría (como antes de las categorías). */
    public FiltroDonaciones(String estado, UUID idDonante, List<String> subcategorias, UUID idEntidad,
                            boolean soloConBienesVencidos, LocalDate desde, LocalDate hasta) {
        this(estado, idDonante, subcategorias, idEntidad, soloConBienesVencidos, desde, hasta, List.of());
    }

    /** Las categorías como llegan en el pedido: código o nombre. Si alguna no existe, 400. */
    public static List<Categoria> categorias(List<String> textos) {
        return textos == null ? List.of() : textos.stream()
                .map(FiltroDonaciones::textoONulo)
                .filter(Objects::nonNull)
                .map(texto -> Categoria.buscar(texto).orElseThrow(() -> new CategoriaDesconocidaException(texto)))
                .toList();
    }

    /** Con una sola subcategoría (o ninguna) y sin rango de fechas. */
    public FiltroDonaciones(String estado, UUID idDonante, String subcategoria, UUID idEntidad,
                            boolean soloConBienesVencidos) {
        this(estado, idDonante, subcategoria == null ? List.of() : List.of(subcategoria), idEntidad,
                soloConBienesVencidos, null, null);
    }

    /** El mismo filtro, limitado a las donaciones de una persona donante (Entrega 6: ControlDeAcceso). */
    public FiltroDonaciones conDonante(UUID id) {
        return new FiltroDonaciones(estado, id, subcategorias, idEntidad, soloConBienesVencidos, desde, hasta, categorias);
    }

    /** El mismo filtro, limitado a las donaciones asignadas a una entidad (Entrega 6: ControlDeAcceso). */
    public FiltroDonaciones conEntidad(UUID id) {
        return new FiltroDonaciones(estado, idDonante, subcategorias, id, soloConBienesVencidos, desde, hasta, categorias);
    }

    private static String textoONulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}
