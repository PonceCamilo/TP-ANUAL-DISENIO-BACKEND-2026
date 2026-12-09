package ar.utn.donatrack.donaciones.models.categoria;

import ar.utn.donatrack.donaciones.models.donacion.bien.TipoBien;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Categoria: agrupa subcategorías y dice en qué unidad se mide cada una")
class CategoriaTest {

    @Nested
    @DisplayName("La categoría se deduce de la subcategoría")
    class Deduccion {

        @Test
        @DisplayName("sin distinguir acentos, mayúsculas ni espacios")
        void normalizada() {
            assertThat(Categoria.de("  ARROZ ")).isEqualTo(Categoria.ALIMENTOS);
            assertThat(Categoria.de("Útiles escolares")).isEqualTo(Categoria.UTILES_ESCOLARES);
            assertThat(Categoria.de("Leche")).isEqualTo(Categoria.BEBIDAS);
            assertThat(Categoria.de(new Subcategoria("Ropa   de Abrígo"))).isEqualTo(Categoria.ROPA);
        }

        @Test
        @DisplayName("los tipos que ofrece el front tienen su categoría")
        void tiposDelFront() {
            assertThat(Categoria.de("Abrigo")).isEqualTo(Categoria.ROPA);
            assertThat(Categoria.de("Alimentos")).isEqualTo(Categoria.ALIMENTOS);
            assertThat(Categoria.de("Bebidas")).isEqualTo(Categoria.BEBIDAS);
            assertThat(Categoria.de("Medicamentos")).isEqualTo(Categoria.MEDICAMENTOS);
            assertThat(Categoria.de("Higiene personal")).isEqualTo(Categoria.HIGIENE);
            assertThat(Categoria.de("Juguetes")).isEqualTo(Categoria.JUGUETES);
            assertThat(Categoria.de("Muebles")).isEqualTo(Categoria.MUEBLES);
            assertThat(Categoria.de("Útiles escolares")).isEqualTo(Categoria.UTILES_ESCOLARES);
        }

        @Test
        @DisplayName("una desconocida, vacía o nula es de OTROS")
        void desconocida() {
            assertThat(Categoria.de("Equipo de pesca")).isEqualTo(Categoria.OTROS);
            assertThat(Categoria.de("  ")).isEqualTo(Categoria.OTROS);
            assertThat(Categoria.de((String) null)).isEqualTo(Categoria.OTROS);
            assertThat(Categoria.de((Subcategoria) null)).isEqualTo(Categoria.OTROS);
        }

        @Test
        @DisplayName("ninguna subcategoría está en dos categorías")
        void sinRepetidas() {
            long total = Arrays.stream(Categoria.values()).mapToLong(c -> c.getSubcategorias().size()).sum();
            assertThat(Categoria.subcategoriasConocidas()).hasSize((int) total);
        }
    }

    @Nested
    @DisplayName("La unidad tiene que tener sentido")
    class Unidades {

        @Test
        @DisplayName("alimentos en kilos, bebidas en litros, ropa en unidades")
        void reglaDelEnunciado() {
            assertThat(Categoria.ALIMENTOS.admite("kg")).isTrue();
            assertThat(Categoria.ALIMENTOS.admite("litros")).isFalse();
            assertThat(Categoria.BEBIDAS.admite("litros")).isTrue();
            assertThat(Categoria.BEBIDAS.admite("kg")).isFalse();
            assertThat(Categoria.ROPA.admite("unidades")).isTrue();
            assertThat(Categoria.ROPA.admite("litros")).as("5 litros de remeras").isFalse();
        }

        @Test
        @DisplayName("acepta los sinónimos: kilo, Kg, litro, lt, unidad")
        void sinonimos() {
            assertThat(Categoria.ALIMENTOS.admite("Kilos")).isTrue();
            assertThat(Categoria.BEBIDAS.admite("lt")).isTrue();
            assertThat(Categoria.ROPA.admite("unidad")).isTrue();
            assertThat(Categoria.Unidades.canonica(" Kilogramos ")).isEqualTo("kg");
        }

        @Test
        @DisplayName("OTROS acepta cualquier unidad del sistema, pero no una inventada")
        void otros() {
            assertThat(Categoria.OTROS.getUnidades()).containsExactlyInAnyOrder("unidades", "kg", "litros");
            assertThat(Categoria.OTROS.admite("paquete")).isFalse();
        }

        @Test
        @DisplayName("ya no hay cajas: una caja no dice cuántas unidades trae")
        void sinCajas() {
            assertThat(Categoria.UTILES_ESCOLARES.getUnidades()).containsExactly("unidades");
            assertThat(Categoria.HIGIENE.getUnidades()).containsExactly("unidades");
            assertThat(Arrays.stream(Categoria.values())).noneMatch(c -> c.admite("cajas"));
        }

        @Test
        @DisplayName("salvo OTROS, cada categoría se mide en una sola unidad")
        void unaSolaUnidad() {
            assertThat(Arrays.stream(Categoria.values()).filter(c -> c != Categoria.OTROS))
                    .allMatch(c -> c.getUnidades().size() == 1);
            assertThat(Categoria.MEDICAMENTOS.getUnidades()).containsExactly("unidades");
        }
    }

    @Test
    @DisplayName("la categoría define el tipo de bien: qué se pregunta al donar")
    void tipoDeBien() {
        assertThat(Categoria.ALIMENTOS.getTipoDeBien()).isEqualTo(TipoBien.PERECIBLE);
        assertThat(Categoria.BEBIDAS.getTipoDeBien()).isEqualTo(TipoBien.PERECIBLE);
        assertThat(Categoria.MEDICAMENTOS.getTipoDeBien()).isEqualTo(TipoBien.PERECIBLE);
        assertThat(Categoria.HIGIENE.getTipoDeBien()).as("solo productos sin abrir").isEqualTo(TipoBien.GENERICO);
        assertThat(Categoria.ROPA.getTipoDeBien()).isEqualTo(TipoBien.CON_ESTADO);
        assertThat(Categoria.MUEBLES.getTipoDeBien()).isEqualTo(TipoBien.CON_ESTADO);
        assertThat(Categoria.JUGUETES.getTipoDeBien()).isEqualTo(TipoBien.CON_ESTADO);
        assertThat(Categoria.UTILES_ESCOLARES.getTipoDeBien()).isEqualTo(TipoBien.CON_ESTADO);
        assertThat(Categoria.OTROS.getTipoDeBien()).isEqualTo(TipoBien.CON_ESTADO);
    }

    @Test
    @DisplayName("se busca por código o por nombre")
    void buscar() {
        assertThat(Categoria.buscar("alimentos")).contains(Categoria.ALIMENTOS);
        assertThat(Categoria.buscar("Bebidas y liquidos")).contains(Categoria.BEBIDAS);
        assertThat(Categoria.buscar("UTILES_ESCOLARES")).contains(Categoria.UTILES_ESCOLARES);
        assertThat(Categoria.buscar("electrónica")).isEmpty();
    }

    @Nested
    @DisplayName("También conoce las subcategorías del catálogo")
    class DelCatalogo {

        @AfterEach
        void olvidar() {
            Categoria.conocer(Map.of());
        }

        @Test
        @DisplayName("una agregada en Bebidas se deduce como bebida y se filtra con las bebidas")
        void agregada() {
            assertThat(Categoria.registrada("Agua saborizada")).isEmpty();

            Categoria.conocer(Map.of("agua saborizada", Categoria.BEBIDAS));

            assertThat(Categoria.de("AGUA  Saborizada")).isEqualTo(Categoria.BEBIDAS);
            assertThat(Categoria.registrada("agua saborizada")).contains(Categoria.BEBIDAS);
            assertThat(Categoria.BEBIDAS.getSubcategorias()).contains("agua saborizada", "leche");
            assertThat(Categoria.subcategoriasConocidas()).contains("agua saborizada");
        }

        @Test
        @DisplayName("una agregada en Otros es de OTROS y el filtro de OTROS la sigue trayendo")
        void enOtros() {
            Categoria.conocer(Map.of("equipo de pesca", Categoria.OTROS));

            assertThat(Categoria.de("Equipo de pesca")).isEqualTo(Categoria.OTROS);
            assertThat(Categoria.registrada("Equipo de pesca")).contains(Categoria.OTROS);
            assertThat(Categoria.OTROS.getSubcategorias()).containsExactly("equipo de pesca");
            assertThat(Categoria.subcategoriasConocidas()).doesNotContain("equipo de pesca");
        }

        @Test
        @DisplayName("si el catálogo contradice la lista de una categoría, gana la lista")
        void ganaLaLista() {
            Categoria.conocer(Map.of("leche", Categoria.ALIMENTOS));

            assertThat(Categoria.de("Leche")).isEqualTo(Categoria.BEBIDAS);
            assertThat(Categoria.ALIMENTOS.getSubcategorias()).doesNotContain("leche");
        }

        @Test
        @DisplayName("las del selector del formulario están en su categoría")
        void delSelector() {
            assertThat(Categoria.de("Aguas")).isEqualTo(Categoria.BEBIDAS);
            assertThat(Categoria.de("Leches")).isEqualTo(Categoria.BEBIDAS);
            assertThat(Categoria.de("Huevos")).isEqualTo(Categoria.ALIMENTOS);
            assertThat(Categoria.de("Antihistamínicos")).isEqualTo(Categoria.MEDICAMENTOS);
            assertThat(Categoria.de("Zapatos")).isEqualTo(Categoria.ROPA);
            assertThat(Categoria.de("Biromes")).isEqualTo(Categoria.UTILES_ESCOLARES);
            assertThat(Categoria.de("Acondicionador")).isEqualTo(Categoria.HIGIENE);
            assertThat(Categoria.de("Bloques de construcción")).isEqualTo(Categoria.JUGUETES);
            assertThat(Categoria.de("Bibliotecas")).isEqualTo(Categoria.MUEBLES);
        }

        @Test
        @DisplayName("una propuesta pendiente se conoce en su categoría y se sabe que está propuesta")
        void propuesta() {
            Categoria.conocer(Map.of("agua de coco", Categoria.BEBIDAS), Set.of("agua de coco"));

            assertThat(Categoria.de("Agua de coco")).isEqualTo(Categoria.BEBIDAS);
            assertThat(Categoria.esPropuesta(new Subcategoria("AGUA DE COCO"))).isTrue();
            assertThat(Categoria.esPropuesta(new Subcategoria("Aguas"))).isFalse();
            assertThat(Categoria.esPropuesta(null)).isFalse();
        }
    }
}
