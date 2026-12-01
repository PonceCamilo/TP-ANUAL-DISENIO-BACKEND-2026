-- Entrega 7, observabilidad.
-- Cada aviso de la bandeja de salida guarda la traza del pedido que lo originó
-- (traceparent de W3C: 00-<traceId>-<spanId>-<marcas>, 55 caracteres). Así el
-- envío, que sale después y en otro hilo, sigue la misma traza en Zipkin. Los
-- avisos anteriores quedan sin traza y se envían igual.
alter table mensaje_saliente add column traceparent varchar(55);
