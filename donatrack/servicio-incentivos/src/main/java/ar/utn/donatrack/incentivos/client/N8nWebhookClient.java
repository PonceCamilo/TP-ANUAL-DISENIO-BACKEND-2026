package ar.utn.donatrack.incentivos.client;

import ar.utn.donatrack.incentivos.models.insignias.InsigniaObtenida;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@Component
public class N8nWebhookClient {
    private static final Logger log = LoggerFactory.getLogger(N8nWebhookClient.class);
    private final RestClient cliente;
    private final String webhookUrl;

    @Autowired
    public N8nWebhookClient(@Value("${integraciones.n8n.webhook.url:http://localhost:5678/webhook/insignia-obtenida}") String url, ObjectMapper mapper, RestClient.Builder builder) {
        var conexiones = new SimpleClientHttpRequestFactory();
        conexiones.setConnectTimeout(Duration.ofSeconds(3));
        conexiones.setReadTimeout(Duration.ofSeconds(10));
        cliente = builder.requestFactory(conexiones).build();
        webhookUrl = url;
    }

    public N8nWebhookClient(String url, ObjectMapper mapper) { this(url, mapper, RestClient.builder()); }

    public void notificarInsigniaObtenida(UUID donanteId, InsigniaObtenida insignia, String destinatario) {
        try {
            cliente.post().uri(webhookUrl).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("donanteId", donanteId.toString(), "insigniaId", insignia.getInsignia().getId(),
                            "insigniaNombre", insignia.getInsignia().getNombre(), "insigniaImagen", insignia.getInsignia().getImagen(),
                            "fechaObtencion", insignia.getFechaObtencion().toString(), "destinatario", destinatario))
                    .retrieve().toBodilessEntity();
            log.info("Webhook de insignia completado");
        } catch (Exception error) {
            log.warn("No se pudo completar el webhook de insignia: tipo={}", error.getClass().getSimpleName());
        }
    }
}
