package ar.utn.donatrack.donaciones.controllers;

import ar.utn.donatrack.donaciones.dtos.response.SubcategoriaDelCatalogoResponseDTO;
import ar.utn.donatrack.donaciones.services.CatalogoSubcategoriasService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * El catálogo de subcategorías para la administración. Las subcategorías se agregan
 * solas al donar o al cargar una necesidad (eligiendo "Otro" dentro de una categoría);
 * acá se ven con cuántas donaciones las usan y se borran las que sobran. Para elegir
 * en los formularios está GET /publico/categorias (campo opciones).
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/subcategorias")
@Tag(name = "Subcategorías", description = "Catálogo de subcategorías: listado y borrado (administración)")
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
            summary = "Borrar una subcategoría del catálogo",
            description = "Deja de ofrecerse para elegir. Las donaciones y necesidades que ya la usan no cambian: "
                    + "conviene corregirlas antes (PUT /donaciones/{id}/datos) si era una repetida.",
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
