const logistica = db.getSiblingDB("logistica");
const colecciones = ["camiones", "lotes", "rutas"];
const existentes = logistica.getCollectionNames();
for (const nombre of colecciones) {
    if (existentes.includes(nombre)) {
        throw new Error("Usar una base logistica de prueba vacía. Ya existe " + nombre);
    }
}
for (const nombre of colecciones) logistica.createCollection(nombre);

logistica.camiones.createIndex({ patente: 1 }, { unique: true });
logistica.lotes.createIndex({ tokenCorrelacion: 1 }, { unique: true });
logistica.rutas.createIndex({ camionId: 1 });
logistica.rutas.createIndex({ "paradas.entregas.id": 1 });
logistica.rutas.createIndex({ "paradas.entregas.estado": 1 });
logistica.rutas.createIndex({ "paradas.entregas.idDonacion": 1 });

// Spring Boot 3.4.5 usa JAVA_LEGACY cuando el servicio no configura otra representación.
// BSON subtipo 3, con cada mitad del UUID invertida respecto del orden canónico.
function uuidJavaLegacy(texto) {
    const bytes = Buffer.from(texto.replace(/-/g, ""), "hex");
    const java = Buffer.concat([Buffer.from(bytes.subarray(0, 8)).reverse(),
        Buffer.from(bytes.subarray(8, 16)).reverse()]);
    return BinData(3, java.toString("base64"));
}

const camion = uuidJavaLegacy("66666666-6666-6666-6666-666666666666");
const lote = uuidJavaLegacy("44444444-4444-4444-4444-444444444444");
const ruta = uuidJavaLegacy("55555555-5555-5555-5555-555555555555");
const parada = uuidJavaLegacy("77777777-7777-7777-7777-777777777777");
const entrega = uuidJavaLegacy("11111111-1111-1111-1111-111111111111");
const donacion = uuidJavaLegacy("22222222-2222-2222-2222-222222222222");
const entidad = uuidJavaLegacy("33333333-3333-3333-3333-333333333333");
const ahora = new Date();
const direccion = { calle: "Av. Medrano", numero: 951, codigoPostal: "C1179",
    localidad: "CABA", provincia: "Buenos Aires" };

logistica.camiones.insertOne({
    _id: camion, patente: "AB123CD", capacidadVolumenM3: 15, alturaM: 2.8,
    capacidadCargaKg: 4000, estado: "EN_RUTA"
});
logistica.lotes.insertOne({
    _id: lote, camionIds: [camion], estado: "COMPLETADO", tokenCorrelacion: "demo-bds-lote-01",
    fechaEnvio: ahora, fechaRespuesta: ahora,
    donaciones: [{ idDonacion: donacion, idEntidadBeneficiaria: entidad,
        direccionEntrega: direccion, nombreEntidad: "Comedor Demo", resumen: "4,5 kg de arroz" }]
});
logistica.rutas.insertOne({
    _id: ruta, loteId: lote, camionId: camion, estado: "INICIADA", fechaInicio: ahora,
    paradas: [{ id: parada, orden: 1, direccion, idEntidadBeneficiaria: entidad,
        nombreEntidad: "Comedor Demo", entregas: [{
            id: entrega, idDonacion: donacion, resumen: "4,5 kg de arroz",
            estado: "EN_TRASLADO", fotosComprobante: [],
            historial: [{ estado: "EN_TRASLADO", observacion: "Inicio de ruta de demostración", fechaHora: ahora }]
        }] }]
});
for (const nombre of colecciones) {
    if (logistica[nombre].countDocuments({}) !== 1) throw new Error("Carga incompleta en " + nombre);
}
print("Datos de prueba cargados en camiones, lotes y rutas.");
