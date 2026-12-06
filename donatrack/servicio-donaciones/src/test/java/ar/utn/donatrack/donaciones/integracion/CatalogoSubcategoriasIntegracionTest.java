package ar.utn.donatrack.donaciones.integracion;

import ar.utn.donatrack.donaciones.clientes.BrokerLogisticaClient;
import ar.utn.donatrack.donaciones.clientes.IncentivosClient;
import ar.utn.donatrack.donaciones.clientes.NotificacionClient;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import ar.utn.donatrack.donaciones.seguridad.SeguridadDePrueba;
import ar.utn.donatrack.donaciones.seguridad.TokensDePrueba;
import ar.utn.donatrack.donaciones.util.FechaHoraArgentina;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * El catálogo de subcategorías por la API y contra la base (H2). Lo que escribe la
 * administración con "Otro" se agrega a la lista; lo que escribe una persona donante o una
 * entidad queda propuesto hasta que la administración lo apruebe o lo unifique con una
 * existente (y desde ahí se reemplaza solo). Una que ya es de otra categoría se rechaza, y
 * la administración ve cuántas donaciones usan cada una y borra las que sobran.
 *
 * Los pedidos sin .with(...) van como administración (SeguridadDePrueba). Usa
 * subcategorías inventadas para cada test: la base es la misma para todo el contexto.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:catalogo_subcategorias;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@AutoConfigureMockMvc
@Import(SeguridadDePrueba.class)
@DisplayName("Integración: catálogo de subcategorías")
class CatalogoSubcategoriasIntegracionTest {

    private static final String VENCE = "2099-12-31";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @MockitoBean private NotificacionClient notificacionClient;
    @MockitoBean private IncentivosClient incentivosClient;
    @MockitoBean private BrokerLogisticaClient brokerLogisticaClient;

    @AfterEach
    void olvidarElCatalogo() {
        // Lo que se agregó queda en Categoria (estático): que no llegue a otros tests.
        Categoria.conocer(Map.of());
    }

    private MvcResult pedir(RequestBuilder pedido) throws Exception {
        return mvc.perform(pedido).andReturn();
    }

    private JsonNode leer(MvcResult resultado) throws Exception {
        String cuerpo = resultado.getResponse().getContentAsString();
        return cuerpo.isBlank() ? null : json.readTree(cuerpo);
    }

    private UUID crearDonante() throws Exception {
        String cuerpo = """
                {"tipo":"HUMANA","tipoDocumento":"DNI","numeroDocumento":"30111222","email":"%s",
                 "nombre":"Ana","apellido":"Pérez","fechaNacimiento":"1990-05-10","genero":"FEMENINO",
                 "direccion":{"calle":"Medrano","numero":951,"codigoPostal":"1179",
                              "localidad":{"nombre":"CABA","provincia":{"nombre":"Buenos Aires"}}},
                 "medioContactoPredeterminado":{"tipo":"EMAIL","valor":"%s"}}
                """.formatted("ana" + UUID.randomUUID() + "@mail.com", "ana@mail.com");
        return UUID.fromString(leer(pedir(post("/donantes").contentType(MediaType.APPLICATION_JSON).content(cuerpo)))
                .get("id").asText());
    }

    /** Una bebida de un litro donada por la propia persona donante (con su token, no como administración). */
    private MvcResult donarComoDonante(UUID idDonante, String subcategoria) throws Exception {
        String cuerpo = """
                {"idDonante":"%s","descripcion":"Colecta",
                 "bienes":[{"subcategoria":"%s","categoria":"BEBIDAS","cantidad":1,"unidad":"litros",
                            "fechaVencimiento":"%s"}]}
                """.formatted(idDonante, subcategoria, VENCE);
        return pedir(post("/donaciones").with(TokensDePrueba.donante(idDonante, "ana@mail.com"))
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private JsonNode propuesta(String nombre) throws Exception {
        for (JsonNode subcategoria : leer(pedir(get("/subcategorias/propuestas")))) {
            if (nombre.equals(subcategoria.get("nombre").asText())) {
                return subcategoria;
            }
        }
        return null;
    }

    private JsonNode donacion(String id) throws Exception {
        return leer(pedir(get("/donaciones/{id}", id)));
    }

    /** Una bebida de un litro con la categoría elegida (o sin ella, si es null). */
    private MvcResult donarBebida(UUID idDonante, String subcategoria, String categoria) throws Exception {
        String conCategoria = categoria == null ? "" : ",\"categoria\":\"" + categoria + "\"";
        String cuerpo = """
                {"idDonante":"%s","descripcion":"Colecta",
                 "bienes":[{"subcategoria":"%s","cantidad":1,"unidad":"litros","fechaVencimiento":"%s"%s}]}
                """.formatted(idDonante, subcategoria, VENCE, conCategoria);
        return pedir(post("/donaciones").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private List<String> opcionesDe(String codigo) throws Exception {
        JsonNode categorias = leer(pedir(get("/publico/categorias").with(anonymous())));
        List<String> opciones = new ArrayList<>();
        for (JsonNode categoria : categorias) {
            if (codigo.equals(categoria.get("codigo").asText())) {
                categoria.get("opciones").forEach(o -> opciones.add(o.asText()));
            }
        }
        return opciones;
    }

    private JsonNode delCatalogo(String nombre) throws Exception {
        for (JsonNode subcategoria : leer(pedir(get("/subcategorias")))) {
            if (nombre.equals(subcategoria.get("nombre").asText())) {
                return subcategoria;
            }
        }
        return null;
    }

    @Test
    @DisplayName("la administración elige Bebidas y escribe una subcategoría nueva: se agrega directo a la lista")
    void otroLaAgrega() throws Exception {
        UUID donante = crearDonante();

        MvcResult donacion = donarBebida(donante, "Agua tónica", "BEBIDAS");

        assertThat(donacion.getResponse().getStatus()).isEqualTo(201);
        assertThat(leer(donacion).get(0).get("categoria").asText()).isEqualTo("BEBIDAS");
        assertThat(opcionesDe("BEBIDAS")).contains("Agua tónica");
        assertThat(Categoria.de("agua tonica")).isEqualTo(Categoria.BEBIDAS);

        // La segunda vez ya no hace falta indicar la categoría: se conoce.
        assertThat(donarBebida(donante, "AGUA TÓNICA", null).getResponse().getStatus()).isEqualTo(201);
        assertThat(opcionesDe("BEBIDAS")).as("no se repite").containsOnlyOnce("Agua tónica");
        assertThat(delCatalogo("Agua tónica").get("donaciones").asLong()).isEqualTo(2);
    }

    @Test
    @DisplayName("una subcategoría que ya es de otra categoría se rechaza y dice dónde está")
    void deOtraCategoria() throws Exception {
        UUID donante = crearDonante();
        String cuerpo = """
                {"idDonante":"%s","descripcion":"Colecta",
                 "bienes":[{"subcategoria":"Leche","categoria":"ALIMENTOS","cantidad":1,"unidad":"kg",
                            "fechaVencimiento":"%s"}]}
                """.formatted(donante, VENCE);

        MvcResult respuesta = pedir(post("/donaciones").contentType(MediaType.APPLICATION_JSON).content(cuerpo));

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(400);
        assertThat(leer(respuesta).get("message").asText()).contains("Bebidas y líquidos");
        assertThat(opcionesDe("ALIMENTOS")).doesNotContain("Leche");
    }

    @Test
    @DisplayName("la administración corrige la donación a la subcategoría buena y borra la repetida")
    void corregirYBorrar() throws Exception {
        UUID donante = crearDonante();
        UUID idDonacion = UUID.fromString(leer(donarBebida(donante, "Soda de sifón", "BEBIDAS")).get(0).get("id").asText());
        donarBebida(donante, "Sodas", "BEBIDAS");
        JsonNode repetida = delCatalogo("Soda de sifón");
        assertThat(repetida.get("donaciones").asLong()).isEqualTo(1);

        String correccion = """
                {"motivo":"Era la misma que Sodas",
                 "bienes":[{"subcategoria":"Sodas","categoria":"BEBIDAS","cantidad":1,"unidad":"litros",
                            "fechaVencimiento":"%s"}]}
                """.formatted(VENCE);
        assertThat(pedir(put("/donaciones/{id}/datos", idDonacion).contentType(MediaType.APPLICATION_JSON)
                .content(correccion)).getResponse().getStatus()).isEqualTo(200);
        assertThat(delCatalogo("Soda de sifón").get("donaciones").asLong()).isZero();

        assertThat(pedir(delete("/subcategorias/{id}", repetida.get("id").asLong())).getResponse().getStatus())
                .isEqualTo(204);

        assertThat(opcionesDe("BEBIDAS")).contains("Sodas").doesNotContain("Soda de sifón");
        assertThat(delCatalogo("Soda de sifón")).isNull();
        assertThat(Categoria.de("Soda de sifón")).as("se sigue conociendo").isEqualTo(Categoria.BEBIDAS);
        assertThat(pedir(delete("/subcategorias/{id}", repetida.get("id").asLong())).getResponse().getStatus())
                .as("ya borrada").isEqualTo(404);
    }

    @Test
    @DisplayName("una borrada vuelve a aparecer si alguien la escribe otra vez en su categoría")
    void vuelveAAparecer() throws Exception {
        UUID donante = crearDonante();
        donarBebida(donante, "Agua de coco", "BEBIDAS");
        pedir(delete("/subcategorias/{id}", delCatalogo("Agua de coco").get("id").asLong()));
        assertThat(opcionesDe("BEBIDAS")).doesNotContain("Agua de coco");

        donarBebida(donante, "agua de coco", "BEBIDAS");

        assertThat(opcionesDe("BEBIDAS")).contains("Agua de coco");
    }

    @Test
    @DisplayName("solo la administración ve el catálogo con sus usos y borra subcategorías")
    void soloAdministracion() throws Exception {
        UUID cualquiera = UUID.randomUUID();
        assertThat(pedir(get("/subcategorias").with(TokensDePrueba.donante(cualquiera, "ana@mail.com")))
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(pedir(delete("/subcategorias/1").with(TokensDePrueba.entidad(cualquiera, "comedor@mail.com")))
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(pedir(get("/subcategorias").with(anonymous())).getResponse().getStatus())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("una persona donante que escribe una nueva con \"Otro\" la deja propuesta: su donación se registra, "
            + "pero no se ofrece a nadie")
    void donantePropone() throws Exception {
        UUID donante = crearDonante();

        MvcResult respuesta = donarComoDonante(donante, "Bebida de avena");

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(201);
        JsonNode registrada = leer(respuesta).get(0);
        assertThat(registrada.get("subcategoria").asText()).isEqualTo("Bebida de avena");
        assertThat(registrada.get("categoria").asText()).isEqualTo("BEBIDAS");
        assertThat(registrada.get("subcategoriaPropuesta").asBoolean()).isTrue();
        assertThat(opcionesDe("BEBIDAS")).doesNotContain("Bebida de avena");
        assertThat(delCatalogo("Bebida de avena")).as("no está en la lista").isNull();
        JsonNode propuesta = propuesta("Bebida de avena");
        assertThat(propuesta.get("estado").asText()).isEqualTo("PROPUESTA");
        assertThat(propuesta.get("donaciones").asLong()).isEqualTo(1);

        // Otra persona escribe lo mismo: sigue siendo una sola propuesta, con dos donaciones.
        donarComoDonante(crearDonante(), "BEBIDA DE AVENA");
        assertThat(propuesta("Bebida de avena").get("donaciones").asLong()).isEqualTo(2);
    }

    @Test
    @DisplayName("la administración aprueba una propuesta: pasa a la lista y su donación deja de figurar como propuesta")
    void aprobar() throws Exception {
        UUID donante = crearDonante();
        String id = leer(donarComoDonante(donante, "Jugo de caña")).get(0).get("id").asText();

        MvcResult aprobada = pedir(post("/subcategorias/{id}/aprobar", propuesta("Jugo de caña").get("id").asLong()));

        assertThat(aprobada.getResponse().getStatus()).isEqualTo(204);
        assertThat(opcionesDe("BEBIDAS")).contains("Jugo de caña");
        assertThat(propuesta("Jugo de caña")).isNull();
        assertThat(donacion(id).get("subcategoriaPropuesta").asBoolean()).isFalse();
        assertThat(donacion(id).get("subcategoria").asText()).isEqualTo("Jugo de caña");
    }

    @Test
    @DisplayName("la administración unifica una propuesta con una existente: sus donaciones y necesidades pasan a esa, "
            + "y si alguien la vuelve a escribir se cambia sola")
    void unificar() throws Exception {
        UUID donante = crearDonante();
        // Estos tests no corren las migraciones: la existente la agrega la administración.
        donarBebida(donante, "Aguas", "BEBIDAS");
        String id = leer(donarComoDonante(donante, "Agua de lluvia")).get(0).get("id").asText();
        UUID entidad = crearEntidad();
        String necesidad = cargarNecesidadComoEntidad(entidad, "Agua de lluvia");
        JsonNode propuesta = propuesta("Agua de lluvia");
        assertThat(propuesta.get("necesidades").asLong()).isEqualTo(1);

        MvcResult unificada = pedir(post("/subcategorias/{id}/unificar", propuesta.get("id").asLong())
                .contentType(MediaType.APPLICATION_JSON).content("{\"subcategoria\":\"aguas\"}"));

        assertThat(unificada.getResponse().getStatus()).isEqualTo(200);
        assertThat(leer(unificada).get("existente").asText()).isEqualTo("Aguas");
        assertThat(leer(unificada).get("donaciones").asLong()).isEqualTo(1);
        assertThat(leer(unificada).get("necesidades").asLong()).isEqualTo(1);
        JsonNode corregida = donacion(id);
        assertThat(corregida.get("subcategoria").asText()).isEqualTo("Aguas");
        assertThat(corregida.get("subcategoriaPropuesta").asBoolean()).isFalse();
        assertThat(corregida.get("historialEstados").toString()).contains("unificada con «Aguas»");
        assertThat(leer(pedir(get("/entidades/{e}/campanias/{c}/necesidades/{n}", entidad, necesidad.split("/")[0],
                necesidad.split("/")[1]))).get("subcategoria").asText()).isEqualTo("Aguas");
        assertThat(propuesta("Agua de lluvia")).isNull();
        assertThat(opcionesDe("BEBIDAS")).doesNotContain("Agua de lluvia");

        // Otra persona vuelve a escribir lo mismo: queda directamente como Aguas.
        JsonNode otra = leer(donarComoDonante(crearDonante(), "agua de lluvia")).get(0);
        assertThat(otra.get("subcategoria").asText()).isEqualTo("Aguas");
        assertThat(otra.get("subcategoriaPropuesta").asBoolean()).isFalse();
        assertThat(propuesta("Agua de lluvia")).isNull();
    }

    @Test
    @DisplayName("no se unifica con una que no está en la lista, ni con una de otra categoría")
    void unificacionInvalida() throws Exception {
        UUID donante = crearDonante();
        donarComoDonante(donante, "Licuado de banana");
        long id = propuesta("Licuado de banana").get("id").asLong();
        // Una existente de Alimentos, agregada por la administración.
        pedir(post("/donaciones").contentType(MediaType.APPLICATION_JSON).content("""
                {"idDonante":"%s","descripcion":"Colecta",
                 "bienes":[{"subcategoria":"Arroz","categoria":"ALIMENTOS","cantidad":1,"unidad":"kg",
                            "fechaVencimiento":"%s"}]}
                """.formatted(donante, VENCE)));

        MvcResult deOtraCategoria = pedir(post("/subcategorias/{id}/unificar", id)
                .contentType(MediaType.APPLICATION_JSON).content("{\"subcategoria\":\"Arroz\"}"));
        MvcResult inexistente = pedir(post("/subcategorias/{id}/unificar", id)
                .contentType(MediaType.APPLICATION_JSON).content("{\"subcategoria\":\"Licuados\"}"));

        assertThat(deOtraCategoria.getResponse().getStatus()).isEqualTo(400);
        assertThat(leer(deOtraCategoria).get("message").asText()).contains("Alimentos");
        assertThat(inexistente.getResponse().getStatus()).isEqualTo(400);
        assertThat(propuesta("Licuado de banana")).as("sigue pendiente").isNotNull();
    }

    @Test
    @DisplayName("corregir otro dato de una donación con una propuesta no la aprueba")
    void corregirNoApruebaLaPropuesta() throws Exception {
        UUID donante = crearDonante();
        String id = leer(donarComoDonante(donante, "Té frío")).get(0).get("id").asText();
        String correccion = """
                {"motivo":"Eran dos litros",
                 "bienes":[{"subcategoria":"Té frío","categoria":"BEBIDAS","cantidad":2,"unidad":"litros",
                            "fechaVencimiento":"%s"}]}
                """.formatted(VENCE);

        assertThat(pedir(put("/donaciones/{id}/datos", id).contentType(MediaType.APPLICATION_JSON)
                .content(correccion)).getResponse().getStatus()).isEqualTo(200);

        assertThat(propuesta("Té frío")).as("sigue pendiente").isNotNull();
        assertThat(opcionesDe("BEBIDAS")).doesNotContain("Té frío");
    }

    @Test
    @DisplayName("solo la administración ve las propuestas y decide sobre ellas")
    void propuestasSoloAdministracion() throws Exception {
        UUID cualquiera = UUID.randomUUID();
        assertThat(pedir(get("/subcategorias/propuestas").with(TokensDePrueba.donante(cualquiera, "ana@mail.com")))
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(pedir(post("/subcategorias/1/aprobar").with(TokensDePrueba.entidad(cualquiera, "c@mail.com")))
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(pedir(post("/subcategorias/1/unificar").with(TokensDePrueba.donante(cualquiera, "ana@mail.com"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"subcategoria\":\"Aguas\"}"))
                .getResponse().getStatus()).isEqualTo(403);
    }

    private UUID crearEntidad() throws Exception {
        String cuerpo = """
                {"razonSocial":"Comedor %s",
                 "direccion":{"calle":"Medrano","numero":951,"codigoPostal":"1179",
                              "localidad":{"nombre":"CABA","provincia":{"nombre":"Buenos Aires"}},
                              "latitud":-34.5986,"longitud":-58.4202},
                 "contactos":[{"tipo":"EMAIL","valor":"comedor@mail.com"}]}
                """.formatted(UUID.randomUUID());
        return UUID.fromString(leer(pedir(post("/entidades").contentType(MediaType.APPLICATION_JSON).content(cuerpo)))
                .get("id").asText());
    }

    /** Una campaña y una necesidad de Bebidas cargadas por la propia entidad. @return "idCampania/idNecesidad" */
    private String cargarNecesidadComoEntidad(UUID entidad, String subcategoria) throws Exception {
        var token = TokensDePrueba.entidad(entidad, "comedor@mail.com");
        String campania = leer(pedir(post("/entidades/{id}/campanias", entidad).with(token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"descripcionGeneral\":\"Verano\",\"fechaInicio\":\"" + FechaHoraArgentina.hoy()
                        + "\",\"fechaFin\":\"" + FechaHoraArgentina.hoy().plusMonths(1) + "\"}")))
                .get("idCampania").asText();
        MvcResult necesidad = pedir(post("/entidades/{e}/campanias/{c}/necesidades", entidad, campania).with(token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\":\"EXTRAORDINARIA\",\"nombre\":\"Agua\",\"subcategoria\":\"" + subcategoria
                        + "\",\"categoria\":\"BEBIDAS\",\"cantidadObjetivo\":30,\"unidad\":\"litros\"}"));
        assertThat(necesidad.getResponse().getStatus()).isEqualTo(201);
        assertThat(leer(necesidad).get("subcategoriaPropuesta").asBoolean()).isTrue();
        return campania + "/" + leer(necesidad).get("id").asText();
    }
}
