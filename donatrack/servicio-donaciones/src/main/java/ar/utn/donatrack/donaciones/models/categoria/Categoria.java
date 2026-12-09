package ar.utn.donatrack.donaciones.models.categoria;

import ar.utn.donatrack.donaciones.models.donacion.bien.TipoBien;
import ar.utn.donatrack.donaciones.util.Cantidades;
import ar.utn.donatrack.donaciones.util.NormalizadorTexto;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Agrupa las subcategorías en unas pocas categorías y dice en qué se mide cada una.
 *
 * La subcategoría sigue siendo texto libre (es lo que cruza el matching contra las
 * necesidades); la categoría se DEDUCE de ella con este catálogo y no se guarda. Así
 * no hace falta migrar datos: una subcategoría que no está en ninguna lista cae en
 * OTROS. Sirve para tres cosas:
 *
 *   - Que la unidad tenga sentido: los alimentos en kilos, las bebidas y otros
 *     líquidos en litros, la ropa en unidades. "5 litros de remeras" se rechaza.
 *   - Que cada bien traiga el dato que le corresponde: los alimentos, las bebidas y
 *     los medicamentos son perecederos (llevan fecha de vencimiento), la higiene es
 *     genérica (solo productos sin abrir: no se pregunta si es nuevo) y el resto
 *     lleva si es nuevo o usado. Antes el tipo se deducía del dato que viniera, y
 *     así se podía registrar un "alimento nuevo" o un "mueble perecedero".
 *   - Filtrar donaciones por categoría (comestibles, ropa, útiles…) en lugar de por
 *     cada subcategoría que alguna vez se escribió.
 *
 * No hay cajas: al entregar, la cantidad se suma a las necesidades de la entidad
 * sin mirar la unidad, y "2 cajas" no dice cuántas unidades trae.
 *
 * Las subcategorías conocidas se comparan normalizadas (sin acentos ni mayúsculas),
 * igual que Subcategoria.
 *
 * Además de las listas de acá, conoce las del catálogo de subcategorías (tabla
 * subcategoria_catalogo, ver SubcategoriaDelCatalogo): las que se agregan al donar o al
 * cargar una necesidad eligiendo "Otro" dentro de una categoría. Las carga
 * CatalogoSubcategoriasService con conocer(), al arrancar, cada vez que se agrega o se
 * borra una y cada minuto (por si la agregó otra instancia). Las borradas se siguen
 * conociendo: las donaciones que ya las usan no cambian de categoría.
 */
public enum Categoria {

    ALIMENTOS("Alimentos", TipoBien.PERECIBLE, List.of(Unidades.KG),
            "alimentos", "alimento", "alimentos no perecederos", "comida", "mercaderia", "arroz", "fideos",
            "fideos secos", "harina", "azucar", "yerba", "legumbres", "lentejas", "porotos", "polenta",
            "conservas", "enlatados", "galletitas", "cereales", "carne", "verduras", "frutas", "huevos"),
    BEBIDAS("Bebidas y líquidos", TipoBien.PERECIBLE, List.of(Unidades.LITROS),
            "bebidas", "bebida", "liquidos", "agua", "aguas", "leche", "leches", "aceite", "jugo", "jugos", "gaseosa",
            "gaseosas"),
    MEDICAMENTOS("Medicamentos", TipoBien.PERECIBLE, List.of(Unidades.UNIDADES),
            "medicamentos", "medicamento", "remedios", "analgesicos", "antiinflamatorios", "antihistaminicos",
            "antisepticos"),
    ROPA("Ropa y abrigo", TipoBien.CON_ESTADO, List.of(Unidades.UNIDADES),
            "abrigo", "ropa", "ropa de abrigo", "vestimenta", "prendas", "remeras", "pantalones", "camperas",
            "buzos", "medias", "calzado", "zapatillas", "zapatos", "frazadas", "mantas", "ropa de cama"),
    UTILES_ESCOLARES("Útiles escolares", TipoBien.CON_ESTADO, List.of(Unidades.UNIDADES),
            "utiles escolares", "utiles", "cuadernos", "lapices", "mochila", "mochilas", "libros", "biromes",
            "cartulinas"),
    HIGIENE("Higiene personal", TipoBien.GENERICO, List.of(Unidades.UNIDADES),
            "higiene personal", "higiene", "jabon", "jabones", "shampoo", "acondicionador", "cremas", "pasta dental",
            "panales", "toallitas", "limpieza"),
    JUGUETES("Juguetes", TipoBien.CON_ESTADO, List.of(Unidades.UNIDADES),
            "juguetes", "juegos", "pelotas", "munecos", "rompecabezas", "juegos de mesa", "bloques de construccion"),
    MUEBLES("Muebles", TipoBien.CON_ESTADO, List.of(Unidades.UNIDADES),
            "muebles", "mobiliario", "sillas", "mesas", "camas", "colchones", "armarios", "cajoneras", "bibliotecas"),
    /**
     * Lo que no está en ninguna lista. Como no se sabe qué es, acepta cualquier unidad
     * del sistema y pregunta si es nuevo o usado.
     */
    OTROS("Otros", TipoBien.CON_ESTADO, Unidades.TODAS);

    private static final Map<String, Categoria> POR_SUBCATEGORIA = Arrays.stream(values())
            .flatMap(categoria -> categoria.subcategorias.stream().map(sub -> Map.entry(sub, categoria)))
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));

    /**
     * Las subcategorías del catálogo (normalizadas) con su categoría, incluidas las
     * borradas. Las reemplaza conocer(): se cambia el mapa entero, nunca se modifica.
     */
    private static volatile Map<String, Categoria> agregadas = Map.of();

    /** Las del catálogo que están propuestas (normalizadas): las escribió alguien con "Otro" y esperan revisión. */
    private static volatile Set<String> propuestas = Set.of();

    private final String nombre;
    private final TipoBien tipoDeBien;
    private final List<String> unidades;
    private final Set<String> subcategorias;

    Categoria(String nombre, TipoBien tipoDeBien, List<String> unidades, String... subcategorias) {
        this.nombre = nombre;
        this.tipoDeBien = tipoDeBien;
        this.unidades = List.copyOf(unidades);
        this.subcategorias = Stream.of(subcategorias).map(NormalizadorTexto::normalizar)
                .collect(Collectors.toUnmodifiableSet());
    }

    public String getNombre() {
        return nombre;
    }

    /** Qué tipo de bien es todo lo de esta categoría: define qué dato propio lleva cada bien. */
    public TipoBien getTipoDeBien() {
        return tipoDeBien;
    }

    /** Las unidades que admite, en su forma canónica (kg, litros, unidades). */
    public List<String> getUnidades() {
        return unidades;
    }

    /**
     * Las subcategorías conocidas, normalizadas: las de la lista de acá más las del
     * catálogo que son de esta categoría. Para OTROS, solo las del catálogo.
     */
    public Set<String> getSubcategorias() {
        Map<String, Categoria> delCatalogo = agregadas;
        if (delCatalogo.isEmpty()) {
            return subcategorias;
        }
        return Stream.concat(subcategorias.stream(), delCatalogo.entrySet().stream()
                        .filter(e -> e.getValue() == this && !POR_SUBCATEGORIA.containsKey(e.getKey()))
                        .map(Map.Entry::getKey))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** La categoría de una subcategoría escrita como sea. Desconocida o vacía: OTROS. */
    public static Categoria de(String subcategoria) {
        return registrada(subcategoria).orElse(OTROS);
    }

    /**
     * La categoría de una subcategoría que ya se conoce (por la lista de acá o por el
     * catálogo); vacío si nunca se usó. A diferencia de de(), distingue "es de OTROS
     * porque así se agregó" de "no se conoce".
     */
    public static Optional<Categoria> registrada(String subcategoria) {
        String normalizada = NormalizadorTexto.normalizar(subcategoria);
        Categoria conocida = POR_SUBCATEGORIA.get(normalizada);
        return Optional.ofNullable(conocida != null ? conocida : agregadas.get(normalizada));
    }

    /**
     * Reemplaza las subcategorías del catálogo que se conocen (clave normalizada). Si
     * una ya está en la lista de alguna categoría, gana la lista.
     */
    public static void conocer(Map<String, Categoria> delCatalogo) {
        conocer(delCatalogo, Set.of());
    }

    /** Igual, y cuáles de ellas están propuestas (pendientes de que la administración decida). */
    public static void conocer(Map<String, Categoria> delCatalogo, Set<String> propuestasDelCatalogo) {
        agregadas = Map.copyOf(delCatalogo);
        propuestas = Set.copyOf(propuestasDelCatalogo);
    }

    /**
     * Si esa subcategoría es una propuesta pendiente: la donación o la necesidad se muestra
     * como "Otro" con lo que se escribió, hasta que la administración decida.
     */
    public static boolean esPropuesta(Subcategoria subcategoria) {
        return subcategoria != null && !subcategoria.estaVacia()
                && propuestas.contains(subcategoria.getTipoNormalizado());
    }

    public static Categoria de(Subcategoria subcategoria) {
        return subcategoria == null ? OTROS : de(subcategoria.getTipo());
    }

    /** Por código (ALIMENTOS) o por nombre (Alimentos, "bebidas y liquidos"), sin distinguir mayúsculas. */
    public static Optional<Categoria> buscar(String codigoONombre) {
        String buscado = NormalizadorTexto.normalizar(codigoONombre);
        return Arrays.stream(values())
                .filter(c -> NormalizadorTexto.normalizar(c.name()).equals(buscado)
                        || NormalizadorTexto.normalizar(c.nombre).equals(buscado))
                .findFirst();
    }

    /**
     * Todas las subcategorías conocidas de las categorías que no son OTROS (para filtrar
     * OTROS: lo que no está acá es de OTROS, también lo que se agregó en OTROS).
     */
    public static Set<String> subcategoriasConocidas() {
        Map<String, Categoria> delCatalogo = agregadas;
        if (delCatalogo.isEmpty()) {
            return POR_SUBCATEGORIA.keySet();
        }
        return Stream.concat(POR_SUBCATEGORIA.keySet().stream(), delCatalogo.entrySet().stream()
                        .filter(e -> e.getValue() != OTROS && !POR_SUBCATEGORIA.containsKey(e.getKey()))
                        .map(Map.Entry::getKey))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Si la unidad (en cualquiera de sus formas: kilo, Kg, litro, unidad…) va con esta categoría. */
    public boolean admite(String unidad) {
        return unidades.contains(Unidades.canonica(unidad));
    }

    /** Las unidades que se aceptan y sus sinónimos. */
    public static final class Unidades {
        public static final String KG = "kg";
        public static final String LITROS = "litros";
        public static final String UNIDADES = "unidades";
        static final List<String> TODAS = List.of(UNIDADES, KG, LITROS);

        private static final Map<String, String> SINONIMOS = Map.ofEntries(
                Map.entry("kg", KG), Map.entry("kgs", KG), Map.entry("kilo", KG), Map.entry("kilos", KG),
                Map.entry("kilogramo", KG), Map.entry("kilogramos", KG),
                Map.entry("l", LITROS), Map.entry("lt", LITROS), Map.entry("lts", LITROS),
                Map.entry("litro", LITROS), Map.entry("litros", LITROS),
                Map.entry("u", UNIDADES), Map.entry("un", UNIDADES), Map.entry("unidad", UNIDADES),
                Map.entry("unidades", UNIDADES));

        private Unidades() {
        }

        /** La forma canónica, o el texto normalizado si no es una unidad conocida. */
        public static String canonica(String unidad) {
            String normalizada = NormalizadorTexto.normalizar(unidad);
            return SINONIMOS.getOrDefault(normalizada, normalizada);
        }

        /**
         * Kilos y litros se pueden fraccionar (4,5 kg); las unidades no (no hay 3,4 mesas). Sin unidad, o con una
         * que no se conoce, se toma como unidades.
         */
        public static boolean admiteDecimales(String unidad) {
            String canonica = canonica(unidad);
            return KG.equals(canonica) || LITROS.equals(canonica);
        }

        /** Si esa cantidad se puede expresar en esa unidad: con decimales solo en kilos o litros. */
        public static boolean aceptaCantidad(String unidad, BigDecimal cantidad) {
            return admiteDecimales(unidad) || Cantidades.esEntera(cantidad);
        }
    }
}
