package ar.utn.donatrack.donaciones.services;

import ar.utn.donatrack.donaciones.dtos.request.BienRequestDTO;
import ar.utn.donatrack.donaciones.dtos.response.SubcategoriaDelCatalogoResponseDTO;
import ar.utn.donatrack.donaciones.dtos.response.publico.CategoriaPublicaDTO;
import ar.utn.donatrack.donaciones.exceptions.comunes.SubcategoriaDeOtraCategoriaException;
import ar.utn.donatrack.donaciones.exceptions.comunes.SubcategoriaNoEncontradaException;
import ar.utn.donatrack.donaciones.interfaces.repositories.RepositorioCatalogoSubcategorias;
import ar.utn.donatrack.donaciones.interfaces.repositories.RepositorioDonaciones;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import ar.utn.donatrack.donaciones.models.categoria.SubcategoriaDelCatalogo;
import ar.utn.donatrack.donaciones.util.FechaHoraArgentina;
import ar.utn.donatrack.donaciones.util.NormalizadorTexto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.text.Collator;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * El catálogo de subcategorías (ver SubcategoriaDelCatalogo): las que se ofrecen para
 * elegir al donar o al cargar una necesidad.
 *
 * Cualquiera lo hace crecer: si al donar, al corregir una donación o al cargar una
 * necesidad se elige una categoría y se escribe una subcategoría que no está ("Otro" en
 * el formulario), se agrega al instante y desde ahí la ven todos. La administración
 * puede borrar las que sobran (por ejemplo "Agua" si ya estaba "Aguas", después de
 * corregir sus donaciones).
 *
 * También mantiene al día lo que Categoria sabe del catálogo (Categoria.conocer): al
 * arrancar, cada vez que se agrega una y cada minuto, por si la agregó otra instancia.
 */
@Slf4j
@Service
public class CatalogoSubcategoriasService {

    /** Lo que se escribe en "Otro" sin decir qué es: no se agrega al catálogo. */
    private static final Set<String> GENERICAS = Set.of("otro", "otros", "otra", "otras");

    private final RepositorioCatalogoSubcategorias catalogo;
    private final RepositorioDonaciones donaciones;
    private final TransactionTemplate enTransaccionPropia;
    private final ObjectProvider<TaskScheduler> programador;
    private final boolean refrescoHabilitado;
    private final Duration cadaCuanto;

    public CatalogoSubcategoriasService(RepositorioCatalogoSubcategorias catalogo, RepositorioDonaciones donaciones,
                                        PlatformTransactionManager transacciones,
                                        ObjectProvider<TaskScheduler> programador,
                                        @Value("${donaciones.catalogo.refresco-habilitado:true}")
                                        boolean refrescoHabilitado,
                                        @Value("${donaciones.catalogo.refresco-ms:60000}") long refrescoMs) {
        this.catalogo = catalogo;
        this.donaciones = donaciones;
        this.programador = programador;
        this.cadaCuanto = Duration.ofMillis(refrescoMs);
        // Se agrega en una transacción aparte: si dos personas agregan la misma a la vez,
        // la que llega segunda choca con la clave única sin arruinar su propia donación.
        this.enTransaccionPropia = new TransactionTemplate(transacciones);
        this.enTransaccionPropia.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.refrescoHabilitado = refrescoHabilitado;
    }

    /**
     * Carga el catálogo y programa el refresco: cada minuto se vuelve a leer, así con
     * dos instancias la que no agregó la subcategoría también se entera. No es un
     * @Scheduled con bloqueo (ver BloqueoDeTareasConfig) porque tiene que correr en
     * TODAS las instancias: cada una tiene su propia copia en memoria.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void cargarAlArrancar() {
        recargar();
        TaskScheduler tareas = programador.getIfUnique();
        if (refrescoHabilitado && tareas != null) {
            tareas.scheduleWithFixedDelay(this::recargar, Instant.now().plus(cadaCuanto), cadaCuanto);
        }
    }

    /** Le pasa a Categoria todas las subcategorías del catálogo, también las borradas. */
    public void recargar() {
        try {
            Categoria.conocer(catalogo.todas().stream().collect(Collectors.toMap(
                    SubcategoriaDelCatalogo::getNombreNormalizado, SubcategoriaDelCatalogo::getCategoria,
                    (una, otra) -> una)));
        } catch (DataAccessException e) {
            // Sin base no se cae nada: se sigue con lo último que se cargó.
            log.warn("No se pudo leer el catálogo de subcategorías: {}", e.getMessage());
        }
    }

    /** Las subcategorías de los bienes de una donación (al registrarla o al corregirla). */
    public void registrarBienes(Collection<BienRequestDTO> bienes) {
        registrar(bienes.stream().map(b -> new Eleccion(b.getSubcategoria(), b.categoriaIndicada())).toList());
    }

    /** La subcategoría de una necesidad. */
    public void registrar(String subcategoria, Categoria categoria) {
        registrar(List.of(new Eleccion(subcategoria, categoria)));
    }

    /**
     * Agrega al catálogo las subcategorías que no estaban, en la categoría que se eligió.
     * Primero revisa todas: si alguna ya es de otra categoría ("Leche" dentro de
     * Alimentos) responde 400 sin agregar ninguna. Sin categoría elegida (un cliente que
     * no la manda) no se agrega nada: la categoría se deduce como siempre.
     */
    public void registrar(List<Eleccion> elecciones) {
        List<Eleccion> conCategoria = elecciones.stream()
                .filter(e -> e.categoria() != null && e.subcategoria() != null && !e.subcategoria().isBlank())
                .toList();
        for (Eleccion eleccion : conCategoria) {
            Categoria.registrada(eleccion.subcategoria()).filter(suya -> suya != eleccion.categoria())
                    .ifPresent(suya -> {
                        throw new SubcategoriaDeOtraCategoriaException(eleccion.subcategoria(), suya);
                    });
        }
        boolean agregoAlguna = false;
        for (Eleccion eleccion : conCategoria) {
            agregoAlguna |= agregar(eleccion);
        }
        if (agregoAlguna) {
            recargar();
        }
    }

    /** @return si cambió el catálogo (se agregó o volvió a aparecer) */
    private boolean agregar(Eleccion eleccion) {
        String normalizada = NormalizadorTexto.normalizar(eleccion.subcategoria());
        if (normalizada.isEmpty() || GENERICAS.contains(normalizada)
                || Categoria.buscar(eleccion.subcategoria()).isPresent()) {
            // "Otro" o el nombre de una categoría ("Bebidas") no son una subcategoría para elegir.
            return false;
        }
        try {
            return Boolean.TRUE.equals(enTransaccionPropia.execute(estado -> {
                Optional<SubcategoriaDelCatalogo> existente = catalogo.buscarPorNombre(normalizada);
                if (existente.isEmpty()) {
                    catalogo.guardar(SubcategoriaDelCatalogo.nueva(eleccion.subcategoria(), eleccion.categoria(),
                            FechaHoraArgentina.ahora()));
                    return true;
                }
                SubcategoriaDelCatalogo subcategoria = existente.get();
                if (subcategoria.getCategoria() != eleccion.categoria()) {
                    throw new SubcategoriaDeOtraCategoriaException(eleccion.subcategoria(), subcategoria.getCategoria());
                }
                if (subcategoria.isVisible()) {
                    return false;
                }
                subcategoria.mostrar();
                catalogo.guardar(subcategoria);
                return true;
            }));
        } catch (DataIntegrityViolationException e) {
            // Otra persona la agregó al mismo tiempo: ya está en el catálogo.
            return true;
        }
    }

    /** Para la administración: las que se ofrecen, por categoría, con cuántas donaciones las usan. */
    @Transactional(readOnly = true)
    public List<SubcategoriaDelCatalogoResponseDTO> listar() {
        Map<String, Long> usos = donaciones.contarPorSubcategoria();
        Collator espaniol = espaniol();
        return catalogo.todas().stream()
                .filter(SubcategoriaDelCatalogo::isVisible)
                .sorted(Comparator.comparing(SubcategoriaDelCatalogo::getCategoria)
                        .thenComparing(SubcategoriaDelCatalogo::getNombre, espaniol))
                .map(s -> SubcategoriaDelCatalogoResponseDTO.de(s, usos.getOrDefault(s.getNombreNormalizado(), 0L)))
                .toList();
    }

    /**
     * La administración la borra: deja de ofrecerse, pero las donaciones y necesidades
     * que ya la usan no cambian (sigue en la tabla, oculta).
     */
    @Transactional
    public void borrar(Long id) {
        SubcategoriaDelCatalogo subcategoria = catalogo.buscarPorId(id)
                .filter(SubcategoriaDelCatalogo::isVisible)
                .orElseThrow(() -> new SubcategoriaNoEncontradaException(id));
        subcategoria.ocultar();
        catalogo.guardar(subcategoria);
    }

    /** Las categorías, cada una con las subcategorías que se ofrecen (GET /publico/categorias). */
    @Transactional(readOnly = true)
    public List<CategoriaPublicaDTO> categorias() {
        Collator espaniol = espaniol();
        Map<Categoria, List<String>> opciones = catalogo.todas().stream()
                .filter(SubcategoriaDelCatalogo::isVisible)
                .sorted(Comparator.comparing(SubcategoriaDelCatalogo::getNombre, espaniol))
                .collect(Collectors.groupingBy(SubcategoriaDelCatalogo::getCategoria,
                        () -> new EnumMap<>(Categoria.class),
                        Collectors.mapping(SubcategoriaDelCatalogo::getNombre, Collectors.toList())));
        return Arrays.stream(Categoria.values())
                .map(c -> CategoriaPublicaDTO.de(c, opciones.getOrDefault(c, List.of())))
                .toList();
    }

    private static Collator espaniol() {
        Collator collator = Collator.getInstance(Locale.forLanguageTag("es-AR"));
        collator.setStrength(Collator.PRIMARY);
        return collator;
    }

    /** Lo que se eligió en un formulario: la subcategoría escrita y la categoría (o null). */
    public record Eleccion(String subcategoria, Categoria categoria) {
    }
}
