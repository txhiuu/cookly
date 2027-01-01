package com.cookly.recipe.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.util.PaginationUtils;
import com.cookly.recipe.dto.CookingModeResponse;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.SmartIngredientSearchRequest;
import com.cookly.recipe.dto.SmartIngredientSearchResult;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.security.RecipeRateLimitGuard;
import com.cookly.recipe.service.RecipeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Public (GUEST) recipe discovery, cooking mode, and Smart Ingredient Search endpoints.
 * Public visibility is strictly enforced to {@code PUBLISHED}, non-deleted recipes without moderation metadata.
 */
@RestController
@RequestMapping("/api/v1/recipes")
@Validated
@Tag(
        name = "Recipes",
        description = "Public (GUEST) published recipe discovery, Smart Ingredient Search, and Cooking Mode endpoints"
)
public class RecipePublicController {

    private static final int MAX_SMART_SEARCH_PAGE_SIZE = 50;
    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("publishedAt"),
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> PUBLIC_SORT_FIELDS = Set.of(
            "publishedAt",
            "createdAt",
            "updatedAt",
            "title",
            "cookTimeMinutes",
            "prepTimeMinutes",
            "servings",
            "difficulty",
            "id"
    );

    private final RecipeService recipeService;
    private final RecipeRateLimitGuard recipeRateLimitGuard;

    public RecipePublicController(
            RecipeService recipeService,
            RecipeRateLimitGuard recipeRateLimitGuard
    ) {
        this.recipeService = recipeService;
        this.recipeRateLimitGuard = recipeRateLimitGuard;
    }

    @GetMapping
    @Operation(
            summary = "Search and filter published recipes",
            description = "Public (GUEST) paginated list strictly returning `PUBLISHED`, non-deleted recipes. Supports keyword `q` (Vietnamese accent-folded & PostgreSQL `pg_trgm`), `category` (UUID, slug, or code), `difficulty`, `maxCookTime`, macro nutrition thresholds (`maxCalories`, `minProteinG`, `maxCarbsG`, `maxFatG`, `hasNutrition` with strict `NULL != 0` exclusion), `tag`, and allowlisted sorting.",
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Sorting criteria in `property,(asc|desc)` format (repeatable). Allowed fields: `publishedAt`, `createdAt`, `updatedAt`, `title`, `cookTimeMinutes`, `prepTimeMinutes`, `servings`, `difficulty`, `id`. Default: `publishedAt,desc`, `createdAt,desc`, `id,asc`.",
                            schema = @Schema(type = "string", example = "publishedAt,desc")
                    )
            }
    )
    @SecurityRequirements
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Published recipes retrieved successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Invalid filter, pagination, or unsupported sort parameter",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<List<RecipeSummaryResponse>>> listPublishedRecipes(
            @Parameter(description = "Optional keyword matching title, summary, recipeCode, slug, or ingredients", example = "pho bo")
            @RequestParam(name = "q", required = false)
            String q,
            @Parameter(description = "Optional category UUID, slug, or code", example = "mon-nuoc")
            @RequestParam(name = "category", required = false)
            String category,
            @Parameter(description = "Optional recipe difficulty level", example = "MEDIUM")
            @RequestParam(name = "difficulty", required = false)
            RecipeDifficulty difficulty,
            @Parameter(description = "Optional maximum cook time in minutes (>= 0)", example = "45")
            @RequestParam(name = "maxCookTime", required = false)
            @Min(value = 0, message = "maxCookTime must be greater than or equal to 0")
            Integer maxCookTime,
            @Parameter(description = "Optional maximum calories per serving (>= 0); excludes recipes without nutrition calories", example = "600")
            @RequestParam(name = "maxCalories", required = false)
            @Min(value = 0, message = "maxCalories must be greater than or equal to 0")
            Integer maxCalories,
            @Parameter(description = "Optional minimum protein grams per serving (>= 0); excludes recipes with NULL protein", example = "20")
            @RequestParam(name = "minProteinG", required = false)
            @DecimalMin(value = "0", message = "minProteinG must be greater than or equal to 0")
            BigDecimal minProteinG,
            @Parameter(description = "Optional maximum carbohydrate grams per serving (>= 0); excludes recipes with NULL carbs", example = "50")
            @RequestParam(name = "maxCarbsG", required = false)
            @DecimalMin(value = "0", message = "maxCarbsG must be greater than or equal to 0")
            BigDecimal maxCarbsG,
            @Parameter(description = "Optional maximum fat grams per serving (>= 0); excludes recipes with NULL fat", example = "25")
            @RequestParam(name = "maxFatG", required = false)
            @DecimalMin(value = "0", message = "maxFatG must be greater than or equal to 0")
            BigDecimal maxFatG,
            @Parameter(description = "Optional nutrition profile presence filter (`true` requires nutrition metrics; `false` requires none)", example = "true")
            @RequestParam(name = "hasNutrition", required = false)
            Boolean hasNutrition,
            @Parameter(description = "Optional tag slug or name", example = "bua-sang")
            @RequestParam(name = "tag", required = false)
            String tag,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..100)", example = "20")
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = PaginationUtils.MAX_PAGE_SIZE, message = "Page size must not exceed " + PaginationUtils.MAX_PAGE_SIZE)
            int size,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request.getParameterValues("sort"),
                DEFAULT_SORT,
                PUBLIC_SORT_FIELDS,
                "recipe"
        );
        RecipeSearchCriteria criteria = RecipeSearchCriteria.forPublic(
                q, category, difficulty, maxCookTime, maxCalories, minProteinG, maxCarbsG, maxFatG, hasNutrition, tag
        );
        PageRequest pageRequest = PageRequest.of(page, size, sort);
        Page<RecipeSummaryResponse> result = (principal != null && principal.getId() != null)
                ? recipeService.searchPublishedRecipes(criteria, pageRequest, principal.getId())
                : recipeService.searchPublishedRecipes(criteria, pageRequest);
        return ResponseEntity.ok(ApiResponse.ok(
                "Recipes retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @GetMapping("/{slugOrId}")
    @Operation(
            summary = "Get recipe detail by slug or UUID",
            description = "Public (GUEST) lookup returning full details of a `PUBLISHED`, non-deleted recipe by slug or UUID with moderation fields suppressed. Authenticated authors querying their own private (`DRAFT`/`PENDING_REVIEW`/`REJECTED`) recipe by UUID also receive owner details; unauthorized private UUID lookups return 403/404 without leaking unpublished content."
    )
    @SecurityRequirements
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Recipe retrieved successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Blank or oversized slugOrId parameter",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "403",
                    description = "Authenticated non-owner attempting to read an unpublished recipe by UUID",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404",
                    description = "Recipe not found, soft-deleted, or unpublished for public callers",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> getRecipeDetail(
            @Parameter(description = "Published recipe slug or UUID", example = "pho-bo-ha-noi")
            @PathVariable
            @NotBlank(message = "Recipe identifier must not be blank")
            @Size(max = 220, message = "Recipe identifier must not exceed 220 characters")
            String slugOrId,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID parsedId = parseUuidOrNull(slugOrId.trim());
        RecipeDetailResponse detail;
        if (principal != null && parsedId != null) {
            detail = recipeService.getUserRecipeDetail(parsedId, principal.getId());
        } else if (principal != null && principal.getId() != null) {
            detail = recipeService.getPublishedRecipeDetail(slugOrId, principal.getId());
        } else {
            detail = recipeService.getPublishedRecipeDetail(slugOrId);
        }
        return ResponseEntity.ok(ApiResponse.ok("Recipe retrieved successfully", detail));
    }

    @GetMapping("/{id}/cooking-mode")
    @Operation(
            summary = "Get step-by-step cooking mode payload",
            description = "Public (GUEST) endpoint returning a `PUBLISHED`, non-deleted recipe's ingredients, sequential steps with durationSeconds/tips, cover image URL, and step-linked images for Cooking Mode & Timer."
    )
    @SecurityRequirements
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Cooking mode payload retrieved successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Invalid UUID path parameter",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404",
                    description = "Recipe not found, soft-deleted, or not published",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<CookingModeResponse>> getCookingMode(
            @Parameter(description = "Published recipe UUID", required = true)
            @PathVariable UUID id
    ) {
        CookingModeResponse cookingMode = recipeService.getCookingMode(id);
        return ResponseEntity.ok(ApiResponse.ok("Cooking mode retrieved successfully", cookingMode));
    }

    @PostMapping("/search/smart-ingredients")
    @Operation(
            summary = "Smart Ingredient Search across published recipes",
            description = "Public (GUEST) stateless discovery POST endpoint performing exact B-Tree lookup against `ingredient_terms` (canonical names and aliases) and PostgreSQL SQL-pushdown scoring across `PUBLISHED`, non-deleted recipes (`is_optional = FALSE` required denominator, `totalRequired > 0`). Ranks deterministically by matchRatio DESC, missingCount ASC, matchedCount DESC, publishedAt DESC, id ASC (`size <= 50`). Protected by distributed IP rate limiting."
    )
    @SecurityRequirements
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Smart ingredient search completed successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Empty/oversized ingredient list, invalid HTML input, or invalid pagination",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "429",
                    description = "Smart search IP rate limit exceeded; check Retry-After header",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<List<SmartIngredientSearchResult>>> smartSearchPublishedRecipes(
            @Valid @RequestBody SmartIngredientSearchRequest request,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..50)", example = "20")
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = MAX_SMART_SEARCH_PAGE_SIZE, message = "Page size must not exceed " + MAX_SMART_SEARCH_PAGE_SIZE)
            int size,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        recipeRateLimitGuard.guardSmartIngredientSearch(httpRequest);
        PageRequest pageRequest = PageRequest.of(page, size);
        Page<SmartIngredientSearchResult> result = (principal != null && principal.getId() != null)
                ? recipeService.smartSearchPublishedRecipes(request, pageRequest, principal.getId())
                : recipeService.smartSearchPublishedRecipes(request, pageRequest);
        return ResponseEntity.ok(ApiResponse.ok(
                "Smart ingredient search completed successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    private static UUID parseUuidOrNull(String candidate) {
        try {
            return UUID.fromString(candidate);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
