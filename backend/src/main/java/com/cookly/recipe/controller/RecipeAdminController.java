package com.cookly.recipe.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.service.RecipeService;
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
 * Administrative (ROLE_ADMIN) recipe management and moderation controller.
 * Admin identity is resolved strictly from PostgreSQL-backed {@link CooklyUserPrincipal}.
 */
@RestController
@RequestMapping("/api/v1/admin/recipes")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Admin Recipes",
        description = "Administrative (ROLE_ADMIN) recipe CRUD, review queue filtering, publish/reject moderation, and soft-delete endpoints"
)
public class RecipeAdminController {

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ADMIN_SORT_FIELDS = Set.of(
            "publishedAt",
            "createdAt",
            "updatedAt",
            "title",
            "cookTimeMinutes",
            "prepTimeMinutes",
            "servings",
            "difficulty",
            "status",
            "sourceType",
            "recipeCode",
            "id"
    );

    private final RecipeService recipeService;

    public RecipeAdminController(RecipeService recipeService) {
        this.recipeService = recipeService;
    }

    @GetMapping
    @Operation(
            summary = "List and filter all recipes (Admin)",
            description = "Returns paginated non-deleted recipes across all statuses (`DRAFT`, `PENDING_REVIEW`, `PUBLISHED`, `REJECTED`), supporting filtering by `status`, `authorId`, `sourceType`, `category`, `difficulty`, `maxCookTime`, `maxCalories`, `tag`, and keyword `q`.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME),
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Sorting criteria in `property,(asc|desc)` format (repeatable). Allowed fields: `publishedAt`, `createdAt`, `updatedAt`, `title`, `cookTimeMinutes`, `prepTimeMinutes`, `servings`, `difficulty`, `status`, `sourceType`, `recipeCode`, `id`. Default: `createdAt,desc`, `id,asc`.",
                            schema = @Schema(type = "string", example = "createdAt,desc")
                    )
            }
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Admin recipes retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid filter, pagination, or unsupported sort field", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<RecipeSummaryResponse>>> listRecipes(
            @Parameter(description = "Optional search keyword", example = "pho bo")
            @RequestParam(name = "q", required = false)
            String q,
            @Parameter(description = "Optional category UUID, slug, or code", example = "mon-nuoc")
            @RequestParam(name = "category", required = false)
            String category,
            @Parameter(description = "Optional recipe difficulty")
            @RequestParam(name = "difficulty", required = false)
            RecipeDifficulty difficulty,
            @Parameter(description = "Optional maximum cook time in minutes (>= 0)")
            @RequestParam(name = "maxCookTime", required = false)
            @Min(value = 0, message = "maxCookTime must be greater than or equal to 0")
            Integer maxCookTime,
            @Parameter(description = "Optional maximum calories per serving (>= 0)")
            @RequestParam(name = "maxCalories", required = false)
            @Min(value = 0, message = "maxCalories must be greater than or equal to 0")
            Integer maxCalories,
            @Parameter(description = "Optional tag slug or name")
            @RequestParam(name = "tag", required = false)
            String tag,
            @Parameter(description = "Optional lifecycle status filter")
            @RequestParam(name = "status", required = false)
            RecipeStatus status,
            @Parameter(description = "Optional author UUID filter")
            @RequestParam(name = "authorId", required = false)
            UUID authorId,
            @Parameter(description = "Optional recipe source type filter")
            @RequestParam(name = "sourceType", required = false)
            RecipeSourceType sourceType,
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
                "recipe"
        );
        RecipeSearchCriteria criteria = new RecipeSearchCriteria(
                q, category, difficulty, maxCookTime, maxCalories, tag, status, authorId, sourceType
        );
        Page<RecipeSummaryResponse> result = recipeService.searchAdminRecipes(
                criteria,
                PageRequest.of(page, size, sort)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Admin recipes retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get full recipe detail including moderation metadata (Admin)",
            description = "Retrieves any non-deleted recipe across all statuses together with moderation metadata (`reviewedBy`, `reviewedAt`, `rejectionReason`).",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> getRecipeById(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(ApiResponse.ok("Recipe retrieved successfully", recipeService.getAdminRecipeDetail(id)));
    }

    @PostMapping
    @Operation(
            summary = "Create an administrative editorial recipe draft (Admin)",
            description = "Creates a new `MANUAL` recipe in `DRAFT` status authored by the authenticated administrator.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Admin recipe created successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failure, unsafe content, or inactive reference", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Category or ingredient not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate recipe code, active slug, or tag conflict", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> createRecipe(
            @Valid @RequestBody CreateRecipeRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse created = recipeService.createAdminRecipe(requireAdminId(principal), request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location)
                .body(ApiResponse.ok("Admin recipe created successfully", created));
    }

    @PutMapping("/{id}")
    @Operation(
            summary = "Update any non-deleted recipe (Admin)",
            description = "Updates recipe metadata, ingredients, steps, images, nutrition, and tags while preserving previously linked inactive catalog items and rejecting newly assigned inactive references.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failure, invalid UUID, or invalid reference", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe or referenced item not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate active slug or tag conflict", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Incomplete content on PENDING_REVIEW or PUBLISHED recipe", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> updateRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Valid @RequestBody UpdateRecipeRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse updated = recipeService.updateAdminRecipe(id, requireAdminId(principal), request);
        return ResponseEntity.ok(ApiResponse.ok("Recipe updated successfully", updated));
    }

    @PatchMapping("/{id}/publish")
    @Operation(
            summary = "Approve and publish a recipe (Admin)",
            description = "Transitions a `DRAFT` or `PENDING_REVIEW` recipe to `PUBLISHED`, recording `reviewedBy` from the authenticated admin principal, `reviewedAt`, and `publishedAt`.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe published successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Invalid state transition or missing required ingredients/cooking steps", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> publishRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse published = recipeService.publishRecipe(id, requireAdminId(principal));
        return ResponseEntity.ok(ApiResponse.ok("Recipe published successfully", published));
    }

    @PatchMapping("/{id}/reject")
    @Operation(
            summary = "Reject a pending recipe with mandatory reason (Admin)",
            description = "Transitions a `PENDING_REVIEW` recipe to `REJECTED`, recording an explicit non-blank `rejectionReason`, `reviewedBy`, and `reviewedAt`.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe rejected successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Blank/oversized rejectionReason, unsafe HTML, or invalid UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe is not in PENDING_REVIEW status", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> rejectRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Valid @RequestBody RejectRecipeRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse rejected = recipeService.rejectRecipe(id, requireAdminId(principal), request);
        return ResponseEntity.ok(ApiResponse.ok("Recipe rejected successfully", rejected));
    }

    @DeleteMapping("/{id}")
    @Operation(
            summary = "Soft delete a recipe (Admin)",
            description = "Marks any non-deleted recipe as soft-deleted (`deletedAt = now`), releasing its active URL slug while keeping `recipeCode` uniqueness intact.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe soft-deleted successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or already soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<Void>> deleteRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        recipeService.softDeleteAdminRecipe(id, requireAdminId(principal));
        return ResponseEntity.ok(ApiResponse.ok("Recipe deleted successfully"));
    }

    private static UUID requireAdminId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }
}
