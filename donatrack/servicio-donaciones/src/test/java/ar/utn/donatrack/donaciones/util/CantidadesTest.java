package ar.utn.donatrack.donaciones.util;

import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Cantidades: decimales en kilos y litros, enteros en unidades")
class CantidadesTest {

    @Test
    @DisplayName("3 y 3,00 son enteros; 3,4 no")
    void esEntera() {
        assertThat(Cantidades.esEntera(new BigDecimal("3"))).isTrue();
        assertThat(Cantidades.esEntera(new BigDecimal("3.00"))).isTrue();
        assertThat(Cantidades.esEntera(new BigDecimal("3.4"))).isFalse();
    }

    @Test
    @DisplayName("Hasta 2 decimales significativos: 4,50 vale, 1,125 no")
    void decimalesPermitidos() {
        assertThat(Cantidades.tieneDecimalesPermitidos(new BigDecimal("4.50"))).isTrue();
        assertThat(Cantidades.tieneDecimalesPermitidos(new BigDecimal("1.125"))).isFalse();
    }

    @Test
    @DisplayName("Para el JSON, sin ceros de más y nunca en notación científica")
    void normalizar() {
        assertThat(Cantidades.normalizar(new BigDecimal("20.00")).toPlainString()).isEqualTo("20");
        assertThat(Cantidades.normalizar(new BigDecimal("20.00")).toString()).isEqualTo("20");
        assertThat(Cantidades.normalizar(new BigDecimal("4.50")).toString()).isEqualTo("4.5");
        assertThat(Cantidades.normalizar(null)).isNull();
    }

    @Test
    @DisplayName("Para leer: con coma decimal y punto de miles, como se escribe en Argentina")
    void enTexto() {
        assertThat(Cantidades.enTexto(new BigDecimal("20.00"))).isEqualTo("20");
        assertThat(Cantidades.enTexto(new BigDecimal("4.50"))).isEqualTo("4,5");
        assertThat(Cantidades.enTexto(new BigDecimal("1250.75"))).isEqualTo("1.250,75");
    }

    @Test
    @DisplayName("Solo los kilos y los litros (y sus sinónimos) aceptan decimales; sin unidad, se toma como unidades")
    void unidadesQueAdmitenDecimales() {
        assertThat(Categoria.Unidades.admiteDecimales("Kilos")).isTrue();
        assertThat(Categoria.Unidades.admiteDecimales("lts")).isTrue();
        assertThat(Categoria.Unidades.admiteDecimales("unidades")).isFalse();
        assertThat(Categoria.Unidades.admiteDecimales(null)).isFalse();
        assertThat(Categoria.Unidades.aceptaCantidad("kg", new BigDecimal("4.5"))).isTrue();
        assertThat(Categoria.Unidades.aceptaCantidad("unidades", new BigDecimal("3.4"))).isFalse();
        assertThat(Categoria.Unidades.aceptaCantidad("unidades", new BigDecimal("3.0"))).isTrue();
    }
}
