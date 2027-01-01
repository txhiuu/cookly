package com.cookly.interaction.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.interaction.dto.CreateRecipeReviewRequest;
import com.cookly.interaction.dto.RecipeReviewListResponse;
import com.cookly.interaction.dto.RecipeReviewResponse;
import com.cookly.interaction.dto.RecipeReviewSummaryResponse;
import com.cookly.interaction.dto.UpdateRecipeReviewRequest;
import com.cookly.interaction.security.InteractionRateLimitGuard;
import com.cookly.interaction.service.ReviewService;
import com.cookly.interaction.service.ReviewServiceImpl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.Set;
import java.util.UUID;

/**
 * REST API endpoints for recipe reviews, star ratings, and aggregate rating distributions.
 */
@RestController
@RequestMapping("/api/v1/recipes/{recipeId}/reviews")
@Validated
@Tag(
        name = "Recipe Reviews",
        description = "Public read and authenticated review & star-rating endpoints for published recipes"
)
public class RecipeReviewController {

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "rating", "id");

    private final ReviewService reviewService;
    private final InteractionRateLimitGuard interactionRateLimitGuard;

    public RecipeReviewController(
            ReviewService reviewService,
            InteractionRateLimitGuard interactionRateLimitGuard
    ) {
        this.reviewService = reviewService;
        this.interactionRateLimitGuard = interactionRateLimitGuard;
    }

    @GetMapping
    @SecurityRequirements
    @Operation(
            summary = "List visible reviews and rating distribution for a published recipe",
            description = "Public (GUEST) endpoint returning rating summary (`averageRating`, `reviewCount`, star buckets `"
                    + "5\"..\"1\"), visible reviews page, and `myReview` when an active Bearer JWT principal has a visible review. Hidden or unpublished recipes return 404.",
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Sorting criteria in `property,(asc|desc)` format. Allowed fields: `createdAt`, `rating`, `id`. Default: `createdAt,desc`.",
                            schema = @Schema(type = "string", example = "createdAt,desc")
                    )
            }
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe reviews retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid recipe UUID, rating filter, pagination, or sort field", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Published recipe not found (`RECIPE_NOT_FOUND`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeReviewListResponse>> listReviews(
            @Parameter(description = "Published recipe UUID", required = true)
            @PathVariable UUID recipeId,
            @Parameter(description = "Optional star rating filter (1..5)", example = "5")
            @RequestParam(required = false)
            @Min(value = 1, message = "Rating filter must be between 1 and 5")
            @Max(value = 5, message = "Rating filter must be between 1 and 5")
            Integer rating,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..50)", example = "10")
            @RequestParam(defaultValue = "" + ReviewServiceImpl.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = ReviewServiceImpl.MAX_PAGE_SIZE, message = "Page size must not exceed " + ReviewServiceImpl.MAX_PAGE_SIZE)
            int size,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        Sort sort = PaginationUtils.parseSort(
                httpRequest.getParameterValues("sort"),
                DEFAULT_SORT,
                ALLOWED_SORT_FIELDS,
                "review"
        );
        PageRequest pageable = PageRequest.of(page, size, sort);
        RecipeReviewListResponse result = reviewService.getRecipeReviews(
                recipeId,
                InteractionControllerSupport.optionalPrincipalId(principal),
                rating,
                pageable
        );
        return ResponseEntity.ok(ApiResponse.ok("Recipe reviews retrieved successfully", result));
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Create a review and rating for a published recipe",
            description = "Creates one active review per user per recipe, blocks recipe authors from reviewing their own recipes (`422 SELF_REVIEW_NOT_ALLOWED`), and recomputes `recipe_engagement_stats` without mutating `recipes.version`."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Recipe review created"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid payload or disallowed HTML markup", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled user account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found (`RECIPE_NOT_FOUND`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "User already has an active review (`REVIEW_ALREADY_EXISTS`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe not published (`RECIPE_NOT_PUBLIC`) or self-review (`SELF_REVIEW_NOT_ALLOWED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header in seconds (`RATE_LIMIT_EXCEEDED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeReviewResponse>> createReview(
            @Parameter(description = "Published recipe UUID", required = true)
            @PathVariable UUID recipeId,
            @Valid @RequestBody CreateRecipeReviewRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = InteractionControllerSupport.requirePrincipalId(principal);
        interactionRateLimitGuard.guardInteractionWrite(currentUserId, httpRequest);
        RecipeReviewResponse created = reviewService.createReview(recipeId, currentUserId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().build().toUri();
        return ResponseEntity.created(location)
                .body(ApiResponse.ok("Recipe review created successfully", created));
    }

    @PutMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Update the authenticated user's review on a published recipe",
            description = "Optimistically updates the caller's visible review (`version` required; `409 REVIEW_VERSION_CONFLICT` if stale). Hidden reviews return `422 REVIEW_HIDDEN_BY_MODERATION`."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe review updated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid payload or disallowed HTML markup", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled user account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe or active review not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Stale review version (`REVIEW_VERSION_CONFLICT`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Review is hidden (`REVIEW_HIDDEN_BY_MODERATION`) or recipe not published", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header in seconds (`RATE_LIMIT_EXCEEDED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeReviewResponse>> updateMyReview(
            @Parameter(description = "Published recipe UUID", required = true)
            @PathVariable UUID recipeId,
            @Valid @RequestBody UpdateRecipeReviewRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = InteractionControllerSupport.requirePrincipalId(principal);
        interactionRateLimitGuard.guardInteractionWrite(currentUserId, httpRequest);
        RecipeReviewResponse updated = reviewService.updateMyReview(recipeId, currentUserId, request);
        return ResponseEntity.ok(ApiResponse.ok("Recipe review updated successfully", updated));
    }

    @DeleteMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Soft-delete the authenticated user's visible review",
            description = "Soft-deletes the caller's visible review, frees the active uniqueness slot for future reviews, and recomputes `recipe_engagement_stats`. Hidden reviews cannot be deleted (`422 REVIEW_HIDDEN_BY_MODERATION`)."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe review deleted"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid recipe UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled user account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe or active review not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Hidden review cannot be deleted (`REVIEW_HIDDEN_BY_MODERATION`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header in seconds (`RATE_LIMIT_EXCEEDED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeReviewSummaryResponse>> deleteMyReview(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID recipeId,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = InteractionControllerSupport.requirePrincipalId(principal);
        interactionRateLimitGuard.guardInteractionWrite(currentUserId, httpRequest);
        RecipeReviewSummaryResponse summary = reviewService.deleteMyReview(recipeId, currentUserId);
        return ResponseEntity.ok(ApiResponse.ok("Recipe review deleted successfully", summary));
    }
}
