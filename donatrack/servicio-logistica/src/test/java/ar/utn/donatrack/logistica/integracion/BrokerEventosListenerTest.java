package ar.utn.donatrack.logistica.integracion;

import ar.utn.donatrack.logistica.eventos.EntregaEvento;
import ar.utn.donatrack.logistica.eventos.TipoEventoLogistica;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El evento que Logística le manda al broker: el broker lo reenvía tal cual a
 * Donaciones, así que los nombres de campo tienen que ser los de Donaciones.
 * Entrega 7: además se cuenta cada envío (métrica e indicador de salud).
 */
@DisplayName("BrokerEventosListener - cuerpo del evento que recibe el broker")
class BrokerEventosListenerTest {

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final CompletableFuture<String> recibido = new CompletableFuture<>();
    private final AtomicInteger statusDelBroker = new AtomicInteger(202);
    private final SimpleMeterRegistry metricas = new SimpleMeterRegistry();
    private HttpServer broker;
    private BrokerEventosListener listener;

    @BeforeEach
    void levantarBroker() throws Exception {
        broker = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        broker.createContext("/api/broker/eventos/donatrack", intercambio -> {
            recibido.complete(new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            intercambio.sendResponseHeaders(statusDelBroker.get(), -1);
            intercambio.close();
        });
        broker.start();
        String url = "http://127.0.0.1:" + broker.getAddress().getPort() + "/api/broker/eventos/donatrack";
        listener = new BrokerEventosListener(url, RestClient.builder(), metricas, Executors.newSingleThreadExecutor());
    }

    @AfterEach
    void apagarBroker() {
        listener.cerrar();
        broker.stop(0);
    }

    private static EntregaEvento entregaConfirmada(UUID donacion) {
        return EntregaEvento.builder()
                .tipo(TipoEventoLogistica.ENTREGA_CONFIRMADA)
                .entregaId(UUID.randomUUID())
                .idDonacion(donacion)
                .idCamion(UUID.randomUUID())
                .patenteCamion("AB123CD")
                .fechaHoraEntrega(LocalDateTime.of(2026, 11, 12, 10, 30))
                .rutaId(UUID.randomUUID())
                .fotosComprobante(List.of("https://fotos.example/recibido.jpg"))
                .build();
    }

    private double enviados(String resultado) {
        var contador = metricas.find("logistica.eventos.broker").tag("resultado", resultado).counter();
        return contador == null ? 0 : contador.count();
    }

    @Test
    @DisplayName("Entrega confirmada: lleva las fotos de la recepción en el campo fotos (Entrega 6)")
    void entregaConfirmadaConFotos() throws Exception {
        UUID donacion = UUID.randomUUID();

        listener.onEvento(entregaConfirmada(donacion));

        JsonNode cuerpo = json.readTree(recibido.get(10, TimeUnit.SECONDS));
        assertThat(cuerpo.get("tipo").asText()).isEqualTo("ENTREGA_CONFIRMADA");
        assertThat(cuerpo.get("idDonacion").asText()).isEqualTo(donacion.toString());
        assertThat(cuerpo.get("patenteCamion").asText()).isEqualTo("AB123CD");
        assertThat(cuerpo.get("fotos")).hasSize(1);
        assertThat(cuerpo.get("fotos").get(0).asText()).isEqualTo("https://fotos.example/recibido.jpg");
        // Donaciones espera la fecha como texto ISO, no como arreglo de números.
        assertThat(cuerpo.get("fechaHoraEntrega").asText()).isEqualTo("2026-11-12T10:30:00");
    }

    @Test
    @DisplayName("Entrega 7: un envío aceptado por el broker se cuenta como enviado")
    void cuentaLosEnviados() throws Exception {
        listener.onEvento(entregaConfirmada(UUID.randomUUID()));
        recibido.get(10, TimeUnit.SECONDS);
        listener.cerrar();

        assertThat(enviados("enviado")).isEqualTo(1);
        assertThat(enviados("fallido")).isZero();
        assertThat(listener.ventana().cantidad()).isEqualTo(1);
        assertThat(listener.ventana().fallas()).isZero();
    }

    @Test
    @DisplayName("Entrega 7: si el broker responde con error, el envío se cuenta como fallido")
    void cuentaLosFallidos() throws Exception {
        statusDelBroker.set(503);

        listener.onEvento(entregaConfirmada(UUID.randomUUID()));
        recibido.get(10, TimeUnit.SECONDS);
        listener.cerrar();

        assertThat(enviados("fallido")).isEqualTo(1);
        assertThat(listener.ventana().fallas()).isEqualTo(1);
    }

    @Test
    @DisplayName("Entrega 7: si el broker está caído, el evento falla sin cortar el pedido que lo originó")
    void brokerCaido() {
        broker.stop(0);

        listener.onEvento(entregaConfirmada(UUID.randomUUID()));
        listener.cerrar();

        assertThat(enviados("fallido")).isEqualTo(1);
    }
}
