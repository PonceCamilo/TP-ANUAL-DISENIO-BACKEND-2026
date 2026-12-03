-- Entrega 7: dar de baja una donación pide un motivo, y queda guardado con ella.
-- Las bajas anteriores quedan sin motivo (null): se hicieron cuando no se pedía.
alter table donacion add column motivo_baja varchar(500);
