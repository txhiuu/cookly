package com.cookly.interaction.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.interaction.dto.CommentDeletionResponse;
import com.cookly.interaction.dto.CreateRecipeCommentRequest;
import com.cookly.interaction.dto.RecipeCommentResponse;
import com.cookly.interaction.dto.UpdateRecipeCommentRequest;
import com.cookly.interaction.security.InteractionRateLimitGuard;
import com.cookly.interaction.service.CommentService;
import com.cookly.interaction.service.CommentServiceImpl;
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
 * REST API endpoints for 2-level recipe discussion comments and replies.
 */
@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(
        name = "Recipe Comments",
        description = "Public read and authenticated 2-level comment/reply endpoints for published recipes"
)
public class CommentController {

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "id");

    private final CommentService commentService;
    private final InteractionRateLimitGuard interactionRateLimitGuard;

    public CommentController(
            CommentService commentService,
            InteractionRateLimitGuard interactionRateLimitGuard
    ) {
        this.commentService = commentService;
        this.interactionRateLimitGuard = interactionRateLimitGuard;
    }

    @GetMapping("/recipes/{recipeId}/comments")
    @SecurityRequirements
    @Operation(
            summary = "List paginated 2-level recipe comments",
            description = "Public (GUEST) endpoint returning root comments paired with batch-loaded active replies sorted chronologically (`createdAt,asc`). Placeholders (`DELETED_PLACEHOLDER`, `HIDDEN_BY_MODERATION`) return `placeholder=true` with `content=null` while preserving replies.",
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Optional root comment sort (`createdAt,desc|asc`). Default: `createdAt,desc`.",
                            schema = @Schema(type = "string", example = "createdAt,desc")
                    )
            }
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Recipe comments retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid recipe UUID, pagination, or sort field", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Published recipe not found (`RECIPE_NOT_FOUND`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<RecipeCommentResponse>>> listComments(
            @Parameter(description = "Published recipe UUID", required = true)
            @PathVariable UUID recipeId,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..30)", example = "10")
            @RequestParam(defaultValue = "" + CommentServiceImpl.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = CommentServiceImpl.MAX_PAGE_SIZE, message = "Page size must not exceed " + CommentServiceImpl.MAX_PAGE_SIZE)
            int size,
            HttpServletRequest httpRequest
    ) {
        Sort sort = PaginationUtils.parseSort(
                httpRequest.getParameterValues("sort"),
                DEFAULT_SORT,
                ALLOWED_SORT_FIELDS,
                "comment"
        );
        PageRequest pageable = PageRequest.of(page, size, sort);
        Page<RecipeCommentResponse> result = commentService.listRecipeComments(recipeId, pageable);
        return ResponseEntity.ok(ApiResponse.ok(
                "Recipe comments retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @PostMapping("/recipes/{recipeId}/comments")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Create a root comment or level-1 reply on a published recipe",
            description = "Creates a root comment when `parentId` is omitted or a level-1 reply when `parentId` points to an `ACTIVE` root comment of the same recipe. Replies to replies (`400 COMMENT_MAX_DEPTH_EXCEEDED`), cross-recipe parents (`400 COMMENT_PARENT_TARGET_MISMATCH`), and placeholder/hidden parents (`422 COMMENT_PARENT_UNAVAILABLE`) are rejected."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Comment created"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error, HTML markup, max depth exceeded, or cross-recipe parent", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled user account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Recipe or parent comment not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Recipe not published or parent comment unavailable", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header in seconds (`RATE_LIMIT_EXCEEDED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeCommentResponse>> createComment(
            @Parameter(description = "Published recipe UUID", required = true)
            @PathVariable UUID recipeId,
            @Valid @RequestBody CreateRecipeCommentRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = InteractionControllerSupport.requirePrincipalId(principal);
        interactionRateLimitGuard.guardInteractionWrite(currentUserId, httpRequest);
        RecipeCommentResponse created = commentService.createComment(recipeId, currentUserId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().build().toUri();
        return ResponseEntity.created(location)
                .body(ApiResponse.ok("Comment created successfully", created));
    }

    @PutMapping("/comments/{commentId}")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Edit an active recipe comment owned by the caller",
            description = "Optimistically updates comment text (`version` required; `409 COMMENT_VERSION_CONFLICT` on mismatch). Non-owners receive `403 FORBIDDEN`."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Comment updated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid payload or disallowed HTML markup", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Not comment author or inactive account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Comment not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Stale comment version (`COMMENT_VERSION_CONFLICT`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Comment is placeholder or moderated", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header in seconds (`RATE_LIMIT_EXCEEDED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<RecipeCommentResponse>> updateComment(
            @Parameter(description = "Comment UUID", required = true)
            @PathVariable UUID commentId,
            @Valid @RequestBody UpdateRecipeCommentRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = InteractionControllerSupport.requirePrincipalId(principal);
        interactionRateLimitGuard.guardInteractionWrite(currentUserId, httpRequest);
        RecipeCommentResponse updated = commentService.updateComment(commentId, currentUserId, request);
        return ResponseEntity.ok(ApiResponse.ok("Comment updated successfully", updated));
    }

    @DeleteMapping("/comments/{commentId}")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Delete an active recipe comment owned by the caller",
            description = "Locks the comment thread under `FOR UPDATE`. Root comments with active replies transition to `DELETED_PLACEHOLDER` (`content=null`, `deletedMode=PLACEHOLDER`); comments without active replies are soft-deleted (`deletedMode=REMOVED`)."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Comment deleted or transitioned to placeholder"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid comment UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Not comment author or inactive account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Comment not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Comment is placeholder or moderated", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header in seconds (`RATE_LIMIT_EXCEEDED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<CommentDeletionResponse>> deleteComment(
            @Parameter(description = "Comment UUID", required = true)
            @PathVariable UUID commentId,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        UUID currentUserId = InteractionControllerSupport.requirePrincipalId(principal);
        interactionRateLimitGuard.guardInteractionWrite(currentUserId, httpRequest);
        CommentDeletionResponse outcome = commentService.deleteComment(commentId, currentUserId);
        return ResponseEntity.ok(ApiResponse.ok("Comment deleted successfully", outcome));
    }
}
