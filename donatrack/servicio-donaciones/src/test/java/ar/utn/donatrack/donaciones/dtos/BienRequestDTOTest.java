package ar.utn.donatrack.donaciones.dtos;

import ar.utn.donatrack.donaciones.dtos.request.BienRequestDTO;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import ar.utn.donatrack.donaciones.models.donacion.bien.TipoBien;
import ar.utn.donatrack.donaciones.util.FechaHoraArgentina;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("BienRequestDTO: la categoría define el tipo de bien y su dato propio")
class BienRequestDTOTest {

    private static final LocalDate EN_UN_ANIO = FechaHoraArgentina.hoy().plusYears(1);

    private final Validator validador = Validation.buildDefaultValidatorFactory().getValidator();

    private BienRequestDTO bien(String subcategoria, String unidad, Boolean esNuevo, LocalDate vencimiento) {
        BienRequestDTO dto = new BienRequestDTO();
        dto.setSubcategoria(subcategoria);
        dto.setCantidad(BigDecimal.valueOf(1));
        dto.setUnidad(unidad);
        dto.setEsNuevo(esNuevo);
        dto.setFechaVencimiento(vencimiento);
        return dto;
    }

    private BienRequestDTO arroz(Boolean esNuevo, LocalDate vencimiento) {
        return bien("arroz", "kg", esNuevo, vencimiento);
    }

    private Set<ConstraintViolation<BienRequestDTO>> validar(BienRequestDTO dto) {
        return validador.validate(dto);
    }

    private static boolean falla(Set<ConstraintViolation<BienRequestDTO>> violaciones, String regla) {
        return violaciones.stream().anyMatch(v -> v.getPropertyPath().toString().equals(regla));
    }

    @Test
    @DisplayName("sin tipo, se toma el de la categoría y no el del dato que venga")
    void tipoDeLaCategoria() {
        assertThat(arroz(true, null).tipoResuelto()).isEqualTo(TipoBien.PERECIBLE);
        assertThat(bien("Camperas", "unidades", null, EN_UN_ANIO).tipoResuelto()).isEqualTo(TipoBien.CON_ESTADO);
        assertThat(bien("Jabón", "unidades", true, null).tipoResuelto()).isEqualTo(TipoBien.GENERICO);
        assertThat(bien("Medicamentos", "unidades", null, null).tipoResuelto()).isEqualTo(TipoBien.PERECIBLE);
        assertThat(bien("Equipo de pesca", "unidades", null, null).tipoResuelto()).isEqualTo(TipoBien.CON_ESTADO);
    }

    @Nested
    @DisplayName("Cada categoría pide su dato")
    class DatoPropio {

        @Test
        @DisplayName("un alimento lleva fecha de vencimiento: sin fecha o con nuevo/usado no pasa")
        void alimento() {
            assertThat(validar(arroz(null, EN_UN_ANIO))).isEmpty();
            assertThat(falla(validar(arroz(null, null)), "datosCoherentesConElTipo")).isTrue();
            assertThat(falla(validar(arroz(true, null)), "datosCoherentesConElTipo")).as("alimento nuevo").isTrue();
            assertThat(validar(arroz(true, EN_UN_ANIO))).as("fecha y nuevo a la vez").isNotEmpty();
        }

        @Test
        @DisplayName("un medicamento se mide en unidades y lleva fecha de vencimiento")
        void medicamento() {
            assertThat(validar(bien("Medicamentos", "unidades", null, EN_UN_ANIO))).isEmpty();
            assertThat(validar(bien("Remedios", "unidades", null, null))).isNotEmpty();
            assertThat(falla(validar(bien("Medicamentos", "kg", null, EN_UN_ANIO)), "unidadAcordeALaCategoria"))
                    .isTrue();
        }

        @Test
        @DisplayName("la ropa, los muebles y lo desconocido llevan nuevo/usado y no fecha")
        void conEstado() {
            assertThat(validar(bien("Camperas", "unidades", false, null))).isEmpty();
            assertThat(validar(bien("Equipo de pesca", "kg", true, null))).isEmpty();
            assertThat(validar(bien("Camperas", "unidades", null, null))).isNotEmpty();
            assertThat(falla(validar(bien("Sillas", "unidades", null, EN_UN_ANIO)), "datosCoherentesConElTipo"))
                    .as("mueble perecedero").isTrue();
        }

        @Test
        @DisplayName("la higiene no lleva ni fecha ni nuevo/usado")
        void higiene() {
            assertThat(validar(bien("Higiene personal", "unidades", null, null))).isEmpty();
            assertThat(validar(bien("Shampoo", "unidades", true, null))).isNotEmpty();
            assertThat(validar(bien("Shampoo", "unidades", null, EN_UN_ANIO))).isNotEmpty();
        }
    }

    @Test
    @DisplayName("el tipo explícito tiene que ser el de la categoría")
    void tipoExplicito() {
        BienRequestDTO perecible = arroz(null, EN_UN_ANIO);
        perecible.setTipo(TipoBien.PERECIBLE);
        assertThat(validar(perecible)).isEmpty();

        BienRequestDTO arrozConEstado = arroz(true, null);
        arrozConEstado.setTipo(TipoBien.CON_ESTADO);
        assertThat(falla(validar(arrozConEstado), "tipoAcordeALaCategoria")).isTrue();

        BienRequestDTO arrozGenerico = arroz(null, null);
        arrozGenerico.setTipo(TipoBien.GENERICO);
        assertThat(falla(validar(arrozGenerico), "tipoAcordeALaCategoria")).isTrue();
    }

    @Test
    @DisplayName("la unidad tiene que ir con lo que se dona: arroz en kg sí, en litros no; ya no hay cajas")
    void unidadAcordeALaCategoria() {
        BienRequestDTO arroz = arroz(null, EN_UN_ANIO);
        arroz.setUnidad("litros");
        assertThat(falla(validar(arroz), "unidadAcordeALaCategoria")).isTrue();

        BienRequestDTO remeras = bien("Remeras", "litros", true, null);
        assertThat(validar(remeras)).isNotEmpty();
        remeras.setUnidad("unidad");
        assertThat(validar(remeras)).isEmpty();

        assertThat(falla(validar(bien("Cuadernos", "cajas", true, null)), "unidadAcordeALaCategoria")).isTrue();
        assertThat(falla(validar(bien("Jabón", "cajas", null, null)), "unidadAcordeALaCategoria")).isTrue();
    }

    @Test
    @DisplayName("kilos y litros llevan hasta 2 decimales; lo que va en unidades, solo enteros")
    void cantidadConDecimales() {
        BienRequestDTO harina = arroz(null, EN_UN_ANIO);
        harina.setCantidad(new BigDecimal("4.5"));
        assertThat(validar(harina)).isEmpty();

        BienRequestDTO leche = bien("Leche", "litros", null, EN_UN_ANIO);
        leche.setCantidad(new BigDecimal("12.25"));
        assertThat(validar(leche)).isEmpty();

        BienRequestDTO camperas = bien("Camperas", "unidades", false, null);
        camperas.setCantidad(new BigDecimal("2.5"));
        assertThat(falla(validar(camperas), "cantidadEnteraSiSeMideEnUnidades")).isTrue();
        camperas.setCantidad(new BigDecimal("2.00"));
        assertThat(validar(camperas)).isEmpty();

        BienRequestDTO demasiadosDecimales = arroz(null, EN_UN_ANIO);
        demasiadosDecimales.setCantidad(new BigDecimal("1.125"));
        assertThat(falla(validar(demasiadosDecimales), "cantidad")).isTrue();

        BienRequestDTO cero = arroz(null, EN_UN_ANIO);
        cero.setCantidad(BigDecimal.ZERO);
        assertThat(falla(validar(cero), "cantidad")).isTrue();
    }

    @Test
    @DisplayName("un perecedero ya vencido no se registra; vencer hoy sí se permite")
    void vencimientoPasado() {
        LocalDate hoy = FechaHoraArgentina.hoy();
        assertThat(validar(arroz(null, hoy.minusDays(1)))).isNotEmpty();
        assertThat(validar(arroz(null, hoy))).isEmpty();
    }

    @Nested
    @DisplayName("La categoría elegida en el formulario")
    class CategoriaElegida {

        private BienRequestDTO conCategoria(String categoria, String subcategoria, String unidad, Boolean esNuevo,
                                            LocalDate vencimiento) {
            BienRequestDTO dto = bien(subcategoria, unidad, esNuevo, vencimiento);
            dto.setCategoria(categoria);
            return dto;
        }

        @Test
        @DisplayName("las subcategorías del selector ya se conocen: «Aguas» es una bebida y lleva fecha")
        void delSelector() {
            assertThat(validar(bien("Aguas", "litros", null, EN_UN_ANIO))).isEmpty();
            assertThat(validar(bien("Huevos", "kg", null, EN_UN_ANIO))).isEmpty();
            assertThat(validar(bien("Analgésicos", "unidades", null, EN_UN_ANIO))).isEmpty();
            assertThat(validar(bien("Jabones", "unidades", null, null))).isEmpty();
        }

        @Test
        @DisplayName("una subcategoría nueva toma los datos de la categoría elegida")
        void nuevaEnSuCategoria() {
            BienRequestDTO aguaSaborizada = conCategoria("BEBIDAS", "Agua saborizada", "litros", null, EN_UN_ANIO);

            assertThat(validar(aguaSaborizada)).isEmpty();
            assertThat(aguaSaborizada.tipoResuelto()).isEqualTo(TipoBien.PERECIBLE);
            assertThat(aguaSaborizada.categoriaIndicada()).isEqualTo(Categoria.BEBIDAS);
            assertThat(validar(bien("Agua saborizada", "litros", null, EN_UN_ANIO)))
                    .as("sin categoría se deduce OTROS, que pide nuevo o usado").isNotEmpty();
        }

        @Test
        @DisplayName("se acepta por código o por nombre, y una que no existe no pasa")
        void codigoONombre() {
            assertThat(validar(conCategoria("Bebidas y líquidos", "Soda", "litros", null, EN_UN_ANIO))).isEmpty();
            assertThat(falla(validar(conCategoria("ELECTRONICA", "Radio", "unidades", true, null)),
                    "categoriaConocida")).isTrue();
        }

        @Test
        @DisplayName("la unidad tiene que ir con la categoría elegida")
        void unidadDeLaElegida() {
            assertThat(falla(validar(conCategoria("BEBIDAS", "Soda", "kg", null, EN_UN_ANIO)),
                    "unidadAcordeALaCategoria")).isTrue();
        }
    }
}
