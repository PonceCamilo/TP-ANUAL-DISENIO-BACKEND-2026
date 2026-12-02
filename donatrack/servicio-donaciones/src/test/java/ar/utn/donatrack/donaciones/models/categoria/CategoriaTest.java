package ar.utn.donatrack.donaciones.models.categoria;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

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
        @DisplayName("los siete tipos que ofrece el front tienen su categoría")
        void tiposDelFront() {
            assertThat(Categoria.de("Abrigo")).isEqualTo(Categoria.ROPA);
            assertThat(Categoria.de("Alimentos")).isEqualTo(Categoria.ALIMENTOS);
            assertThat(Categoria.de("Bebidas")).isEqualTo(Categoria.BEBIDAS);
            assertThat(Categoria.de("Higiene personal")).isEqualTo(Categoria.HIGIENE);
            assertThat(Categoria.de("Juguetes")).isEqualTo(Categoria.JUGUETES);
            assertThat(Categoria.de("Muebles")).isEqualTo(Categoria.MUEBLES);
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
            assertThat(Categoria.OTROS.getUnidades()).containsExactlyInAnyOrder("unidades", "kg", "litros", "cajas");
            assertThat(Categoria.OTROS.admite("paquete")).isFalse();
        }
    }

    @Test
    @DisplayName("se busca por código o por nombre")
    void buscar() {
        assertThat(Categoria.buscar("alimentos")).contains(Categoria.ALIMENTOS);
        assertThat(Categoria.buscar("Bebidas y liquidos")).contains(Categoria.BEBIDAS);
        assertThat(Categoria.buscar("UTILES_ESCOLARES")).contains(Categoria.UTILES_ESCOLARES);
        assertThat(Categoria.buscar("electrónica")).isEmpty();
    }
}
