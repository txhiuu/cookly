package com.cookly.ingredient.controller;

import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.util.PaginationUtils;
import com.cookly.ingredient.dto.IngredientSummaryResponse;
import com.cookly.ingredient.service.IngredientService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * Public (GUEST) standardized ingredient search and autocomplete controller for Smart Search and Shopping List pickers.
 */
@RestController
@RequestMapping("/api/v1/ingredients")
@Validated
@Tag(
        name = "Ingredients",
        description = "Public (GUEST) standardized ingredient search and autocomplete endpoints"
)
public class IngredientPublicController {

    public static final int DEFAULT_AUTOCOMPLETE_PAGE_SIZE = 10;
    public static final int MAX_AUTOCOMPLETE_PAGE_SIZE = 50;
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("name"));
    private static final Set<String> PUBLIC_SORT_FIELDS = Set.of("name", "code", "ingredientGroup");

    private final IngredientService ingredientService;

    public IngredientPublicController(IngredientService ingredientService) {
        this.ingredientService = ingredientService;
    }

    @GetMapping
    @Operation(
            summary = "Search and autocomplete active standardized ingredients",
            description = """
                    Public (GUEST) bounded endpoint returning active, non-deleted master ingredients.
                    - When `q` is provided (2..100 characters after trimming): normalizes Vietnamese diacritics (`đ`/`Đ` -> `d`/`D`, case-folded), escapes SQL wildcards (`%`, `_`, `\\`), searches canonical names, codes, and active aliases in `ingredient_terms`, ranks exact/prefix/substring matches first, and enables PostgreSQL `pg_trgm` fuzzy similarity (>= 0.2) for keywords of 3+ characters.
                    - When `q` is omitted or blank: returns a bounded paginated catalog sorted by `name` ascending (or requested allowlisted sort field).
                    """,
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Sort criteria in `property,(asc|desc)` format when `q` is omitted. Allowed fields: `name`, `code`, `ingredientGroup`. Keyword queries always rank by exactness and pg_trgm similarity.",
                            schema = @Schema(type = "string", example = "name,asc")
                    )
            }
    )
    @SecurityRequirements
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Active ingredients retrieved successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Invalid keyword length (< 2 or > 100 chars), invalid ingredientGroup, unsupported sort field, or invalid pagination",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<List<IngredientSummaryResponse>>> searchIngredients(
            @Parameter(
                    description = "Optional search keyword (2..100 chars when non-blank; supports Vietnamese accented and unaccented queries)",
                    example = "thit bo"
            )
            @RequestParam(name = "q", required = false)
            String q,
            @Parameter(
                    description = "Optional ingredient group filter (case-insensitive snake_case, e.g. MEAT_SEAFOOD, VEGETABLE, FRUIT, SPICE, HERB, GRAIN, DAIRY, OIL_SAUCE, EGG_TOFU, NUT_SEED, BEVERAGE, OTHER)",
                    example = "MEAT_SEAFOOD"
            )
            @RequestParam(name = "ingredientGroup", required = false)
            String ingredientGroup,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(
                    description = "Autocomplete page size (1..50; bounded below PaginationUtils.MAX_PAGE_SIZE)",
                    example = "10"
            )
            @RequestParam(defaultValue = "" + DEFAULT_AUTOCOMPLETE_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = MAX_AUTOCOMPLETE_PAGE_SIZE, message = "Page size must not exceed " + MAX_AUTOCOMPLETE_PAGE_SIZE)
            int size,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request.getParameterValues("sort"),
                DEFAULT_SORT,
                PUBLIC_SORT_FIELDS,
                "ingredient"
        );
        Page<IngredientSummaryResponse> result = ingredientService.searchActiveIngredients(
                q,
                ingredientGroup,
                PageRequest.of(page, size, sort)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Ingredients retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }
}
