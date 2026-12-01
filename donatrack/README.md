# DonaTrack

Sistema de Gestión y Trazabilidad de Donaciones — Trabajo Práctico Anual, arquitectura distribuida en microservicios (Spring Boot 3.4.5 / Java 21).

## Servicios

| Servicio | Puerto | Módulo |
|---|---|---|
| Servicio de Donaciones | 8081 | `servicio-donaciones` |
| Servicio de Incentivos | 8083 | `servicio-incentivos` |
| Servicio de Notificaciones | 8084 | `servicio-notificaciones` |
| Servicio de Logística | 8085 (gRPC 9095) | `servicio-logistica` |
| Broker de logística | 8087 | `servicio-broker-logistica` |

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

## Entrega 7 · Observabilidad y seguridad (servicio de notificaciones)
Incluye métricas, trazas, logs, monitoreo con autorestart, rate limiting y gRPC.
La configuración de Prometheus, Grafana, Loki y Zipkin está en `observabilidad/`.
```bash
docker compose -f docker-compose.yml -f docker-compose.observabilidad.yml up --build
# Grafana :3000 · Prometheus :9090 · Zipkin :9411 · gRPC :9094
```

## Entrega 7 · Observabilidad y seguridad (servicio de logística y broker)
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

Detalle, decisiones y cómo probar cada punto: [`servicio-logistica/docs/ENTREGA-7.md`](servicio-logistica/docs/ENTREGA-7.md).
