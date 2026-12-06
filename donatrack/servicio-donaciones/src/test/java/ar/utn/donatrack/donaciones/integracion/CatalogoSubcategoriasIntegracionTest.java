package ar.utn.donatrack.donaciones.integracion;

import ar.utn.donatrack.donaciones.clientes.BrokerLogisticaClient;
import ar.utn.donatrack.donaciones.clientes.IncentivosClient;
import ar.utn.donatrack.donaciones.clientes.NotificacionClient;
import ar.utn.donatrack.donaciones.models.categoria.Categoria;
import ar.utn.donatrack.donaciones.seguridad.SeguridadDePrueba;
import ar.utn.donatrack.donaciones.seguridad.TokensDePrueba;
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
 * El catálogo de subcategorías por la API y contra la base (H2): elegir "Otro" dentro
 * de una categoría agrega la subcategoría para todos, una que ya es de otra categoría
 * se rechaza, y la administración ve cuántas donaciones usan cada una y borra las que
 * sobran sin que esas donaciones cambien.
 *
 * Usa subcategorías inventadas para cada test: la base es la misma para todo el contexto.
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
    @DisplayName("elegir Bebidas y escribir una subcategoría nueva la agrega: la próxima vez se ofrece")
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
}
