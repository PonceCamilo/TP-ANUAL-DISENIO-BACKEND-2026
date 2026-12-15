-- DonaTrack 768e965 | DDL PostgreSQL generado con Hibernate 6.6.13 a partir del modelo JPA.
-- Ejecutar con psql sobre una base de prueba vacia.
\set ON_ERROR_STOP on

BEGIN;
SET LOCAL search_path = public;

create table notificacion (id uuid not null, destinatario varchar(255) not null, estado varchar(255) not null check (estado in ('PENDIENTE','ENVIADA','FALLIDA')), evento varchar(100), fecha_creacion timestamp(6), fecha_envio timestamp(6), leida boolean default false not null, medio varchar(255) not null, mensaje varchar(2000), motivo_fallo varchar(500), primary key (id));
create index idx_notificacion_estado on notificacion (estado);
create index idx_notificacion_destinatario on notificacion (destinatario);
create index idx_notificacion_fecha_creacion on notificacion (fecha_creacion);

-- Datos ficticios para la demostracion.
INSERT INTO notificacion (id, destinatario, mensaje, medio, estado, leida, fecha_creacion, fecha_envio)
VALUES ('cccccccc-cccc-4ccc-8ccc-ccccccccccc1', 'donante.demo@example.test',
    'Aviso ficticio: la donación de arroz está en traslado.', 'EMAIL', 'ENVIADA', false,
    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

COMMIT;
