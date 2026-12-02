package ar.utn.donatrack.donaciones.models.categoria;

import ar.utn.donatrack.donaciones.util.NormalizadorTexto;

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
 * OTROS. Sirve para dos cosas:
 *
 *   - Que la unidad tenga sentido: los alimentos en kilos, las bebidas y otros
 *     líquidos en litros, la ropa en unidades. "5 litros de remeras" se rechaza.
 *   - Filtrar donaciones por categoría (comestibles, ropa, útiles…) en lugar de por
 *     cada subcategoría que alguna vez se escribió.
 *
 * Las subcategorías conocidas se comparan normalizadas (sin acentos ni mayúsculas),
 * igual que Subcategoria.
 */
public enum Categoria {

    ALIMENTOS("Alimentos", List.of(Unidades.KG),
            "alimentos", "alimento", "alimentos no perecederos", "comida", "mercaderia", "arroz", "fideos",
            "fideos secos", "harina", "azucar", "yerba", "legumbres", "lentejas", "porotos", "polenta",
            "conservas", "enlatados", "galletitas", "cereales", "carne", "verduras", "frutas"),
    BEBIDAS("Bebidas y líquidos", List.of(Unidades.LITROS),
            "bebidas", "bebida", "liquidos", "agua", "leche", "aceite", "jugo", "jugos", "gaseosa", "gaseosas"),
    ROPA("Ropa y abrigo", List.of(Unidades.UNIDADES),
            "abrigo", "ropa", "ropa de abrigo", "vestimenta", "prendas", "remeras", "pantalones", "camperas",
            "buzos", "medias", "calzado", "zapatillas", "frazadas", "mantas", "ropa de cama"),
    UTILES_ESCOLARES("Útiles escolares", List.of(Unidades.UNIDADES, Unidades.CAJAS),
            "utiles escolares", "utiles", "cuadernos", "lapices", "mochilas", "libros"),
    HIGIENE("Higiene personal", List.of(Unidades.UNIDADES, Unidades.CAJAS),
            "higiene personal", "higiene", "jabon", "shampoo", "pasta dental", "panales", "toallitas", "limpieza"),
    JUGUETES("Juguetes", List.of(Unidades.UNIDADES),
            "juguetes", "juegos", "pelotas", "munecos"),
    MUEBLES("Muebles", List.of(Unidades.UNIDADES),
            "muebles", "mobiliario", "sillas", "mesas", "camas", "colchones", "armarios"),
    /** Lo que no está en ninguna lista. Como no se sabe qué es, acepta cualquier unidad del sistema. */
    OTROS("Otros", Unidades.TODAS);

    private static final Map<String, Categoria> POR_SUBCATEGORIA = Arrays.stream(values())
            .flatMap(categoria -> categoria.subcategorias.stream().map(sub -> Map.entry(sub, categoria)))
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));

    private final String nombre;
    private final List<String> unidades;
    private final Set<String> subcategorias;

    Categoria(String nombre, List<String> unidades, String... subcategorias) {
        this.nombre = nombre;
        this.unidades = List.copyOf(unidades);
        this.subcategorias = Stream.of(subcategorias).map(NormalizadorTexto::normalizar)
                .collect(Collectors.toUnmodifiableSet());
    }

    public String getNombre() {
        return nombre;
    }

    /** Las unidades que admite, en su forma canónica (kg, litros, unidades, cajas). */
    public List<String> getUnidades() {
        return unidades;
    }

    /** Las subcategorías conocidas, normalizadas. Vacía para OTROS. */
    public Set<String> getSubcategorias() {
        return subcategorias;
    }

    /** La categoría de una subcategoría escrita como sea. Desconocida o vacía: OTROS. */
    public static Categoria de(String subcategoria) {
        return POR_SUBCATEGORIA.getOrDefault(NormalizadorTexto.normalizar(subcategoria), OTROS);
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

    /** Todas las subcategorías conocidas de todas las categorías (para filtrar OTROS). */
    public static Set<String> subcategoriasConocidas() {
        return POR_SUBCATEGORIA.keySet();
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
        public static final String CAJAS = "cajas";
        static final List<String> TODAS = List.of(UNIDADES, KG, LITROS, CAJAS);

        private static final Map<String, String> SINONIMOS = Map.ofEntries(
                Map.entry("kg", KG), Map.entry("kgs", KG), Map.entry("kilo", KG), Map.entry("kilos", KG),
                Map.entry("kilogramo", KG), Map.entry("kilogramos", KG),
                Map.entry("l", LITROS), Map.entry("lt", LITROS), Map.entry("lts", LITROS),
                Map.entry("litro", LITROS), Map.entry("litros", LITROS),
                Map.entry("u", UNIDADES), Map.entry("un", UNIDADES), Map.entry("unidad", UNIDADES),
                Map.entry("unidades", UNIDADES),
                Map.entry("caja", CAJAS), Map.entry("cajas", CAJAS));

        private Unidades() {
        }

        /** La forma canónica, o el texto normalizado si no es una unidad conocida. */
        public static String canonica(String unidad) {
            String normalizada = NormalizadorTexto.normalizar(unidad);
            return SINONIMOS.getOrDefault(normalizada, normalizada);
        }
    }
}
