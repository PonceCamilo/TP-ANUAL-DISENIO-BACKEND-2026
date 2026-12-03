# Servicio de Donaciones: justificaciones de las Entregas 5 y 7

La Entrega 5 pide persistir el modelo de cada servicio (relacional con ORM, salvo Logística, que va a una base documental con ODM) y aplicar **estrategias de desnormalización** donde mejoren las lecturas. Además hay que actualizar el modelo de dominio, el DER, las justificaciones y el diagrama de componentes.

La Entrega 7 pide observabilidad (métricas, trazas y logs), monitoreo proactivo con reinicio automático, límite de solicitudes y un web service con gRPC o GraphQL, más los diagramas de componentes y de despliegue. Sus decisiones están en la **sección 11** y sus filas para la hoja, en el segundo anexo. Cómo levantar y probar cada punto está en [`servicio-donaciones/docs/ENTREGA-7.md`](../../servicio-donaciones/docs/ENTREGA-7.md).

Este documento cubre solo `servicio-donaciones`, con los cambios de la revisión posterior a la Entrega 5 (marcados como **revisión**). Los diagramas están en esta misma carpeta:

| Archivo | Contenido |
|---|---|
| `donaciones-modelo.puml/.svg/.pdf` | Modelo de dominio (paquete `models`) |
| `donaciones-servicios.puml/.svg/.pdf` | Services, eventos, bandeja de salida, repositorios, utilitarios, integraciones y, desde la Entrega 7, observabilidad, límite de solicitudes y seguridad |
| `donaciones-der.puml/.svg/.pdf` | DER físico de `donaciones_db`, tal como lo crean las migraciones de Flyway (V1 a V7) |
| `donaciones-componentes.puml/.svg/.pdf` | Diagrama de componentes del servicio (Entregas 5 a 7) |
| `donaciones-despliegue.puml/.svg/.pdf` | Diagrama de despliegue de todo el sistema, con el detalle de Donaciones (Entrega 7) |

---

## 1. Modelo de persistencia: relacional con ORM

**Decisión.** Donaciones sigue en PostgreSQL 16 (base `donaciones_db`, en el servidor compartido del `docker-compose`), con Spring Data JPA + Hibernate 6 como ORM.

**Por qué.** Los datos del servicio son entidades con identidad propia y relaciones obligatorias: una donación pertenece a una persona donante, se asigna a una entidad beneficiaria y tiene historial de estados. Estas son las reglas que importan:

- el email de una persona es único;
- no se puede borrar una persona o entidad que tenga donaciones;
- el estado de una donación cambia de forma transaccional junto con su historial;
- una asignación y su contador de recepciones se guardan juntos o no se guardan;
- un aviso a otro servicio se registra junto con el cambio que lo origina (**revisión**, sección 8).

Una base relacional las expresa con restricciones y transacciones. Un modelo documental obligaría a elegir un agregado raíz (¿la persona con sus donaciones? ¿la entidad con las que recibió?) y a repetir datos en los dos lados.

**Alternativa descartada.** MongoDB, como Logística. Logística guarda documentos que se leen y escriben enteros (una entrega con su ruta y sus eventos), así que el documental le sirve. Las consultas de Donaciones cruzan agregados: donaciones por donante, por entidad y por estado, y rankings que combinan donaciones con necesidades de todas las entidades.

---

## 2. Cómo se midió

Antes de cambiar algo se midió cuántas sentencias SQL ejecuta cada operación. Con eso cada decisión de este documento se apoya en un número y no en una intuición.

- **Test de medición**: `MedicionConsultasTest` (en `src/test/.../medicion`). Levanta el servicio completo sobre H2 en modo PostgreSQL y carga 200 donantes, 20 entidades y 60 donaciones (30 asignadas). Cuenta las sentencias con las estadísticas de Hibernate (`prepareStatementCount`). Quedó como **test de regresión**: cada operación tiene un tope y el test falla si alguien vuelve a introducir un N+1.
- **Importación masiva**: `ImportacionCsvMedicionTest` importa el CSV real de 20.000 filas. Solo corre si se pasa `-Ddonatrack.csv.medicion=<ruta del CSV>`, porque el archivo no se sube al repo.
- **Qué vale de los números**: la cantidad de sentencias no depende del motor, así que es la métrica que se compara. Los milisegundos son de H2 en memoria y solo sirven como referencia: en PostgreSQL, con red de por medio, cada sentencia ahorrada pesa más.

### Resultados (sentencias SQL por operación)

| Operación | Línea base | Cierre de la Entrega 5 | Revisión | Tope del test |
|---|---:|---:|---:|---:|
| Matchmaking nocturno (batch) | 75.091 | 192 | **41** | 80 |
| `GET /donaciones/{id}/candidatos` | 2.603 | 13 | **9** | 20 |
| `GET /donaciones/candidatos` (bandeja) | 3.000 | 9 | **7** | 15 |
| `GET /donaciones` (y con filtros) | 121 | 3-4 | **3-4** | 10 |
| `GET /donantes` | 401 | 4 | **3** | 10 |
| Proceso de inactividad (batch) | 401 | 3 | **4** | 10 |
| `POST /donaciones` (4 bienes) | 20 | 7 | **8** | 15 |
| `PATCH /donaciones/{id}/asignar` | 13 | 23 | **14** | 25 |
| `POST /donantes/import` (300 altas) | 1.200 | 6 | **6** | 30 |
| `POST /donantes/import` (300 actualizaciones) | 900 | 7 | **4** | 30 |

| CSV de 20.000 filas | Antes | Cierre de la Entrega 5 | Revisión (H2) | Revisión (PostgreSQL 16) |
|---|---|---|---|---|
| Primera importación | 90,3 s · 80.040 sentencias | 7,9 s · 439 sentencias | **8 a 12 s · 413 sentencias** | **17,9 s** |
| Reimportación (todas actualizaciones) | 161,6 s · 72.162 sentencias | 2,6 s · 693 sentencias | **1,9 a 3,4 s · 413 sentencias** | **2,7 a 4,7 s** |

El CSV tiene 19.986 emails distintos: la primera importación crea 19.986 personas y actualiza 14 (las filas que repiten un email), sin errores. Los segundos varían según la carga de la máquina en cada corrida; la cantidad de sentencias no. La columna de PostgreSQL es el servicio levantado contra la base real, con el pedido HTTP completo.

En la revisión, el matchmaking baja porque los rankings van a una sola tabla y la bandeja se reemplaza de una vez (y suma dos `DELETE` al final para descartar las donaciones que dejaron el depósito durante la corrida, sección 3.1), y asignar baja porque la donación recuerda su asignación anterior y no hay que releerla (sección 3.2). Registrar una carga sube una sentencia: con carga diferida, los contactos de la persona se leen al armar el aviso a incentivos en lugar de venir en un join. El aviso de inactividad sube una porque cada lote se marca como avisado en la base (ya no se re-avisa todas las noches).

---

## 3. Desnormalizaciones

Las tablas desnormalizadas se marcan en amarillo en el DER y las columnas derivadas, con `D`.

### 3.1 Ranking de candidatas precalculado (`ranking_precalculado`, `ranking_puesto`)

**Problema.** Para recomendar a qué entidad asignar una donación corren los algoritmos de asignación (hoy, compatibilidad semántica y prioridad a entidades sub-atendidas). Cada uno recorre todas las entidades con sus campañas y necesidades. El proceso nocturno guardaba el resultado en un `ConcurrentHashMap`, que tiene dos problemas:

- se perdía al reiniciar el servicio, y la bandeja quedaba vacía hasta la noche siguiente;
- cada instancia del servicio tenía su propia bandeja.

**Decisión.** El resultado se persiste como una tabla de lectura: una fila por donación con la fecha del cálculo (`ranking_precalculado`) y sus puestos en `ranking_puesto`, con el algoritmo y la posición como columnas. La bandeja (`GET /donaciones/candidatos`) lo lee tal cual: con `@Fetch(SUBSELECT)` toda la bandeja cuesta dos consultas, no dos por donación. Las coincidencias entre algoritmos no se guardan: se derivan de los rankings. Un algoritmo que no encontró entidades no deja puestos; al leer, el ranking se completa con todos los algoritmos registrados (`RankingPrecalculado.resultado(algoritmos)`), así la bandeja muestra ese algoritmo con la lista vacía, igual que el cálculo a demanda, y no informa coincidencias que no hay.

**Revisión.** Al principio había una tabla por lista (`ranking_coincidencia`, `ranking_semantico`, `ranking_subatendidos`), iguales salvo el nombre, y el algoritmo estaba en el nombre de la tabla. Con una tabla de puestos, sumar un algoritmo no cambia el esquema ni el JSON (`rankings: [{algoritmo, entidades}]`). La migración V2 copió los rankings vigentes a la tabla nueva.

**Cómo se mantiene consistente.**

- El proceso de las 03:30 recalcula todos los rankings y **reemplaza la bandeja de una vez al final**: si las necesidades cambiaron durante el día, una recomendación vieja es peor que ninguna, y si el proceso se corta, la bandeja anterior queda entera.
- Una donación sale de la bandeja en cuanto deja de estar en depósito o se da de baja: el agregado registra el evento y un oyente borra su ranking en la misma transacción.
- En la transacción que reemplaza la bandeja también se **descartan las donaciones que ya no están en depósito** (`descartarFueraDelDeposito`, dos `DELETE ... NOT IN`). Sin eso, una donación asignada mientras corría el proceso, que ya se había puntuado en su lote, volvía a la bandeja hasta la noche siguiente.
- `fecha_calculo` le dice a quien administra qué tan vigente es lo que está viendo.

**Costo.** Durante el día el ranking puede quedar desactualizado respecto de las necesidades. Se acepta porque el enunciado plantea el matchmaking como proceso nocturno. Las donaciones que entran al depósito durante el día (por ejemplo, después de una entrega fallida) recién tienen ranking en la corrida siguiente.

**Alternativas descartadas.**

- *Calcular a demanda*: es lo que hace `GET /donaciones/{id}/candidatos` para una donación (9 sentencias). Para la bandeja completa serían los algoritmos por cada donación en depósito.
- *Vista materializada en PostgreSQL*: los algoritmos están en Java (Strategy + Template Method). Pasarlos a SQL duplicaría la lógica del dominio.
- *Una columna JSON con las listas*: menos tablas, pero se pierde el tipado y no se puede consultar por entidad.

### 3.2 Recepciones por entidad y día (`entidad_recepcion_diaria`)

**Problema.** El algoritmo de prioridad a sub-atendidas necesita saber cuántas donaciones recibió cada entidad en los últimos 3 meses. Lo calculaba leyendo todas las donaciones, con sus bienes e historial, una vez por entidad. Con los datos de prueba, un solo ranking costaba más de mil sentencias.

**Decisión.** Un contador con clave `(entidad_id, fecha)` y la cantidad de donaciones asignadas ese día. El algoritmo lo lee en una sola consulta agregada para todas las entidades. Para eso `AlgoritmoAsignacionBase` tiene un paso del template method, `prepararPuntaje(donacion, entidades)`, que se ejecuta una vez por ranking.

- **Diario y no mensual**, para respetar exactamente la regla del algoritmo ("últimos 3 meses" contados día por día). Un contador mensual obligaría a redondear el trimestre.

**Cómo se mantiene consistente.**

- `DonacionesRepository.guardar` mueve el contador **en la misma transacción** que la donación. La donación recuerda con qué asignación se leyó (`Asignacion`, un objeto de valor): si cambió, descuenta de la anterior y suma a la nueva. **Revisión:** antes había un método aparte (`guardarAsignacion`) que releía la asignación previa con una consulta; con la entidad gestionada dentro de la transacción, esa relectura veía el cambio ya aplicado y el contador no se movía.
- Dar de baja una donación asignada descuenta su recepción.
- Una **reconciliación nocturna** (03:00, antes del matchmaking de las 03:30) vacía el contador y lo recalcula desde `donacion` con un `INSERT ... SELECT ... GROUP BY`. Si alguna vez se desfasa, se corrige antes de que lo use el algoritmo.

**Costo.** Asignar actualiza o inserta la fila del contador: 14 sentencias en vez de 13.

**Alternativas descartadas.**

- *Un `COUNT ... GROUP BY` sobre `donacion` en cada ranking*, usando el índice `(id_entidad_beneficiaria, fecha_asignacion)`. Es válida y también resuelve el N+1 en una consulta. Se eligió el contador porque su lectura queda acotada a entidades × 90 días y no crece con el historial de donaciones, que solo aumenta.
- *Trigger en la base*: deja lógica de negocio en PostgreSQL y no corre igual en H2, donde están los tests.

### 3.3 Desnormalizaciones que ya existían y ahora quedan documentadas

| Columna | Se podría derivar de | Por qué se guarda |
|---|---|---|
| `donacion.estado` | El último registro de `cambio_estado` | Todos los listados y procesos filtran por estado. Derivarlo pediría una subconsulta por fila. Se actualiza en el mismo objeto y la misma transacción que el historial (`Donacion.cambiarEstado`). |
| `donacion.subcategoria_tipo` | La subcategoría de sus bienes | `CargaDonacion` segmenta la carga por subcategoría, así que todos los bienes de una donación comparten la misma. Filtrar por subcategoría no necesita un JOIN con `bien`. |
| `donacion.subcategoria_tipo_normalizado` | `subcategoria_tipo` | Es la forma de búsqueda indexada: "Azúcar" y " azucar " son la misma subcategoría. **Revisión:** la normalización pasó de minúsculas a minúsculas sin acentos y con los espacios colapsados (`NormalizadorTexto`); la migración V3 recalculó las filas guardadas. |

---

## 4. Índices

Se declaran en las entidades (`@Table(indexes = ...)`) y los crean las migraciones. PostgreSQL no indexa solo las columnas FK, así que también se declaran.

| Índice | Lo usa |
|---|---|
| `donacion (estado)` | Matchmaking (`EN_DEPOSITO`), despacho del día (`ASIGNACION_REALIZADA`), filtro por estado |
| `donacion (id_donante, estado)` | `GET /donaciones?idDonante=` (con o sin estado) y el bloqueo de borrado de donantes |
| `donacion (id_entidad_beneficiaria, fecha_asignacion)` | Filtro `idEntidad`, bloqueo de borrado de entidades, reconciliación del contador |
| `donacion (subcategoria_tipo_normalizado)` | Filtro por subcategoría |
| `donacion (fecha_donacion DESC, id)` | Orden del listado paginado (las más nuevas primero, desempate por id) |
| `persona_donante (estado)` | `GET /donantes?estado=` |
| `persona_donante (ultima_interaccion)` | Proceso nocturno de inactividad |
| `persona_donante.email` UNIQUE | Alta, búsqueda e importación CSV por email |
| `entidad_recepcion_diaria (fecha)` | Lectura del trimestre del algoritmo de sub-atendidas |
| `ranking_puesto (id_donacion)` | Lectura y borrado de los puestos de una donación (**revisión**) |
| `mensaje_saliente (estado, proximo_intento)` | El relay busca los avisos pendientes que ya pueden enviarse (**revisión**) |
| Columnas FK de `bien`, `cambio_estado`, `medio_de_contacto` (3), `representante` (2), `campania`, `necesidad` | Carga de colecciones por lotes |

---

## 5. Lecturas: consultas en la base, carga diferida y paginación

**Problema.** `GET /donaciones` traía todas las donaciones y filtraba en memoria. `GET /donantes` devolvía la tabla entera con sus contactos: después de importar el CSV eran 20.000 personas en una respuesta. Además, cada colección `EAGER` se cargaba con una consulta por fila (N+1).

**Decisiones.**

- **Filtros en la base**: `Specification` arma el `WHERE` según los filtros presentes (estado, donante, subcategoría, entidad y bienes vencidos).
- **Paginación siempre activa** en `GET /donaciones`, `GET /donantes` y (**revisión**) `GET /entidades`:
  - `page` empieza en 0; `size` vale 20 si no se indica y como máximo 100.
  - Un pedido fuera de rango o un parámetro no numérico responde **400**. No se corrige en silencio, porque es un error de quien llama.
  - El orden es estable: donaciones por fecha descendente y luego id; donantes por email; entidades por razón social y luego id.
- **Página propia** (`Pagina` en el dominio, `PaginaResponseDTO` en la API: `contenido`, `pagina`, `tamanio`, `totalElementos`, `totalPaginas`), en lugar de devolver el `Page` de Spring. El contrato de la API no depende del framework.
- **Carga diferida y lectura por lotes (revisión).** Las colecciones pasaron de `EAGER` a `LAZY`: cada caso de uso lee solo lo que usa (el matchmaking bajó de 42 a 39 sentencias, asignar de 15 a 14). Cuando una colección se usa, `hibernate.default_batch_fetch_size=100` la trae para hasta 100 dueños en un solo `IN (...)`. Al ser un valor global, reemplaza a los diez `@BatchSize` repetidos y cubre las colecciones nuevas. Los services leen y arman los DTOs dentro de su transacción.
- **Carga de entidades en bloque** (`obtenerPorIds`) para armar la bandeja, los candidatos y los avisos de logística.
- **Inactividad en la base**: una consulta trae a las personas sin interacción ni aviso desde el límite, de a lotes que se marcan como avisados con un `UPDATE`.

**Alternativas descartadas.**

- *Paginación por cursor (keyset) en la API*: escala mejor en páginas profundas, pero complica la API. Para el volumen de un panel de administración alcanza con `OFFSET`, y el índice por fecha cubre el orden. Los procesos nocturnos sí recorren por id (sección 9).
- *`JOIN FETCH` de las colecciones*: con varias listas en la misma entidad genera producto cartesiano, y Hibernate no lo permite con más de un `bag`.
- *Un DTO liviano para los listados*: cambiaría el JSON de `GET /donaciones`, que hoy incluye bienes e historial.

---

## 6. Escrituras: altas directas, lotes JDBC e importación CSV por lotes

**Problema.** Los ids son UUID asignados por la aplicación, así que Spring Data no podía saber si una entidad era nueva: hacía un `merge`, con un `SELECT` antes de cada `INSERT`. La importación CSV procesaba fila por fila (buscar por email y guardar), unas 4 sentencias por fila: 90 s para 20.000 filas.

**Decisiones.**

- Las raíces de agregado (`Donacion`, `PersonaDonante` y, en la revisión, `EntidadBeneficiaria`) extienden `EntidadPersistible`, que implementa **`Persistable<UUID>`**: un indicador transitorio `nueva` vale `true` hasta `@PostPersist`/`@PostLoad`, así que las altas van directo al `INSERT`.
- **Lotes JDBC**: `hibernate.jdbc.batch_size=50` con `order_inserts`/`order_updates`. Funciona porque los ids no son `IDENTITY`, que desactiva el batch.
- **CSV por lotes de 500 filas, cada uno en su transacción** (`TransactionOperations`):
  - Los emails del lote se buscan en una sola consulta (`obtenerPorEmails`, con `IN`) y se guardan todos juntos (`guardarTodos`).
  - Si el lote falla, se reprocesa fila por fila para informar en qué línea estuvo el error.
  - Cada fila se valida antes de procesarse (**revisión**): el email con su forma, el documento con su tipo y que una organización traiga CUIT.
  - En el alta, la persona queda con el email como contacto predeterminado y el teléfono como contacto `TELEFONO`.
  - La respuesta resume el resultado y detalla hasta 100 errores, en lugar de devolver una fila por cada línea del archivo.

**Alternativas descartadas.**

- *`COPY` o `INSERT` nativos masivos*: más rápidos, pero se saltean el dominio (validaciones, estado inicial, normalización del email).
- *Todo el archivo en una transacción*: una fila mala aborta las 20.000, y la transacción retiene bloqueos durante toda la importación.

---

## 7. Integridad

| Decisión | Detalle | Alternativa descartada |
|---|---|---|
| **Email único en la base** | `persona_donante.email` tiene `UNIQUE`. Antes la unicidad dependía de una consulta previa: dos altas simultáneas, o el mismo email con otras mayúsculas, dejaban duplicados. Si la base rechaza el `INSERT` (SQLState 23505), el handler responde **409**. | Solo validar en el servicio (no cubre la concurrencia). |
| **Forma canónica del email** | `NormalizadorEmail`: trim, Unicode NFC y minúsculas (`Locale.ROOT`). Se aplica en `@PrePersist`/`@PreUpdate`, venga la persona de la API, del builder o del CSV. Los contactos `EMAIL` y (**revisión**) los representantes se guardan igual. Se aceptan emails con tildes. | Índice `UNIQUE` sobre `lower(email)`: Hibernate no lo genera desde las anotaciones y no resuelve las variantes Unicode (NFC). |
| **Email inmutable** | Es la identidad de la persona y la clave de idempotencia del CSV: se fija en el alta y no se sincroniza con los contactos. | Copiar el último contacto `EMAIL`: cambiaría la identidad de la persona sin que nadie lo pida. |
| **Bloqueo optimista (revisión)** | Las raíces de agregado tienen una columna `version`. Si dos pedidos modifican lo mismo a la vez, el segundo responde **409** en lugar de pisar al primero. La última interacción de la persona queda fuera de la versión (`@OptimisticLock(excluded = true)`): es una marca de tiempo que pisa la anterior, y dos donaciones simultáneas de la misma persona se tienen que guardar las dos. | Bloqueo pesimista (`SELECT ... FOR UPDATE`): retiene la fila mientras dura el pedido. |
| **Documento validado (revisión)** | Tipo y número se validan juntos (`Documento`, `@Embeddable`): DNI de 7 u 8 dígitos, CUIT y CUIL de 11 dígitos. El número se guarda sin puntos ni guiones; una organización tiene que tener CUIT. Inválido → **400**. El CUIT se valida por su forma y no por el dígito verificador: 580 de los 6.055 CUIT del CSV del enunciado no lo cumplen, y tampoco el CUIT de ejemplo del propio enunciado (30-12345678-9). | Dos `String` sueltos sin reglas; exigir el dígito verificador (rechazaba datos que el enunciado da como válidos). |
| **Contacto predeterminado dentro de la lista (revisión)** | El contacto preferido es un contacto de la persona marcado como predeterminado. Antes era una referencia aparte (`medio_predeterminado_id`) que podía apuntar a un contacto fuera de su lista. | - |
| **Baja lógica de donaciones (revisión)** | `DELETE /donaciones/{id}` marca `fecha_baja`; `@SQLRestriction` la saca de todas las consultas y conserva su historial. Si estaba asignada, descuenta su recepción. Desde la Entrega 7 va por `POST /donaciones/{id}/baja` y pide motivo (`motivo_baja`, sección 16). | Borrado físico: se pierde la trazabilidad de la donación. |
| **Borrados con donaciones → 409** | No se puede borrar una persona o entidad con donaciones (`PersonaConDonacionesException`, `EntidadConDonacionesException`). `donacion` referencia a ambas por id (límite de agregado), sin FK. | FK real con `ON DELETE RESTRICT` (ver sección 10). |
| **Agregados encapsulados (revisión)** | Las raíces no exponen setters ni listas modificables: cada cambio permitido es un método del agregado (`asignarA`, `agregarBien`, `reemplazarContactos`, ...). | - |
| **Sin columnas duplicadas** | `campania.id_entidad` era una segunda copia del id de la entidad, que podía quedar distinta de la FK `entidad_id`. Ahora `Campania.idEntidad` se lee de `entidad_id` (`insertable = false, updatable = false`). | - |

---

## 8. Avisos a otros servicios: bandeja de salida (revisión)

**Problema.** Los avisos a notificaciones e incentivos se mandaban en el medio del caso de uso. Si el otro servicio no respondía, el aviso se perdía; si la transacción fallaba después de mandarlo, el aviso salía por un cambio que nunca se guardó.

**Decisión.** Patrón *outbox*:

- Los agregados registran **eventos de dominio** (`DonacionAsignada`, `DonacionEntregada`, `DonacionesRegistradas`, ...) que Spring publica al guardarlos. Un oyente escribe el aviso en `mensaje_saliente` **antes del commit**, en la misma transacción que el cambio: o se guardan los dos o ninguno.
- Un **relay** (cada 5 s) envía los pendientes por el enviador de su destino (REST o AMQP para notificaciones, REST para incentivos). Si falla, reintenta con una espera que se duplica (30 s hasta 1 h), hasta 10 intentos; después queda `FALLIDO`. Con AMQP espera la confirmación del broker.
- **Cada destino en su propio hilo.** En cada corrida, los pendientes de cada destino se envían en un hilo aparte, en orden de llegada y de a 50, hasta terminarlos. Si un envío falla, el resto de ese destino espera a la corrida siguiente; los otros destinos siguen. Así un servicio lento o caído no demora los avisos de los demás (con Incentivos respondiendo en 1 o 2 s y cientos de avisos suyos atrasados, los avisos a Notificaciones quedaban detrás de todos), no se paga un timeout por cada aviso a un servicio que ya falló, y un destino rápido no queda limitado a 50 avisos cada 5 s (con 20.000 avisos de inactividad salen unos 2.500 por minuto).
- **Una corrida no dura más que su bloqueo.** El relay toma un bloqueo de ShedLock de 1 minuto (sección 9) y cada corrida deja de tomar mensajes a los 30 s. Con los timeouts (2 s de conexión, 5 s de respuesta o de confirmación de RabbitMQ), el envío en curso termina antes de que el bloqueo venza. Si una corrida pasara del minuto, el bloqueo vencería con la corrida a medias y la otra instancia empezaría a enviar los mismos pendientes; y como ShedLock libera por nombre de tarea, al terminar la primera liberaría el bloqueo de la segunda.
- Los enviados se borran a los 7 días.

**Costo.** Los avisos salen unos segundos después del cambio y pueden llegar dos veces si el relay se cae entre enviar y marcar como enviado, o si el otro servicio procesa el aviso pero responde después del timeout (entrega "al menos una vez": quien recibe tiene que tolerar el duplicado).

**Alternativa descartada.** *Mandar el aviso después del commit* (`AFTER_COMMIT`): no se pierde un aviso de algo que no ocurrió, pero sí uno de algo que ocurrió si el otro servicio no responde en ese momento.

---

## 9. Esquema y procesos

- **Migraciones con Flyway (revisión).** El esquema lo crean y lo cambian migraciones versionadas: V1 es el esquema de la Entrega 5, V2 los cambios de la revisión (con la migración de los datos guardados), V3 la renormalización de subcategorías y documentos y V4 la tabla de bloqueo de tareas. Después vinieron V5 y V6 (datos para la interfaz y la ruta de la donación, Entrega 6) y V7 (la traza de los avisos, Entrega 7). Hibernate solo valida al arrancar (`ddl-auto=validate`). Una base creada antes con `ddl-auto=update` se marca en la versión 1 y recibe las demás. Antes era `update`, que agrega columnas pero nunca borra ni migra datos.
- **Zona horaria de los procesos nocturnos**: los `@Scheduled` usan `America/Argentina/Buenos_Aires` (`FechaHoraArgentina.ZONA_ID`) y no la zona del servidor. La imagen `eclipse-temurin` del Dockerfile corre en UTC si no se le configura `TZ`, y ahí "medianoche" serían las 21 h de Argentina.
- **Procesos por lotes (revisión).** El matchmaking y el despacho recorren las donaciones de a 100, ordenadas por id y cada lote en una transacción corta, en lugar de cargarlas todas juntas. El despacho manda cada lote al broker por separado: un lote que falla espera a la noche siguiente sin frenar a los demás. El aviso de inactividad también confirma cada lote de 100 personas en su propia transacción, con sus avisos y su marca de avisado: a los 20 días de importar el CSV las 20.000 personas quedan inactivas a la vez, y con una sola transacción sus filas quedaban bloqueadas hasta el final (una persona que donaba en ese momento esperó 12,7 s; con los lotes, menos de un segundo) y un error al final deshacía todos los avisos.
- **Una instancia por tarea (revisión).** Cada tarea programada toma una fila de la tabla `shedlock` antes de correr (ShedLock, con la hora de la base): con dos instancias del servicio, el matchmaking, el despacho y el relay corren en una sola. Las tareas nocturnas **retienen el bloqueo al menos 5 minutos** después de terminar (`lockAtLeastFor`, `donaciones.procesos.bloqueo-minimo`): una reconciliación tarda milisegundos, y sin ese mínimo una segunda instancia que dispara unos segundos después (por desfase de reloj o un arranque tarde) la encontraba libre y la repetía. Si una instancia se cae a mitad de una tarea, el bloqueo dura hasta su máximo (1 h en las nocturnas), así nadie repite una corrida que pudo quedar a medias. Las tareas corren en un grupo de 4 hilos (`spring.task.scheduling.pool.size`): con el hilo único de Spring, el relay esperaba a que terminara el matchmaking.
- **Observabilidad (revisión).** `/actuator/health` (con liveness y readiness) para el healthcheck del contenedor, `/actuator/metrics` y un id de correlación (`X-Correlation-Id`) en cada línea de log y en las llamadas a otros servicios. La Entrega 7 suma métricas para Prometheus, trazas, logs centralizados y alertas (sección 11).

| Hora | Proceso |
|---|---|
| 00:00 | Aviso de inactividad a donantes |
| 03:00 | Reconciliación de `entidad_recepcion_diaria` |
| 03:30 | Matchmaking nocturno (rankings) |
| 04:00 | Despacho de las donaciones asignadas al broker de logística |
| 04:30 | Limpieza de los avisos ya enviados |
| cada 5 s | Envío de los avisos pendientes de la bandeja de salida |

---

## 10. Límites conocidos y pendientes

- **Medido en H2, no en PostgreSQL.** La cantidad de sentencias es la misma, pero no se corrió `EXPLAIN` sobre PostgreSQL para confirmar que el planificador use cada índice.
- **Tests contra PostgreSQL solo con Docker.** `PostgresIntegracionTest` y `MigracionDeDatosPostgresTest` corren las migraciones, el código de error de la clave duplicada, las sentencias nativas y el bloqueo de tareas contra PostgreSQL 16 con Testcontainers; sin Docker se saltean. Los mismos casos de migración corren siempre contra H2. Con Docker Engine 29, Testcontainers necesita la versión 1.44 de la API de Docker (la fija el `pom.xml` del servicio para los tests).
- **Probado con el sistema completo**: PostgreSQL 16, RabbitMQ, el broker, las dos logísticas, Notificaciones e Incentivos, con una y con dos instancias de Donaciones (cada tarea corrió en una sola, el relay nunca se superpuso y, con RabbitMQ o el broker caídos, el servicio siguió atendiendo y los avisos salieron solos al volver).
- **Incentivos no tolera avisos repetidos.** La entrega es "al menos una vez" (sección 8): si Incentivos procesa un aviso pero responde después del timeout de 5 s, el aviso se reintenta. Incentivos guarda las donaciones de cada persona con una restricción de unicidad y ante el repetido responde 500. En la prueba pasó con una persona con 1.500 donaciones, para la que cada pedido a Incentivos tardaba varios segundos. Se resuelve del lado de Incentivos, haciendo idempotente el registro de una donación.
- **Borrado sin FK.** El bloqueo de borrados es una verificación del servicio. Si se registra una donación justo mientras se borra a su donante, podría quedar huérfana. Una FK con `ON DELETE RESTRICT` lo cerraría del lado de la base.
- **Seguridad**: el JWT y los permisos por rol son de la Entrega 6; la clave del broker, el usuario sin privilegios del contenedor y el límite de solicitudes, de la Entrega 7 (sección 11).

---

## 11. Entrega 7: observabilidad, monitoreo y seguridad

Todo lo de esta sección se activa al sumar `docker-compose.observabilidad.yml` al compose principal; sin él, el servicio funciona igual que en la Entrega 6. Los puntos de los otros servicios (Notificaciones, Logística, Incentivos) los documenta cada uno.

### 11.1 Métricas: Micrometer y Prometheus

**Decisión.** El servicio publica sus métricas en `/actuator/prometheus` (Micrometer con el registro de Prometheus) y Prometheus las lee cada 15 s. Además de las que trae Spring (pedidos HTTP con histograma de latencias, JVM, pool de conexiones, tareas programadas), mide lo propio del dominio:

| Métrica | Qué muestra |
|---|---|
| `donatrack_donaciones{estado}` | cuántas donaciones hay en cada estado (un estado sin donaciones vale 0) |
| `donatrack_salida_mensajes{destino, estado}` | avisos pendientes y fallidos de la bandeja de salida, por destino |
| `donatrack_salida_espera_seconds{destino}` | hace cuánto espera el aviso pendiente más viejo: si crece, ese destino no está recibiendo |
| `donatrack_limite_rechazadas_total{politica}` | pedidos rechazados por el límite de solicitudes, por cupo |

**Las que salen de la base se leen en otro hilo** (`LecturaPeriodica`): cada 30 s las donaciones y cada 15 s la bandeja. Quien pide la métrica recibe el último valor y nunca espera. Si la consulta falla, o si el valor tiene más de tres períodos, la métrica vale NaN: con la base caída, el resto de las métricas se sigue leyendo y la alerta `DonacionesSinBase` lo detecta.

**Puerto de gestión aparte.** Con el compose de observabilidad, Actuator escucha en el 8089, que no se publica fuera de la red de Docker: Prometheus lo lee sin token. En el puerto de la API (8081) las métricas siguen siendo solo de la administración, y la salud se sigue respondiendo ahí (`SaludController`), porque la consulta el broker y porque el healthcheck tiene que pasar por los mismos hilos que atienden los pedidos.

**Alternativas descartadas.** *Consultar la base en cada lectura de Prometheus*: con la base caída cada consulta tardaba en fallar lo que el pool espera una conexión, y Prometheus corta a los 10 s, así que se perdían todas las métricas justo cuando hacían falta. *Publicar las métricas en el 8081 sin token*: exponen datos internos a cualquiera. *Un Pushgateway*: sirve para procesos cortos; el servicio vive siempre y puede ser leído.

### 11.2 Trazas: Micrometer Tracing, Brave y Zipkin

**Decisión.** Cada pedido abre una traza que sigue en las llamadas a otros servicios (HTTP y RabbitMQ) con el encabezado W3C `traceparent`, y se exporta a Zipkin. Se muestrea el 100 % (`TRACING_PROBABILIDAD`), porque el volumen es bajo y en una demo no se puede perder la traza que se quiere mostrar. No se trazan Actuator (Prometheus lo consulta cada 15 s), cada corrida del relay (cada 5 s) ni los pasos internos de Spring Security (`ObservacionesConfig`): llenaban Zipkin de ruido.

**La traza atraviesa la bandeja de salida.** El aviso a Incentivos, Notificaciones o Autenticación sale segundos después del pedido, en otro hilo. Por eso cada aviso guarda la traza del pedido que lo originó (`mensaje_saliente.traceparent`, migración V7) y el relay lo envía dentro de un tramo hijo de ella (`TrazaDeSalida`). En Zipkin se ve el pedido, el tramo `salida <destino>` cuando el aviso efectivamente sale y la llamada al otro servicio, todo en la misma traza. En la prueba: el pedido, el tramo de salida 1,9 s después y el POST a Incentivos colgando de él.

**Por qué conviven `traceId` y `X-Correlation-Id`.** El `traceId` lo genera el servidor, no se le devuelve a quien llama y sin Zipkin no se ve. El id de correlación vuelve en la respuesta (quien reporta un error puede darlo) y sirve con el compose principal solo. Los logs llevan los dos.

**Alternativas descartadas.** *El agente de OpenTelemetry*: instrumenta más cosas, pero es otro componente para configurar; Micrometer Tracing ya viene con Spring Boot y exporta a Zipkin directo. *Jaeger*: equivalente a Zipkin para este uso; Zipkin es una sola imagen sin dependencias. *Un enlace (span link) en lugar de un tramo hijo para los avisos*: es más preciso en teoría, pero Zipkin no muestra los enlaces y la traza se vería cortada igual.

### 11.3 Logs centralizados: JSON, Promtail y Loki

**Decisión.** Con el compose de observabilidad, el servicio escribe sus logs en JSON (formato logstash de Spring Boot): nivel, mensaje, `traceId`, `spanId` y `correlationId` como campos. Promtail lee la salida estándar de los contenedores marcados con `donatrack.logs=true` (por el socket de Docker) y la manda a Loki. En Grafana, cada línea con `traceId` tiene un enlace a su traza en Zipkin. Solo el nivel y el servicio son etiquetas: el `traceId` como etiqueta tendría una cardinalidad enorme y Loki se volvería lento.

**Alternativa descartada.** *ELK (Elasticsearch, Logstash y Kibana)*: indexa todo el texto y pide varios GB de memoria; Loki indexa solo las etiquetas, es liviano y se consulta desde el mismo Grafana que las métricas.

### 11.4 Salud y reinicio automático

**Decisión.**

- **Liveness y readiness separados.** Liveness mira solo el proceso; readiness incluye la base. Si se cae PostgreSQL, reiniciar Donaciones no la levanta: el servicio sigue vivo, avisa que no puede atender (readiness 503) y vuelve solo cuando la base vuelve.
- **Healthcheck del contenedor** sobre liveness en el puerto de la API (cada 15 s, 3 fallas seguidas, 90 s de gracia al arrancar). Si mirara el puerto de Actuator, que tiene sus propios hilos, una API colgada seguiría figurando sana.
- **Dos mecanismos de reinicio.** Si el proceso muere, lo levanta Docker (`restart: unless-stopped`). Si sigue vivo pero no responde, Docker solo lo marca unhealthy: lo reinicia **autoheal**, un contenedor que vigila la etiqueta `autoheal=true`. PostgreSQL y RabbitMQ tienen las mismas dos políticas.
- **Apagado ordenado.** Al reiniciar, el servicio deja de aceptar pedidos y termina los que están en curso (hasta 20 s; Docker espera 30).
- **Fallar rápido sin base.** Un pedido espera 5 s una conexión (`spring.datasource.hikari.connection-timeout`) y, si no la consigue, responde 503 con un mensaje para reintentar. Antes esperaba 30 s y respondía 500, y readiness también tardaba 30 s.

**Probado en vivo.** Proceso terminado: Docker lo levantó y quedó sano en 30 s. Proceso congelado: unhealthy a los 50 s y reiniciado por autoheal 10 s después. Base frenada: liveness 200, readiness y pedidos 503 en 5 s, Donaciones no se reinició y la alerta saltó; al volver la base, listo en 5 s. Base caída sola: Docker la levantó en 10 s.

**Alternativas descartadas.** *Reiniciar Donaciones cuando se cae la base* (readiness en el healthcheck): reinicios en cadena que no arreglan nada. *Solo `restart: always`*: no cubre un proceso colgado, que nunca termina. *Kubernetes con sus probes*: resuelve lo mismo de forma nativa, pero el TP se despliega con Docker Compose.

### 11.5 Monitoreo proactivo: alertas

**Decisión.** 11 reglas en Prometheus (`observabilidad/prometheus/alertas-donaciones.yml`): servicio caído, reinicio reciente, sin base, avisos demorados más de 5 minutos, avisos que agotaron los reintentos, proceso nocturno fallido, más del 5 % de errores 5xx, latencia p95 mayor a 2 s, el límite rechazando más de un pedido por segundo, conexiones agotadas y memoria por encima del 90 %. Prometheus se las pasa a **Alertmanager**, que manda un mail a la administración con las de severidad crítica o alta, y otro cuando se resuelven; las de aviso se ven en Alertmanager, Prometheus y Grafana. El servidor de correo sale de los `MAIL_*` del `.env`; sin ellos, las alertas solo se ven.

**Alternativas descartadas.** *Solo mirar las alertas en Prometheus*: no es proactivo, alguien tiene que entrar a verlas. *Las alertas de Grafana*: también mandan mails, pero las reglas quedarían en la base de Grafana y no en archivos versionados junto al código.

### 11.6 Límite de solicitudes

**Decisión.** Una cubeta de fichas por cliente (`Cupos`): cada pedido gasta una ficha y se reponen de a poco hasta el máximo por minuto, así se permiten ráfagas cortas sin que el promedio pase del límite. Se aplica en dos pasos de la cadena de seguridad (`LimiteDeSolicitudes`):

| Cupo | Por minuto | Por |
|---|---|---|
| IP | 3000 | IP de la conexión, **antes** de validar el token |
| Datos públicos (`/publico/**`) | 600 | IP |
| Lecturas | 300 | cuenta (del token ya validado) |
| Escrituras | 60 | cuenta |
| Importación CSV | 5 | cuenta |

- **Por IP antes del token**: frena una avalancha sin gastar en verificar firmas. Es holgado porque todas las personas que usan el front llegan con la IP del servidor del front: limitarlas más por IP sería darles un cupo común.
- **Por cuenta después**: cada cuenta tiene su cupo según lo que cuesta el pedido. La cuenta sale del token ya validado, así que no se puede inventar.
- **La IP es la de la conexión**, no `X-Forwarded-For`, que lo escribe quien llama.
- **Los avisos del broker y la salud** solo pasan por el cupo de IP: perder un aviso de entrega es peor que atenderlo.
- Al pasarse responde **429 con `Retry-After`** y el mismo formato de error que el resto. El front (rama de Logística) muestra ese tiempo.
- Recuerda como máximo 10.000 clientes y olvida al que hace más tiempo que no pide, así el propio limitador no se puede usar para agotar la memoria.

**Probado en vivo.** 70 escrituras simultáneas de la misma cuenta: las que superaron el cupo recibieron 429 con `Retry-After`, la métrica de rechazos subió y las lecturas de esa cuenta siguieron andando.

**Alternativas descartadas.** *Bucket4j o el RateLimiter de Resilience4j*: hacen lo mismo con una dependencia más; la cubeta son unas 60 líneas, con sus tests. *Un API gateway delante de todos los servicios*: sería el lugar natural, pero el sistema no tiene gateway y sumarlo cambia la arquitectura de todos. *Un límite compartido en Redis*: hace falta con varias instancias, y hoy hay una. *Ventana fija por minuto*: deja pasar el doble en el cambio de minuto.

### 11.7 Seguridad

- **Clave del broker.** Los avisos de entrega (`/logistica/eventos/**`) pueden exigir la clave entre servicios (`X-DonaTrack-Servicio`), comparada en tiempo constante y de al menos 32 caracteres, que da el rol SERVICIO solo en esa ruta. Está **apagada** (`DONACIONES_CLAVE_EVENTOS` vacía) porque el broker todavía no la manda: encenderla antes rechazaría sus avisos con 401. Mientras tanto, esos avisos entran sin autenticar.
- **Contenedor sin root.** El proceso corre con un usuario de sistema sin privilegios: si alguien lograra ejecutar código a través del servicio, no sería administrador del contenedor.
- **Métricas fuera del alcance público.** El puerto de Actuator (8089) no se publica, y en el 8081 las métricas piden el token de la administración.
- **Lo que queda.** La contraseña de la base está fija en el compose y el 5433 se publica para inspeccionarla en desarrollo; los dos son del servidor PostgreSQL compartido con Incentivos y Notificaciones, y se cambian para todos juntos. Autoheal y Promtail usan el socket de Docker: es el precio del reinicio automático y de leer los logs, y por eso solo están en el compose de observabilidad.

### 11.8 gRPC o GraphQL

Donaciones no implementa ninguno. El entregable pide "un Web Service utilizando gRPC o GraphQL" y la opción GraphQL dice "en el Servicio de Donaciones **o** en el de Logística": se lee como uno por sistema. Logística lo cubre con gRPC justo donde el enunciado lo pide, las comunicaciones que necesitan actualizaciones en tiempo real (el mapa del front sigue la ruta en vivo), y Notificaciones también expone gRPC. Un GraphQL en Donaciones solo para cumplir duplicaría la API REST que ya usa el front.

### 11.9 Problemas que aparecieron en la prueba con el stack completo

- **Una donación desconocida bloqueaba la ruta entera.** Logística armó una ruta con una donación de sus datos de ejemplo, que Donaciones no conoce; Donaciones rechazaba el aviso de inicio de ruta completo con 404 y las demás donaciones del camión quedaban en LISTA_PARA_ENTREGAR para siempre, porque el aviso no se repite. Ahora los ids desconocidos se ignoran (quedan en el log) y es 404 solo si no se conoce ninguno; entre las conocidas sigue valiendo que si una no puede pasar, no pasa ninguna.
- **Regreso al depósito duplicado.** Al devolver una entrega, el front cambia el estado y Logística también avisa por el broker; si el aviso llegaba primero, el cambio del front fallaba. Ahora pedir EN_DEPOSITO para una donación en depósito no cambia nada. Además, al volver al depósito la donación olvida la entidad, la ruta y el envío anteriores (antes la entidad la seguía viendo como suya).
- **Con la base caída, 30 s y 500.** Ver 11.4.

### 11.10 Límites conocidos de la Entrega 7

- **El límite se cuenta por instancia**: con dos instancias, el cupo efectivo se duplica (haría falta un contador compartido).
- **El cupo de datos públicos lo comparten todos los visitantes de la landing**, porque llegan con la IP del front. 600 por minuto alcanza de sobra para el uso del TP.
- **La traza de Incentivos y Notificaciones** aparece completa cuando sus ramas de la Entrega 7, que agregan sus propias trazas, se integren con esta.
- **Los mails de alertas** necesitan un servidor de correo en el `.env`.
- **Readiness no lo consume nadie** en Docker Compose (no hay balanceador): hoy sirve para ver el estado. En Kubernetes sacaría la instancia del balanceo.

---

## 12. Correcciones: categorías, unidades y filtros

**Problema.** La subcategoría es texto libre. El filtro de donaciones ofrecía cada texto cargado alguna vez ("Arroz", "arroz ", "Alimentos"…), así que no era coherente. Además se podía registrar "5 litros de remeras".

**Decisión.** Hay un catálogo fijo de categorías (enum `Categoria`: ALIMENTOS, BEBIDAS, MEDICAMENTOS, ROPA, UTILES_ESCOLARES, HIGIENE, JUGUETES, MUEBLES y OTROS). Cada categoría tiene sus subcategorías conocidas (normalizadas como `Subcategoria.tipoNormalizado`) y las unidades que admite:

- alimentos en kg;
- bebidas y otros líquidos en litros;
- ropa, juguetes, muebles, útiles, higiene y medicamentos en unidades;
- OTROS acepta las tres.

Las cajas se quitaron en la sección 13.

La categoría **se deduce** de la subcategoría: no se guarda y no hace falta migración. Lo que no está en el catálogo cae en OTROS.

- `BienRequestDTO` y `NecesidadRequestDTO` rechazan con 400 una unidad que no va con la categoría (`isUnidadAcordeALaCategoria`). Se aceptan sinónimos: kilo, lts, unidad…
- `GET /donaciones?categoria=ALIMENTOS&categoria=ROPA` filtra en la base con `tipoNormalizado IN (…)`. OTROS es "ninguna de las conocidas".
- Las respuestas de donaciones, bienes y necesidades traen `categoria`.
- `GET /publico/categorias` publica el catálogo con sus unidades, sin token.

**Alternativas.**

- Guardar la categoría en una columna o en una tabla de categorías: pide migración y reclasificar los datos cargados.
- Elegir en dos niveles (categoría y después subtipo): cambia el matching. Hoy una donación "Arroz" y una necesidad "Alimentos" se cruzan por subcategoría, y con dos niveles habría que cruzarlas por categoría.
- Seguir con el catálogo de `/publico/subcategorias`: es el problema original.

**Justificación.** Agrupar y filtrar por categoría no toca el modelo ni el algoritmo de matching. La agrupación por categoría con su subtipo es solo de presentación, porque cada respuesta ya trae `categoria`.

**Límite.** El front tiene una copia del catálogo (`Categorias`) para armar los formularios sin pedirlo en cada pantalla. Si quedara vieja, el back igual rechaza con su propio mensaje.

---

## 13. La categoría define el tipo de bien

**Problema.** El tipo de bien (`TipoBien`: PERECIBLE, CON_ESTADO o GENERICO) se deducía del dato que llegara: con `fechaVencimiento` era perecedero, con `esNuevo` era un bien con estado. Así se podía registrar un "alimento nuevo" (un alimento sin fecha) o un "mueble perecedero", y el formulario preguntaba nuevo/usado para la comida. Además, "2 cajas" de útiles se sumaba como 2 a una necesidad de 100 unidades, porque al entregar la cantidad se imputa sin mirar la unidad (`EntidadBeneficiaria.recibirDonacion`).

**Decisión.** Cada `Categoria` dice qué tipo de bien es:

| Categoría | Tipo | Dato propio | Unidad |
|---|---|---|---|
| Alimentos, Bebidas | PERECIBLE | fecha de vencimiento (obligatoria) | kg, litros |
| Medicamentos (nueva) | PERECIBLE | fecha de vencimiento (obligatoria) | unidades |
| Ropa, Muebles, Juguetes, Útiles | CON_ESTADO | nuevo/usado | unidades |
| Higiene | GENERICO | ninguno (solo productos sin abrir) | unidades |
| Otros | CON_ESTADO | nuevo/usado | unidades, kg o litros |

- `BienRequestDTO.tipoResuelto()` devuelve el tipo de la categoría si no se indica `tipo`; `isTipoAcordeALaCategoria` rechaza con 400 un tipo explícito distinto, e `isDatosCoherentesConElTipo` exige el dato propio y ninguno ajeno.
- Se quitan las cajas: sin ellas, toda categoría salvo OTROS se mide en una sola unidad.
- `GET /publico/categorias` publica también `tipoDeBien`.

**Alternativas.**

- Seguir deduciendo el tipo del dato presente: es el problema.
- Validar solo en el front: Swagger o Postman seguirían cargando alimentos nuevos.
- Higiene con nuevo/usado: un jabón usado no se dona; preguntarlo invita a cargar algo que se rechaza.
- Cajas con "unidades por caja": agrega un dato que casi nadie conoce al donar, para un caso que se resuelve contando unidades.

**Justificación.** La regla vive en el mismo catálogo que ya decide la unidad, así que el front y el back preguntan lo mismo. Las donaciones ya guardadas no cambian: el tipo se guarda en `tipo_bien` y la regla solo se aplica a las nuevas.

## 14. Cantidades con decimales

**Problema.** Las cantidades eran enteras, así que no se podían donar 4,5 kg de harina ni pedir 12,5 litros de leche: el formulario rechazaba el número o había que redondear lo que la persona quiso decir.

**Decisión.** En kilos y litros se aceptan hasta 2 decimales; en unidades, solo enteros (no hay 3,4 mesas). Vale al donar, al registrar necesidades y al repartir una donación, y toda cantidad tiene que ser mayor que cero.

| Capa | Qué cambia |
|---|---|
| Base (migración V8) | `bien.cantidad`, `necesidad.cantidad_objetivo` y `necesidad.cantidad_recibida` pasan de `integer` a `numeric(12,2)`; los datos se convierten sin pérdida. `entidad_recepcion_diaria.cantidad` no cambia: cuenta donaciones, no kilos |
| Modelo | `Bien`, `Necesidad` y `NecesidadRecurrente` usan `BigDecimal`; `Donacion.cantidadTotal()`, `dividir(...)`, `EntidadBeneficiaria.recibirDonacion(...)` y el evento `DonacionEntregada` también. Se compara con `compareTo` |
| Entrada | `@DecimalMin` (mayor que 0) y `@Digits(integer = 10, fraction = 2)` en `BienRequestDTO`, `NecesidadRequestDTO` y `DivisionRequestDTO`; `isCantidadEnteraSiSeMideEnUnidades` responde 400 a 2,5 camperas. Una necesidad sin unidad se toma como de unidades |
| Dominio | `Donacion.dividir` no separa 1,5 sillas ni más de 2 decimales, aunque se llame sin pasar por el DTO |
| Salida | Las respuestas devuelven la cantidad sin ceros de más (`20`, `4.5`), y el resumen para avisos y Logística la escribe como en Argentina ("4,5 kg de harina") |

La regla de qué unidad admite decimales está en `Categoria.Unidades.admiteDecimales`, y las operaciones sobre el número en `util.Cantidades`.

**Incentivos.** Su campo `cantidadBienes` es entero en todo su servicio y sirve para la misión "donar diez bienes en una única donación". Donaciones le mandaba dos cosas distintas en ese campo: al registrar, la cantidad de bienes de la carga; al entregar, la suma de las cantidades (80 kg de harina contaban como 80 bienes), que con decimales ni siquiera sería entera. Ahora, al entregar se manda lo mismo que al registrar: `donacion.getBienes().size()`. El contrato no cambia, no hay que redondear nada, y ninguna métrica de Incentivos cambia, porque solo usa el valor del registro.

**Alternativas.**

- Guardar gramos o mililitros como enteros: cambia el significado de todos los datos guardados, de las necesidades y de lo que se muestra.
- Dejar enteros y redondear: se pierde lo que el donante quiso decir.
- `double`: tiene errores de redondeo (0,1 + 0,2 no da 0,3), y al sumar lo recibido por una necesidad se acumulan.
- Pasar Incentivos a decimales: toca el contrato, la base y las misiones de otro servicio por un valor que no usa.

**Justificación.** `BigDecimal` con escala 2 representa exactamente lo que se escribe en el formulario, y la regla de los enteros vive en el back, que es la única puerta de entrada: la base acepta decimales en cualquier columna porque la unidad es texto y no la conoce.

## 15. "Vencida" solo si algún bien ya venció

**Problema.** Desde el depósito se podía pasar cualquier donación a VENCIDA (`EnDepositoState` lo acepta siempre), así que se podía marcar como vencida una campera, o unos fideos que vencen en marzo, y el historial registraba algo falso.

**Decisión.**

- `Donacion.cambiarEstadoManualmente` pasa a VENCIDA solo si algún bien perecedero ya pasó su fecha, la misma regla (`tieneBienesVencidosAl`) que saca la donación del cálculo de candidatas y que usa el filtro `vencidas=true`. Si no, responde 422 con `DonacionSinBienesVencidosException`.
- Si no se manda motivo, el historial lo completa con la fecha del bien que venció primero: "Venció el 02/12/2026".
- `DonacionResponseDTO.tieneBienesVencidos` le dice al front si corresponde ofrecer "Marcar como vencida", sin que tenga que calcular fechas.

La regla está en la donación y no en `EnDepositoState`, porque el estado no conoce los bienes. Desde otro estado, la máquina de estados sigue rechazando la transición como antes.

**Casos que quedan afuera.** Un alimento roto o en mal estado antes de vencer no está vencido: se da de baja. Una donación ya asignada que vence antes de despacharse tampoco puede pasar a VENCIDA (solo se llega desde el depósito); por ahora se da de baja, porque sumar el paso Asignación realizada → Vencida cambia la máquina de estados.

**Alternativas.**

- Validar solo en el front: Swagger, Postman o cualquier otro cliente seguirían marcando camperas como vencidas.
- Permitirlo según la categoría (solo alimentos, bebidas y medicamentos): unos fideos que vencen en marzo seguirían pudiendo marcarse hoy.
- Ponerla en `EnDepositoState`: obligaría a pasarle los bienes al estado.

**Justificación.** El estado VENCIDA describe un hecho que el sistema puede comprobar con las fechas que ya guarda, así que el back lo exige en lugar de confiar en quien hace el cambio.

---

## 16. Corregir datos en el depósito y dar de baja con motivo

**Problema.** Una persona donante puede cargar "Abrigo" cuando dona botellas de agua. En el depósito alguien ve la donación, pero solo se podía corregir un bien sin cambiar la subcategoría (`reemplazarBien`), y el front no tenía pantalla. La única salida era darla de baja, que pierde una donación que ya está en el depósito y obliga a cargarla de nuevo. Además, la baja no guardaba por qué se hizo.

**Decisión.**

- `PUT /donaciones/{id}/datos` (solo administración) recibe la lista completa de bienes, como quedan, y un motivo obligatorio. Cada bien se valida con las mismas reglas que al registrar (`BienRequestDTO`: unidad, decimales, fecha o condición según la categoría), así que un Abrigo corregido a Agua tiene que venir en litros y con vencimiento.
- `Donacion.corregirDatos` solo corre en depósito (`DonacionNoModificableException`, 422). Reemplaza todos los bienes y la subcategoría de la donación. Los bienes nuevos tienen que compartir la clave de segmentación; si no, 422 (`CorreccionInvalidaException`): si se mezclaron cosas distintas, primero se reparte y después se corrige cada parte.
- La corrección queda en el historial como un movimiento más, de En depósito a En depósito, con la transición "Corrección de datos" y la justificación "Abrigo → Agua. Antes: 3 unidades de Campera. Motivo: …".
- El evento `DonacionCorregida` hace que `BandejaDeCandidatosOyente` borre las candidatas calculadas con los datos viejos. "Elegir entidad" calcula el ranking en el momento y el proceso nocturno la vuelve a puntuar.
- Dar de baja exige motivo: `Donacion.darDeBaja(motivo)` lo guarda en `donacion.motivo_baja` (migración V9) y lo pasa en `DonacionDadaDeBaja`. El endpoint nuevo es `POST /donaciones/{id}/baja` con `{"motivo": "…"}`. `DELETE /donaciones/{id}` se mantiene por compatibilidad, marcado como obsoleto, con el motivo como parámetro (`?motivo=`); sin motivo, los dos responden 400.

**Alternativas.**

- Extender `PUT /donaciones/{id}/bienes/{idBien}` para que acepte otra subcategoría: un bien por pedido dejaría la donación a medio corregir, con bienes de dos subcategorías, entre un pedido y el siguiente.
- Una tabla de correcciones aparte: más prolija para auditar, pero el historial ya muestra quién hizo qué y cuándo, y `CambioEstado.de` admite el mismo estado de origen y destino.
- Mantener `DELETE` con el motivo en el cuerpo: muchos clientes y proxies no mandan cuerpo en un DELETE.

**Justificación.** El depósito es donde se inspecciona lo que llegó, así que ahí se corrige: los datos mal cargados se arreglan y la donación sigue su camino; lo que no sirve se da de baja, con el motivo guardado.

**Preguntas abiertas para el revisor.** Si conviene avisarle a la persona donante cuando se corrige o se da de baja su donación (el evento ya lleva lo necesario), y si el `DELETE` anterior se puede quitar.

---

## Anexo: filas para la hoja "Justificaciones diseño tp anual" (pestaña ENTREGA 5)

Mismas columnas que las pestañas anteriores; el ámbito usa los valores de la hoja (Objetos / Arquitectura / Persistencia / Otro).

| Ámbito de decisión | Componente/s impactado/s | Decisión | Otras alternativas | Justificación de la decisión |
|---|---|---|---|---|
| Persistencia | servicio-donaciones (`donaciones_db`) | Base relacional (PostgreSQL 16, `donaciones_db`) con ORM (Spring Data JPA + Hibernate) | Base documental (MongoDB) como Logística | Entidades con identidad y relaciones obligatorias; reglas de integridad (email único, borrados bloqueados) y transacciones que abarcan varias tablas. |
| Persistencia | RankingPrecalculado, PuestoRanking, CandidatosAsignacionRepository, AsignacionBatchService | Tablas de lectura `ranking_precalculado` + `ranking_puesto` (algoritmo, posición), recalculadas a las 03:30 y reemplazadas de una vez, descartando las donaciones que dejaron el depósito durante la corrida; al leerlas, cada ranking se completa con todos los algoritmos | Calcular a demanda; vista materializada; columna JSON; mapa en memoria; una tabla por algoritmo | Bandeja de 3.000 a 7 sentencias; sobrevive a reinicios, es la misma en todas las instancias y un algoritmo nuevo no cambia el esquema. |
| Persistencia | RecepcionDiariaEntidad, DonacionesRepository, AlgoritmoPrioridadSubAtendidos, ReconciliacionRecepcionesService | Contador `entidad_recepcion_diaria (entidad, fecha, cantidad)`, actualizado en la transacción de la asignación y reconciliado a las 03:00 | `COUNT ... GROUP BY` sobre `donacion`; trigger; contador mensual | Ranking a demanda de 2.603 a 9 sentencias; la lectura no crece con el historial. Asignar cuesta 14 sentencias. |
| Persistencia | Donacion (`estado`, `subcategoria_*`) | `donacion.estado` y `donacion.subcategoria_*` guardados (derivables de `cambio_estado` y `bien`) | Derivarlos con subconsulta o JOIN | Todos los listados y procesos filtran por esas columnas; se actualizan en la misma transacción que su origen. |
| Persistencia | Donacion, PersonaDonante, RecepcionDiariaEntidad, RankingPrecalculado, MensajeSaliente y colecciones | Índices en `donacion` (5), `persona_donante` (2), UNIQUE de email, FK de colecciones, `entidad_recepcion_diaria (fecha)`, `ranking_puesto (id_donacion)` y `mensaje_saliente (estado, proximo_intento)` | Sin índices (solo PK) | Cada índice corresponde a un filtro, orden o proceso concreto (ver sección 4). |
| Arquitectura | DonacionesRepository, PersonaDonanteRepository, EntidadesBeneficiariasRepository, Pagina, SolicitudPagina, PaginaResponseDTO | Filtros con `Specification` y paginación propia (page 0, size 20, máx. 100, 400 fuera de rango) en donaciones, donantes y entidades | `Page` de Spring en la API; keyset; `JOIN FETCH` | `GET /donantes` de 401 a 3 sentencias; `GET /donaciones` de 121 a 4; contrato de API independiente del framework. |
| Persistencia | Entidades JPA, `application.properties` | Colecciones `LAZY` con `default_batch_fetch_size=100` global | `EAGER` con `@BatchSize` en cada colección; DTO liviano para listados | Cada caso de uso lee solo lo que usa; una colección nueva queda cubierta sin anotarla. |
| Persistencia | CsvImportService, EntidadPersistible (`Persistable`) | `Persistable`, `jdbc.batch_size=50`, lotes de 500 por transacción con búsqueda por `IN` | `COPY` nativo; una transacción por archivo | CSV de 20.000 filas: de 90,3 s a 8-12 s (80.040 a 413 sentencias; 17,9 s contra PostgreSQL); reimportación de 161,6 s a 1,9-3,4 s. |
| Persistencia | PersonaDonante, Representante, Email, NormalizadorEmail, GlobalExceptionHandler | `UNIQUE` + forma canónica (trim, NFC, minúsculas), inmutable, 409 ante duplicado | Solo validación en el servicio; `UNIQUE (lower(email))` | Cubre altas concurrentes y diferencias de mayúsculas o Unicode. |
| Objetos | Documento, TipoDocumento, DonanteCsvRowParser | Documento como objeto de valor validado por tipo: DNI de 7 u 8 dígitos, CUIT y CUIL de 11 dígitos (por su forma), sin puntos ni guiones; una organización con CUIT | Dos `String` sin reglas; exigir el dígito verificador del CUIT | Datos válidos en la base sin rechazar los del enunciado: 580 de los 6.055 CUIT del CSV y el CUIT de ejemplo (30-12345678-9) no cumplen el dígito verificador. |
| Persistencia | EntidadPersistible (`version`), PersonaDonante (`ultimaInteraccion`), GlobalExceptionHandler | Bloqueo optimista en las raíces de agregado, 409 ante modificación concurrente; la última interacción de la persona fuera de la versión | Bloqueo pesimista; sin control; versión también para la interacción | Dos pedidos simultáneos no se pisan y la fila no queda bloqueada mientras dura el pedido; dos donaciones simultáneas de la misma persona se guardan las dos. |
| Persistencia | PersonaDonanteService, EntidadesBeneficiariasService | 409 si la persona o entidad tiene donaciones | FK con `ON DELETE RESTRICT` | Respeta el límite de agregado (referencia por id) y devuelve un error de dominio claro. |
| Persistencia | Donacion, DonacionComandosService | Baja lógica (`fecha_baja` + `@SQLRestriction`) | Borrado físico | Conserva la donación y su historial; deja de aparecer en las consultas y descuenta su recepción. |
| Arquitectura | Eventos de dominio, AvisosOyente, BandejaDeSalida, RelayDeMensajes, RelayProgramado | Bandeja de salida (outbox): el aviso se guarda en la transacción del cambio y un relay lo envía con reintentos, un hilo por destino y con un corte de 30 s dentro de su bloqueo de 1 min | Enviar dentro del caso de uso; enviar después del commit; un relay que toma los más viejos sin mirar el destino | No se pierden avisos si el otro servicio no responde ni salen avisos de cambios que no se guardaron; un servicio lento no demora los avisos de los demás y dos instancias nunca envían a la vez. |
| Persistencia | `db/migration` (Flyway), `application.properties` | Migraciones versionadas (V1 esquema de la Entrega 5, V2-V4 cambios) y `ddl-auto=validate` | `ddl-auto=update`; Liquibase | Los cambios de esquema quedan versionados y migran los datos; un mapeo sin su migración falla al arrancar. |
| Arquitectura | AsignacionBatchService, PlanificacionEntregasService, InactividadDonantesService, BloqueoDeTareasConfig (ShedLock) | Procesos nocturnos por lotes de 100 (recorridos por id, o el aviso de inactividad de a 100 personas), cada lote en su transacción, y una sola instancia por tarea, que retiene el bloqueo al menos 5 min; 4 hilos para las tareas | Cargar todo en una transacción; correr en todas las instancias; liberar el bloqueo al terminar | Memoria, transacciones y bloqueos de filas acotados; un lote que falla no frena a los demás; con dos instancias no se despacha ni se avisa dos veces, aunque una dispare unos segundos más tarde. |

---

## Anexo: filas para la hoja "Justificaciones diseño tp anual" (pestaña ENTREGA 7)

Mismas columnas y valores de ámbito que la pestaña de la Entrega 5. Solo las decisiones del Servicio de Donaciones (sección 11).

| Ámbito de decisión | Componente/s impactado/s | Decisión | Otras alternativas | Justificación de la decisión |
|---|---|---|---|---|
| Arquitectura | servicio-donaciones (Actuator, MetricasDeDonaciones, MetricasDeSalida, LecturaPeriodica), Prometheus | Métricas con Micrometer en `/actuator/prometheus`, en un puerto de gestión interno (8089), más métricas propias: donaciones por estado, avisos sin enviar y su espera, rechazos del límite; las que salen de la base se releen en otro hilo y valen NaN si la base no responde | Consultar la base en cada lectura; publicar las métricas en el 8081 sin token; Pushgateway | Prometheus nunca espera a la base (con la base caída se siguen leyendo las demás métricas y la alerta lo detecta) y las métricas no quedan expuestas fuera de la red de Docker. |
| Arquitectura | servicio-donaciones (Micrometer Tracing + Brave, ObservacionesConfig, TrazaDeSalida, `mensaje_saliente.traceparent`), Zipkin | Trazas distribuidas con `traceparent` (W3C) hacia Zipkin, muestreo del 100 %, sin el ruido de Actuator, del relay y de Spring Security; cada aviso de la bandeja de salida guarda la traza de su pedido y se envía en un tramo hijo (migración V7) | Agente de OpenTelemetry; Jaeger; span links para los avisos; no unir los avisos | Un pedido se sigue de punta a punta entre servicios, incluidos los avisos que salen segundos después por la bandeja de salida. |
| Arquitectura | servicio-donaciones (logs JSON), Promtail, Loki, Grafana | Logs en JSON con `traceId`, `spanId` y `correlationId`, recolectados por Promtail desde Docker y consultados en Grafana con enlace a la traza | ELK; logs en archivos dentro del contenedor | Liviano (Loki indexa solo etiquetas), en el mismo Grafana que las métricas, y cada línea lleva a su traza. |
| Arquitectura | servicio-donaciones (health groups, SaludController, Dockerfile), docker-compose.observabilidad.yml, autoheal | Liveness (solo el proceso) y readiness (con la base) separados; healthcheck de liveness en el puerto de la API; `restart: unless-stopped` para un proceso que muere y autoheal para uno colgado; apagado ordenado; lo mismo para PostgreSQL y RabbitMQ | Reiniciar el servicio si cae la base; solo `restart: always`; Kubernetes | Se reinicia lo que reiniciar arregla: un servicio colgado sí, uno sin base no (avisa con readiness y se recupera solo). Probado: proceso terminado (30 s), colgado (60 s), base caída (10 s). |
| Arquitectura | servicio-donaciones (HikariCP, GlobalExceptionHandler) | Esperar 5 s una conexión a la base y responder 503 si no la hay | Espera por defecto de 30 s con respuesta 500 | Con la base caída, el front y la readiness reciben una respuesta clara en 5 s en lugar de colgarse medio minuto con un error genérico. |
| Otro | Prometheus (`alertas-donaciones.yml`), Alertmanager | 11 reglas de alerta del servicio; Alertmanager avisa por mail a la administración las críticas y altas (y cuando se resuelven) | Solo mirar las alertas en Prometheus; alertas de Grafana | Monitoreo proactivo: la administración se entera sin entrar a mirar, y las reglas quedan versionadas junto al código. |
| Arquitectura | servicio-donaciones (LimiteDeSolicitudes, Cupos) | Límite por cubeta de fichas en dos pasos: por IP antes de validar el token (3000/min) y por cuenta después (lecturas 300, escrituras 60, importación 5; públicos 600 por IP); 429 con Retry-After; los avisos del broker solo por IP | Bucket4j o Resilience4j; API gateway; contador compartido en Redis; ventana fija | Frena abusos sin castigar al front (todas sus personas llegan con una IP) y cobra según lo que cuesta cada pedido; sin dependencias nuevas. El cupo es por instancia. |
| Objetos | ManejadorInicioDeRuta | El aviso de inicio de ruta ignora las donaciones que Donaciones no conoce (404 solo si no conoce ninguna) | Rechazar el aviso entero | Una donación ajena en la ruta (en la prueba, un dato de ejemplo de Logística) dejaba a todas las demás del camión sin pasar a EN_TRASLADO para siempre. |
| Otro | servicio-donaciones (ClaveDeServicioFilter, Dockerfile) | Clave entre servicios para los avisos del broker (apagada hasta que el broker la mande) y proceso sin root | Avisos abiertos; contenedor como root | Solo el broker puede cambiar el estado de las donaciones por esa ruta y un problema en el servicio no da permisos de administrador en el contenedor. |
| Arquitectura | servicio-donaciones, servicio-logistica, servicio-notificaciones | Donaciones no implementa gRPC ni GraphQL: lo cubre Logística con gRPC para el seguimiento en tiempo real (y Notificaciones con gRPC) | GraphQL en Donaciones | El enunciado pide un web service con gRPC o GraphQL para el sistema; duplicar la API REST de Donaciones en GraphQL no agrega valor al front. |
