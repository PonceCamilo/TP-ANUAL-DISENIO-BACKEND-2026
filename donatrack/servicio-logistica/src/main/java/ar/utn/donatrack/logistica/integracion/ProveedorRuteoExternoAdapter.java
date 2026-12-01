package ar.utn.donatrack.logistica.integracion;

import ar.utn.donatrack.logistica.dtos.response.PlanificacionProveedorResponseDTO;
import ar.utn.donatrack.logistica.dtos.response.RutaPlanificadaProveedorDTO;
import ar.utn.donatrack.logistica.exceptions.ProveedorRuteoIndisponibleException;
import ar.utn.donatrack.logistica.interfaces.integracion.EstrategiaRuteoPort;
import ar.utn.donatrack.logistica.models.flota.Camion;
import ar.utn.donatrack.logistica.models.planificacion.DonacionLote;
import ar.utn.donatrack.logistica.models.planificacion.LotePlanificacion;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Strategy + Adapter: traduce el modelo interno al contrato del proveedor
 * externo de ruteo y le pide, una vez por lote, que decida qué donaciones
 * lleva cada camión. El proveedor responde la lista de rutas en el mismo
 * request/response HTTP (no hay callback de por medio para este flujo).
 *
 * Entrega 7: usa el RestClient de Spring (en lugar de java.net.http.HttpClient) para
 * que la llamada quede en la traza del pedido que la originó, y mide cuánto tarda
 * el proveedor (logistica_ruteo_duracion_seconds{resultado}). Ahora también tiene
 * tiempos de espera: antes un proveedor colgado dejaba la planificación esperando
 * para siempre.
 */
@Component
public class ProveedorRuteoExternoAdapter implements EstrategiaRuteoPort {

    private static final Logger log = LoggerFactory.getLogger(ProveedorRuteoExternoAdapter.class);

    private final RestClient cliente;
    private final String proveedorUrl;
    private final MeterRegistry metricas;

    public ProveedorRuteoExternoAdapter(
            @Value("${integraciones.proveedor-ruteo.url}") String proveedorUrl,
            @Value("${integraciones.proveedor-ruteo.espera-respuesta:30s}") Duration esperaRespuesta,
            RestClient.Builder builder,
            MeterRegistry metricas) {
        this.proveedorUrl = proveedorUrl;
        this.metricas = metricas;
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build());
        fabrica.setReadTimeout(esperaRespuesta);
        this.cliente = builder.requestFactory(fabrica).build();
    }

    @Override
    public List<RutaPlanificadaProveedorDTO> planificar(LotePlanificacion lote, List<Camion> camiones, List<DonacionLote> donaciones) {
        long inicio = System.nanoTime();
        boolean exito = false;
        try {
            Map<String, Object> payload = Map.of(
                    "loteId", lote.getId().toString(),
                    "camiones", camiones.stream().map(this::camionAPayload).toList(),
                    "donaciones", donaciones.stream().map(this::donacionAPayload).toList()
            );

            ResponseEntity<PlanificacionProveedorResponseDTO> response = cliente.post()
                    .uri(proveedorUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toEntity(PlanificacionProveedorResponseDTO.class);
            if (response.getStatusCode().value() != 200) {
                throw new ProveedorRuteoIndisponibleException(
                        "El proveedor de ruteo respondió " + response.getStatusCode().value()
                                + " al planificar el lote " + lote.getId());
            }
            PlanificacionProveedorResponseDTO respuesta = response.getBody();
            if (respuesta == null || respuesta.getRutas() == null) {
                throw new ProveedorRuteoIndisponibleException(
                        "El proveedor de ruteo respondió sin rutas para el lote " + lote.getId());
            }

            log.info("[ProveedorRuteoExternoAdapter] Lote {} planificado ({} donaciones, {} camiones -> {} rutas)",
                    lote.getId(), donaciones.size(), camiones.size(), respuesta.getRutas().size());

            exito = true;
            return respuesta.getRutas();
        } catch (ProveedorRuteoIndisponibleException e) {
            throw e;
        } catch (Exception e) {
            log.error("[ProveedorRuteoExternoAdapter] No se pudo planificar el lote {}: {}", lote.getId(), e.getMessage());
            throw new ProveedorRuteoIndisponibleException(
                    "El proveedor de ruteo no pudo planificar el lote " + lote.getId(), e);
        } finally {
            Timer.builder("logistica.ruteo.duracion")
                    .description("Cuánto tarda el proveedor de ruteo en planificar un lote")
                    .tag("resultado", exito ? "ok" : "error")
                    .publishPercentileHistogram()
                    .register(metricas)
                    .record(Duration.ofNanos(System.nanoTime() - inicio));
        }
    }

    private Map<String, Object> camionAPayload(Camion camion) {
        return Map.of(
                "id", camion.getId().toString(),
                "patente", camion.getPatente(),
                "capacidadVolumenM3", camion.getCapacidadVolumenM3(),
                "alturaM", camion.getAlturaM(),
                "capacidadCargaKg", camion.getCapacidadCargaKg()
        );
    }

    private Map<String, Object> donacionAPayload(DonacionLote donacion) {
        return Map.of(
                "idDonacion", donacion.getIdDonacion().toString(),
                "idEntidadBeneficiaria", donacion.getIdEntidadBeneficiaria().toString(),
                "direccionEntrega", donacion.getDireccionEntrega()
        );
    }
}
