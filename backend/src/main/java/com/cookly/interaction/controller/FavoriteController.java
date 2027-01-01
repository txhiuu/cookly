package com.cookly.interaction.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.interaction.dto.FavoriteRecipeItemResponse;
import com.cookly.interaction.dto.FavoriteToggleResponse;
import com.cookly.interaction.security.InteractionRateLimitGuard;
import com.cookly.interaction.service.FavoriteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Authenticated endpoints for saving, listing, and removing favorite recipes.
 */
@RestController
@RequestMapping("/api/v1/favorites")
@Validated
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Favorites",
        description = "Authenticated recipe bookmark management endpoints"
)
public class FavoriteController {

    private static final int MAX_FAVORITES_PAGE_SIZE = 50;
    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "id");

    private final FavoriteService favoriteService;
    private final InteractionRateLimitGuard interactionRateLimitGuard;

    public FavoriteController(
            FavoriteService favoriteService,
            InteractionRateLimitGuard interactionRateLimitGuard
    ) {
        this.favoriteService = favoriteService;
        this.interactionRateLimitGuard = interactionRateLimitGuard;
    }

    @GetMapping
    @Operation(
            summary = "List authenticated user's saved recipes",
            description = "Returns paginated favorites owned by the authenticated JWT principal. Archived or soft-deleted recipes include `recipeAvailable=false` when `includeUnavailable=true` so users can still inspect and remove stale bookmarks.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Favorites retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid pagination or sort parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled user account", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<FavoriteRecipeItemResponse>>> listFavorites(
            @Parameter(description = "Include archived or soft-deleted recipes flagged as unavailable", example = "true")
            @RequestParam(defaultValue = "true") boolean includeUnavailable,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..50)", example = "20")
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = MAX_FAVORITES_PAGE_SIZE, message = "Page size must not exceed " + MAX_FAVORITES_PAGE_SIZE)
            int size,
            @Parameter(description = "Sort expression (`createdAt,desc` or `createdAt,asc`)", example = "createdAt,desc")
            @RequestParam(required = false) String sort,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = requirePrincipalId(principal);
        if (page < 0) {
            throw new BadRequestException("Page index must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_FAVORITES_PAGE_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_FAVORITES_PAGE_SIZE);
        }
        Sort resolvedSort = PaginationUtils.parseSort(
                httpRequest.getParameterValues("sort"),
                DEFAULT_SORT,
                ALLOWED_SORT_FIELDS,
                "favorite"
        );
        PageRequest pageable = PageRequest.of(page, size, resolvedSort);
        Page<FavoriteRecipeItemResponse> favorites = favoriteService.listFavorites(
                currentUserId,
                includeUnavailable,
                pageable
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Favorites retrieved successfully",
                favorites.getContent(),
                PageMeta.from(favorites)
        ));
    }

    @PostMapping("/{recipeId}")
    @Operation(
            summary = "Add a published recipe to favorites (idempotent)",
            description = "Idempotently saves a `PUBLISHED`, non-deleted recipe for the authenticated caller and increments engagement stats without mutating `recipes.version`.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe saved to favorites"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid recipe UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled user account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe is not published (`RECIPE_NOT_PUBLIC`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Interaction write rate limit exceeded", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<FavoriteToggleResponse>> addFavorite(
            @Parameter(description = "Published recipe UUID", required = true)
            @PathVariable UUID recipeId,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = requirePrincipalId(principal);
        interactionRateLimitGuard.guardInteractionWrite(currentUserId, httpRequest);
        FavoriteToggleResponse outcome = favoriteService.addFavorite(currentUserId, recipeId);
        return ResponseEntity.ok(ApiResponse.ok("Recipe saved to favorites", outcome));
    }

    @DeleteMapping("/{recipeId}")
    @Operation(
            summary = "Remove a recipe from favorites (idempotent)",
            description = "Idempotently removes a saved bookmark even when the target recipe has been archived or soft-deleted, decrementing engagement stats only when a bookmark existed.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe removed from favorites"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid recipe UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled user account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Interaction write rate limit exceeded", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<FavoriteToggleResponse>> removeFavorite(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID recipeId,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = requirePrincipalId(principal);
        interactionRateLimitGuard.guardInteractionWrite(currentUserId, httpRequest);
        FavoriteToggleResponse outcome = favoriteService.removeFavorite(currentUserId, recipeId);
        return ResponseEntity.ok(ApiResponse.ok("Recipe removed from favorites", outcome));
    }

    private static UUID requirePrincipalId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }
}
