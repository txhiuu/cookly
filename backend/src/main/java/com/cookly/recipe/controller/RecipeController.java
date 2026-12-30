package com.cookly.recipe.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.config.OpenApiConfig;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.security.RecipeRateLimitGuard;
import com.cookly.recipe.service.RecipeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

/**
 * Authenticated USER recipe authoring and owner lifecycle controller.
 * Author identity is strictly derived from server-side {@link CooklyUserPrincipal}.
 */
@RestController
@RequestMapping("/api/v1/recipes")
@Validated
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Recipes (Authoring)",
        description = "Authenticated USER recipe authoring, editing, moderation submission, and owner deletion endpoints"
)
public class RecipeController {

    private final RecipeService recipeService;
    private final RecipeRateLimitGuard recipeRateLimitGuard;

    public RecipeController(
            RecipeService recipeService,
            RecipeRateLimitGuard recipeRateLimitGuard
    ) {
        this.recipeService = recipeService;
        this.recipeRateLimitGuard = recipeRateLimitGuard;
    }

    @PostMapping
    @Operation(
            summary = "Create a new recipe draft",
            description = "Authenticated endpoint creating a user-submitted recipe in `DRAFT` status (`USER_SUBMISSION`). Author ID is resolved strictly from the verified JWT principal; clients cannot assign `authorId`, `status`, or review fields.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Recipe draft created successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failure, unsafe HTML/URL, inactive reference, or invalid unit/steps/images", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled user account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Referenced category or ingredient not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate recipe code, active slug, or tag slug conflict", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Recipe write rate limit exceeded; check Retry-After header", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> createRecipe(
            @Valid @RequestBody CreateRecipeRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = requirePrincipalId(principal);
        recipeRateLimitGuard.guardRecipeWrite(currentUserId, httpRequest);
        RecipeDetailResponse created = recipeService.createUserRecipe(currentUserId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location)
                .body(ApiResponse.ok("Recipe created successfully", created));
    }

    @PutMapping("/{id}")
    @Operation(
            summary = "Update own editable recipe",
            description = "Updates a recipe owned by the authenticated caller when in `DRAFT` or `REJECTED` status. Requires matching `version` for optimistic concurrency control. Non-owners receive HTTP 403; non-editable statuses (`PENDING_REVIEW`, `PUBLISHED`, `ARCHIVED`) return HTTP 422.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failure, invalid UUID, unsafe content, or newly added inactive reference", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Caller is not the recipe author or account is not active", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe or newly referenced catalog item not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate active slug, tag conflict, or stale recipe version (RECIPE_VERSION_CONFLICT)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe is not editable in its current status", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Recipe write rate limit exceeded; check Retry-After header", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> updateRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Valid @RequestBody UpdateRecipeRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = requirePrincipalId(principal);
        recipeRateLimitGuard.guardRecipeWrite(currentUserId, httpRequest);
        RecipeDetailResponse updated = recipeService.updateUserRecipe(id, currentUserId, request);
        return ResponseEntity.ok(ApiResponse.ok("Recipe updated successfully", updated));
    }

    @PostMapping("/{id}/submit-review")
    @Operation(
            summary = "Submit own recipe for moderation review",
            description = "Transitions an owned `DRAFT` or `REJECTED` recipe into `PENDING_REVIEW` after verifying at least 1 ingredient and 1 cooking step, clearing previous rejection metadata.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe submitted for review successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Caller is not the recipe author or account is not active", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Invalid lifecycle transition or incomplete recipe content", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Recipe write rate limit exceeded; check Retry-After header", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeDetailResponse>> submitForReview(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = requirePrincipalId(principal);
        recipeRateLimitGuard.guardRecipeWrite(currentUserId, httpRequest);
        RecipeDetailResponse submitted = recipeService.submitForReview(id, currentUserId);
        return ResponseEntity.ok(ApiResponse.ok("Recipe submitted for review", submitted));
    }

    @DeleteMapping("/{id}")
    @Operation(
            summary = "Soft delete own recipe",
            description = "Soft-deletes an owned recipe (`deletedAt = now`), hiding it from public queries and releasing its active URL slug while preserving `recipeCode` uniqueness.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe soft-deleted successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Caller is not the recipe author or account is not active", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe not found or already soft-deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Recipe write rate limit exceeded; check Retry-After header", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<Void>> deleteRecipe(
            @Parameter(description = "Recipe UUID", required = true)
            @PathVariable UUID id,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = requirePrincipalId(principal);
        recipeRateLimitGuard.guardRecipeWrite(currentUserId, httpRequest);
        recipeService.softDeleteUserRecipe(id, currentUserId);
        return ResponseEntity.ok(ApiResponse.ok("Recipe deleted successfully"));
    }

    private static UUID requirePrincipalId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }
}
