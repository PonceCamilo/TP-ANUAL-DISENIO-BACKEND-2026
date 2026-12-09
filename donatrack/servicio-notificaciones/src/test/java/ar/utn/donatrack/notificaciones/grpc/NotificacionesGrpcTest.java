package ar.utn.donatrack.notificaciones.grpc;

import ar.utn.donatrack.notificaciones.dto.SolicitudNotificacionDto;
import ar.utn.donatrack.notificaciones.grpc.generado.ActualizacionNotificacion;
import ar.utn.donatrack.notificaciones.grpc.generado.EnviarRequest;
import ar.utn.donatrack.notificaciones.grpc.generado.EnviarResponse;
import ar.utn.donatrack.notificaciones.grpc.generado.EstadoEnvio;
import ar.utn.donatrack.notificaciones.grpc.generado.ServicioNotificacionesGrpc;
import ar.utn.donatrack.notificaciones.grpc.generado.SuscripcionRequest;
import ar.utn.donatrack.notificaciones.interfaces.services.NotificacionServiceInterface;
import ar.utn.donatrack.notificaciones.limite.LimiteProperties;
import ar.utn.donatrack.notificaciones.limite.LimitesDeSolicitudes;
import ar.utn.donatrack.notificaciones.model.EstadoNotificacion;
import ar.utn.donatrack.notificaciones.model.Notificacion;
import ar.utn.donatrack.notificaciones.model.medios.Email;
import ar.utn.donatrack.notificaciones.observabilidad.NotificacionProcesada;
import ar.utn.donatrack.notificaciones.seguridad.ControlDeAcceso;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse;
import io.grpc.health.v1.HealthGrpc;
import io.grpc.stub.MetadataUtils;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Entrega 7 · gRPC de punta a punta: un servidor REAL (ServidorGrpc) en un puerto libre y un
 * cliente real con un canal TCP. Lo único simulado es el NotificacionService (la regla de
 * negocio ya tiene sus tests) y ControlDeAcceso (su verificación de JWT también).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("gRPC del servicio de notificaciones")
class NotificacionesGrpcTest {

    @Mock
    private NotificacionServiceInterface servicio;
    @Mock
    private ControlDeAcceso acceso;

    private SimpleMeterRegistry metricas;
    private RegistroDeSuscriptores registro;
    private ServidorGrpc servidor;
    private ManagedChannel canal;

    private void levantar(int capacidadDeEnvio, long minutosDeFlujo) {
        metricas = new SimpleMeterRegistry();
        LimiteProperties limite = new LimiteProperties();
        limite.getEnvio().setCapacidad(capacidadDeEnvio);
        limite.getEnvio().setReposicionPorMinuto(1);
        registro = new RegistroDeSuscriptores(metricas, minutosDeFlujo);
        servidor = new ServidorGrpc(
                new ServicioNotificacionesGrpcImpl(servicio, acceso, registro),
                new InterceptorGrpc(new LimitesDeSolicitudes(limite, metricas), metricas),
                true, 0);
        servidor.start();
        canal = ManagedChannelBuilder.forAddress("localhost", servidor.puertoActual()).usePlaintext().build();
    }

    private void levantar() {
        levantar(1000, 55);
    }

    @AfterEach
    void cerrar() {
        if (canal != null) {
            canal.shutdownNow();
        }
        if (servidor != null) {
            servidor.stop();
        }
    }

    /** Un cliente que manda esos pares clave/valor en la metadata (los "headers" de gRPC). */
    private ServicioNotificacionesGrpc.ServicioNotificacionesBlockingStub cliente(String... cabeceras) {
        Metadata metadata = new Metadata();
        for (int i = 0; i + 1 < cabeceras.length; i += 2) {
            metadata.put(Metadata.Key.of(cabeceras[i], Metadata.ASCII_STRING_MARSHALLER), cabeceras[i + 1]);
        }
        return ServicioNotificacionesGrpc.newBlockingStub(canal)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata))
                .withDeadlineAfter(10, TimeUnit.SECONDS);
    }

    private static EnviarRequest pedido() {
        return EnviarRequest.newBuilder()
                .setDestinatario("ana@mail.com").setMensaje("Tu donación fue asignada").setMedio("EMAIL").build();
    }

    private static Notificacion notificacion(EstadoNotificacion estado, String motivo) {
        return Notificacion.builder().id(UUID.randomUUID()).destinatario("ana@mail.com").mensaje("m")
                .medio(new Email()).estado(estado).motivoFallo(motivo).fechaCreacion(LocalDateTime.now()).build();
    }

    private static NotificacionProcesada evento(String destinatario) {
        return new NotificacionProcesada(UUID.randomUUID(), destinatario, "EMAIL", EstadoNotificacion.ENVIADA,
                "TEST", null, LocalDateTime.now(), 1);
    }

    private static void esperar(BooleanSupplier condicion) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condicion.getAsBoolean()) {
            if (System.nanoTime() > limite) {
                throw new AssertionError("La condición no se cumplió en 5 segundos.");
            }
            Thread.sleep(20);
        }
    }

    private static Status.Code codigo(Throwable error) {
        return ((StatusRuntimeException) error).getStatus().getCode();
    }

    /** Publica el evento cada 50 ms hasta que el cliente lo recibe (el flujo puede tardar en quedar listo). */
    private ActualizacionNotificacion publicarHastaRecibir(CompletableFuture<ActualizacionNotificacion> recibida,
                                                           NotificacionProcesada evento) throws Exception {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!recibida.isDone() && System.nanoTime() < limite) {
            registro.alProcesarse(evento);
            Thread.sleep(50);
        }
        return recibida.get(2, TimeUnit.SECONDS);
    }

    // ── Enviar ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Enviar con la clave de servicios devuelve el id y el estado")
    void enviaPorGrpc() {
        levantar();
        Notificacion guardada = notificacion(EstadoNotificacion.ENVIADA, null);
        when(servicio.procesar(any())).thenReturn(guardada);

        EnviarResponse respuesta = cliente("x-donatrack-servicio", "clave").enviar(pedido());

        assertThat(respuesta.getId()).isEqualTo(guardada.getId().toString());
        assertThat(respuesta.getEstado()).isEqualTo(EstadoEnvio.ESTADO_ENVIADA);
        ArgumentCaptor<SolicitudNotificacionDto> captor = ArgumentCaptor.forClass(SolicitudNotificacionDto.class);
        verify(servicio).procesar(captor.capture());
        assertThat(captor.getValue().destinatario()).isEqualTo("ana@mail.com");
        assertThat(captor.getValue().medio()).isEqualTo("EMAIL");
        assertThat(captor.getValue().evento()).isNull(); // sin evento, null (igual que por REST)
        verify(acceso).exigirServicio("clave");
    }

    @Test
    @DisplayName("Si el proveedor falló, la respuesta es FALLIDA con el motivo (no un error gRPC)")
    void devuelveElMotivoDeLaFalla() {
        levantar();
        when(servicio.procesar(any())).thenReturn(notificacion(EstadoNotificacion.FALLIDA, "credencial inválida"));

        EnviarResponse respuesta = cliente("x-donatrack-servicio", "clave").enviar(pedido());

        assertThat(respuesta.getEstado()).isEqualTo(EstadoEnvio.ESTADO_FALLIDA);
        assertThat(respuesta.getMotivoFallo()).isEqualTo("credencial inválida");
    }

    @Test
    @DisplayName("Sin la clave de servicios: PERMISSION_DENIED y no se envía nada")
    void sinClaveSeDeniega() {
        levantar();
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo los servicios de DonaTrack pueden enviar."))
                .when(acceso).exigirServicio(any());

        assertThatThrownBy(() -> cliente().enviar(pedido()))
                .satisfies(e -> assertThat(codigo(e)).isEqualTo(Status.Code.PERMISSION_DENIED));
        verify(servicio, never()).procesar(any());
    }

    @Test
    @DisplayName("Faltan campos obligatorios: INVALID_ARGUMENT")
    void validaLosCampos() {
        levantar();

        assertThatThrownBy(() -> cliente("x-donatrack-servicio", "clave")
                .enviar(EnviarRequest.newBuilder().setDestinatario("ana@mail.com").build()))
                .satisfies(e -> assertThat(codigo(e)).isEqualTo(Status.Code.INVALID_ARGUMENT));
        verify(servicio, never()).procesar(any());
    }

    @Test
    @DisplayName("Un medio que no existe: INVALID_ARGUMENT")
    void medioInexistente() {
        levantar();
        when(servicio.procesar(any())).thenThrow(new IllegalArgumentException("No existe un notificador para el medio: FAX"));

        assertThatThrownBy(() -> cliente("x-donatrack-servicio", "clave").enviar(pedido()))
                .satisfies(e -> assertThat(codigo(e)).isEqualTo(Status.Code.INVALID_ARGUMENT));
    }

    @Test
    @DisplayName("Un error inesperado: INTERNAL, sin filtrar el detalle al cliente")
    void errorInesperado() {
        levantar();
        when(servicio.procesar(any())).thenThrow(new IllegalStateException("password=super-secreta en la URL de la base"));

        assertThatThrownBy(() -> cliente("x-donatrack-servicio", "clave").enviar(pedido()))
                .satisfies(e -> {
                    assertThat(codigo(e)).isEqualTo(Status.Code.INTERNAL);
                    assertThat(e.getMessage()).doesNotContain("super-secreta");
                });
    }

    // ── Rate limiting y métricas ─────────────────────────────────────────────

    @Test
    @DisplayName("Supera el límite de envíos: RESOURCE_EXHAUSTED, y queda en las métricas")
    void limiteDeTrafico() {
        levantar(2, 55);
        when(servicio.procesar(any())).thenReturn(notificacion(EstadoNotificacion.ENVIADA, null));
        var stub = cliente("x-donatrack-servicio", "clave");

        stub.enviar(pedido());
        stub.enviar(pedido());

        assertThatThrownBy(() -> stub.enviar(pedido()))
                .satisfies(e -> assertThat(codigo(e)).isEqualTo(Status.Code.RESOURCE_EXHAUSTED));
        assertThat(metricas.get("notificaciones.limite.rechazadas").tag("protocolo", "grpc")
                .tag("categoria", "envio").counter().count()).isEqualTo(1);
        verify(servicio, org.mockito.Mockito.times(2)).procesar(any());
    }

    @Test
    @DisplayName("Cuenta las llamadas por método y código de estado")
    void midelasLlamadas() {
        levantar();
        when(servicio.procesar(any())).thenReturn(notificacion(EstadoNotificacion.ENVIADA, null));

        cliente("x-donatrack-servicio", "clave").enviar(pedido());

        assertThat(metricas.get("notificaciones.grpc.llamadas").tag("metodo", "Enviar").tag("estado", "OK")
                .counter().count()).isEqualTo(1);
        assertThat(metricas.get("notificaciones.grpc.duracion").tag("metodo", "Enviar").timer().count()).isEqualTo(1);
    }

    @Test
    @DisplayName("El servidor responde al Health Checking Protocol estándar de gRPC")
    void healthCheck() {
        levantar();

        HealthCheckResponse respuesta = HealthGrpc.newBlockingStub(canal)
                .check(HealthCheckRequest.getDefaultInstance());

        assertThat(respuesta.getStatus()).isEqualTo(HealthCheckResponse.ServingStatus.SERVING);
    }

    // ── Suscribir (tiempo real) ──────────────────────────────────────────────

    @Test
    @DisplayName("Suscribir sin token: UNAUTHENTICATED")
    void suscribirSinToken() {
        levantar();
        when(acceso.lector(any())).thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Se requiere un token."));

        assertThatThrownBy(() -> cliente().suscribir(SuscripcionRequest.getDefaultInstance()).hasNext())
                .satisfies(e -> assertThat(codigo(e)).isEqualTo(Status.Code.UNAUTHENTICATED));
        assertThat(registro.cantidad()).isZero();
    }

    @Test
    @DisplayName("Pedir notificaciones ajenas sin ser el front: PERMISSION_DENIED")
    void suscribirAAjenos() {
        levantar();
        when(acceso.lector(any())).thenReturn(new ControlDeAcceso.Lector(false, "ana@mail.com"));
        when(acceso.destinatariosPermitidos(any(), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo podés ver las notificaciones que te llegaron a vos."));

        assertThatThrownBy(() -> cliente("authorization", "Bearer token")
                .suscribir(SuscripcionRequest.newBuilder().addDestinatarios("otra@mail.com").build()).hasNext())
                .satisfies(e -> assertThat(codigo(e)).isEqualTo(Status.Code.PERMISSION_DENIED));
    }

    @Test
    @DisplayName("El servidor EMPUJA cada notificación de la persona, sin que ella pregunte, y filtra las ajenas")
    void recibeSoloLoSuyoEnTiempoReal() throws Exception {
        levantar();
        when(acceso.lector(any())).thenReturn(new ControlDeAcceso.Lector(false, "ana@mail.com"));
        when(acceso.destinatariosPermitidos(any(), any(), any())).thenReturn(List.of("ana@mail.com"));
        Iterator<ActualizacionNotificacion> flujo = cliente("authorization", "Bearer token")
                .withDeadlineAfter(20, TimeUnit.SECONDS)
                .suscribir(SuscripcionRequest.getDefaultInstance());
        CompletableFuture<ActualizacionNotificacion> primera = CompletableFuture.supplyAsync(flujo::next);
        esperar(() -> registro.cantidad() == 1);

        registro.alProcesarse(evento("otra@mail.com"));          // no es de ella: no debe llegar
        NotificacionProcesada suya = evento("ANA@mail.com");     // el email se compara sin distinguir mayúsculas
        ActualizacionNotificacion recibida = publicarHastaRecibir(primera, suya);

        assertThat(recibida.getId()).isEqualTo(suya.id().toString());
        assertThat(recibida.getEstado()).isEqualTo(EstadoEnvio.ESTADO_ENVIADA);
        assertThat(recibida.getMedio()).isEqualTo("EMAIL");
        assertThat(recibida.getEvento()).isEqualTo("TEST");
    }

    @Test
    @DisplayName("La administración sin destinatarios recibe las de todos")
    void laAdministracionRecibeTodo() throws Exception {
        levantar();
        when(acceso.lector(any())).thenReturn(new ControlDeAcceso.Lector(true, "admin@donatrack.org"));
        when(acceso.destinatariosPermitidos(any(), any(), any())).thenReturn(null); // null = todos
        Iterator<ActualizacionNotificacion> flujo = cliente("authorization", "Bearer token")
                .withDeadlineAfter(20, TimeUnit.SECONDS)
                .suscribir(SuscripcionRequest.getDefaultInstance());
        CompletableFuture<ActualizacionNotificacion> primera = CompletableFuture.supplyAsync(flujo::next);
        esperar(() -> registro.cantidad() == 1);

        NotificacionProcesada deCualquiera = evento("cualquiera@mail.com");

        assertThat(publicarHastaRecibir(primera, deCualquiera).getId()).isEqualTo(deCualquiera.id().toString());
    }

    @Test
    @DisplayName("Cuando el cliente se va, el servidor lo da de baja")
    void daDeBajaAlCancelar() throws Exception {
        levantar();
        when(acceso.lector(any())).thenReturn(new ControlDeAcceso.Lector(false, "ana@mail.com"));
        when(acceso.destinatariosPermitidos(any(), any(), any())).thenReturn(List.of("ana@mail.com"));
        CompletableFuture.runAsync(() -> cliente("authorization", "Bearer token")
                .withDeadlineAfter(20, TimeUnit.SECONDS)
                .suscribir(SuscripcionRequest.getDefaultInstance()).hasNext());
        esperar(() -> registro.cantidad() == 1);
        assertThat(metricas.get("notificaciones.grpc.suscriptores").gauge().value()).isEqualTo(1);

        canal.shutdownNow();

        esperar(() -> registro.cantidad() == 0);
        assertThat(metricas.get("notificaciones.grpc.suscriptores").gauge().value()).isZero();
    }

    @Test
    @DisplayName("El flujo se cierra solo al vencer su tiempo máximo (no sobrevive al token)")
    void elFlujoVence() {
        levantar(1000, 0); // 0 minutos: vence enseguida
        when(acceso.lector(any())).thenReturn(new ControlDeAcceso.Lector(false, "ana@mail.com"));
        when(acceso.destinatariosPermitidos(any(), any(), any())).thenReturn(List.of("ana@mail.com"));

        Iterator<ActualizacionNotificacion> flujo = cliente("authorization", "Bearer token")
                .suscribir(SuscripcionRequest.getDefaultInstance());

        assertThat(flujo.hasNext()).isFalse(); // el servidor completó el flujo
        assertThat(registro.cantidad()).isZero();
    }

    // ── Traducción de errores ────────────────────────────────────────────────

    @Test
    @DisplayName("Traduce los códigos HTTP del control de acceso a códigos gRPC")
    void traduceLosCodigos() {
        assertThat(ServicioNotificacionesGrpcImpl.aEstado(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "x"))
                .getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);
        assertThat(ServicioNotificacionesGrpcImpl.aEstado(new ResponseStatusException(HttpStatus.FORBIDDEN, "x"))
                .getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED);
        assertThat(ServicioNotificacionesGrpcImpl.aEstado(new ResponseStatusException(HttpStatus.NOT_FOUND, "x"))
                .getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND);
        assertThat(ServicioNotificacionesGrpcImpl.aEstado(new IllegalArgumentException("x"))
                .getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
    }
}
