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
