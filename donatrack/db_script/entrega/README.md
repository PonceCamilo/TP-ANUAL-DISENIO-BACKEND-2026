

#  Script de la base de datos (entrega final)

Estructura y algunos datos de prueba.
Esta carpeta no la ejecuta Docker ni ningún servicio al arrancar.

El pedido es un script con la estructura y algunos datos. Eso son estos cinco archivos:

| Archivo | Base | Qué tiene |
|  - - -  | - - -|  -  -  -  |
| `autenticacion.sql` | `autenticacion_db` | Tablas de cuentas y activación, y cuatro cuentas de demostración |
| `donaciones.sql` | `donaciones_db` | Tablas de donaciones (el esquema que dejan las migraciones V1, V2 y V4 a V10) y una donación de arroz en traslado |
| `incentivos.sql` | `incentivos_db` | Tablas de misiones, insignias y ranking, y la donante de la donación de ejemplo |
| `notificaciones.sql` | `notificaciones_db` | Tabla de notificaciones y un aviso de esa donación |
| `logistica.js` | `logistica` (MongoDB) | Colecciones `camiones`, `lotes` y `rutas`, con el camión, el lote y la ruta de esa misma donación |

Los identificadores coinciden entre archivos: la donante `aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1`, la entidad `33333333-3333-3333-3333-333333333333`, la donación `22222222-2222-2222-2222-222222222222`, la entrega `11111111-1111-1111-1111-111111111111`, la ruta `55555555-5555-5555-5555-555555555555` y el camión `66666666-6666-6666-6666-666666666666`.

En Donaciones, `id_seguimiento_logistica` es el id de la entrega y `id_ruta_logistica` es el id de la ruta. La contraseña de las cuatro cuentas es `DonaTrackDemo-2026!`.

El front, el broker y la logística externa no tienen base propia.

## El archivo 00

`00-crear-bases.sql` no es la estructura. Solo crea las cuatro bases de PostgreSQL vacías, en un único servidor local, para poder correr los `.sql` de arriba. No crea tablas ni filas, y no toca MongoDB.

En el sistema desplegado Autenticación usa otro servidor PostgreSQL. Las bases `donaciones_db`, `incentivos_db` y `notificaciones_db` las crea `db_script/init/01-crear-bases.sql` la primera vez que el volumen de Docker está vacío. Ese archivo de `init` hay que dejarlo: es el arranque del compose. Este `00` es solo el paso previo para revisar.

## Cómo se miran

Con un PostgreSQL local vacío y `psql`:

```bash
psql -d postgres -f 00-crear-bases.sql
psql -d autenticacion_db -f autenticacion.sql
psql -d donaciones_db -f donaciones.sql
psql -d incentivos_db -f incentivos.sql
psql -d notificaciones_db -f notificaciones.sql
```

`\set` y `\gexec` los entiende `psql`. Cada `.sql` de tablas va sobre una base vacía.

Con MongoDB, en una base `logistica` sin esas colecciones:

```bash
mongosh logistica.js
```

Si `camiones`, `lotes` o `rutas` ya existen, el script corta y no pisa nada.

## Qué no hay que hacer con estos archivos

No montarlos en el compose y no ejecutarlos sobre las bases de la máquina virtual. Esas bases ya tienen datos, y los servicios arman el esquema solos:

- Donaciones y Autenticación aplican las migraciones de `src/main/resources/db/migration` y las anotan en `flyway_schema_history`. Estos scripts son la foto final de esas tablas: no incluyen esa historia. Si el servicio arranca contra una base cargada con estos archivos, Flyway intenta crear de nuevo lo que ya está.
- Incentivos y Notificaciones actualizan el esquema con Hibernate al arrancar (`ddl-auto=update`).
- Logística crea los índices al arrancar. Los UUID de `logistica.js` van en el formato que usa el servicio (`BinData` subtipo 3, `JAVA_LEGACY`).

Al arrancar, Incentivos agrega las otras misiones si todavía no están (se saltea «Primera donacion exitosa» porque ya existe por nombre). Logística agrega dos camiones disponibles, `AC456EF` y `AD789GH`, si todavía no están. Esos datos extra los carga el servicio, no hacen falta en el script.
