package ar.utn.donatrack.logistica.grpc;

import ar.utn.donatrack.logistica.eventos.EntregaEvento;
import ar.utn.donatrack.logistica.eventos.TipoEventoLogistica;
import ar.utn.donatrack.logistica.eventos.UbicacionRegistrada;
import ar.utn.donatrack.logistica.grpc.generado.ActualizacionRuta;
import ar.utn.donatrack.logistica.grpc.generado.EstadoRuta;
import ar.utn.donatrack.logistica.grpc.generado.SeguimientoLogisticaGrpc;
import ar.utn.donatrack.logistica.grpc.generado.SeguirRutaRequest;
import ar.utn.donatrack.logistica.grpc.generado.TipoActualizacion;
import ar.utn.donatrack.logistica.interfaces.repositories.RutaRepositoryInterface;
import ar.utn.donatrack.logistica.limite.LimiteProperties;
import ar.utn.donatrack.logistica.limite.LimitesDeSolicitudes;
import ar.utn.donatrack.logistica.models.comun.Direccion;
import ar.utn.donatrack.logistica.models.entrega.Entrega;
import ar.utn.donatrack.logistica.models.entrega.EstadoEntrega;
import ar.utn.donatrack.logistica.models.flota.Camion;
import ar.utn.donatrack.logistica.models.flota.EstadoCamion;
import ar.utn.donatrack.logistica.models.planificacion.Parada;
import ar.utn.donatrack.logistica.models.planificacion.Ruta;
import ar.utn.donatrack.logistica.seguridad.ControlDeAcceso;
import ar.utn.donatrack.logistica.seguridad.Roles;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ClientCallStreamObserver;
import io.grpc.stub.ClientResponseObserver;
import io.grpc.stub.MetadataUtils;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Entrega 7 · gRPC de punta a punta: un servidor REAL (ServidorGrpc) en un puerto libre y
 * un cliente real con un canal TCP. Lo único simulado es el repositorio de rutas (Mongo
 * ya tiene sus tests) y el decodificador de JWT (la firma la prueba Spring Security).
 * ControlDeAcceso, el registro de seguimientos y el interceptor son los de verdad.
 */
@DisplayName("gRPC: seguimiento de rutas en tiempo real")
class SeguimientoGrpcTest {

    private final RutaRepositoryInterface rutas = mock(RutaRepositoryInterface.class);
    private final SimpleMeterRegistry metricas = new SimpleMeterRegistry();
    private final UUID entidad = UUID.randomUUID();
    private final UUID camionId = UUID.randomUUID();
    private final UUID rutaId = UUID.randomUUID();

    private RegistroDeSeguimientos registro;
    private ServidorGrpc servidor;
    private ManagedChannel canal;

    /**
     * Tokens de prueba: el texto del token dice quién es. "rol:sub" o "rol:sub:perfilId".
     * "vencido" simula un token que Spring Security rechazaría.
     */
    private static final JwtDecoder DECODIFICADOR = valor -> {
        if ("vencido".equals(valor)) {
            throw new JwtException("El token venció");
        }
        String[] partes = valor.split(":");
        Jwt.Builder jwt = Jwt.withTokenValue(valor).header("alg", "RS256")
                .claim("rol", partes[0]).subject(partes[1])
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600));
        if (partes.length > 2) {
            jwt.claim("perfilId", partes[2]);
        }
        return jwt.build();
    };

    private void levantar(int flujosPorUsuario) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("decodificador", DECODIFICADOR));
        registro = new RegistroDeSeguimientos(rutas, new ConstructorDeActualizaciones(), metricas,
                flujosPorUsuario, 50, 55);
        InterceptorGrpc interceptor = new InterceptorGrpc(beans.getBeanProvider(JwtDecoder.class),
                new LimitesDeSolicitudes(new LimiteProperties(), metricas), metricas);
        SeguimientoLogisticaGrpcImpl servicio = new SeguimientoLogisticaGrpcImpl(
                rutas, new ControlDeAcceso(), new ConstructorDeActualizaciones(), registro);
        servidor = new ServidorGrpc(servicio, interceptor, ObservationRegistry.NOOP, true, 0);
        servidor.start();
        canal = ManagedChannelBuilder.forAddress("localhost", servidor.puertoActual()).usePlaintext().build();
    }

    private void levantar() {
        levantar(3);
    }

    @AfterEach
    void cerrar() {
        if (canal != null) {
            canal.shutdownNow();
        }
        if (servidor != null) {
            servidor.stop();
        }
        if (registro != null) {
            registro.cerrar();
        }
    }

    // ── Datos ───────────────────────────────────────────────────────────────

    private Camion camion;

    private Ruta ruta(ar.utn.donatrack.logistica.models.planificacion.EstadoRuta estado, EstadoEntrega... entregas) {
        camion = Camion.builder().id(camionId).patente("AB123CD").estado(EstadoCamion.EN_RUTA).build();
        List<Entrega> lista = new ArrayList<>();
        for (EstadoEntrega estadoEntrega : entregas) {
            lista.add(Entrega.builder().id(UUID.randomUUID()).idDonacion(UUID.randomUUID())
                    .estado(estadoEntrega).build());
        }
        Parada parada = Parada.builder().id(UUID.randomUUID()).orden(1).idEntidadBeneficiaria(entidad)
                .nombreEntidad("Comedor Los Pibes")
                .direccion(Direccion.builder().calle("Medrano").numero(951).localidad("CABA").build())
                .entregas(lista).build();
        Ruta ruta = Ruta.builder().id(rutaId).camionId(camionId).camion(camion)
                .paradas(new ArrayList<>(List.of(parada))).estado(estado)
                .fechaInicio(LocalDateTime.now()).build();
        when(rutas.buscarPorId(rutaId)).thenReturn(ruta);
        when(rutas.buscarPorCamionId(camionId)).thenReturn(List.of(ruta));
        return ruta;
    }

    private Ruta rutaIniciada() {
        return ruta(ar.utn.donatrack.logistica.models.planificacion.EstadoRuta.INICIADA,
                EstadoEntrega.EN_TRASLADO, EstadoEntrega.EN_TRASLADO);
    }

    // ── Cliente ─────────────────────────────────────────────────────────────

    /** Lo que va recibiendo un flujo: los mensajes, y cómo terminó (null = bien). */
    private static final class Flujo implements ClientResponseObserver<SeguirRutaRequest, ActualizacionRuta> {
        final BlockingQueue<ActualizacionRuta> mensajes = new LinkedBlockingQueue<>();
        final CompletableFuture<Status> fin = new CompletableFuture<>();
        ClientCallStreamObserver<SeguirRutaRequest> llamada;

        @Override
        public void beforeStart(ClientCallStreamObserver<SeguirRutaRequest> llamada) {
            this.llamada = llamada;
        }

        @Override
        public void onNext(ActualizacionRuta mensaje) {
            mensajes.add(mensaje);
        }

        @Override
        public void onError(Throwable error) {
            fin.complete(Status.fromThrowable(error));
        }

        @Override
        public void onCompleted() {
            fin.complete(Status.OK);
        }

        ActualizacionRuta siguiente() throws InterruptedException {
            ActualizacionRuta mensaje = mensajes.poll(10, TimeUnit.SECONDS);
            assertThat(mensaje).as("llegó un mensaje por el flujo").isNotNull();
            return mensaje;
        }

        Status terminado() throws Exception {
            return fin.get(10, TimeUnit.SECONDS);
        }
    }

    private Flujo seguir(String token, String ruta) {
        Metadata metadata = new Metadata();
        if (token != null) {
            metadata.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + token);
        }
        Flujo flujo = new Flujo();
        SeguimientoLogisticaGrpc.newStub(canal)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata))
                .seguirRuta(SeguirRutaRequest.newBuilder().setRutaId(ruta).build(), flujo);
        return flujo;
    }

    private Flujo seguir(String token) {
        return seguir(token, rutaId.toString());
    }

    private static String admin(String sub) {
        return Roles.ADMINISTRADOR + ":" + sub;
    }

    // ── Pruebas ─────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("Actualizaciones en vivo")
    class EnVivo {

        @Test
        @DisplayName("Al abrir el flujo llega la foto actual de la ruta")
        void fotoInicial() throws Exception {
            levantar();
            rutaIniciada();

            ActualizacionRuta foto = seguir(admin("ana")).siguiente();

            assertThat(foto.getTipo()).isEqualTo(TipoActualizacion.TIPO_ESTADO_INICIAL);
            assertThat(foto.getRutaId()).isEqualTo(rutaId.toString());
            assertThat(foto.getEstado()).isEqualTo(EstadoRuta.ESTADO_RUTA_INICIADA);
            assertThat(foto.getPatente()).isEqualTo("AB123CD");
            assertThat(foto.hasPosicion()).as("el chofer todavía no informó dónde está").isFalse();
            assertThat(foto.getEntregasTotal()).isEqualTo(2);
            assertThat(foto.getEntregasEntregadas()).isZero();
        }

        @Test
        @DisplayName("Cuando el chofer informa la ubicación, el servidor la empuja sin que el cliente pregunte")
        void empujaLaPosicion() throws Exception {
            levantar();
            rutaIniciada();
            Flujo flujo = seguir(admin("ana"));
            flujo.siguiente();

            camion.setLatitud(-34.6037);
            camion.setLongitud(-58.3816);
            camion.setUbicacionActualizadaEn(LocalDateTime.of(2026, 11, 30, 10, 15));
            registro.alRegistrarseUbicacion(new UbicacionRegistrada(camionId));

            ActualizacionRuta posicion = flujo.siguiente();
            assertThat(posicion.getTipo()).isEqualTo(TipoActualizacion.TIPO_POSICION);
            assertThat(posicion.getPosicion().getLatitud()).isEqualTo(-34.6037);
            assertThat(posicion.getPosicion().getLongitud()).isEqualTo(-58.3816);
            assertThat(posicion.getPosicion().getActualizadaEn()).isEqualTo("2026-11-30T10:15");
        }

        @Test
        @DisplayName("Con la última entrega la ruta termina: llega el estado final y el flujo se cierra")
        void cierraAlTerminarLaRuta() throws Exception {
            levantar();
            Ruta ruta = rutaIniciada();
            Flujo flujo = seguir(admin("ana"));
            flujo.siguiente();

            ruta.obtenerEntregas().forEach(e -> e.registrarCambio(EstadoEntrega.ENTREGADA, null));
            ruta.setEstado(ar.utn.donatrack.logistica.models.planificacion.EstadoRuta.FINALIZADA);
            registro.alPublicarseEvento(EntregaEvento.builder()
                    .tipo(TipoEventoLogistica.ENTREGA_CONFIRMADA).rutaId(rutaId).build());

            ActualizacionRuta ultima = flujo.siguiente();
            assertThat(ultima.getTipo()).isEqualTo(TipoActualizacion.TIPO_ENTREGA);
            assertThat(ultima.getEstado()).isEqualTo(EstadoRuta.ESTADO_RUTA_FINALIZADA);
            assertThat(ultima.getEntregasEntregadas()).isEqualTo(2);
            assertThat(flujo.terminado()).isEqualTo(Status.OK);
            assertThat(registro.cantidad()).isZero();
        }

        @Test
        @DisplayName("Una ruta que ya terminó manda cómo quedó y cierra enseguida")
        void rutaYaTerminada() throws Exception {
            levantar();
            ruta(ar.utn.donatrack.logistica.models.planificacion.EstadoRuta.FINALIZADA,
                    EstadoEntrega.ENTREGADA, EstadoEntrega.NO_RECIBIDA);

            Flujo flujo = seguir(admin("ana"));

            ActualizacionRuta foto = flujo.siguiente();
            assertThat(foto.getEstado()).isEqualTo(EstadoRuta.ESTADO_RUTA_FINALIZADA);
            assertThat(foto.getEntregasNoRecibidas()).isEqualTo(1);
            assertThat(flujo.terminado()).isEqualTo(Status.OK);
        }

        @Test
        @DisplayName("Si el cliente cierra el mapa, el flujo sale del registro")
        void cancelarLiberaElLugar() throws Exception {
            levantar();
            rutaIniciada();
            Flujo flujo = seguir(admin("ana"));
            flujo.siguiente();
            assertThat(registro.cantidad()).isEqualTo(1);
            assertThat(metricas.get("logistica.grpc.seguimientos").gauge().value()).isEqualTo(1);

            flujo.llamada.cancel("el usuario cerró el mapa", null);

            await().atMost(5, TimeUnit.SECONDS).until(() -> registro.cantidad() == 0);
        }
    }

    @Nested
    @DisplayName("Seguridad")
    class Seguridad {

        @Test
        @DisplayName("Sin token: UNAUTHENTICATED y no llega al servicio")
        void sinToken() throws Exception {
            levantar();
            rutaIniciada();

            Status estado = seguir(null).terminado();

            assertThat(estado.getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);
            assertThat(metricas.find("logistica.grpc.llamadas").tag("estado", "UNAUTHENTICATED").counter().count())
                    .isEqualTo(1);
        }

        @Test
        @DisplayName("Con un token que Spring Security rechaza (vencido, mal firmado): UNAUTHENTICATED")
        void tokenInvalido() throws Exception {
            levantar();
            rutaIniciada();

            assertThat(seguir("vencido").terminado().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);
        }

        @Test
        @DisplayName("Una entidad sigue la ruta que pasa por ella")
        void entidadDeLaRuta() throws Exception {
            levantar();
            rutaIniciada();

            ActualizacionRuta foto = seguir(Roles.ENTIDAD_BENEFICIARIA + ":comedor:" + entidad).siguiente();

            assertThat(foto.getTipo()).isEqualTo(TipoActualizacion.TIPO_ESTADO_INICIAL);
        }

        @Test
        @DisplayName("Una entidad no puede seguir una ruta que no pasa por ella: PERMISSION_DENIED")
        void entidadAjena() throws Exception {
            levantar();
            rutaIniciada();

            Status estado = seguir(Roles.ENTIDAD_BENEFICIARIA + ":otra:" + UUID.randomUUID()).terminado();

            assertThat(estado.getCode()).isEqualTo(Status.Code.PERMISSION_DENIED);
            assertThat(registro.cantidad()).isZero();
        }

        @Test
        @DisplayName("Un rol que no puede ver rutas: PERMISSION_DENIED")
        void rolSinPermiso() throws Exception {
            levantar();
            rutaIniciada();

            assertThat(seguir("OTRO_ROL:x").terminado().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED);
        }
    }

    @Nested
    @DisplayName("Errores y límites")
    class Limites {

        @Test
        @DisplayName("Ruta inexistente: NOT_FOUND")
        void rutaInexistente() throws Exception {
            levantar();

            assertThat(seguir(admin("ana"), UUID.randomUUID().toString()).terminado().getCode())
                    .isEqualTo(Status.Code.NOT_FOUND);
        }

        @Test
        @DisplayName("Un id que no es UUID: INVALID_ARGUMENT")
        void idInvalido() throws Exception {
            levantar();

            assertThat(seguir(admin("ana"), "no-es-un-id").terminado().getCode())
                    .isEqualTo(Status.Code.INVALID_ARGUMENT);
        }

        @Test
        @DisplayName("Pasado el máximo de flujos por persona: RESOURCE_EXHAUSTED (otra persona sí puede)")
        void maximoPorUsuario() throws Exception {
            levantar(1);
            rutaIniciada();
            seguir(admin("ana")).siguiente();

            Status segundo = seguir(admin("ana")).terminado();

            assertThat(segundo.getCode()).isEqualTo(Status.Code.RESOURCE_EXHAUSTED);
            assertThat(seguir(admin("beto")).siguiente().getTipo()).isEqualTo(TipoActualizacion.TIPO_ESTADO_INICIAL);
        }
    }

    @Test
    @DisplayName("aEstado traduce un error inesperado a INTERNAL sin mostrar el detalle")
    void errorInesperado() {
        StatusRuntimeException estado = SeguimientoLogisticaGrpcImpl.aEstado(new IllegalStateException("detalle interno"));

        assertThat(estado.getStatus().getCode()).isEqualTo(Status.Code.INTERNAL);
        assertThat(estado.getStatus().getDescription()).doesNotContain("detalle interno");
    }
}
