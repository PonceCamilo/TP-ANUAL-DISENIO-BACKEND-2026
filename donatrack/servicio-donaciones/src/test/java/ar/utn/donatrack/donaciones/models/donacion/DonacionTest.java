package ar.utn.donatrack.donaciones.models.donacion;

import ar.utn.donatrack.donaciones.exceptions.cambioEstadosExceptions.TransicionReservadaException;
import ar.utn.donatrack.donaciones.models.donacion.bien.Bien;
import ar.utn.donatrack.donaciones.exceptions.donacionesExceptions.DonacionNoModificableException;
import ar.utn.donatrack.donaciones.exceptions.donacionesExceptions.DonacionSinBienesVencidosException;
import ar.utn.donatrack.donaciones.exceptions.donacionesExceptions.BienNoEncontradoException;
import ar.utn.donatrack.donaciones.exceptions.donacionesExceptions.BienIncompatibleConDonacionException;
import ar.utn.donatrack.donaciones.exceptions.cambioEstadosExceptions.TransicionDeEstadoIlegalException;
import ar.utn.donatrack.donaciones.exceptions.cambioEstadosExceptions.FaltaJustificacionException;
import ar.utn.donatrack.donaciones.models.categoria.Subcategoria;
import ar.utn.donatrack.donaciones.models.donacion.bien.BienConEstado;
import ar.utn.donatrack.donaciones.models.donacion.bien.BienGenerico;
import ar.utn.donatrack.donaciones.models.donacion.bien.BienPerecible;
import ar.utn.donatrack.donaciones.models.entidad.EntidadBeneficiaria;
import ar.utn.donatrack.donaciones.util.FechaHoraArgentina;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests del comportamiento propio de la Donación (modelo rico).
 *
 * Tras el refactor de Entrega 3, la Donación dejó de ser un contenedor de datos:
 * ahora sabe cambiar su propio estado, registrar el historial de esos cambios,
 * asignarse a una entidad, corregir sus bienes y atender los avisos de logística.
 *
 * Estas pruebas cubren esos métodos. La lógica de qué transiciones son válidas
 * está probada aparte en EstadoDonacionBaseTest; acá se verifica cómo la
 * Donación *usa* esa máquina de estados.
 */
@DisplayName("Donacion - comportamiento del modelo rico")
class DonacionTest {

    private Donacion donacion;

    @BeforeEach
    void crearDonacionEnDeposito() {
        donacion = new Donacion();
        donacion.setIdDonante(UUID.randomUUID());
        donacion.setDescripcion("Donación de prueba");
        donacion.setSubcategoria(new Subcategoria("arroz"));
    }

    @Nested
    @DisplayName("reemplazarBien(): corregir un bien sin romper la segmentación")
    class ReemplazarBien {

        private Bien generico(String subcategoria) {
            return BienGenerico.builder().subcategoria(new Subcategoria(subcategoria))
                    .descripcion("bien").cantidad(BigDecimal.valueOf(1)).unidad("kg").build();
        }

        private Bien perecedero(String subcategoria, LocalDate vence) {
            return BienPerecible.builder().subcategoria(new Subcategoria(subcategoria))
                    .descripcion("bien").cantidad(BigDecimal.valueOf(1)).unidad("kg").fechaVencimiento(vence).build();
        }

        @Test
        @DisplayName("Reemplaza el bien indicado; el nuevo conserva su propio id")
        void reemplaza() {
            Bien original = generico("arroz");
            donacion.agregarBien(original);
            Bien corregido = generico("arroz");

            donacion.reemplazarBien(original.getId(), corregido);

            assertThat(donacion.getBienes()).containsExactly(corregido);
        }

        @Test
        @DisplayName("Un id que no es de la donación es un 404")
        void bienInexistente() {
            donacion.agregarBien(generico("arroz"));

            assertThatThrownBy(() -> donacion.reemplazarBien(UUID.randomUUID(), generico("arroz")))
                    .isInstanceOf(BienNoEncontradoException.class);
        }

        @Test
        @DisplayName("El bien no puede cambiar de subcategoría: la donación tiene una sola")
        void otraSubcategoria() {
            Bien original = generico("arroz");
            donacion.agregarBien(original);

            assertThatThrownBy(() -> donacion.reemplazarBien(original.getId(), generico("fideos")))
                    .isInstanceOf(BienIncompatibleConDonacionException.class);
        }

        @Test
        @DisplayName("Con otros bienes, el corregido tiene que compartir su vencimiento")
        void rompeLaSegmentacion() {
            Bien uno = perecedero("arroz", LocalDate.of(2027, 1, 1));
            Bien otro = perecedero("arroz", LocalDate.of(2027, 1, 1));
            donacion.agregarBien(uno);
            donacion.agregarBien(otro);

            assertThatThrownBy(() -> donacion.reemplazarBien(uno.getId(), perecedero("arroz", LocalDate.of(2028, 1, 1))))
                    .isInstanceOf(BienIncompatibleConDonacionException.class);
        }

        @Test
        @DisplayName("Fuera del depósito los bienes ya no se modifican")
        void fueraDelDeposito() {
            Bien original = generico("arroz");
            donacion.agregarBien(original);
            donacion.cambiarEstado("VENCIDA", "vencida", null);

            assertThatThrownBy(() -> donacion.reemplazarBien(original.getId(), generico("arroz")))
                    .isInstanceOf(DonacionNoModificableException.class);
        }

        @Test
        @DisplayName("Los bienes y el historial se leen pero no se modifican desde afuera")
        void listasDeSoloLectura() {
            donacion.agregarBien(generico("arroz"));

            assertThatThrownBy(() -> donacion.getBienes().add(generico("arroz")))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> donacion.getHistorialEstados().clear())
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThat(donacion.getBienes()).hasSize(1);
        }
    }

    @Nested
    @DisplayName("Entrega 7 - corregirDatos(): corregir lo que se cargó mal, con la donación en el depósito")
    class CorregirDatos {

        private Bien campera() {
            return BienConEstado.builder().subcategoria(new Subcategoria("Abrigo"))
                    .descripcion("Campera").cantidad(BigDecimal.valueOf(3)).unidad("unidades").esNuevo(false).build();
        }

        private Bien agua(String cantidad, LocalDate vence) {
            return BienPerecible.builder().subcategoria(new Subcategoria("Agua"))
                    .descripcion("Agua mineral").cantidad(new BigDecimal(cantidad)).unidad("litros")
                    .fechaVencimiento(vence).build();
        }

        @BeforeEach
        void deAbrigo() {
            donacion.setSubcategoria(new Subcategoria("Abrigo"));
            donacion.agregarBien(campera());
        }

        @Test
        @DisplayName("Cambia la subcategoría y los bienes, y el historial dice cómo estaba y por qué")
        void cambiaDeSubcategoria() {
            Bien corregido = agua("6", LocalDate.of(2027, 5, 1));

            donacion.corregirDatos(java.util.List.of(corregido), "Eran botellas de agua");

            assertThat(donacion.getSubcategoria()).isEqualTo(new Subcategoria("Agua"));
            assertThat(donacion.getBienes()).containsExactly(corregido);
            assertThat(donacion.getEstado().nombre()).isEqualTo("EN_DEPOSITO");
            CambioEstado ultimo = donacion.getHistorialEstados().getLast();
            assertThat(ultimo.getNombreTransicion()).isEqualTo("Corrección de datos");
            assertThat(ultimo.getEstadoPrevio().nombre()).isEqualTo("EN_DEPOSITO");
            assertThat(ultimo.getEstado().nombre()).isEqualTo("EN_DEPOSITO");
            assertThat(ultimo.getJustificacion())
                    .isEqualTo("Abrigo → Agua. Antes: 3 unidades de Campera. Motivo: Eran botellas de agua");
        }

        @Test
        @DisplayName("Sin cambio de subcategoría (nuevo en vez de usado), el historial no lo menciona")
        void mismaSubcategoria() {
            Bien nueva = BienConEstado.builder().subcategoria(new Subcategoria("abrigo"))
                    .descripcion("Campera").cantidad(BigDecimal.valueOf(3)).unidad("unidades").esNuevo(true).build();

            donacion.corregirDatos(java.util.List.of(nueva), "Estaban sin uso");

            assertThat(donacion.getHistorialEstados().getLast().getJustificacion())
                    .isEqualTo("Antes: 3 unidades de Campera. Motivo: Estaban sin uso");
        }

        @Test
        @DisplayName("Deja el evento para descartar las candidatas calculadas con los datos viejos")
        void evento() {
            donacion.corregirDatos(java.util.List.of(agua("6", LocalDate.of(2027, 5, 1))), "Eran botellas de agua");

            assertThat(donacion.eventosPendientes())
                    .contains(new ar.utn.donatrack.donaciones.models.donacion.eventos.DonacionCorregida(
                            donacion.getId(), donacion.getIdDonante()));
        }

        @Test
        @DisplayName("El motivo es obligatorio")
        void sinMotivo() {
            assertThatThrownBy(() -> donacion.corregirDatos(java.util.List.of(agua("6", LocalDate.of(2027, 5, 1))), " "))
                    .isInstanceOf(FaltaJustificacionException.class);
            assertThat(donacion.getBienes()).hasSize(1);
        }

        @Test
        @DisplayName("Los bienes corregidos tienen que formar una sola donación (mismo vencimiento)")
        void mezclados() {
            java.util.List<Bien> mezclados = java.util.List.of(
                    agua("6", LocalDate.of(2027, 5, 1)), agua("2", LocalDate.of(2027, 8, 1)));

            assertThatThrownBy(() -> donacion.corregirDatos(mezclados, "Eran botellas de agua"))
                    .isInstanceOf(ar.utn.donatrack.donaciones.exceptions.donacionesExceptions.CorreccionInvalidaException.class)
                    .hasMessageContaining("repartí la donación");
            assertThat(donacion.getSubcategoria()).isEqualTo(new Subcategoria("Abrigo"));
        }

        @Test
        @DisplayName("Fuera del depósito no se corrige")
        void fueraDelDeposito() {
            donacion.asignarA(EntidadBeneficiaria.builder().id(UUID.randomUUID()).razonSocial("Comedor").build());

            assertThatThrownBy(() -> donacion.corregirDatos(java.util.List.of(agua("6", LocalDate.of(2027, 5, 1))),
                    "Eran botellas de agua"))
                    .isInstanceOf(DonacionNoModificableException.class);
        }
    }

    @Nested
    @DisplayName("Entrega 7 - darDeBaja(): con motivo")
    class Baja {

        @Test
        @DisplayName("Guarda el motivo y lo pasa en el evento")
        void conMotivo() {
            donacion.darDeBaja("  Llegó rota  ");

            assertThat(donacion.estaDadaDeBaja()).isTrue();
            assertThat(donacion.getMotivoBaja()).isEqualTo("Llegó rota");
            assertThat(donacion.eventosPendientes()).contains(
                    new ar.utn.donatrack.donaciones.models.donacion.eventos.DonacionDadaDeBaja(donacion.getId(), "Llegó rota"));
        }

        @Test
        @DisplayName("Sin motivo no se da de baja")
        void sinMotivo() {
            assertThatThrownBy(() -> donacion.darDeBaja(null)).isInstanceOf(FaltaJustificacionException.class);
            assertThatThrownBy(() -> donacion.darDeBaja("")).isInstanceOf(FaltaJustificacionException.class);
            assertThat(donacion.estaDadaDeBaja()).isFalse();
        }

        @Test
        @DisplayName("Dar de baja dos veces conserva el primer motivo")
        void dosVeces() {
            donacion.darDeBaja("Llegó rota");
            donacion.darDeBaja("Otro motivo");

            assertThat(donacion.getMotivoBaja()).isEqualTo("Llegó rota");
        }
    }

    @Nested
    @DisplayName("tieneBienesVencidosAl(): perecederos vencidos")
    class BienesVencidos {

        @Test
        @DisplayName("Detecta un perecedero vencido antes de la fecha; vencer ese mismo día no cuenta")
        void detectaVencidos() {
            donacion.agregarBien(BienPerecible.builder().subcategoria(new Subcategoria("arroz"))
                    .descripcion("arroz").cantidad(BigDecimal.valueOf(1)).unidad("kg").fechaVencimiento(LocalDate.of(2026, 5, 10)).build());

            assertThat(donacion.tieneBienesVencidosAl(LocalDate.of(2026, 5, 11))).isTrue();
            assertThat(donacion.tieneBienesVencidosAl(LocalDate.of(2026, 5, 10))).isFalse();
        }

        @Test
        @DisplayName("Los bienes que no vencen nunca cuentan como vencidos")
        void noPerecederos() {
            donacion.agregarBien(BienGenerico.builder().subcategoria(new Subcategoria("arroz"))
                    .descripcion("arroz").cantidad(BigDecimal.valueOf(1)).unidad("kg").build());

            assertThat(donacion.tieneBienesVencidosAl(LocalDate.of(2099, 1, 1))).isFalse();
        }
    }

    @Nested
    @DisplayName("cambiarEstadoManualmente(): lo que puede hacer la persona administradora")
    class CambioManual {

        /** Entrega 7: para pasar a VENCIDA hace falta algún bien que ya haya pasado su fecha. */
        private void conAlimentoVencidoHace(int dias) {
            donacion.agregarBien(BienPerecible.builder().subcategoria(new Subcategoria("arroz"))
                    .descripcion("arroz").cantidad(BigDecimal.ONE).unidad("kg")
                    .fechaVencimiento(FechaHoraArgentina.hoy().minusDays(dias)).build());
        }

        @Test
        @DisplayName("No puede pasar a ASIGNACION_REALIZADA: eso se hace asignando")
        void noAsignaAMano() {
            assertThatThrownBy(() -> donacion.cambiarEstadoManualmente("ASIGNACION_REALIZADA", null))
                    .isInstanceOf(TransicionReservadaException.class)
                    .hasMessageContaining("/asignar");
            assertThat(donacion.estaEnEstado("EN_DEPOSITO")).isTrue();
            assertThat(donacion.getHistorialEstados()).isEmpty();
        }

        @Test
        @DisplayName("Sí puede marcarla VENCIDA, como pide el enunciado, si algún bien ya venció")
        void marcaVencida() {
            conAlimentoVencidoHace(2);
            donacion.cambiarEstadoManualmente("VENCIDA", "Se pasó la fecha");

            assertThat(donacion.estaEnEstado("VENCIDA")).isTrue();
        }

        @Test
        @DisplayName("El nombre de la transición manual se deriva del origen y el destino")
        void nombreDerivado() {
            conAlimentoVencidoHace(2);
            donacion.cambiarEstadoManualmente("VENCIDA", "Se pasó la fecha");

            CambioEstado registro = donacion.getHistorialEstados().getLast();
            assertThat(registro.getNombreTransicion()).isEqualTo("Cambio manual de EN_DEPOSITO a VENCIDA");
            assertThat(registro.getEstadoPrevio().nombre()).isEqualTo("EN_DEPOSITO");
            assertThat(registro.getJustificacion()).isEqualTo("Se pasó la fecha");
        }

        @Test
        @DisplayName("Pedir EN_DEPOSITO para una que ya está en depósito no cambia nada ni falla")
        void yaEnDeposito() {
            // Al devolver una entrega, el aviso de logística puede llegar antes que el
            // cambio que hace el front: el segundo no tiene que ser un error.
            donacion.cambiarEstadoManualmente("EN_DEPOSITO", "La devolvió la administración");

            assertThat(donacion.estaEnEstado("EN_DEPOSITO")).isTrue();
            assertThat(donacion.getHistorialEstados()).isEmpty();
            assertThat(donacion.eventosPendientes()).isEmpty();
        }

        @Test
        @DisplayName("Repetir otro estado sigue siendo una transición ilegal")
        void otroEstadoRepetido() {
            conAlimentoVencidoHace(2);
            donacion.cambiarEstadoManualmente("VENCIDA", "Se pasó la fecha");

            assertThatThrownBy(() -> donacion.cambiarEstadoManualmente("VENCIDA", "otra vez"))
                    .isInstanceOf(TransicionDeEstadoIlegalException.class);
            assertThat(donacion.getHistorialEstados()).hasSize(1);
        }

        @Test
        @DisplayName("Entrega 7: una campera no se puede marcar VENCIDA")
        void sinPerecederosNoVence() {
            donacion.agregarBien(BienGenerico.builder().subcategoria(new Subcategoria("arroz"))
                    .descripcion("campera").cantidad(BigDecimal.ONE).unidad("unidades").build());

            assertThatThrownBy(() -> donacion.cambiarEstadoManualmente("VENCIDA", "Está rota"))
                    .isInstanceOf(DonacionSinBienesVencidosException.class)
                    .hasMessageContaining("no tiene bienes vencidos");
            assertThat(donacion.estaEnEstado("EN_DEPOSITO")).isTrue();
            assertThat(donacion.getHistorialEstados()).isEmpty();
            assertThat(donacion.eventosPendientes()).isEmpty();
        }

        @Test
        @DisplayName("Entrega 7: un alimento que vence en unos meses tampoco, ni uno que vence hoy")
        void alimentoQueNoVencio() {
            donacion.agregarBien(BienPerecible.builder().subcategoria(new Subcategoria("arroz"))
                    .descripcion("fideos").cantidad(BigDecimal.ONE).unidad("kg")
                    .fechaVencimiento(FechaHoraArgentina.hoy().plusMonths(3)).build());
            donacion.agregarBien(BienPerecible.builder().subcategoria(new Subcategoria("arroz"))
                    .descripcion("arroz").cantidad(BigDecimal.ONE).unidad("kg")
                    .fechaVencimiento(FechaHoraArgentina.hoy()).build());

            assertThatThrownBy(() -> donacion.cambiarEstadoManualmente("VENCIDA", null))
                    .isInstanceOf(DonacionSinBienesVencidosException.class);
        }

        @Test
        @DisplayName("Entrega 7: sin motivo, el historial dice cuándo venció (el bien que venció primero)")
        void motivoAutomatico() {
            conAlimentoVencidoHace(2);
            conAlimentoVencidoHace(5);
            String fecha = FechaHoraArgentina.hoy().minusDays(5)
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));

            donacion.cambiarEstadoManualmente("VENCIDA", " ");

            assertThat(donacion.getHistorialEstados().getLast().getJustificacion()).isEqualTo("Venció el " + fecha);
            assertThat(donacion.primerVencimientoPasadoAl(FechaHoraArgentina.hoy()))
                    .contains(FechaHoraArgentina.hoy().minusDays(5));
        }
    }

    @Nested
    @DisplayName("Vuelta al depósito: olvida la asignación y el envío anterior")
    class VueltaAlDeposito {

        private final UUID idEntidad = UUID.randomUUID();
        private final UUID idRuta = UUID.randomUUID();

        /** Asignada, despachada, en ruta y con la entrega fallida. */
        @BeforeEach
        void hastaEntregaFallida() {
            donacion.asignarA(EntidadBeneficiaria.builder().id(idEntidad).razonSocial("Comedor Los Pibes").build());
            donacion.despacharA(ProveedorLogistica.EXTERNA, "EXT-7838BF20");
            donacion.registrarRuta(idRuta);
            donacion.iniciarTraslado("ruta 1");
            donacion.registrarEntregaFallida("nadie en el domicilio");
        }

        @Test
        @DisplayName("Al volver al depósito deja de estar asignada y sin proveedor, seguimiento ni ruta")
        void olvidaTodo() {
            donacion.cambiarEstadoManualmente("EN_DEPOSITO", "La devolvió la administración");

            assertThat(donacion.estaEnEstado("EN_DEPOSITO")).isTrue();
            assertThat(donacion.getIdEntidadBeneficiaria()).isNull();
            assertThat(donacion.getFechaAsignacion()).isNull();
            assertThat(donacion.asignacion()).isEqualTo(Asignacion.NINGUNA);
            assertThat(donacion.getProveedorLogistica()).isNull();
            assertThat(donacion.getIdSeguimientoLogistica()).isNull();
            assertThat(donacion.getIdRutaLogistica()).isNull();
        }

        @Test
        @DisplayName("El historial conserva a qué entidad se había asignado")
        void historialConservaLaEntidad() {
            donacion.cambiarEstadoManualmente("EN_DEPOSITO", "La devolvió la administración");

            assertThat(donacion.getHistorialEstados())
                    .anySatisfy(cambio -> assertThat(cambio.getJustificacion()).contains("Comedor Los Pibes"));
            assertThat(donacion.getHistorialEstados().getLast().getNombreTransicion())
                    .isEqualTo("Cambio manual de ENTREGA_FALLIDA a EN_DEPOSITO");
        }

        @Test
        @DisplayName("Se puede asignar de nuevo, a otra entidad")
        void reasignable() {
            donacion.cambiarEstadoManualmente("EN_DEPOSITO", "La devolvió la administración");
            UUID otra = UUID.randomUUID();

            donacion.asignarA(EntidadBeneficiaria.builder().id(otra).razonSocial("Hogar Santa Ana").build());

            assertThat(donacion.getIdEntidadBeneficiaria()).isEqualTo(otra);
            assertThat(donacion.estaEnEstado("ASIGNACION_REALIZADA")).isTrue();
        }

        @Test
        @DisplayName("Un reintento directo (ENTREGA_FALLIDA a EN_TRASLADO) conserva la entidad y la ruta")
        void reintentoConservaTodo() {
            donacion.iniciarTraslado("ruta 2");

            assertThat(donacion.getIdEntidadBeneficiaria()).isEqualTo(idEntidad);
            assertThat(donacion.getIdRutaLogistica()).isEqualTo(idRuta);
            assertThat(donacion.getProveedorLogistica()).isEqualTo(ProveedorLogistica.EXTERNA);
        }
    }

    @Nested
    @DisplayName("Estado inicial")
    class EstadoInicial {

        @Test
        @DisplayName("Una donación recién creada nace EN_DEPOSITO")
        void naceEnDeposito() {
            // Regla del enunciado: al registrarse, la donación queda "En depósito",
            // lista para ser evaluada por el algoritmo de asignación.
            assertThat(donacion.estaEnEstado("EN_DEPOSITO")).isTrue();
            assertThat(donacion.getEstado().nombre()).isEqualTo("EN_DEPOSITO");
        }

        @Test
        @DisplayName("Una donación recién creada tiene id, fecha y colecciones inicializadas")
        void camposInicializados() {
            // Se verifica que no haya nulls sorpresa: id y fechaDonacion se
            // autogeneran y las listas arrancan vacías (nunca null).
            assertThat(donacion.getId()).isNotNull();
            assertThat(donacion.getFechaDonacion()).isNotNull();
            assertThat(donacion.getBienes()).isEmpty();
            assertThat(donacion.getHistorialEstados()).isEmpty();
        }

        @Test
        @DisplayName("Una donación sin asignar no tiene entidad beneficiaria ni fecha de asignación")
        void sinAsignar() {
            assertThat(donacion.getIdEntidadBeneficiaria()).isNull();
            assertThat(donacion.getFechaAsignacion()).isNull();
        }
    }

    @Nested
    @DisplayName("cambiarEstado() - delega en el State y registra el historial")
    class CambiarEstado {

        @Test
        @DisplayName("Un cambio de estado válido actualiza el estado actual")
        void cambioValidoActualizaEstado() {
            donacion.cambiarEstado("ASIGNACION_REALIZADA", "asignar", "Asignada a Comedor X");

            assertThat(donacion.estaEnEstado("ASIGNACION_REALIZADA")).isTrue();
        }

        @Test
        @DisplayName("Cada cambio deja una entrada en el historial con estado previo, nuevo y justificación")
        void cambioRegistraHistorial() {
            // La trazabilidad es un requisito explícito del enunciado: se debe poder
            // reconstruir todo el recorrido de la donación.
            donacion.cambiarEstado("ASIGNACION_REALIZADA", "asignar", "Asignada a Comedor X");

            assertThat(donacion.getHistorialEstados()).hasSize(1);

            CambioEstado registro = donacion.getHistorialEstados().getFirst();
            assertThat(registro.getEstadoPrevio().nombre()).isEqualTo("EN_DEPOSITO");
            assertThat(registro.getEstado().nombre()).isEqualTo("ASIGNACION_REALIZADA");
            assertThat(registro.getNombreTransicion()).isEqualTo("asignar");
            assertThat(registro.getJustificacion()).isEqualTo("Asignada a Comedor X");
        }

        @Test
        @DisplayName("El historial acumula los cambios en orden cronológico")
        void historialAcumulaEnOrden() {
            donacion.cambiarEstado("ASIGNACION_REALIZADA", "asignar", null);
            donacion.cambiarEstado("LISTA_PARA_ENTREGAR", "planificar", null);
            donacion.cambiarEstado("EN_TRASLADO", "iniciar ruta", null);

            assertThat(donacion.getHistorialEstados())
                    .extracting(c -> c.getEstado().nombre())
                    .containsExactly("ASIGNACION_REALIZADA", "LISTA_PARA_ENTREGAR", "EN_TRASLADO");
        }

        @Test
        @DisplayName("Una transición ilegal deja la donación intacta: ni cambia el estado ni suma historial")
        void transicionIlegalNoDejaRastro() {
            // Verificación importante: como el State lanza la excepción ANTES de que
            // se agregue el registro, la donación no queda en un estado inconsistente.
            assertThatThrownBy(() -> donacion.cambiarEstado("ENTREGADA", "entregar", null))
                    .isInstanceOf(TransicionDeEstadoIlegalException.class);

            assertThat(donacion.estaEnEstado("EN_DEPOSITO")).isTrue();
            assertThat(donacion.getHistorialEstados()).isEmpty();
        }

        @Test
        @DisplayName("Marcar ENTREGA_FALLIDA sin justificación falla y no modifica la donación")
        void entregaFallidaSinJustificacionNoDejaRastro() {
            donacion.cambiarEstado("ASIGNACION_REALIZADA", "asignar", null);
            donacion.cambiarEstado("LISTA_PARA_ENTREGAR", "planificar", null);
            donacion.cambiarEstado("EN_TRASLADO", "iniciar ruta", null);

            assertThatThrownBy(() -> donacion.cambiarEstado("ENTREGA_FALLIDA", "fallar", null))
                    .isInstanceOf(FaltaJustificacionException.class);

            assertThat(donacion.estaEnEstado("EN_TRASLADO")).isTrue();
            assertThat(donacion.getHistorialEstados()).hasSize(3);
        }
    }

    @Nested
    @DisplayName("asignarA() - asignación a una entidad beneficiaria")
    class AsignarA {

        private EntidadBeneficiaria entidad;

        @BeforeEach
        void crearEntidad() {
            entidad = EntidadBeneficiaria.builder()
                    .id(UUID.randomUUID())
                    .razonSocial("Comedor Los Pibes")
                    .build();
        }

        @Test
        @DisplayName("Asignar guarda el id de la entidad, la fecha y pasa a ASIGNACION_REALIZADA en un solo paso")
        void asignarHaceLasTresCosas() {
            // asignarA() encapsula las tres operaciones para que ningún service pueda
            // olvidarse de una y dejar la donación asignada pero con el estado viejo.
            donacion.asignarA(entidad);

            assertThat(donacion.getIdEntidadBeneficiaria()).isEqualTo(entidad.getId());
            assertThat(donacion.getFechaAsignacion()).isEqualTo(FechaHoraArgentina.hoy());
            assertThat(donacion.estaEnEstado("ASIGNACION_REALIZADA")).isTrue();
        }

        @Test
        @DisplayName("La justificación registrada menciona a la entidad asignada")
        void justificacionMencionaLaEntidad() {
            donacion.asignarA(entidad);

            assertThat(donacion.getHistorialEstados().getFirst().getJustificacion())
                    .contains("Comedor Los Pibes");
        }

        @Test
        @DisplayName("No se puede asignar una donación que ya fue asignada")
        void noSePuedeAsignarDosVeces() {
            // La segunda llamada intenta ASIGNACION_REALIZADA -> ASIGNACION_REALIZADA,
            // que no es una transición contemplada por la máquina de estados.
            donacion.asignarA(entidad);

            assertThatThrownBy(() -> donacion.asignarA(entidad))
                    .isInstanceOf(TransicionDeEstadoIlegalException.class);
        }
    }

    @Nested
    @DisplayName("Avisos de logística: idempotentes")
    class AvisosDeLogistica {

        private void hastaListaParaEntregar() {
            donacion.cambiarEstado("ASIGNACION_REALIZADA", "asignar", null);
            donacion.despacharA(ProveedorLogistica.DONATRACK, "SEG-1");
        }

        @Test
        @DisplayName("Inicio de ruta: la primera vez pasa a EN_TRASLADO, la repetida no hace nada")
        void inicioDeRuta() {
            hastaListaParaEntregar();

            assertThat(donacion.iniciarTraslado("ruta 1")).isTrue();
            assertThat(donacion.iniciarTraslado("ruta 1")).isFalse();
            assertThat(donacion.estaEnEstado("EN_TRASLADO")).isTrue();
            assertThat(donacion.getHistorialEstados()).filteredOn(c -> c.getEstado().es("EN_TRASLADO")).hasSize(1);
        }

        @Test
        @DisplayName("Un inicio de ruta que llega después de la entrega se ignora")
        void inicioAtrasado() {
            hastaListaParaEntregar();
            donacion.iniciarTraslado("ruta 1");
            donacion.registrarEntrega(java.time.LocalDateTime.of(2026, 3, 15, 14, 30), "entregada");

            assertThat(donacion.iniciarTraslado("ruta 1")).isFalse();
            assertThat(donacion.estaEnEstado("ENTREGADA")).isTrue();
        }

        @Test
        @DisplayName("Después de una entrega fallida, un nuevo inicio de ruta es un reintento válido")
        void reintentoDespuesDeFallar() {
            hastaListaParaEntregar();
            donacion.iniciarTraslado("ruta 1");
            assertThat(donacion.registrarEntregaFallida("nadie en el domicilio")).isTrue();
            assertThat(donacion.registrarEntregaFallida("nadie en el domicilio")).isFalse();

            assertThat(donacion.iniciarTraslado("ruta 2")).isTrue();
        }

        @Test
        @DisplayName("Entrega exitosa repetida: no se registra dos veces ni deja dos eventos")
        void entregaRepetida() {
            hastaListaParaEntregar();
            donacion.iniciarTraslado("ruta 1");

            assertThat(donacion.registrarEntrega(java.time.LocalDateTime.of(2026, 3, 15, 14, 30), "ok")).isTrue();
            assertThat(donacion.registrarEntrega(java.time.LocalDateTime.of(2026, 3, 15, 14, 30), "ok")).isFalse();
            assertThat(donacion.eventosPendientes())
                    .filteredOn(ar.utn.donatrack.donaciones.models.donacion.eventos.DonacionEntregada.class::isInstance)
                    .hasSize(1);
        }
    }
}
