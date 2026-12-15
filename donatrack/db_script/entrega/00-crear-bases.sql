-- Paso previo, solo para mirar los scripts en un PostgreSQL local vacío.
-- Crea las cuatro bases en ESE servidor. No es el despliegue: ahí Autenticación
-- tiene su propio servidor, y las otras tres las crea db_script/init/01-crear-bases.sql.
-- No crea tablas ni datos. Eso está en los archivos siguientes de esta carpeta.
-- MongoDB no entra acá: la base logistica la arma logistica.js.
--
-- Ejecutar con psql conectado a postgres y un usuario con permiso CREATEDB.
\set ON_ERROR_STOP on
SELECT format('CREATE DATABASE %I', nombre)
FROM (VALUES ('donaciones_db'), ('autenticacion_db'), ('incentivos_db'), ('notificaciones_db')) AS bases(nombre)
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = nombre)
\gexec
