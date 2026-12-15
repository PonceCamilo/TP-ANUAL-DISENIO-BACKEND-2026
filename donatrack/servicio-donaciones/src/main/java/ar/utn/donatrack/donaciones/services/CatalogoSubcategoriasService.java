package ar.utn.donatrack.donaciones.services;

import ar.utn.donatrack.donaciones.dtos.request.BienRequestDTO;
import ar.utn.donatrack.donaciones.dtos.response.SubcategoriaDelCatalogoResponseDTO;
import ar.utn.donatrack.donaciones.dtos.response.UnificacionSubcategoriaResponseDTO;
import ar.utn.donatrack.donaciones.dtos.response.publico.CategoriaPublicaDTO;
import ar.utn.donatrack.donaciones.exceptions.comunes.SubcategoriaDeOtraCategoriaException;
import ar.utn.donatrack.donaciones.exceptions.comunes.SubcategoriaNoEncontradaException;
import ar.utn.donatrack.donaciones.exceptions.comunes.UnificacionDeSubcategoriaInvalidaException;
import ar.utn.donatrack.donaciones.interfaces.repositories.RepositorioCatalogoSubcategorias;
import ar.utn.donatrack.donaciones.interfaces.repositories.RepositorioDonaciones;
import ar.utn.donatrack.donaciones.interfaces.repositories.RepositorioEntidadesBeneficiarias;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import ar.utn.donatrack.donaciones.models.categoria.Subcategoria;
import ar.utn.donatrack.donaciones.models.categoria.SubcategoriaDelCatalogo;
import ar.utn.donatrack.donaciones.models.donacion.Donacion;
import ar.utn.donatrack.donaciones.models.entidad.EntidadBeneficiaria;
import ar.utn.donatrack.donaciones.models.entidad.necesidad.Necesidad;
import ar.utn.donatrack.donaciones.seguridad.ControlDeAcceso;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * El catálogo de subcategorías (ver SubcategoriaDelCatalogo): las que se ofrecen para
 * elegir al donar o al cargar una necesidad.
 *
 * Quién lo hace crecer:
 *   - Una persona donante o una entidad que elige una categoría y escribe una subcategoría
 *     que no está ("Otro" en el formulario) la deja PROPUESTA: su donación o necesidad se
 *     registra igual, pero la subcategoría no se ofrece a nadie hasta que la administración
 *     decida. Así no se llena la lista con lo que cada uno escribe.
 *   - La administración la aprueba (pasa a la lista) o la unifica con una existente: sus
 *     donaciones y necesidades pasan a esa, y si alguien la vuelve a escribir se cambia sola.
 *   - Lo que escribe la administración con "Otro" se agrega directamente.
 * La administración también borra las que sobran.
 *
 * También mantiene al día lo que Categoria sabe del catálogo (Categoria.conocer): al
 * arrancar, cada vez que cambia y cada minuto, por si lo cambió otra instancia.
 */
@Slf4j
@Service
public class CatalogoSubcategoriasService {

    /** Lo que se escribe en "Otro" sin decir qué es: no se agrega al catálogo. */
    private static final Set<String> GENERICAS = Set.of("otro", "otros", "otra", "otras");
    /** Una unificada con otra que a su vez se unificó: se sigue la cadena hasta este largo. */
    private static final int MAXIMO_DE_REEMPLAZOS = 10;

    private final RepositorioCatalogoSubcategorias catalogo;
    private final RepositorioDonaciones donaciones;
    private final RepositorioEntidadesBeneficiarias entidades;
    private final ControlDeAcceso acceso;
    private final TransactionTemplate enTransaccionPropia;
    private final ObjectProvider<TaskScheduler> programador;
    private final boolean refrescoHabilitado;
    private final Duration cadaCuanto;

    public CatalogoSubcategoriasService(RepositorioCatalogoSubcategorias catalogo, RepositorioDonaciones donaciones,
                                        RepositorioEntidadesBeneficiarias entidades, ControlDeAcceso acceso,
                                        PlatformTransactionManager transacciones,
                                        ObjectProvider<TaskScheduler> programador,
                                        @Value("${donaciones.catalogo.refresco-habilitado:true}")
                                        boolean refrescoHabilitado,
                                        @Value("${donaciones.catalogo.refresco-ms:60000}") long refrescoMs) {
        this.catalogo = catalogo;
        this.donaciones = donaciones;
        this.entidades = entidades;
        this.acceso = acceso;
        this.programador = programador;
        this.cadaCuanto = Duration.ofMillis(refrescoMs);
        // Se agrega en una transacción aparte: si dos personas escriben la misma a la vez,
        // la que llega segunda choca con la clave única sin arruinar su propia donación.
        this.enTransaccionPropia = new TransactionTemplate(transacciones);
        this.enTransaccionPropia.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.refrescoHabilitado = refrescoHabilitado;
    }

    /**
     * Carga el catálogo y programa el refresco: cada minuto se vuelve a leer, así con
     * dos instancias la que no hizo el cambio también se entera. No es un @Scheduled con
     * bloqueo (ver BloqueoDeTareasConfig) porque tiene que correr en TODAS las
     * instancias: cada una tiene su propia copia en memoria.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void cargarAlArrancar() {
        recargar();
        TaskScheduler tareas = programador.getIfUnique();
        if (refrescoHabilitado && tareas != null) {
            tareas.scheduleWithFixedDelay(this::recargar, Instant.now().plus(cadaCuanto), cadaCuanto);
        }
    }

    /** Le pasa a Categoria todas las subcategorías del catálogo (también las no ofrecidas) y cuáles están propuestas. */
    public void recargar() {
        try {
            List<SubcategoriaDelCatalogo> todas = catalogo.todas();
            Categoria.conocer(
                    todas.stream().collect(Collectors.toMap(SubcategoriaDelCatalogo::getNombreNormalizado,
                            SubcategoriaDelCatalogo::getCategoria, (una, otra) -> una)),
                    todas.stream().filter(SubcategoriaDelCatalogo::estaPropuesta)
                            .map(SubcategoriaDelCatalogo::getNombreNormalizado).collect(Collectors.toSet()));
        } catch (DataAccessException e) {
            // Sin base no se cae nada: se sigue con lo último que se cargó.
            log.warn("No se pudo leer el catálogo de subcategorías: {}", e.getMessage());
        }
    }

    /** Las subcategorías de los bienes de una donación nueva (ver registrarBienes con la actual). */
    public void registrarBienes(Collection<BienRequestDTO> bienes) {
        registrarBienes(bienes, null);
    }

    /**
     * Las subcategorías de los bienes al registrar o corregir una donación. Si alguna se
     * había unificado con otra, se cambia en el DTO por esa ("Agua de coco" pasa a
     * "Aguas"), así la donación ya se guarda con la buena.
     *
     * @param actual la subcategoría que ya tiene la donación (null si es nueva): esa no se
     *               vuelve a evaluar, para que corregir otro dato de una donación con una
     *               propuesta no la apruebe sin querer.
     */
    public void registrarBienes(Collection<BienRequestDTO> bienes, Subcategoria actual) {
        List<BienRequestDTO> cambiados = bienes.stream()
                .filter(bien -> actual == null || !actual.coincideCon(new Subcategoria(bien.getSubcategoria())))
                .toList();
        List<String> finales = resolver(cambiados.stream()
                .map(bien -> new Eleccion(bien.getSubcategoria(), bien.categoriaIndicada())).toList());
        for (int i = 0; i < cambiados.size(); i++) {
            cambiados.get(i).setSubcategoria(finales.get(i));
        }
    }

    /**
     * La subcategoría de una necesidad nueva o cambiada.
     *
     * @return la existente por la que hay que reemplazarla, si se había unificado; vacío si queda igual
     */
    public Optional<String> registrar(String subcategoria, Categoria categoria) {
        String queda = resolver(List.of(new Eleccion(subcategoria, categoria))).getFirst();
        return Objects.equals(queda, subcategoria) ? Optional.empty() : Optional.of(queda);
    }

    /**
     * Primero revisa todas: si alguna ya es de otra categoría ("Leche" dentro de
     * Alimentos) responde 400 sin tocar nada. Después, cada una con categoría elegida:
     *   - si no está en el catálogo, la agrega: APROBADA si la escribió la administración,
     *     PROPUESTA si no;
     *   - si estaba propuesta o borrada y la escribe la administración, la aprueba; si la
     *     escribe otra persona, queda (o vuelve a quedar) propuesta;
     *   - si se había unificado, se reemplaza por la existente.
     * Sin categoría elegida (un cliente que no la manda) no se toca el catálogo: la
     * categoría se deduce como siempre.
     *
     * @return con qué subcategoría queda cada elección, en el mismo orden
     */
    List<String> resolver(List<Eleccion> elecciones) {
        boolean administracion = acceso.actual().esAdministrador();
        for (Eleccion eleccion : elecciones) {
            if (eleccion.conCategoria()) {
                Categoria.registrada(eleccion.subcategoria()).filter(suya -> suya != eleccion.categoria())
                        .ifPresent(suya -> {
                            throw new SubcategoriaDeOtraCategoriaException(eleccion.subcategoria(), suya);
                        });
            }
        }
        List<String> finales = new ArrayList<>();
        boolean cambioElCatalogo = false;
        for (Eleccion eleccion : elecciones) {
            Resultado resultado = eleccion.conCategoria()
                    ? agregar(eleccion, administracion)
                    : new Resultado(eleccion.subcategoria(), false);
            finales.add(resultado.subcategoria());
            cambioElCatalogo |= resultado.cambioElCatalogo();
        }
        if (cambioElCatalogo) {
            recargar();
        }
        return finales;
    }

    private Resultado agregar(Eleccion eleccion, boolean administracion) {
        String escrita = eleccion.subcategoria();
        String normalizada = NormalizadorTexto.normalizar(escrita);
        if (normalizada.isEmpty() || GENERICAS.contains(normalizada) || Categoria.buscar(escrita).isPresent()) {
            // "Otro" o el nombre de una categoría ("Bebidas") no son una subcategoría para elegir.
            return new Resultado(escrita, false);
        }
        try {
            return enTransaccionPropia.execute(estado -> {
                Optional<SubcategoriaDelCatalogo> existente = catalogo.buscarPorNombre(normalizada);
                if (existente.isEmpty()) {
                    catalogo.guardar(administracion
                            ? SubcategoriaDelCatalogo.nueva(escrita, eleccion.categoria(), FechaHoraArgentina.ahora())
                            : SubcategoriaDelCatalogo.propuesta(escrita, eleccion.categoria(), FechaHoraArgentina.ahora()));
                    return new Resultado(escrita, true);
                }
                SubcategoriaDelCatalogo subcategoria = existente.get();
                if (subcategoria.getCategoria() != eleccion.categoria()) {
                    throw new SubcategoriaDeOtraCategoriaException(escrita, subcategoria.getCategoria());
                }
                if (subcategoria.estaUnificada()) {
                    return new Resultado(destinoDe(subcategoria).getNombre(), false);
                }
                if (subcategoria.seOfrece() || (!administracion && subcategoria.estaPropuesta())) {
                    return new Resultado(escrita, false);
                }
                if (administracion) {
                    subcategoria.aprobar();
                } else {
                    subcategoria.proponerDeNuevo();
                }
                catalogo.guardar(subcategoria);
                return new Resultado(escrita, true);
            });
        } catch (DataIntegrityViolationException e) {
            // Otra persona la escribió al mismo tiempo: ya está en el catálogo.
            return new Resultado(escrita, true);
        }
    }

    /** La existente por la que se reemplaza una unificada (siguiendo la cadena si esa también se unificó). */
    private SubcategoriaDelCatalogo destinoDe(SubcategoriaDelCatalogo unificada) {
        SubcategoriaDelCatalogo actual = unificada;
        for (int i = 0; i < MAXIMO_DE_REEMPLAZOS && actual.estaUnificada(); i++) {
            Optional<SubcategoriaDelCatalogo> siguiente =
                    catalogo.buscarPorNombre(NormalizadorTexto.normalizar(actual.getReemplazo()));
            if (siguiente.isEmpty()) {
                break;
            }
            actual = siguiente.get();
        }
        return actual;
    }

    /** Para la administración: las que se ofrecen, por categoría, con cuántas donaciones y necesidades las usan. */
    @Transactional(readOnly = true)
    public List<SubcategoriaDelCatalogoResponseDTO> listar() {
        return paraLaAdministracion(SubcategoriaDelCatalogo::seOfrece, false);
    }

    /**
     * Para la administración: las propuestas que esperan una decisión. Solo las que usa
     * alguna donación o necesidad (si se corrigieron todas, ya no hay nada que decidir).
     */
    @Transactional(readOnly = true)
    public List<SubcategoriaDelCatalogoResponseDTO> propuestas() {
        return paraLaAdministracion(SubcategoriaDelCatalogo::estaPropuesta, true);
    }

    private List<SubcategoriaDelCatalogoResponseDTO> paraLaAdministracion(Predicate<SubcategoriaDelCatalogo> cuales,
                                                                          boolean soloUsadas) {
        Map<String, Long> deDonaciones = donaciones.contarPorSubcategoria();
        Map<String, Long> deNecesidades = entidades.contarNecesidadesPorSubcategoria();
        Collator espaniol = espaniol();
        return catalogo.todas().stream()
                .filter(cuales)
                .sorted(Comparator.comparing(SubcategoriaDelCatalogo::getCategoria)
                        .thenComparing(SubcategoriaDelCatalogo::getNombre, espaniol))
                .map(s -> SubcategoriaDelCatalogoResponseDTO.de(s,
                        deDonaciones.getOrDefault(s.getNombreNormalizado(), 0L),
                        deNecesidades.getOrDefault(s.getNombreNormalizado(), 0L)))
                .filter(s -> !soloUsadas || s.donaciones() + s.necesidades() > 0)
                .toList();
    }

    /** La administración agrega una propuesta a la lista: sus donaciones y necesidades quedan con ella. */
    @Transactional
    public void aprobar(Long id) {
        SubcategoriaDelCatalogo propuesta = catalogo.buscarPorId(id)
                .filter(SubcategoriaDelCatalogo::estaPropuesta)
                .orElseThrow(() -> new SubcategoriaNoEncontradaException(id));
        propuesta.aprobar();
        catalogo.guardar(propuesta);
        recargar();
    }

    /**
     * La administración decide que una propuesta (o una repetida de la lista) es la misma
     * que otra existente de su categoría: sus donaciones y necesidades pasan a esa, con
     * constancia en el historial de cada donación, y deja de ofrecerse. Si alguien la vuelve
     * a escribir, se cambia sola por la existente.
     */
    @Transactional
    public UnificacionSubcategoriaResponseDTO unificar(Long id, String existente) {
        SubcategoriaDelCatalogo origen = catalogo.buscarPorId(id)
                .filter(s -> s.estaPropuesta() || s.seOfrece())
                .orElseThrow(() -> new SubcategoriaNoEncontradaException(id));
        SubcategoriaDelCatalogo destino = catalogo.buscarPorNombre(NormalizadorTexto.normalizar(existente))
                .filter(SubcategoriaDelCatalogo::seOfrece)
                .orElseThrow(() -> new UnificacionDeSubcategoriaInvalidaException("«" + existente.strip()
                        + "» no está en la lista de subcategorías: elegí una de "
                        + origen.getCategoria().getNombre() + "."));
        if (destino.getId().equals(origen.getId())) {
            throw new UnificacionDeSubcategoriaInvalidaException("Elegí una subcategoría distinta de «"
                    + origen.getNombre() + "».");
        }
        if (destino.getCategoria() != origen.getCategoria()) {
            throw new UnificacionDeSubcategoriaInvalidaException("«" + destino.getNombre() + "» es de "
                    + destino.getCategoria().getNombre() + " y «" + origen.getNombre() + "» de "
                    + origen.getCategoria().getNombre() + ". Para cambiar de categoría, corregí los datos de "
                    + "cada donación: cambian también el vencimiento o el estado.");
        }
        origen.unificarCon(destino);
        catalogo.guardar(origen);

        Subcategoria nueva = new Subcategoria(destino.getNombre());
        String motivo = "Subcategoría «" + origen.getNombre() + "» unificada con «" + destino.getNombre()
                + "» por la administración.";
        List<Donacion> deLaSubcategoria = donaciones.conSubcategoria(origen.getNombreNormalizado());
        for (Donacion donacion : deLaSubcategoria) {
            donacion.cambiarSubcategoria(nueva, motivo);
            donaciones.guardar(donacion);
        }
        long necesidades = 0;
        for (EntidadBeneficiaria entidad : entidades.conNecesidadesDe(origen.getNombreNormalizado())) {
            List<Necesidad> suyas = entidad.getCampanias().stream()
                    .flatMap(campania -> campania.getNecesidades().stream())
                    .filter(necesidad -> necesidad.getSubcategoria() != null
                            && necesidad.getSubcategoria().coincideCon(new Subcategoria(origen.getNombre())))
                    .toList();
            suyas.forEach(necesidad -> necesidad.cambiarSubcategoria(nueva));
            necesidades += suyas.size();
            entidades.guardar(entidad);
        }
        recargar();
        return new UnificacionSubcategoriaResponseDTO(origen.getNombre(), destino.getNombre(),
                deLaSubcategoria.size(), necesidades);
    }

    /**
     * La administración la borra: deja de ofrecerse, pero las donaciones y necesidades
     * que ya la usan no cambian (sigue en la tabla, borrada).
     */
    @Transactional
    public void borrar(Long id) {
        SubcategoriaDelCatalogo subcategoria = catalogo.buscarPorId(id)
                .filter(SubcategoriaDelCatalogo::seOfrece)
                .orElseThrow(() -> new SubcategoriaNoEncontradaException(id));
        subcategoria.ocultar();
        catalogo.guardar(subcategoria);
        recargar();
    }

    /** Las categorías, cada una con las subcategorías que se ofrecen (GET /publico/categorias). */
    @Transactional(readOnly = true)
    public List<CategoriaPublicaDTO> categorias() {
        Collator espaniol = espaniol();
        Map<Categoria, List<String>> opciones = catalogo.todas().stream()
                .filter(SubcategoriaDelCatalogo::seOfrece)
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
        boolean conCategoria() {
            return categoria != null && subcategoria != null && !subcategoria.isBlank();
        }
    }

    /** Con qué subcategoría queda una elección y si cambió el catálogo (para recargarlo). */
    private record Resultado(String subcategoria, boolean cambioElCatalogo) {
    }
}
