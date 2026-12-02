# Servicio de Donaciones · Entrega 7

Qué agrega la Entrega 7 al Servicio de Donaciones, cómo levantarlo, cómo probar cada punto y qué tienen que hacer los otros servicios para conectarse con él. Las decisiones y sus alternativas están en la sección 11 de [`justificaciones-donaciones.md`](../../DiagramaDeClases/Donaciones/justificaciones-donaciones.md); los diagramas de componentes y de despliegue, en la misma carpeta.

## Qué pide el enunciado y qué hay

| Requerimiento | En Donaciones |
|---|---|
| 1. Métricas, trazas y logs | Micrometer + Prometheus, Brave + Zipkin (también a través de la bandeja de salida), logs JSON a Loki con Promtail, tablero en Grafana |
| 2. Monitoreo proactivo y reinicio automático | Liveness y readiness, healthcheck, `restart: unless-stopped` + autoheal (también PostgreSQL y RabbitMQ), 11 alertas, mails de Alertmanager |
| 3. Límite de solicitudes | Por IP y por cuenta, 429 con `Retry-After` |
| 4. gRPC o GraphQL | No en Donaciones: lo cubren Logística (gRPC, seguimiento en vivo) y Notificaciones (gRPC). Ver la sección 11.8 de las justificaciones |
| Diagramas de componentes y despliegue | `donaciones-componentes` y `donaciones-despliegue` (`.puml`, `.svg`, `.pdf`) |

## Cómo levantarlo

Desde `donatrack/`, el compose principal más el de observabilidad:

```
docker compose -f docker-compose.yml -f docker-compose.observabilidad.yml up --build
```

Sin el segundo archivo el servicio funciona igual que en la Entrega 6, pero sin métricas para Prometheus, trazas, logs centralizados, alertas ni reinicio automático.

Variables del `.env` que usa la Entrega 7 (todas opcionales):

| Variable | Para qué | Si no está |
|---|---|---|
| `GRAFANA_PASSWORD` | Clave del usuario `admin` de Grafana | `donatrack` |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | Servidor de correo de los mails de alertas (los mismos de Autenticación) | No se mandan mails: las alertas solo se ven |
| `ALERTAS_EMAIL` | A quién avisar | `AUTH_ADMINISTRADOR_EMAIL` |
| `DONACIONES_CLAVE_EVENTOS` | Clave que tiene que traer el broker en `/logistica/eventos` (igual a `DONATRACK_SERVICIOS_KEY`) | Los avisos del broker entran sin clave |
| `LIMITE_HABILITADO` | `false` apaga el límite de solicitudes | Encendido |
| `TRACING_PROBABILIDAD` | Qué parte de los pedidos se traza (0 a 1) | `1.0`, todos |

## Dónde mirar

| Qué | Dónde |
|---|---|
| Tablero | Grafana, http://localhost:3000 (admin / `GRAFANA_PASSWORD`), carpeta DonaTrack, **DonaTrack · Servicio de Donaciones** |
| Alertas | Prometheus, http://localhost:9090/alerts; las enviadas, en Alertmanager, http://localhost:9093 |
| Qué se está leyendo | http://localhost:9090/targets (`servicio-donaciones` tiene que estar UP) |
| Trazas | Zipkin, http://localhost:9411, servicio `servicio-donaciones` |
| Logs | Grafana, Explore, origen Loki: `{servicio="servicio-donaciones"}`; cada línea con `traceId` enlaza a su traza |
| Salud | http://localhost:8081/actuator/health, `/liveness` y `/readiness` (solo el estado) |
| Métricas crudas | Puerto interno 8089, que no se publica: `docker exec donatrack-donaciones curl -s localhost:8089/actuator/prometheus \| grep donatrack_` |

## Cómo probar cada punto

Todo esto se probó con el stack completo el 1/12/2026. Entre paréntesis, lo que dio.

**Métricas.** Con el comando de arriba se ven `donatrack_donaciones{estado=...}`, `donatrack_salida_mensajes`, `donatrack_salida_espera_seconds` y `donatrack_limite_rechazadas_total`. En Prometheus, el target `servicio-donaciones` está UP y las 11 reglas del grupo `servicio-donaciones`, cargadas.

**Trazas.** Registrar una donación (`POST /donaciones`, por Swagger o Postman) y buscarla en Zipkin. La traza tiene el pedido, el tramo `salida incentivos_donacion_registrada` cuando sale el aviso y el POST a Incentivos colgando de él. (El tramo de salida apareció 1,9 s después del pedido: lo que esperó el aviso en la bandeja.)

**Logs.** Cualquier pedido que escriba en el log, por ejemplo `POST /logistica/eventos/regreso-deposito` con una donación en depósito, aparece en Loki en JSON con `traceId`, `spanId` y `correlationId`. Desde la línea se abre la traza.

**El proceso termina: lo levanta Docker.**
```
docker exec donatrack-donaciones kill -TERM 1
docker inspect -f "{{.RestartCount}} {{.State.Health.Status}}" donatrack-donaciones
```
(1 reinicio, sano a los 30 s, con apagado ordenado en el log.)

**El proceso se cuelga: lo reinicia autoheal.**
```
docker kill --signal=SIGSTOP donatrack-donaciones
docker logs -f donatrack-autoheal
```
(Unhealthy a los 50 s, tres chequeos fallidos; autoheal lo reinició a los 60 s.)

**Se cae la base: Donaciones no se reinicia.**
```
docker stop donatrack-postgres
curl -i localhost:8081/actuator/health/liveness     # 200
curl -i localhost:8081/actuator/health/readiness    # 503 a los 5 s
docker start donatrack-postgres
```
(Los pedidos respondieron 503 en 5 s, las métricas de la base pasaron a NaN y la alerta `DonacionesSinBase` saltó; al volver la base, listo en 5 s. Si en vez de frenarla se la tira, `docker exec -u postgres donatrack-postgres pg_ctl stop -m immediate -D /var/lib/postgresql/data`, Docker la levanta sola: 10 s.)

**Límite de solicitudes.** La carpeta **Entrega 7: monitoreo, seguridad y límite** de la colección de Postman manda 70 escrituras simultáneas con la misma cuenta y espera un 429 con `Retry-After`. (Las que superaron el cupo recibieron 429 y la métrica de rechazos subió; las lecturas de la misma cuenta siguieron andando.) Ojo: de a una, con curl, no se llega, porque la cubeta repone una ficha por segundo.

**Alertas por mail.** Con `MAIL_*` en el `.env`, frenar la base dispara `DonacionesSinBase` (crítica) y llega un mail. Para probar sin una cuenta de correo, un servidor de prueba como Mailpit (`MAIL_HOST=mailpit`, `MAIL_PORT=1025`, `ALERTAS_SMTP_TLS=false`) muestra el mail en su panel. (Llegó solo el de la alerta crítica; la de aviso no se mandó.)

**Postman.** Con la colección `postman/donatrack.postman_collection.json` y las variables `adminEmail` y `adminPassword`, la carpeta Donaciones pasa entera (69 de 69, dos veces seguidas sobre la misma base). Sin credenciales de una entidad, su ingreso se saltea.

## Para la defensa

- Si se cae la base, reiniciar Donaciones no sirve: por eso liveness no la mira y readiness sí. Docker levanta la base, y Donaciones vuelve solo.
- Un proceso que muere lo levanta Docker; uno colgado nunca muere, por eso hace falta autoheal.
- El cupo por IP es alto porque todo el front llega con la misma IP; el límite fino es por cuenta, con el token ya validado.
- El límite se cuenta por instancia: con dos instancias se duplica.
- La traza no se corta en la bandeja de salida: cada aviso guarda la traza de su pedido (V7).
- Los avisos del broker entran sin autenticar hasta que el broker mande la clave.

## Qué tienen que hacer los otros servicios para conectarse

**Broker de logística (Logística).**
1. Que `DonacionesClient` mande `X-DonaTrack-Servicio` con `broker.seguridad.clave-servicios`, igual que `DonatrackLogisticaAdapter` ya lo hace con Logística. Hoy no la manda, ni en `logistica-entrega7`.
2. Después, en el compose de Donaciones: `DONACIONES_CLAVE_EVENTOS=${DONATRACK_SERVICIOS_KEY}`. Antes de que el broker la mande, encenderla rechazaría sus avisos con 401.
3. Recomendado: reintentar los avisos que Donaciones no pudo recibir. Hoy, si Donaciones está caído o responde un error, el aviso se pierde y la donación queda desincronizada.

**Quien integre la rama central de la Entrega 7.** Al mergear `donaciones-entrega-7` con `logistica-entrega7` y con `incentivos-backend-7.0` hay conflictos en archivos de observabilidad compartidos. De Donaciones hay que conservar:
- `docker-compose.observabilidad.yml`: los bloques `servicio-donaciones`, `postgres` y `rabbitmq` (restart y etiqueta de autoheal), `alertmanager`, el montaje de `alertas-donaciones.yml` en `prometheus` y el volumen `datos-alertmanager`.
- `observabilidad/prometheus/prometheus.yml`: el job `servicio-donaciones` (`servicio-donaciones:8089`), `alertas-donaciones.yml` en `rule_files`, la sección `alerting` y el job `alertmanager`.
- `observabilidad/prometheus/alertas-donaciones.yml`: es solo de Donaciones; las reglas de los demás van en `alertas.yml`.
- `observabilidad/grafana`, `loki` y `promtail` (Incentivos armó los suyos): el tablero de Donaciones usa los orígenes con uid `prometheus`, `loki` y `zipkin`, y Promtail tiene que leer los contenedores con la etiqueta `donatrack.logs=true` y dejar las etiquetas `servicio` y `nivel`.
- `README.md`: cada servicio agregó su sección al final; quedan todas.
- `.gitattributes` (nuevo): fija LF en los `.sh`, como el script de Alertmanager.

Después del merge, el diagrama de despliegue tiene que sumar los targets de Prometheus de los demás servicios.

**Logística.**
- Sus datos de ejemplo traen donaciones que Donaciones no conoce. Donaciones ya las ignora en el inicio de ruta, pero conviene no mezclarlas en rutas reales.
- El flujo de Postman de la Entrega 5 (`flujo-entrega5-donaciones-logistica`) espera la replanificación de la Entrega 5; desde la Entrega 6 la entrega vuelve al depósito y Donaciones la reasigna. Sus secciones 6 y 7 hay que pasarlas a ese diseño. Confirmar la entrega necesita la sesión de una entidad.
- La colección general tiene 6 fallas de Logística, 2 del broker y 1 de Notificaciones (ninguna de Donaciones).

**Incentivos.** Sus tramos aparecen en las trazas de Donaciones cuando su rama de observabilidad se integre. Desde la Entrega 5 quedó anotado que registrar una donación repetida le respondía 500; la bandeja de salida entrega "al menos una vez", así que conviene que ese registro sea idempotente.

**Front.** El aviso de "demasiados pedidos" (429) está en la rama `logistica-entrega7` del front. La pantalla de candidatos de `front-admin-7.0` consulta Donaciones una vez por entidad candidata: gasta el cupo de lecturas del admin.
