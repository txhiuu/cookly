package com.cookly.ingredient.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.UpdateIngredientRequest;
import com.cookly.ingredient.dto.UpdateIngredientStatusRequest;
import com.cookly.ingredient.service.IngredientService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Administrative (ROLE_ADMIN) CRUD controller for the standardized master ingredient dictionary.
 * Distinct from per-recipe {@code recipe_ingredients} quantities (WP06).
 */
@RestController
@RequestMapping("/api/v1/admin/ingredients")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@Tag(
        name = "Admin Ingredients",
        description = "Administrative (ROLE_ADMIN) standardized master ingredient dictionary management endpoints"
)
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
public class IngredientAdminController {

    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("name"));
    private static final Set<String> ADMIN_SORT_FIELDS = Set.of(
            "name", "code", "ingredientGroup", "active", "createdAt", "updatedAt"
    );

    private final IngredientService ingredientService;

    public IngredientAdminController(IngredientService ingredientService) {
        this.ingredientService = ingredientService;
    }

    @GetMapping
    @Operation(
            summary = "List and search master ingredients (Admin)",
            description = "Returns paginated non-deleted master ingredients including inactive entries, supporting keyword search `q` (2..100 chars with Vietnamese accent folding & SQL wildcard escaping), `ingredientGroup` filter, and `active` flag.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME),
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Sorting criteria in `property,(asc|desc)` format when `q` is omitted (or when `active=false`). Allowed fields: `name`, `code`, `ingredientGroup`, `active`, `createdAt`, `updatedAt`. Default: `name,asc`.",
                            schema = @Schema(type = "string", example = "name,asc")
                    )
            }
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Ingredients retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid keyword bounds, invalid group, pagination, or sort parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<IngredientResponse>>> listIngredients(
            @Parameter(description = "Optional search keyword (2..100 chars when non-blank)", example = "thit bo")
            @RequestParam(name = "q", required = false)
            String q,
            @Parameter(description = "Optional standardized ingredient group filter", example = "MEAT_SEAFOOD")
            @RequestParam(name = "ingredientGroup", required = false)
            String ingredientGroup,
            @Parameter(description = "Optional active visibility filter (`true`, `false`, or omit for both)")
            @RequestParam(name = "active", required = false)
            Boolean active,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..100)", example = "20")
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = PaginationUtils.MAX_PAGE_SIZE, message = "Page size must not exceed " + PaginationUtils.MAX_PAGE_SIZE)
            int size,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request.getParameterValues("sort"),
                DEFAULT_SORT,
                ADMIN_SORT_FIELDS,
                "ingredient"
        );
        Page<IngredientResponse> result = ingredientService.searchIngredients(
                q,
                ingredientGroup,
                active,
                PageRequest.of(page, size, sort)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Ingredients retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get master ingredient detail by ID (Admin)",
            description = "Retrieves full non-deleted master ingredient details (active or inactive). Soft-deleted IDs return HTTP 404.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Ingredient retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Ingredient not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<IngredientResponse>> getIngredientById(
            @Parameter(description = "Ingredient UUID", required = true)
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(ApiResponse.ok("Ingredient retrieved successfully", ingredientService.getById(id)));
    }

    @PostMapping
    @Operation(
            summary = "Create a new standardized master ingredient (Admin)",
            description = "Creates a dictionary ingredient with optional `aliases` (<= 30). Server derives `normalizedName` via Vietnamese diacritic folding (never client-supplied), ensures `defaultUnit` is preserved first in deduplicated `allowedUnits`, and enforces global partial uniqueness across canonical names and aliases in `ingredient_terms`.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Ingredient created successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Bean Validation failure, invalid group/units/aliases, or unsafe URL/HTML", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate active ingredient code, normalized name, or alias conflict", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<IngredientResponse>> createIngredient(
            @Valid @RequestBody CreateIngredientRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        IngredientResponse created = (principal != null && principal.getId() != null)
                ? ingredientService.create(principal.getId(), request)
                : ingredientService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location)
                .body(ApiResponse.ok("Ingredient created successfully", created));
    }

    @PutMapping("/{id}")
    @Operation(
            summary = "Update an existing master ingredient (Admin)",
            description = "Replaces master ingredient attributes and `aliases` by ID, recomputing `normalizedName`, enforcing `defaultUnit` membership in `allowedUnits`, and checking global term uniqueness in `ingredient_terms` against other non-deleted rows.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Ingredient updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failure, unsafe URL/HTML, invalid aliases, or invalid UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Ingredient not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate active ingredient code, normalized name, or alias conflict", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<IngredientResponse>> updateIngredient(
            @Parameter(description = "Ingredient UUID", required = true)
            @PathVariable UUID id,
            @Valid @RequestBody UpdateIngredientRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        IngredientResponse updated = (principal != null && principal.getId() != null)
                ? ingredientService.update(principal.getId(), id, request)
                : ingredientService.update(id, request);
        return ResponseEntity.ok(ApiResponse.ok(
                "Ingredient updated successfully",
                updated
        ));
    }

    @PatchMapping("/{id}/status")
    @Operation(
            summary = "Activate or deactivate a master ingredient (Admin)",
            description = "Updates `active` visibility without deleting the ingredient or disrupting existing recipe ingredient references.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Ingredient status updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Missing active flag or invalid UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Ingredient not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<IngredientResponse>> updateIngredientStatus(
            @Parameter(description = "Ingredient UUID", required = true)
            @PathVariable UUID id,
            @Valid @RequestBody UpdateIngredientStatusRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Ingredient status updated successfully",
                ingredientService.updateStatus(id, request.active())
        ));
    }

    @DeleteMapping("/{id}")
    @Operation(
            summary = "Soft delete a master ingredient (Admin)",
            description = "Marks the ingredient as soft-deleted (`deletedAt = now`, `active = false`), freeing its `code` and `normalizedName` for reuse. Reference checks against active recipes will attach cleanly in WP06.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Ingredient soft-deleted successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Ingredient not found or already soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<Void>> deleteIngredient(
            @Parameter(description = "Ingredient UUID", required = true)
            @PathVariable UUID id
    ) {
        ingredientService.softDelete(id);
        return ResponseEntity.ok(ApiResponse.ok("Ingredient deleted successfully"));
    }
}
