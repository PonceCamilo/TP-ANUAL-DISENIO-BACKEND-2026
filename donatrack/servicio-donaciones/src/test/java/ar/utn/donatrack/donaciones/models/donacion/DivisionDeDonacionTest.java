package ar.utn.donatrack.donaciones.models.donacion;

import ar.utn.donatrack.donaciones.exceptions.donacionesExceptions.DivisionInvalidaException;
import ar.utn.donatrack.donaciones.models.donacion.bien.BienGenerico;
import ar.utn.donatrack.donaciones.models.donacion.bien.BienPerecible;
import ar.utn.donatrack.donaciones.models.donacion.estado.EstadosDonacion;
import ar.utn.donatrack.donaciones.models.categoria.Subcategoria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Entrega 6: dividir una donación para repartirla entre varias entidades. */
@DisplayName("Dividir una donación")
class DivisionDeDonacionTest {

    private final UUID donante = UUID.randomUUID();

    private Donacion donacionConArrozYFideos() {
        Donacion donacion = new Donacion();
        donacion.setIdDonante(donante);
        donacion.setSubcategoria(new Subcategoria("Alimentos"));
        donacion.setDescripcion("Alimentos secos");
        donacion.agregarBien(BienPerecible.builder().subcategoria(new Subcategoria("Alimentos"))
                .descripcion("Arroz").cantidad(BigDecimal.valueOf(10)).unidad("kg").fechaVencimiento(LocalDate.now().plusMonths(6)).build());
        donacion.agregarBien(BienGenerico.builder().subcategoria(new Subcategoria("Alimentos"))
                .descripcion("Fideos").cantidad(BigDecimal.valueOf(4)).unidad("paquetes").build());
        return donacion;
    }

    @Test
    @DisplayName("Pasa la cantidad pedida a una donación nueva de la misma persona, en depósito")
    void separaLaParte() {
        Donacion original = donacionConArrozYFideos();
        UUID arroz = original.getBienes().get(0).getId();
        UUID fideos = original.getBienes().get(1).getId();

        Donacion parte = original.dividir(Map.of(arroz, BigDecimal.valueOf(4), fideos, BigDecimal.valueOf(4)));

        assertThat(parte.getIdDonante()).isEqualTo(donante);
        assertThat(parte.getEstadoNombre()).isEqualTo(EstadosDonacion.EN_DEPOSITO);
        assertThat(parte.getBienes()).extracting(b -> b.getDescripcion() + ":" + b.getCantidad())
                .containsExactly("Arroz:4", "Fideos:4");
        assertThat(parte.getBienes().get(0)).isInstanceOf(BienPerecible.class);
        assertThat(parte.getBienes().get(0).getId()).isNotEqualTo(arroz);
        // Los fideos pasaron enteros: salen de la original.
        assertThat(original.getBienes()).extracting(b -> b.getDescripcion() + ":" + b.getCantidad())
                .containsExactly("Arroz:6");
        assertThat(parte.resumen()).isEqualTo("4 kg de Arroz, 4 paquetes de Fideos");
    }

    @Test
    @DisplayName("No deja una de las dos partes vacía ni pasa más de lo que hay")
    void cantidadesInvalidas() {
        Donacion original = donacionConArrozYFideos();
        UUID arroz = original.getBienes().get(0).getId();
        UUID fideos = original.getBienes().get(1).getId();

        assertThatThrownBy(() -> original.dividir(Map.of(arroz, BigDecimal.TEN, fideos, BigDecimal.valueOf(4))))
                .isInstanceOf(DivisionInvalidaException.class).hasMessageContaining("Tiene que quedar algo");
        assertThatThrownBy(() -> donacionConArrozYFideos().dividir(Map.of(UUID.randomUUID(), BigDecimal.ONE)))
                .isInstanceOf(DivisionInvalidaException.class).hasMessageContaining("no es de esta donación");
        Donacion otra = donacionConArrozYFideos();
        assertThatThrownBy(() -> otra.dividir(Map.of(otra.getBienes().get(0).getId(), BigDecimal.valueOf(11))))
                .isInstanceOf(DivisionInvalidaException.class).hasMessageContaining("como mucho 10");
    }

    @Test
    @DisplayName("De los kilos se separan decimales: de 10 kg de arroz pasan 2,25 y quedan 7,75")
    void separaDecimales() {
        Donacion original = donacionConArrozYFideos();
        UUID arroz = original.getBienes().get(0).getId();

        Donacion parte = original.dividir(Map.of(arroz, new BigDecimal("2.25")));

        assertThat(parte.getBienes().getFirst().getCantidad()).isEqualByComparingTo("2.25");
        assertThat(original.getBienes().getFirst().getCantidad()).isEqualByComparingTo("7.75");
        assertThat(parte.resumen()).isEqualTo("2,25 kg de Arroz");
    }

    @Test
    @DisplayName("Lo que se mide en unidades se separa en enteros, y nunca más de 2 decimales")
    void separaEnterosSiSonUnidades() {
        Donacion original = donacionConArrozYFideos();
        UUID arroz = original.getBienes().get(0).getId();
        UUID fideos = original.getBienes().get(1).getId();

        assertThatThrownBy(() -> original.dividir(Map.of(fideos, new BigDecimal("1.5"))))
                .isInstanceOf(DivisionInvalidaException.class).hasMessageContaining("unidades enteras");
        assertThatThrownBy(() -> original.dividir(Map.of(arroz, new BigDecimal("1.125"))))
                .isInstanceOf(DivisionInvalidaException.class).hasMessageContaining("hasta 2 decimales");
        // 2,00 paquetes es un entero escrito con decimales: vale.
        assertThat(original.dividir(Map.of(fideos, new BigDecimal("2.00"))).getBienes().getFirst().getCantidad())
                .isEqualByComparingTo("2");
    }

    @Test
    @DisplayName("Solo se divide mientras está en depósito")
    void soloEnDeposito() {
        Donacion original = donacionConArrozYFideos();
        UUID arroz = original.getBienes().get(0).getId();
        original.cambiarEstado("ASIGNACION_REALIZADA", "asignar", null);

        assertThatThrownBy(() -> original.dividir(Map.of(arroz, BigDecimal.ONE)))
                .isInstanceOf(DivisionInvalidaException.class).hasMessageContaining("en depósito");
    }
}
