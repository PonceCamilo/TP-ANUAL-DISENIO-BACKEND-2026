-- DonaTrack 768e965 | Migraciones SQL V1, V2 y V4 a V10; V3 Java solo normaliza registros previos.
-- Ejecutar con psql sobre una base de prueba vacia.
\set ON_ERROR_STOP on

BEGIN;
SET LOCAL search_path = public;

-- Fuente: V1__esquema_entrega_5.sql
-- Esquema de la Entrega 5, tal como lo generaba Hibernate (ddl-auto=update) a
-- partir de las entidades de esa entrega. Es la línea de base: una base que ya
-- tiene estas tablas (creada antes de usar migraciones) se marca en la versión 1
-- sin ejecutar este script (spring.flyway.baseline-on-migrate), y una base vacía
-- arranca desde acá. Los cambios posteriores van en V2 y siguientes.

-- Tablas
create table bien (cantidad integer, es_nuevo boolean, fecha_vencimiento date, donacion_id uuid, id uuid not null, tipo_bien varchar(31) not null, descripcion varchar(255), foto varchar(255), subcategoria_tipo varchar(255), subcategoria_tipo_normalizado varchar(255), unidad varchar(255), primary key (id));
create table cambio_estado (fecha_hora timestamp(6) not null, donacion_id uuid, id uuid not null, justificacion varchar(1000), estado varchar(255) not null, estado_previo varchar(255), nombre_transicion varchar(255), primary key (id));
create table campania (fecha_fin date, fecha_inicio date, entidad_id uuid, id_campania uuid not null, descripcion_general varchar(1000), primary key (id_campania));
create table donacion (fecha_asignacion date, fecha_donacion timestamp(6), id uuid not null, id_donante uuid, id_entidad_beneficiaria uuid, descripcion varchar(1000), estado varchar(255) not null, id_seguimiento_logistica varchar(255), proveedor_logistica varchar(255), subcategoria_tipo varchar(255), subcategoria_tipo_normalizado varchar(255), primary key (id));
create table entidad_beneficiaria (direccion_numero integer, id uuid not null, direccion_calle varchar(255), direccion_codigo_postal varchar(255), localidad_nombre varchar(255), provincia_nombre varchar(255), razon_social varchar(255), primary key (id));
create table entidad_recepcion_diaria (fecha date not null, cantidad bigint not null, entidad_id uuid not null, primary key (fecha, entidad_id));
create table medio_de_contacto (entidad_id uuid, id uuid not null, persona_donante_id uuid, representante_id uuid, tipo_medio varchar(31) not null, valor varchar(255), primary key (id));
create table necesidad (cantidad_objetivo integer, cantidad_recibida integer, fecha_registro date, campania_id uuid, id uuid not null, descripcion varchar(1000), nombre varchar(255), primary key (id));
create table necesidad_extraordinaria (id uuid not null, primary key (id));
create table necesidad_recurrente (fecha_inicio_periodo date, id uuid not null, periodo varchar(255) check (periodo in ('SEMANAL','MENSUAL','CUATRIMESTRAL','ANUAL')), primary key (id));
create table persona_donante (direccion_numero integer, ultima_interaccion timestamp(6), id uuid not null, medio_predeterminado_id uuid unique, direccion_calle varchar(255), direccion_codigo_postal varchar(255), email varchar(255) unique, estado varchar(255) not null, localidad_nombre varchar(255), numero_documento varchar(255), provincia_nombre varchar(255), tipo_documento varchar(255), primary key (id));
create table persona_humana (fecha_nacimiento date, id uuid not null, apellido varchar(255), genero varchar(255) check (genero in ('MASCULINO','FEMENINO','NO_BINARIO','OTRO','PREFIERO_NO_DECIR')), nombre varchar(255), primary key (id));
create table persona_juridica (id uuid not null, razon_social varchar(255), rubro varchar(255), tipo varchar(255) check (tipo in ('GUBERNAMENTAL','ONG','EMPRESA','INSTITUCION')), primary key (id));
create table ranking_coincidencia (posicion integer not null, puntaje float(53), id_donacion uuid not null, id_entidad uuid, primary key (posicion, id_donacion));
create table ranking_precalculado (fecha_calculo timestamp(6), id_donacion uuid not null, primary key (id_donacion));
create table ranking_semantico (posicion integer not null, puntaje float(53), id_donacion uuid not null, id_entidad uuid, primary key (posicion, id_donacion));
create table ranking_subatendidos (posicion integer not null, puntaje float(53), id_donacion uuid not null, id_entidad uuid, primary key (posicion, id_donacion));
create table representante (entidad_id uuid, id uuid not null, persona_juridica_id uuid, apellido varchar(255), email varchar(255), nombre varchar(255), primary key (id));

-- Índices
create index idx_bien_donacion on bien (donacion_id);
create index idx_cambio_estado_donacion on cambio_estado (donacion_id);
create index idx_campania_entidad on campania (entidad_id);
create index idx_donacion_estado on donacion (estado);
create index idx_donacion_donante_estado on donacion (id_donante, estado);
create index idx_donacion_entidad_fecha on donacion (id_entidad_beneficiaria, fecha_asignacion);
create index idx_donacion_subcategoria on donacion (subcategoria_tipo_normalizado);
create index idx_donacion_fecha on donacion (fecha_donacion desc, id);
create index idx_recepcion_fecha on entidad_recepcion_diaria (fecha);
create index idx_contacto_persona on medio_de_contacto (persona_donante_id);
create index idx_contacto_representante on medio_de_contacto (representante_id);
create index idx_contacto_entidad on medio_de_contacto (entidad_id);
create index idx_necesidad_campania on necesidad (campania_id);
create index idx_persona_estado on persona_donante (estado);
create index idx_persona_ultima_interaccion on persona_donante (ultima_interaccion);
create index idx_representante_juridica on representante (persona_juridica_id);
create index idx_representante_entidad on representante (entidad_id);

-- Claves foráneas
alter table if exists bien add constraint FKn6ypidmb0tmc9387l1oyk900h foreign key (donacion_id) references donacion;
alter table if exists cambio_estado add constraint FK9i5deuffvbmdlh35byrnn5lbx foreign key (donacion_id) references donacion;
alter table if exists campania add constraint FKa5ftm5h64lifce2if1a6dj1c9 foreign key (entidad_id) references entidad_beneficiaria;
alter table if exists medio_de_contacto add constraint FKm0j7lmw7218xwcxcg7htgkxpc foreign key (entidad_id) references entidad_beneficiaria;
alter table if exists medio_de_contacto add constraint FKsr6qhq65ienmid250dph7ae3v foreign key (representante_id) references representante;
alter table if exists medio_de_contacto add constraint FK6cuvll0ko2m367r3toinbor2r foreign key (persona_donante_id) references persona_donante;
alter table if exists necesidad add constraint FKb3fvhhr6seibh978241s2s6yc foreign key (campania_id) references campania;
alter table if exists necesidad_extraordinaria add constraint FKl6137oj08cj6uii9gmih66tlh foreign key (id) references necesidad;
alter table if exists necesidad_recurrente add constraint FKl9phr1tc67j6w29ckfj5x23xk foreign key (id) references necesidad;
alter table if exists persona_donante add constraint FKsnd9jj5r5hdpgguhm6r48o161 foreign key (medio_predeterminado_id) references medio_de_contacto;
alter table if exists persona_humana add constraint FKla1ee73tk6g3h0tcltmwq233i foreign key (id) references persona_donante;
alter table if exists persona_juridica add constraint FKthxnu8b5tqp8ycvtc9tfbju3 foreign key (id) references persona_donante;
alter table if exists ranking_coincidencia add constraint FK1hx80kbbjjbxidcbukid74k10 foreign key (id_donacion) references ranking_precalculado;
alter table if exists ranking_semantico add constraint FK9pfbmkn714ygppvj1sb8hlbdm foreign key (id_donacion) references ranking_precalculado;
alter table if exists ranking_subatendidos add constraint FKgbwpjdw5hfgl3l6ptri6pgtun foreign key (id_donacion) references ranking_precalculado;
alter table if exists representante add constraint FK6kjd29slh9xve63d830acevor foreign key (entidad_id) references entidad_beneficiaria;
alter table if exists representante add constraint FKtgoahk57sy6w4cpiteco37uyq foreign key (persona_juridica_id) references persona_juridica;

-- Fuente: V2__mejoras_de_la_entrega_5.sql
-- Cambios de esquema de la revisión posterior a la Entrega 5, en el orden en que
-- se hicieron. Lo que crea o agrega usa IF NOT EXISTS y lo que borra IF EXISTS:
-- el script se puede aplicar también sobre una base que ya había actualizado
-- Hibernate con ddl-auto=update. Corre igual en PostgreSQL y en H2 (tests).

-- ── Bloqueo optimista: versión en las raíces de agregado ──────────────────
alter table donacion add column if not exists version bigint default 0 not null;
alter table entidad_beneficiaria add column if not exists version bigint default 0 not null;
alter table persona_donante add column if not exists version bigint default 0 not null;

-- ── Aviso de inactividad único: fecha del último aviso ────────────────────
alter table persona_donante add column if not exists ultimo_aviso_inactividad timestamp(6);

-- ── Contacto predeterminado como marca dentro de la lista de contactos ────
-- Antes la persona apuntaba a su medio predeterminado (medio_predeterminado_id),
-- que podía no estar en su lista. Ahora el medio se marca y pertenece a la lista.
alter table medio_de_contacto add column if not exists predeterminado boolean default false not null;

update medio_de_contacto
   set predeterminado = true,
       persona_donante_id = (select p.id from persona_donante p
                              where p.medio_predeterminado_id = medio_de_contacto.id)
 where id in (select p.medio_predeterminado_id from persona_donante p
               where p.medio_predeterminado_id is not null);

-- La clave foránea y la unicidad de la columna se van con ella.
alter table persona_donante drop column if exists medio_predeterminado_id;

-- ── Subcategoría de las necesidades ───────────────────────────────────────
-- Las necesidades cargadas antes quedan sin subcategoría: el matching las sigue
-- comparando por nombre y descripción.
alter table necesidad add column if not exists subcategoria_tipo varchar(255);
alter table necesidad add column if not exists subcategoria_tipo_normalizado varchar(255);

-- ── Rankings precalculados: una tabla de puestos para todos los algoritmos ─
create table if not exists ranking_puesto (
    posicion integer not null,
    puntaje float(53),
    id_donacion uuid not null references ranking_precalculado (id_donacion),
    id_entidad uuid,
    algoritmo varchar(255) not null
);
create index if not exists idx_ranking_puesto_donacion on ranking_puesto (id_donacion);

-- La bandeja vigente no se pierde: cada tabla vieja era el ranking de un
-- algoritmo, con la misma posición desde cero. Las coincidencias eran un dato
-- derivado de los otros dos y ya no se guardan.
insert into ranking_puesto (id_donacion, algoritmo, posicion, id_entidad, puntaje)
select r.id_donacion, 'COMPATIBILIDAD_SEMANTICA', r.posicion, r.id_entidad, r.puntaje
  from ranking_semantico r
 where not exists (select 1 from ranking_puesto p
                    where p.id_donacion = r.id_donacion and p.algoritmo = 'COMPATIBILIDAD_SEMANTICA');

insert into ranking_puesto (id_donacion, algoritmo, posicion, id_entidad, puntaje)
select r.id_donacion, 'PRIORIDAD_SUBATENDIDOS', r.posicion, r.id_entidad, r.puntaje
  from ranking_subatendidos r
 where not exists (select 1 from ranking_puesto p
                    where p.id_donacion = r.id_donacion and p.algoritmo = 'PRIORIDAD_SUBATENDIDOS');

drop table if exists ranking_coincidencia;
drop table if exists ranking_semantico;
drop table if exists ranking_subatendidos;

-- ── Bandeja de salida (outbox) de avisos a otros servicios ────────────────
create table if not exists mensaje_saliente (
    intentos integer not null,
    creado timestamp(6) not null,
    enviado timestamp(6),
    proximo_intento timestamp(6) not null,
    id uuid not null,
    estado varchar(20) not null check (estado in ('PENDIENTE','ENVIADO','FALLIDO')),
    destino varchar(60) not null,
    ultimo_error varchar(1000),
    payload varchar(10000) not null,
    primary key (id)
);
create index if not exists idx_mensaje_saliente_listos on mensaje_saliente (estado, proximo_intento);

-- ── Proveedor de logística como enumerado ─────────────────────────────────
-- Hibernate lee el nombre exacto del enumerado: se normaliza antes de exigirlo.
update donacion set proveedor_logistica = upper(trim(proveedor_logistica))
 where proveedor_logistica is not null;
alter table donacion add constraint ck_donacion_proveedor_logistica
    check (proveedor_logistica in ('DONATRACK','EXTERNA'));

-- ── Baja lógica de donaciones ─────────────────────────────────────────────
alter table donacion add column if not exists fecha_baja timestamp(6);

-- Fuente: V4__bloqueo_de_tareas.sql
-- Bloqueo de tareas programadas (ShedLock): una fila por tarea con hasta cuándo
-- la tiene tomada una instancia. La que no consigue la fila no corre la tarea.
create table if not exists shedlock (
    name varchar(64) not null,
    lock_until timestamp(3) not null,
    locked_at timestamp(3) not null,
    locked_by varchar(255) not null,
    primary key (name)
);

-- Fuente: V5__datos_para_la_interfaz.sql
-- Entrega 6: datos que necesita la interfaz de usuario (landing, mapa y fotos).
-- Corre igual en PostgreSQL y en H2 (MigracionesTest la aplica sobre H2).

-- Coordenadas de la dirección, para el mapa de donaciones entregadas
-- (requisito 2). Son opcionales: las direcciones cargadas antes no las tienen.
-- La dirección es un objeto embebido de entidades y donantes, por eso las
-- columnas van en las dos tablas.
alter table entidad_beneficiaria add column if not exists direccion_latitud float(53);
alter table entidad_beneficiaria add column if not exists direccion_longitud float(53);
alter table persona_donante add column if not exists direccion_latitud float(53);
alter table persona_donante add column if not exists direccion_longitud float(53);

-- Fecha de entrega, desnormalizada desde el historial: la landing muestra las
-- donaciones entregadas en el último mes (requisito 1) y buscarlas por el
-- historial obligaría a unir cambio_estado en cada consulta. Se completa para
-- las que ya estaban entregadas con la fecha de ese cambio de estado.
alter table donacion add column if not exists fecha_entrega timestamp(6);
update donacion
   set fecha_entrega = (select max(c.fecha_hora) from cambio_estado c
                         where c.donacion_id = donacion.id and c.estado = 'ENTREGADA')
 where estado = 'ENTREGADA' and fecha_entrega is null;
create index if not exists idx_donacion_entrega on donacion (fecha_entrega desc);

-- Las fotos de los bienes son URLs: 255 caracteres no alcanzan para una URL larga.
alter table bien alter column foto set data type varchar(2048);

-- Fotos que la entidad cargó al confirmar la recepción (requisito 12). Las
-- informa logística en el aviso de entrega exitosa; la landing las muestra.
create table if not exists donacion_foto_entrega (
    donacion_id uuid not null references donacion (id),
    posicion integer not null,
    url varchar(2048) not null,
    primary key (donacion_id, posicion)
);

-- Fuente: V6__unidad_y_ruta.sql
-- Entrega 6, correcciones de la prueba completa.
-- La necesidad dice en qué se mide su cantidad (kg, unidades, litros...).
alter table necesidad add column unidad varchar(30);
-- La donación guarda la ruta de logística que la lleva, para enlazar el mapa.
alter table donacion add column id_ruta_logistica uuid;

-- Fuente: V7__traza_de_los_avisos.sql
-- Entrega 7, observabilidad.
-- Cada aviso de la bandeja de salida guarda la traza del pedido que lo originó
-- (traceparent de W3C: 00-<traceId>-<spanId>-<marcas>, 55 caracteres). Así el
-- envío, que sale después y en otro hilo, sigue la misma traza en Zipkin. Los
-- avisos anteriores quedan sin traza y se envían igual.
alter table mensaje_saliente add column traceparent varchar(55);

-- Fuente: V8__cantidades_con_decimales.sql
-- Entrega 7: cantidades con decimales.
-- Los kilos y los litros se pueden fraccionar (4,5 kg de harina; 12,5 litros de leche), con hasta 2 decimales.
-- Lo que se mide en unidades sigue siendo entero, pero esa regla la controla el back (BienRequestDTO,
-- NecesidadRequestDTO y Donacion.dividir), porque la unidad es texto y la base no la conoce.
--
-- numeric(12,2): hasta 10 dígitos enteros y 2 decimales, lo mismo que valida @Digits en los DTO.
-- Los valores que ya están se convierten sin pérdida (30 pasa a 30.00).
-- entidad_recepcion_diaria.cantidad no cambia: cuenta donaciones recibidas por día, no kilos.
alter table bien alter column cantidad type numeric(12, 2);
alter table necesidad alter column cantidad_objetivo type numeric(12, 2);
alter table necesidad alter column cantidad_recibida type numeric(12, 2);

-- Fuente: V9__motivo_de_baja.sql
-- Entrega 7: dar de baja una donación pide un motivo, y queda guardado con ella.
-- Las bajas anteriores quedan sin motivo (null): se hicieron cuando no se pedía.
alter table donacion add column motivo_baja varchar(500);

-- Fuente: V10__catalogo_de_subcategorias.sql
-- Catálogo de subcategorías: las que se ofrecen para elegir al donar o al cargar una
-- necesidad, cada una con su categoría.
--
-- Arranca con las del formulario. Cuando una persona donante o una entidad elige
-- "Otro" dentro de una categoría y escribe la subcategoría, queda acá como PROPUESTA:
-- no se ofrece hasta que la administración la apruebe (APROBADA) o la unifique con
-- una existente (UNIFICADA, con el nombre de esa en reemplazo). La administración
-- también puede borrarla (BORRADA). Solo las APROBADAS se ofrecen; ninguna se elimina,
-- así las donaciones que la usan conservan su categoría. Se compara normalizada (sin
-- acentos ni mayúsculas): nombre_normalizado es único.
create table subcategoria_catalogo (
    id bigint generated by default as identity,
    nombre varchar(255) not null,
    nombre_normalizado varchar(255) not null,
    categoria varchar(30) not null check (categoria in ('ALIMENTOS','BEBIDAS','MEDICAMENTOS','ROPA',
        'UTILES_ESCOLARES','HIGIENE','JUGUETES','MUEBLES','OTROS')),
    estado varchar(20) not null check (estado in ('APROBADA','PROPUESTA','BORRADA','UNIFICADA')),
    reemplazo varchar(255),
    creada timestamp(6) not null,
    primary key (id),
    constraint uk_subcategoria_catalogo_nombre unique (nombre_normalizado)
);

insert into subcategoria_catalogo (nombre, nombre_normalizado, categoria, estado, creada) values
    ('Arroz', 'arroz', 'ALIMENTOS', 'APROBADA', localtimestamp),
    ('Harina', 'harina', 'ALIMENTOS', 'APROBADA', localtimestamp),
    ('Huevos', 'huevos', 'ALIMENTOS', 'APROBADA', localtimestamp),
    ('Polenta', 'polenta', 'ALIMENTOS', 'APROBADA', localtimestamp),
    ('Carne', 'carne', 'ALIMENTOS', 'APROBADA', localtimestamp),
    ('Leches', 'leches', 'BEBIDAS', 'APROBADA', localtimestamp),
    ('Aguas', 'aguas', 'BEBIDAS', 'APROBADA', localtimestamp),
    ('Gaseosas', 'gaseosas', 'BEBIDAS', 'APROBADA', localtimestamp),
    ('Jugos', 'jugos', 'BEBIDAS', 'APROBADA', localtimestamp),
    ('Analgésicos', 'analgesicos', 'MEDICAMENTOS', 'APROBADA', localtimestamp),
    ('Antiinflamatorios', 'antiinflamatorios', 'MEDICAMENTOS', 'APROBADA', localtimestamp),
    ('Antihistamínicos', 'antihistaminicos', 'MEDICAMENTOS', 'APROBADA', localtimestamp),
    ('Antisépticos', 'antisepticos', 'MEDICAMENTOS', 'APROBADA', localtimestamp),
    ('Remeras', 'remeras', 'ROPA', 'APROBADA', localtimestamp),
    ('Camperas', 'camperas', 'ROPA', 'APROBADA', localtimestamp),
    ('Buzos', 'buzos', 'ROPA', 'APROBADA', localtimestamp),
    ('Zapatillas', 'zapatillas', 'ROPA', 'APROBADA', localtimestamp),
    ('Zapatos', 'zapatos', 'ROPA', 'APROBADA', localtimestamp),
    ('Mochila', 'mochila', 'UTILES_ESCOLARES', 'APROBADA', localtimestamp),
    ('Lápices', 'lapices', 'UTILES_ESCOLARES', 'APROBADA', localtimestamp),
    ('Biromes', 'biromes', 'UTILES_ESCOLARES', 'APROBADA', localtimestamp),
    ('Cartulinas', 'cartulinas', 'UTILES_ESCOLARES', 'APROBADA', localtimestamp),
    ('Shampoo', 'shampoo', 'HIGIENE', 'APROBADA', localtimestamp),
    ('Acondicionador', 'acondicionador', 'HIGIENE', 'APROBADA', localtimestamp),
    ('Cremas', 'cremas', 'HIGIENE', 'APROBADA', localtimestamp),
    ('Jabones', 'jabones', 'HIGIENE', 'APROBADA', localtimestamp),
    ('Muñecos', 'munecos', 'JUGUETES', 'APROBADA', localtimestamp),
    ('Pelotas', 'pelotas', 'JUGUETES', 'APROBADA', localtimestamp),
    ('Rompecabezas', 'rompecabezas', 'JUGUETES', 'APROBADA', localtimestamp),
    ('Juegos de mesa', 'juegos de mesa', 'JUGUETES', 'APROBADA', localtimestamp),
    ('Bloques de construcción', 'bloques de construccion', 'JUGUETES', 'APROBADA', localtimestamp),
    ('Sillas', 'sillas', 'MUEBLES', 'APROBADA', localtimestamp),
    ('Mesas', 'mesas', 'MUEBLES', 'APROBADA', localtimestamp),
    ('Camas', 'camas', 'MUEBLES', 'APROBADA', localtimestamp),
    ('Armarios', 'armarios', 'MUEBLES', 'APROBADA', localtimestamp),
    ('Cajoneras', 'cajoneras', 'MUEBLES', 'APROBADA', localtimestamp),
    ('Bibliotecas', 'bibliotecas', 'MUEBLES', 'APROBADA', localtimestamp);

-- Datos ficticios para la demostracion.
INSERT INTO persona_donante (id, version, email, tipo_documento, numero_documento, estado, ultima_interaccion)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1', 0, 'donante.demo@example.test', 'DNI', '30123456', 'ACTIVO', CURRENT_TIMESTAMP);
INSERT INTO persona_humana (id, nombre, apellido, fecha_nacimiento, genero)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1', 'Ada', 'Prueba', DATE '1994-05-15', 'PREFIERO_NO_DECIR');
INSERT INTO medio_de_contacto (id, tipo_medio, valor, predeterminado, persona_donante_id)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2', 'EMAIL', 'donante.demo@example.test', true, 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1');
INSERT INTO entidad_beneficiaria (id, version, razon_social, direccion_calle, direccion_numero,
    direccion_codigo_postal, localidad_nombre, provincia_nombre, direccion_latitud, direccion_longitud)
VALUES ('33333333-3333-3333-3333-333333333333', 0, 'Comedor Demo', 'Av. Medrano', 951, 'C1179', 'CABA', 'Buenos Aires', -34.5984, -58.4202);
INSERT INTO medio_de_contacto (id, tipo_medio, valor, predeterminado, entidad_id)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa3', 'EMAIL', 'entidad.demo@example.test', true, '33333333-3333-3333-3333-333333333333');
INSERT INTO campania (id_campania, fecha_inicio, fecha_fin, descripcion_general, entidad_id)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa4', CURRENT_DATE, CURRENT_DATE + 30, 'Campaña ficticia de alimentos', '33333333-3333-3333-3333-333333333333');
INSERT INTO necesidad (id, nombre, descripcion, subcategoria_tipo, subcategoria_tipo_normalizado,
    fecha_registro, cantidad_objetivo, cantidad_recibida, unidad, campania_id)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa5', 'Arroz', 'Ejemplo de necesidad', 'Arroz', 'arroz',
    CURRENT_DATE, 20, 0, 'kg', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa4');
INSERT INTO necesidad_extraordinaria (id) VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa5');
-- id_seguimiento_logistica es el id de la entrega (1111...). id_ruta_logistica es el id de la ruta (5555...).
INSERT INTO donacion (id, version, estado, descripcion, fecha_donacion, fecha_asignacion, subcategoria_tipo,
    subcategoria_tipo_normalizado, id_donante, id_entidad_beneficiaria, proveedor_logistica,
    id_seguimiento_logistica, id_ruta_logistica)
VALUES ('22222222-2222-2222-2222-222222222222', 0, 'EN_TRASLADO', 'Bolsa de arroz de demostración', CURRENT_TIMESTAMP, CURRENT_DATE,
    'Arroz', 'arroz', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1', '33333333-3333-3333-3333-333333333333', 'DONATRACK', '11111111-1111-1111-1111-111111111111', '55555555-5555-5555-5555-555555555555');
INSERT INTO bien (id, tipo_bien, descripcion, cantidad, unidad, subcategoria_tipo,
    subcategoria_tipo_normalizado, fecha_vencimiento, donacion_id)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa6', 'PERECIBLE', 'Arroz', 4.5, 'kg', 'Arroz', 'arroz',
    CURRENT_DATE + 365, '22222222-2222-2222-2222-222222222222');
INSERT INTO cambio_estado (id, estado_previo, estado, fecha_hora, donacion_id)
VALUES ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa7', 'LISTA_PARA_ENTREGAR', 'EN_TRASLADO', CURRENT_TIMESTAMP, '22222222-2222-2222-2222-222222222222');
INSERT INTO entidad_recepcion_diaria (entidad_id, fecha, cantidad) VALUES ('33333333-3333-3333-3333-333333333333', CURRENT_DATE, 1);

COMMIT;
