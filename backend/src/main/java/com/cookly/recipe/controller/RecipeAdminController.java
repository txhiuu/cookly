package com.cookly.recipe.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.ModerationLogResponse;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.service.RecipeEtagSupport;
import com.cookly.recipe.service.RecipeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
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
import org.springframework.http.HttpHeaders;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.Collections;
import java.util.Enumeration;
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
            "archivedAt",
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
            description = "Returns paginated recipes across all statuses (`DRAFT`, `PENDING_REVIEW`, `PUBLISHED`, `REJECTED`, `ARCHIVED`), excluding soft-deleted rows unless `includeDeleted=true`.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME),
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Sorting criteria in `property,(asc|desc)` format (repeatable). Allowed fields: `publishedAt`, `archivedAt`, `createdAt`, `updatedAt`, `title`, `cookTimeMinutes`, `prepTimeMinutes`, `servings`, `difficulty`, `status`, `sourceType`, `recipeCode`, `id`. Default: `createdAt,desc`, `id,asc`.",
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
            @Parameter(description = "Include soft-deleted recipes (Admin only, default false)")
            @RequestParam(name = "includeDeleted", defaultValue = "false")
            boolean includeDeleted,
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
                q, category, difficulty, maxCookTime, maxCalories, tag, status, authorId, sourceType, includeDeleted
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
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Recipe retrieved successfully",
                    headers = @Header(
                            name = HttpHeaders.ETAG,
                            description = "Strong opaque entity-tag representing the persisted recipe state for conditional moderation",
                            schema = @Schema(type = "string", example = "\"rcp-0123456789abcdef0123456789abcdef\"")
                    )
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> getRecipeById(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id
    ) {
        return okWithRecipeEtag("Recipe retrieved successfully", recipeService.getAdminRecipeDetail(id));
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
                .header(HttpHeaders.ETAG, RecipeEtagSupport.fromDetailResponse(created))
                .body(ApiResponse.ok("Admin recipe created successfully", created));
    }

    @PutMapping("/{id}")
    @Operation(
            summary = "Update any non-deleted recipe (Admin)",
            description = "Updates recipe metadata, ingredients, steps, images, nutrition, and tags while preserving previously linked inactive catalog items and rejecting newly assigned inactive references. Requires matching `version` for optimistic concurrency control.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failure, invalid UUID, or invalid reference", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe or referenced item not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate active slug, tag conflict, or stale recipe version (RECIPE_VERSION_CONFLICT)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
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
        return okWithRecipeEtag("Recipe updated successfully", updated);
    }

    @PatchMapping("/{id}/publish")
    @Operation(
            summary = "Approve and publish a recipe (Admin)",
            description = "Transitions a `DRAFT` or `PENDING_REVIEW` recipe to `PUBLISHED`, recording `reviewedBy` from the authenticated admin principal, `reviewedAt`, and `publishedAt`. Requires a matching strong HTTP `If-Match` ETag.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Recipe published successfully",
                    headers = @Header(
                            name = HttpHeaders.ETAG,
                            description = "Updated strong entity-tag after publishing",
                            schema = @Schema(type = "string")
                    )
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter or malformed/weak/wildcard/multiple If-Match header (INVALID_IF_MATCH)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "412", description = "Stale If-Match ETag no longer matches current recipe state (PRECONDITION_FAILED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Invalid state transition or missing required ingredients/cooking steps", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "428", description = "Missing or blank If-Match precondition header (PRECONDITION_REQUIRED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> publishRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(
                    name = HttpHeaders.IF_MATCH,
                    in = ParameterIn.HEADER,
                    description = "Strong ETag retrieved from GET /api/v1/admin/recipes/{id}",
                    required = true,
                    schema = @Schema(type = "string")
            )
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse published = recipeService.publishRecipe(
                id,
                requireAdminId(principal),
                resolveIfMatchHeader(ifMatch, httpRequest)
        );
        return okWithRecipeEtag("Recipe published successfully", published);
    }

    @PatchMapping("/{id}/reject")
    @Operation(
            summary = "Reject a pending recipe with mandatory reason (Admin)",
            description = "Transitions a `PENDING_REVIEW` recipe to `REJECTED`, recording an explicit non-blank `rejectionReason`, `reviewedBy`, and `reviewedAt`. Requires a matching strong HTTP `If-Match` ETag.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Recipe rejected successfully",
                    headers = @Header(
                            name = HttpHeaders.ETAG,
                            description = "Updated strong entity-tag after rejection",
                            schema = @Schema(type = "string")
                    )
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Blank/oversized rejectionReason, unsafe HTML, invalid UUID, or malformed/weak/wildcard/multiple If-Match header (INVALID_IF_MATCH)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "412", description = "Stale If-Match ETag no longer matches current recipe state (PRECONDITION_FAILED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe is not in PENDING_REVIEW status", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "428", description = "Missing or blank If-Match precondition header (PRECONDITION_REQUIRED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> rejectRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(
                    name = HttpHeaders.IF_MATCH,
                    in = ParameterIn.HEADER,
                    description = "Strong ETag retrieved from GET /api/v1/admin/recipes/{id}",
                    required = true,
                    schema = @Schema(type = "string")
            )
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody RejectRecipeRequest request,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse rejected = recipeService.rejectRecipe(
                id,
                requireAdminId(principal),
                resolveIfMatchHeader(ifMatch, httpRequest),
                request
        );
        return okWithRecipeEtag("Recipe rejected successfully", rejected);
    }

    @PatchMapping("/{id}/archive")
    @Operation(
            summary = "Archive a published recipe (Admin)",
            description = "Transitions a `PUBLISHED` recipe to `ARCHIVED`, setting `archivedAt`, removing public visibility, and recording an `ARCHIVE` moderation log.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe archived successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe is not in PUBLISHED status", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> archiveRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse archived = recipeService.archiveRecipe(id, requireAdminId(principal));
        return ResponseEntity.ok(ApiResponse.ok("Recipe archived successfully", archived));
    }

    @PatchMapping("/{id}/unarchive")
    @Operation(
            summary = "Unarchive an archived recipe into DRAFT (Admin)",
            description = "Transitions an `ARCHIVED` recipe back to `DRAFT` without republishing automatically, clearing `archivedAt` and recording an `UNARCHIVE` moderation log.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe unarchived into DRAFT successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe is not in ARCHIVED status", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> unarchiveRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse unarchived = recipeService.unarchiveRecipe(id, requireAdminId(principal));
        return ResponseEntity.ok(ApiResponse.ok("Recipe unarchived to draft successfully", unarchived));
    }

    @PatchMapping("/{id}/restore")
    @Operation(
            summary = "Restore a soft-deleted recipe into DRAFT (Admin)",
            description = "Restores a soft-deleted recipe into `DRAFT`, clearing `deletedAt`, `archivedAt`, and publication metadata after verifying slug, recipeCode, and catalog integrity.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe restored successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Slug/code conflict or referenced catalog item was deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe is not soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> restoreRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        RecipeDetailResponse restored = recipeService.restoreRecipe(id, requireAdminId(principal));
        return ResponseEntity.ok(ApiResponse.ok("Recipe restored successfully", restored));
    }

    @GetMapping("/{id}/moderation-logs")
    @Operation(
            summary = "Get immutable moderation history for a recipe (Admin)",
            description = "Returns paginated append-only moderation history entries for the specified recipe (including soft-deleted recipes), ordered newest-first.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Moderation logs retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID or pagination parameters", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<ModerationLogResponse>>> getModerationLogs(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..100)", example = "20")
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = PaginationUtils.MAX_PAGE_SIZE, message = "Page size must not exceed " + PaginationUtils.MAX_PAGE_SIZE)
            int size
    ) {
        Page<ModerationLogResponse> result = recipeService.getModerationLogs(id, PageRequest.of(page, size));
        return ResponseEntity.ok(ApiResponse.ok(
                "Moderation logs retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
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

    private static ResponseEntity<ApiResponse<RecipeDetailResponse>> okWithRecipeEtag(
            String message,
            RecipeDetailResponse detail
    ) {
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, RecipeEtagSupport.fromDetailResponse(detail))
                .body(ApiResponse.ok(message, detail));
    }

    private static String resolveIfMatchHeader(String rawHeaderValue, HttpServletRequest request) {
        if (request != null) {
            Enumeration<String> headerValues = request.getHeaders(HttpHeaders.IF_MATCH);
            if (headerValues != null) {
                List<String> values = Collections.list(headerValues);
                if (values.size() > 1) {
                    throw new BadRequestException(
                            "INVALID_IF_MATCH",
                            "Multiple If-Match headers are not allowed"
                    );
                }
                if (values.size() == 1) {
                    return values.getFirst();
                }
            }
        }
        return rawHeaderValue;
    }

    private static UUID requireAdminId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }
}
