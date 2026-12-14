# DonaTrack

Sistema de Gestión y Trazabilidad de Donaciones — Trabajo Práctico Anual, arquitectura distribuida en microservicios (Spring Boot 3.4.5 / Java 21).

## Servicios

| Servicio | Puerto | Módulo |
|---|---|---|
| Servicio de Donaciones | 8081 | `servicio-donaciones` |
| Servicio de Incentivos | 8083 | `servicio-incentivos` |
| Servicio de Notificaciones | 8084 | `servicio-notificaciones` |
| Servicio de Logística | 8085 (gRPC 9095) | `servicio-logistica` |
| Logística externa | 8086 | `servicio-logistica-externa` |
| Broker de logística | 8087 | `servicio-broker-logistica` |
| Autenticación | 8088 | `servicio-autenticacion` |

## Levantar el sistema

```
docker compose up --build
```

## Documentación Swagger / OpenAPI

Cada servicio expone su propia UI de Swagger una vez levantado:

- Donaciones: http://localhost:8081/swagger-ui/index.html
- Incentivos: http://localhost:8083/swagger-ui/index.html
- Notificaciones: http://localhost:8084/swagger-ui/index.html
- Logística: http://localhost:8085/swagger-ui/index.html
- Logística externa: http://localhost:8086/swagger-ui/index.html
- Broker de logística: http://localhost:8087/swagger-ui/index.html

## Observabilidad (notificaciones)
Incluye métricas, trazas, logs, monitoreo con autorestart, rate limiting y gRPC.
La configuración de Prometheus, Grafana, Loki y Zipkin está en `observabilidad/`.
```bash
docker compose -f docker-compose.yml -f docker-compose.observabilidad.yml up --build
# Grafana :3000 · Prometheus :9090 · Zipkin :9411 · gRPC :9094
```

## Observabilidad (donaciones)
Mismo stack (`docker-compose.observabilidad.yml`), con Donaciones sumado:

| | Donaciones |
|---|---|
| Métricas (Prometheus) | `servicio-donaciones:8089/actuator/prometheus` (interno); propias: donaciones por estado, avisos sin enviar y su espera, rechazos del límite |
| Tablero de Grafana | **DonaTrack · Servicio de Donaciones** |
| Alertas | 11 reglas en `observabilidad/prometheus/alertas-donaciones.yml`; Alertmanager (:9093) manda por mail las críticas y altas si hay `MAIL_*` en el `.env` |
| Trazas | Zipkin: pedido → bandeja de salida → Incentivos / Notificaciones / Autenticación, en la misma traza |
| Logs | JSON con `traceId` a Loki (Promtail); en Grafana, `{servicio="servicio-donaciones"}` |
| Autorestart | liveness en el puerto de la API + autoheal + `restart: unless-stopped`; también PostgreSQL y RabbitMQ |
| Rate limiting | por IP (3000/min) y por cuenta: lecturas 300, escrituras 60, importación CSV 5; públicos 600 por IP; 429 con `Retry-After` |
| Seguridad | clave del broker en `/logistica/eventos` (`DONACIONES_CLAVE_EVENTOS`, apagada hasta que el broker la mande); contenedor sin root |
| gRPC / GraphQL | no en Donaciones (lo cubren Logística y Notificaciones) |

- Si se cae la base, reiniciar Donaciones no la levanta: liveness no la mira y readiness sí. Docker levanta PostgreSQL, y Donaciones vuelve solo.
- Un proceso que muere lo levanta Docker. Uno colgado sigue vivo, y lo reinicia autoheal.
- El cupo por IP es alto porque todo el front llega con la misma IP. El límite fino es por cuenta, con el token ya validado.
- Ese límite se cuenta por instancia: con dos instancias se duplica.
- La traza sigue en la bandeja de salida: cada aviso guarda la traza del pedido que lo originó.
- Los avisos del broker en `/logistica/eventos` entran sin clave mientras `DONACIONES_CLAVE_EVENTOS` esté vacía. `DonacionesClient` todavía no manda `X-DonaTrack-Servicio`.

## Observabilidad (logística y broker)
Mismo stack (`docker-compose.observabilidad.yml`), con Logística y su broker sumados:

| | Logística | Broker |
|---|---|---|
| Métricas (Prometheus) | `servicio-logistica:8090/actuator/prometheus` (interno) | `servicio-broker-logistica:8091` (interno) |
| Tablero de Grafana | **DonaTrack · Servicio de Logística** | (en el mismo tablero) |
| Alertas | grupo `logistica` en `observabilidad/prometheus/alertas.yml` | ídem |
| Trazas | Zipkin: front → logística → broker → Donaciones | ídem |
| Autorestart | healthcheck de liveness + autoheal + `restart: unless-stopped` | ídem |
| Rate limiting | por usuario (JWT), por camión para la ubicación, por IP sin token | por IP |
| gRPC | `SeguimientoLogistica.SeguirRuta` en **:9095** (el mapa en vivo del front) | — |

- En Docker el Actuator escucha en otro puerto. Sin esa variable sigue en el puerto de la API y solo abre `/health`.
- Sin Zipkin no se mandan trazas. Los logs igual llevan el id de la traza.
- El navegador no habla gRPC. El front abre el flujo y le pasa los cambios al mapa. Si el flujo no abre, el mapa vuelve a preguntar cada 15 segundos.
- Quién está mirando una ruta queda en memoria. Alcanza con una instancia. Con varias, el cambio lo verían solo los conectados a la instancia que lo procesó.

Los flujos a mano están en [`servicio-logistica/docs/GUIA-PRUEBAS.md`](servicio-logistica/docs/GUIA-PRUEBAS.md).
