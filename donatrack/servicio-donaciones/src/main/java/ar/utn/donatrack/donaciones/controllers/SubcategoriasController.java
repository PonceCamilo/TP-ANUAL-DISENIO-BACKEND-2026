package ar.utn.donatrack.donaciones.controllers;

import ar.utn.donatrack.donaciones.dtos.request.UnificacionSubcategoriaRequestDTO;
import ar.utn.donatrack.donaciones.dtos.response.SubcategoriaDelCatalogoResponseDTO;
import ar.utn.donatrack.donaciones.dtos.response.UnificacionSubcategoriaResponseDTO;
import ar.utn.donatrack.donaciones.services.CatalogoSubcategoriasService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * El catálogo de subcategorías para la administración. Lo que una persona donante o una
 * entidad escribe con "Otro" queda propuesto; acá la administración lo aprueba (pasa a
 * la lista) o lo unifica con una existente, y borra las que sobran. Para elegir en los
 * formularios está GET /publico/categorias (campo opciones).
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/subcategorias")
@Tag(name = "Subcategorías", description = "Catálogo de subcategorías: listado, propuestas y borrado (administración)")
public class SubcategoriasController {

    private final CatalogoSubcategoriasService catalogo;

    @Operation(
            summary = "Subcategorías del catálogo",
            description = "Las que se ofrecen para elegir, ordenadas por categoría y nombre, con cuántas donaciones "
                    + "(sin contar las dadas de baja) usan cada una.",
            responses = @ApiResponse(responseCode = "200", description = "Subcategorías")
    )
    @GetMapping
    public ResponseEntity<List<SubcategoriaDelCatalogoResponseDTO>> listar() {
        return ResponseEntity.ok(catalogo.listar());
    }

    @Operation(
            summary = "Subcategorías propuestas",
            description = "Las que escribieron personas donantes o entidades con \"Otro\" y esperan una decisión, "
                    + "con cuántas donaciones y necesidades las usan (solo las que alguna usa).",
            responses = @ApiResponse(responseCode = "200", description = "Propuestas pendientes")
    )
    @GetMapping("/propuestas")
    public ResponseEntity<List<SubcategoriaDelCatalogoResponseDTO>> propuestas() {
        return ResponseEntity.ok(catalogo.propuestas());
    }

    @Operation(
            summary = "Aprobar una subcategoría propuesta",
            description = "Pasa a la lista para que todos la puedan elegir; sus donaciones y necesidades quedan con ella.",
            responses = {
                    @ApiResponse(responseCode = "204", description = "Aprobada"),
                    @ApiResponse(responseCode = "404", description = "No existe o no está propuesta")
            }
    )
    @PostMapping("/{id}/aprobar")
    public ResponseEntity<Void> aprobar(@Parameter(description = "ID de la subcategoría") @PathVariable Long id) {
        catalogo.aprobar(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Unificar una subcategoría con una existente",
            description = "Para una propuesta, o una repetida de la lista: sus donaciones y necesidades pasan a la "
                    + "existente (de la misma categoría), con constancia en el historial de cada donación, y deja de "
                    + "ofrecerse. Si alguien la vuelve a escribir, se cambia sola por la existente.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Unificada: cuántas donaciones y necesidades cambiaron"),
                    @ApiResponse(responseCode = "400", description = "La existente no está en la lista, es de otra "
                            + "categoría o es la misma"),
                    @ApiResponse(responseCode = "404", description = "No existe, o ya se resolvió")
            }
    )
    @PostMapping("/{id}/unificar")
    public ResponseEntity<UnificacionSubcategoriaResponseDTO> unificar(
            @Parameter(description = "ID de la subcategoría que se unifica") @PathVariable Long id,
            @Valid @RequestBody UnificacionSubcategoriaRequestDTO dto) {
        return ResponseEntity.ok(catalogo.unificar(id, dto.getSubcategoria()));
    }

    @Operation(
            summary = "Borrar una subcategoría del catálogo",
            description = "Deja de ofrecerse para elegir. Las donaciones y necesidades que ya la usan no cambian: "
                    + "si era una repetida, conviene unificarla (POST /subcategorias/{id}/unificar).",
            responses = {
                    @ApiResponse(responseCode = "204", description = "Borrada"),
                    @ApiResponse(responseCode = "404", description = "No existe o ya se borró")
            }
    )
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> borrar(@Parameter(description = "ID de la subcategoría") @PathVariable Long id) {
        catalogo.borrar(id);
        return ResponseEntity.noContent().build();
    }
}
