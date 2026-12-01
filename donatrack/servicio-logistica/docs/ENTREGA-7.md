# Entrega 7 · Observabilidad y seguridad — Servicio de Logística y broker

Qué se hizo en `servicio-logistica` y `servicio-broker-logistica` para cada requerimiento,
por qué, y cómo mostrarlo andando. El stack compartido (Prometheus, Grafana, Loki, Zipkin,
autoheal) lo armó Notificaciones en `docker-compose.observabilidad.yml`; Logística se suma a él.

```bash
# desde donatrack/
docker compose -f docker-compose.yml -f docker-compose.observabilidad.yml up -d --build
```

| Herramienta | Dirección |
|---|---|
| Grafana (admin / `GRAFANA_PASSWORD`, por defecto `donatrack`) | http://localhost:3000 → carpeta DonaTrack → **Servicio de Logística** |
| Prometheus (alertas en `/alerts`, objetivos en `/targets`) | http://localhost:9090 |
| Zipkin (trazas) | http://localhost:9411 |
| gRPC de Logística | `localhost:9095` |

Puertos de Logística: **8085** API REST · **9095** gRPC · **8090** Actuator (solo dentro de la
red de Docker). Broker: **8087** API · **8091** Actuator (interno).

---

## 1. Observabilidad: métricas, trazas y logs (req. 1)

**Métricas.** Actuator + Micrometer, expuestas para Prometheus en el puerto interno. Además de
las técnicas (JVM, HTTP con percentiles, pool y comandos de Mongo, llamadas salientes), las de
negocio:

| Métrica | Qué cuenta |
|---|---|
| `logistica_entregas_total{resultado,motivo}` | entregadas y no recibidas, con el motivo |
| `logistica_rutas_iniciadas_total` · `logistica_entregas_devueltas_total` | rutas que salieron, entregas devueltas al depósito |
| `logistica_ubicaciones_registradas_total` | posiciones que informaron los choferes |
| `logistica_camiones{estado}` · `logistica_rutas_abiertas{estado}` | foto de la flota cada 30 s (`EstadoDeFlota`) |
| `logistica_camion_sin_ubicacion_seconds{patente}` | hace cuánto no reporta cada camión en ruta |
| `logistica_eventos_broker_total{tipo,resultado}` | avisos al broker (antes, si fallaban, solo quedaba un log) |
| `logistica_ruteo_duracion_seconds{resultado}` | cuánto tarda el proveedor de ruteo |
| `logistica_grpc_*` · `logistica_limite_rechazadas_total` | flujos gRPC abiertos, llamadas y rechazos del límite |

Las de negocio se cuentan con `@TransactionalEventListener`: recién cuando la transacción de
Mongo se confirma, así un pedido que se revierte no las infla. Se enganchan al Observer que ya
existía (`EntregaEventPublisher` → `EventosInternosListener`), sin tocar los servicios.

En el broker no hizo falta código: `http_server_requests` (lo que recibe) y
`http_client_requests` (lo que manda a Donaciones y a cada proveedor) ya dicen todo.

**Trazas.** Micrometer Tracing (Brave) → Zipkin. Las llamadas de Logística al broker y al
proveedor de ruteo usaban `java.net.http.HttpClient`, que **no propaga la traza**: se pasaron al
`RestClient` de Spring. El aviso al broker sigue siendo asíncrono; el hilo que lo manda recibe
una copia del contexto (`ContextExecutorService`), así la traza no se corta. El gRPC también se
traza (`ObservationGrpcServerInterceptor`).

**Logs.** En Docker salen en JSON (`LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash`) con `traceId`;
Promtail los manda a Loki y en Grafana cada línea tiene un enlace a su traza en Zipkin.

**Cómo mostrarlo:** abrir el tablero de Logística; iniciar una ruta y confirmar una entrega
(Swagger o el front) y ver los contadores; en Zipkin buscar `servicio-logistica` y abrir la
traza de `POST /api/logistica/entregas/{id}/confirmar`: aparece el tramo al broker.

## 2. Monitoreo proactivo y autorestart (req. 2)

**Salud.** `/actuator/health` en el puerto interno, con grupos:

| Grupo | Incluye | Para qué |
|---|---|---|
| `liveness` | solo el proceso | healthcheck de Docker → autorestart |
| `readiness` | proceso, **Mongo** y **proveedor de ruteo** | lo consulta el broker para elegir proveedor |
| (general) | lo anterior + `eventosBroker` | `DEGRADED` si falla la mitad de los avisos al broker |

Liveness no incluye Mongo a propósito: si se cae la base, reiniciar Logística no la arregla y
solo generaría un ciclo de reinicios. En el broker, `proveedores` y `donaciones` informan
`DEGRADED` (sin proveedores disponibles / Donaciones caído).

El broker ahora consulta el **readiness** de Logística
(`BROKER_PROVEEDORES_DONATRACK_HEALTH_URL`): si Mongo o el proveedor de ruteo están caídos,
manda los envíos al proveedor externo. Sin esa variable (local, Railway) usa
`{url}/actuator/health` como antes.

**Autorestart**, en dos niveles:
- Proceso caído → `restart: unless-stopped`.
- Proceso colgado (vivo pero sin responder) → `HEALTHCHECK` contra liveness, Docker lo marca
  `unhealthy` y el contenedor **autoheal** lo reinicia. También MongoDB.

**Alertas** (Prometheus, grupo `logistica`): servicio o broker caídos, reinicios, eventos al
broker fallando, broker sin poder reenviar a Donaciones, sin proveedor de logística, proveedor
de ruteo fallando o lento, **camión en ruta sin reportar hace más de 10 minutos**, muchas
entregas no recibidas, latencia y errores 5xx, límite de tráfico rechazando, seguimiento en vivo
casi lleno y memoria.

**Cómo mostrarlo:**
```bash
# 1. Proceso COLGADO: se congela la JVM (sigue "viva" para el sistema pero no responde).
#    El healthcheck falla 3 veces, Docker lo marca unhealthy y el autoheal lo reinicia.
#    (Desde el host: adentro del contenedor el PID 1 no recibe SIGSTOP.)
docker kill --signal=STOP donatrack-servicio-logistica
docker ps --filter name=donatrack-servicio-logistica   # ~45 s después: (unhealthy) → reinicio
docker logs donatrack-autoheal                          # "... is unhealthy - Restarting container"
# 2. Proceso CAÍDO: Docker lo vuelve a levantar solo (restart: unless-stopped).
docker exec donatrack-servicio-logistica kill 1
docker ps --filter name=donatrack-servicio-logistica   # "Up X seconds (health: starting)"
```
En Prometheus → *Alerts* se ve `LogisticaReiniciada`; con el servicio detenido
(`docker stop`), `LogisticaCaida` a los 1 minuto.

## 3. Rate limiting (req. 3)

Cubeta de fichas (token bucket), la misma clase que usa Notificaciones. La diferencia es **a
quién** se le cobra: a Logística nunca le pega el navegador, todos los pedidos de las personas
llegan desde la IP del front. Con un límite por IP, todos compartirían una cubeta. Por eso el
filtro va dentro de Spring Security, **después** de validar el token:

| Categoría | Clave | Por defecto (ráfaga / por minuto) |
|---|---|---|
| lectura (GET) | usuario (`sub` del JWT) | 120 / 120 |
| escritura | usuario | 30 / 30 |
| ubicación del camión | **camión** (el front la manda cada 30 s) | 6 / 6 |
| servicio (el broker con su clave) | "servicio" | 60 / 60 |
| sin token | IP | 60 / 60 |
| gRPC `SeguirRuta` | usuario (cubeta de lectura) + máx. 3 flujos por persona y 200 en total | |

Responde **429** con `Retry-After`, `X-RateLimit-Limit` y `X-RateLimit-Remaining` (gRPC:
`RESOURCE_EXHAUSTED`). Se configura con `LIMITE_*` (ver `application.properties`). El broker
limita por IP (300 por minuto): ahí los clientes son servicios, cada uno con su IP.

**Cómo mostrarlo** (sin token, para no necesitar un usuario):
```bash
# 90 pedidos en paralelo (en serie la cubeta se va reponiendo, una ficha por segundo)
seq 1 90 | xargs -P 30 -I{} curl -s -o /dev/null -w "%{http_code}\n" localhost:8085/api/logistica/camiones | sort | uniq -c
#   21 401    ← pasaron el límite (y gastaron ficha), pero no tienen token
#   69 429
curl -i localhost:8085/api/logistica/camiones | grep -i -E "^HTTP|retry-after|x-ratelimit"
# HTTP/1.1 429 · X-RateLimit-Limit: 60 · X-RateLimit-Remaining: 0 · Retry-After: 1
```
Con un token, cada pedido informa cuántas fichas le quedan a esa persona
(`X-RateLimit-Remaining: 119`), sin importar lo que hagan las demás.

## 4. gRPC: seguimiento en tiempo real (req. 4, opción 1)

Hasta la Entrega 6 el mapa del front le preguntaba a Logística cada 15 segundos (dos GET) haya o
no novedades. Ahora Logística **empuja** cada cambio:

```
Navegador ──SSE──► Front ──gRPC SeguirRuta (server streaming)──► servicio-logistica :9095
```

- Contrato: [`src/main/proto/logistica.proto`](../src/main/proto/logistica.proto). El primer
  mensaje es la foto actual; después uno por cada posición informada, inicio de ruta y entrega
  confirmada o no recibida. Cada mensaje trae el estado completo. Al terminar la ruta se manda
  el último y se cierra el flujo; a los 55 minutos se cierra para que el cliente se vuelva a
  autenticar (el JWT dura 60).
- Seguridad: el JWT va en la metadata (`authorization: Bearer ...`) y se valida con el mismo
  decodificador que la API REST; los permisos son los de `GET /rutas/{id}` (`ControlDeAcceso`).
- Los cambios se empujan cuando la transacción se confirma (`RegistroDeSeguimientos`).
- Expone también `grpc.health.v1` y reflexión, para probarlo con grpcurl o Postman.

**Cómo mostrarlo** (con [grpcurl](https://github.com/fullstorydev/grpcurl) o la imagen de Docker):
```bash
grpcurl -plaintext localhost:9095 list
# → donatrack.logistica.v1.SeguimientoLogistica, grpc.health.v1.Health, ...
grpcurl -plaintext -H "authorization: Bearer $TOKEN" \
  -d '{"ruta_id": "55555555-5555-5555-5555-555555555555"}' \
  localhost:9095 donatrack.logistica.v1.SeguimientoLogistica/SeguirRuta
# queda abierto; en otra terminal, con la ruta iniciada:
curl -X POST localhost:8085/api/logistica/camiones/66666666-6666-6666-6666-666666666666/ubicacion \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"latitud": -34.6037, "longitud": -58.3816}'
# → en la primera terminal llega al instante un mensaje TIPO_POSICION
```
`$TOKEN` es el `accessToken` de `POST :8088/api/autenticacion/ingreso` (ver GUIA-PRUEBAS.md).
En el front: abrir el mapa de una ruta en curso; aparece la etiqueta **En vivo** y el camión
se mueve cuando el chofer manda su ubicación, sin recargar.

---

## Tests

| Qué | Dónde |
|---|---|
| gRPC de punta a punta (servidor y cliente reales): foto inicial, posición empujada, fin de ruta, cancelación, permisos por rol y entidad, token inválido, límite de flujos | `grpc/SeguimientoGrpcTest` |
| Rate limiting sobre la API real: por usuario, por camión, cubeta del broker, anónimos | `limite/LimiteDeSolicitudesHttpTest`, `limite/LimitadorDeSolicitudesTest` |
| Métricas de negocio, foto de la flota, salud de los eventos y del proveedor de ruteo | `observabilidad/*Test` |
| Actuator abierto solo en el puerto interno | `config/PuertoDeGestionTest` |
| Eventos al broker: cuerpo, métricas, broker caído | `integracion/BrokerEventosListenerTest` |
| Broker: límite y salud de Logística en el puerto interno | `servicio-broker-logistica/.../LimiteDeSolicitudesHttpTest`, `DonatrackLogisticaAdapterTest` |

## Decisiones que conviene saber para la defensa

- **Actuator en otro puerto solo en Docker** (`MANAGEMENT_PORT`). Sin la variable sigue en el
  puerto de la API con solo `/health` abierto: así no se rompe el despliegue en Railway, donde el
  broker consulta `https://.../actuator/health`.
- **Sin Zipkin no se trazan pedidos** (`TRACING_PROBABILIDAD=0` en el compose principal; el de
  observabilidad lo sube a 1.0). Los logs igual llevan `traceId`.
- **gRPC entre servicios, no al navegador:** los navegadores no hablan gRPC nativo. El servidor
  del front es el cliente gRPC y le pasa los cambios al mapa por SSE. Si el flujo no se puede
  abrir, el mapa vuelve a consultar cada 15 segundos (degradación, no caída).
- **El registro de seguimientos está en memoria:** con una sola instancia de Logística alcanza.
  Con varias, una actualización llegaría solo a los flujos abiertos en la instancia que la
  procesó; la solución sería escuchar los *change streams* de Mongo (ya es replica set).
