-- DonaTrack 768e965 | Migraciones Flyway V1 y V2.
-- Ejecutar con psql sobre una base de prueba vacia.
\set ON_ERROR_STOP on

BEGIN;
SET LOCAL search_path = public;

-- Fuente: V1__crear_esquema_autenticacion.sql
CREATE TABLE cuenta (
    id UUID PRIMARY KEY,
    version BIGINT NOT NULL,
    email VARCHAR(150) NOT NULL,
    nombre VARCHAR(100) NOT NULL,
    rol VARCHAR(255) NOT NULL CHECK (rol IN ('DONANTE', 'ENTIDAD_BENEFICIARIA', 'CHOFER', 'ADMINISTRADOR')),
    password_hash VARCHAR(60),
    UNIQUE (email, rol)
);

CREATE TABLE cuenta_donante (
    cuenta_id UUID PRIMARY KEY REFERENCES cuenta (id),
    tipo_donante VARCHAR(255) NOT NULL CHECK (tipo_donante IN ('HUMANA', 'JURIDICA')),
    donante_id UUID UNIQUE,
    google_sub VARCHAR(255) UNIQUE
);

CREATE TABLE cuenta_entidad_beneficiaria (
    cuenta_id UUID PRIMARY KEY REFERENCES cuenta (id),
    entidad_beneficiaria_id UUID UNIQUE,
    google_sub VARCHAR(255) UNIQUE
);

CREATE TABLE cuenta_chofer (
    cuenta_id UUID PRIMARY KEY REFERENCES cuenta (id),
    camion_id UUID
);

CREATE TABLE cuenta_administrador (
    cuenta_id UUID PRIMARY KEY REFERENCES cuenta (id)
);

-- Fuente: V2__activaciones.sql
-- Enlaces de activación (Entrega 6, requisito 20): las personas que cargó la
-- administración eligen su contraseña con un enlace que reciben por email.
-- Se guarda solo el hash SHA-256 del código.
CREATE TABLE activacion (
    id UUID PRIMARY KEY,
    cuenta_id UUID NOT NULL REFERENCES cuenta (id),
    codigo_hash VARCHAR(64) NOT NULL UNIQUE,
    creada_en TIMESTAMP(6) NOT NULL,
    vence_en TIMESTAMP(6) NOT NULL,
    usada_en TIMESTAMP(6)
);

CREATE INDEX idx_activacion_cuenta ON activacion (cuenta_id, creada_en);

-- Datos ficticios para la demostracion.
-- Contraseña ficticia para estas cuatro cuentas: DonaTrackDemo-2026!
INSERT INTO cuenta (id, version, email, nombre, rol, password_hash) VALUES
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb1', 0, 'donante.demo@example.test', 'Ada Prueba', 'DONANTE', '$2a$10$YR2cBtNSd2moGfREVLRHhuL3BT0bxuPzH/k74nkX8ml64iSUkFdUe'),
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb2', 0, 'entidad.demo@example.test', 'Comedor Demo', 'ENTIDAD_BENEFICIARIA', '$2a$10$YR2cBtNSd2moGfREVLRHhuL3BT0bxuPzH/k74nkX8ml64iSUkFdUe'),
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb3', 0, 'admin.demo@example.test', 'Administración Demo', 'ADMINISTRADOR', '$2a$10$YR2cBtNSd2moGfREVLRHhuL3BT0bxuPzH/k74nkX8ml64iSUkFdUe'),
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb4', 0, 'chofer.demo@example.test', 'Chofer Demo', 'CHOFER', '$2a$10$YR2cBtNSd2moGfREVLRHhuL3BT0bxuPzH/k74nkX8ml64iSUkFdUe');
INSERT INTO cuenta_donante (cuenta_id, tipo_donante, donante_id)
VALUES ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb1', 'HUMANA', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1');
INSERT INTO cuenta_entidad_beneficiaria (cuenta_id, entidad_beneficiaria_id)
VALUES ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb2', '33333333-3333-3333-3333-333333333333');
INSERT INTO cuenta_administrador (cuenta_id) VALUES ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb3');
INSERT INTO cuenta_chofer (cuenta_id, camion_id) VALUES ('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb4', '66666666-6666-6666-6666-666666666666');

COMMIT;
