package com.cookly.category.controller;

import com.cookly.category.dto.CategorySummaryResponse;
import com.cookly.category.service.CategoryService;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.util.PaginationUtils;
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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * Public (GUEST) category discovery REST controller backed strictly by active, non-deleted categories.
 */
@RestController
@RequestMapping("/api/v1/categories")
@Validated
@Tag(
        name = "Categories",
        description = "Public (GUEST) curated dish category discovery endpoints"
)
public class CategoryPublicController {

    private static final int DEFAULT_PAGE_SIZE = PaginationUtils.DEFAULT_PAGE_SIZE;
    private static final int MAX_PAGE_SIZE = PaginationUtils.MAX_PAGE_SIZE;
    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.asc("sortOrder"),
            Sort.Order.asc("name")
    );
    private static final Set<String> PUBLIC_SORT_FIELDS = Set.of("sortOrder", "name", "code", "slug");

    private final CategoryService categoryService;

    public CategoryPublicController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    @Operation(
            summary = "List active dish categories",
            description = "Public (GUEST) paginated list of active, non-deleted dish categories ordered by `sortOrder` ascending then `name` ascending by default. Excludes internal soft-delete timestamps and Cloudinary public IDs.",
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Sorting criteria in `property,(asc|desc)` format (repeatable). Allowed fields: `sortOrder`, `name`, `code`, `slug`. Default: `sortOrder,asc` then `name,asc`.",
                            schema = @Schema(type = "string", example = "sortOrder,asc")
                    )
            }
    )
    @SecurityRequirements
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Active categories retrieved successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Invalid pagination or unsupported sort parameter",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<List<CategorySummaryResponse>>> listCategories(
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..100)", example = "20")
            @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = MAX_PAGE_SIZE, message = "Page size must not exceed " + MAX_PAGE_SIZE)
            int size,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request.getParameterValues("sort"),
                DEFAULT_SORT,
                PUBLIC_SORT_FIELDS,
                "category"
        );
        Page<CategorySummaryResponse> result = categoryService.listActiveCategories(PageRequest.of(page, size, sort));
        return ResponseEntity.ok(ApiResponse.ok(
                "Categories retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @GetMapping("/{slug}")
    @Operation(
            summary = "Get active category detail by slug",
            description = "Public (GUEST) lookup of a single active, non-deleted category by URL slug (case-insensitive). Inactive or soft-deleted categories return HTTP 404."
    )
    @SecurityRequirements
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Category retrieved successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Blank or oversized slug",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404",
                    description = "Category not found, inactive, or soft-deleted",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<CategorySummaryResponse>> getCategoryBySlug(
            @Parameter(description = "URL-friendly category slug", example = "mon-nuoc")
            @PathVariable
            @NotBlank(message = "Category slug must not be blank")
            @Size(max = 120, message = "Category slug must not exceed 120 characters")
            String slug
    ) {
        CategorySummaryResponse category = categoryService.getActiveBySlug(slug);
        return ResponseEntity.ok(ApiResponse.ok("Category retrieved successfully", category));
    }
}
