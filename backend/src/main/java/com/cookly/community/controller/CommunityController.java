package com.cookly.community.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.community.dto.CommunityCommentDeletionResponse;
import com.cookly.community.dto.CommunityCommentResponse;
import com.cookly.community.dto.CommunityPostResponse;
import com.cookly.community.dto.CreateCommunityCommentRequest;
import com.cookly.community.dto.CreateCommunityPostRequest;
import com.cookly.community.dto.UpdateCommunityCommentRequest;
import com.cookly.community.dto.UpdateCommunityPostRequest;
import com.cookly.community.security.CommunityRateLimitGuard;
import com.cookly.community.service.CommunityService;
import com.cookly.community.service.CommunityServiceImpl;
import com.cookly.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;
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
 * REST endpoints for recipe-linked Community Showcase posts and 2-level comments.
 */
@RestController
@RequestMapping("/api/v1/community")
@Validated
@Tag(
        name = "Community Showcase",
        description = "Public read and authenticated authoring/discussion endpoints for recipe-linked Community Showcase posts"
)
public class CommunityController {

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "id");

    private final CommunityService communityService;
    private final CommunityRateLimitGuard communityRateLimitGuard;

    public CommunityController(
            CommunityService communityService,
            CommunityRateLimitGuard communityRateLimitGuard
    ) {
        this.communityService = communityService;
        this.communityRateLimitGuard = communityRateLimitGuard;
    }

    @GetMapping("/posts")
    @SecurityRequirements
    @Operation(
            summary = "List active Community Showcase posts",
            description = "Public (GUEST) endpoint returning active recipe-linked community showcase posts ordered newest-first (`createdAt,desc`), with optional `recipeId` filter and `recipeAvailable` indicator.",
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Optional sort (`createdAt,desc|asc`). Default: `createdAt,desc`.",
                            schema = @Schema(type = "string", example = "createdAt,desc")
                    )
            }
    )
    public ResponseEntity<ApiResponse<List<CommunityPostResponse>>> listPosts(
            @Parameter(description = "Optional linked recipe UUID filter")
            @RequestParam(required = false) UUID recipeId,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @RequestParam(defaultValue = "" + CommunityServiceImpl.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = CommunityServiceImpl.MAX_PAGE_SIZE, message = "Page size must not exceed " + CommunityServiceImpl.MAX_PAGE_SIZE)
            int size,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request != null ? request.getParameterValues("sort") : null,
                DEFAULT_SORT,
                ALLOWED_SORT_FIELDS,
                "post"
        );
        Page<CommunityPostResponse> result = communityService.getPosts(recipeId, PageRequest.of(page, size, sort));
        return ResponseEntity.ok(ApiResponse.ok(
                "Community posts retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @GetMapping("/posts/{postId}")
    @SecurityRequirements
    @Operation(
            summary = "Get active Community Showcase post detail",
            description = "Public (GUEST) endpoint returning details of an active showcase post. Hidden or soft-deleted posts return `404 COMMUNITY_POST_NOT_FOUND`."
    )
    public ResponseEntity<ApiResponse<CommunityPostResponse>> getPostById(
            @Parameter(description = "Community post UUID", required = true)
            @PathVariable UUID postId
    ) {
        CommunityPostResponse post = communityService.getPostById(postId);
        return ResponseEntity.ok(ApiResponse.ok("Community post retrieved successfully", post));
    }

    @PostMapping("/posts")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Create a recipe-linked Community Showcase post",
            description = "Creates a community showcase post linked strictly to a `PUBLISHED` recipe (`422 RECIPE_NOT_PUBLIC` otherwise), atomically binding 0–4 staged `COMMUNITY_POST_IMAGE` media assets. Protected by distributed `COMMUNITY_WRITE` rate limiting."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Community post created successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error, HTML markup, or media scope mismatch", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Account locked/disabled or attempting to claim another user's staged media asset", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Linked recipe not found (`RECIPE_NOT_FOUND`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Linked recipe is not published (`RECIPE_NOT_PUBLIC`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "429",
                    description = "Rate limit exceeded; check Retry-After header",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<CommunityPostResponse>> createPost(
            @Valid @RequestBody CreateCommunityPostRequest request,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        communityRateLimitGuard.guardCommunityWrite(userId, httpRequest);
        CommunityPostResponse created = communityService.createPost(userId, isAdmin(principal), request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{postId}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location)
                .body(ApiResponse.ok("Community post created successfully", created));
    }

    @PutMapping("/posts/{postId}")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Edit an active Community Showcase post",
            description = "Author-only optimistic update (`version` match required -> `409 COMMUNITY_POST_VERSION_CONFLICT`). Reconciles retained, added, and removed `COMMUNITY_POST_IMAGE` media assets atomically."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Community post updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error, HTML markup, or media scope mismatch", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Not the post author or inactive account or unowned media asset", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Community post not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Version conflict (`COMMUNITY_POST_VERSION_CONFLICT`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Moderated post cannot be edited", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<CommunityPostResponse>> updatePost(
            @Parameter(description = "Community post UUID", required = true)
            @PathVariable UUID postId,
            @Valid @RequestBody UpdateCommunityPostRequest request,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        communityRateLimitGuard.guardCommunityWrite(userId, httpRequest);
        CommunityPostResponse updated = communityService.updatePost(postId, userId, isAdmin(principal), request);
        return ResponseEntity.ok(ApiResponse.ok("Community post updated successfully", updated));
    }

    @DeleteMapping("/posts/{postId}")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Soft-delete a Community Showcase post",
            description = "Permits the post author (when ACTIVE) or `ROLE_ADMIN` to soft-delete a showcase post while retaining historical media asset rows."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Community post deleted successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid post UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Not authorized to delete post or inactive account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Community post not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Moderated post cannot be deleted by author", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<Void>> deletePost(
            @Parameter(description = "Community post UUID", required = true)
            @PathVariable UUID postId,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        communityRateLimitGuard.guardCommunityWrite(userId, httpRequest);
        communityService.deletePost(postId, userId, isAdmin(principal));
        return ResponseEntity.ok(ApiResponse.ok("Community post deleted successfully"));
    }

    @GetMapping("/posts/{postId}/comments")
    @SecurityRequirements
    @Operation(
            summary = "List paginated 2-level comments on a Community Showcase post",
            description = "Public (GUEST) endpoint returning root comments paired with batch-loaded chronological replies (`createdAt,asc`). Placeholders mask author and content.",
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Optional root comment sort (`createdAt,desc|asc`). Default: `createdAt,desc`.",
                            schema = @Schema(type = "string", example = "createdAt,desc")
                    )
            }
    )
    public ResponseEntity<ApiResponse<List<CommunityCommentResponse>>> listPostComments(
            @Parameter(description = "Community post UUID", required = true)
            @PathVariable UUID postId,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @RequestParam(defaultValue = "" + CommunityServiceImpl.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = CommunityServiceImpl.MAX_PAGE_SIZE, message = "Page size must not exceed " + CommunityServiceImpl.MAX_PAGE_SIZE)
            int size,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request != null ? request.getParameterValues("sort") : null,
                DEFAULT_SORT,
                ALLOWED_SORT_FIELDS,
                "comment"
        );
        Page<CommunityCommentResponse> result = communityService.listPostComments(
                postId,
                PageRequest.of(page, size, sort)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Community post comments retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @PostMapping("/posts/{postId}/comments")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Create a root comment or level-1 reply on a Community Showcase post",
            description = "Creates a level-0 root comment or level-1 reply on an active post (`COMMENT_MAX_DEPTH_EXCEEDED` on level-2 replies, `COMMENT_PARENT_TARGET_MISMATCH` on cross-post parent)."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Community comment created successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error, HTML markup, depth limit, or parent target mismatch", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Community post or parent comment not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Post inactive or parent comment unavailable for replies", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<CommunityCommentResponse>> createPostComment(
            @Parameter(description = "Community post UUID", required = true)
            @PathVariable UUID postId,
            @Valid @RequestBody CreateCommunityCommentRequest request,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        communityRateLimitGuard.guardCommunityWrite(userId, httpRequest);
        CommunityCommentResponse created = communityService.createPostComment(postId, userId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/community/comments/{commentId}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location)
                .body(ApiResponse.ok("Community comment created successfully", created));
    }

    @PutMapping("/comments/{commentId}")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Edit an active Community Showcase comment",
            description = "Author-only optimistic edit requiring matching `version`."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Community comment updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error or HTML markup", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Not comment author or inactive account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Comment not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Version conflict (`COMMENT_VERSION_CONFLICT`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Placeholder or moderated comments cannot be edited", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<CommunityCommentResponse>> updatePostComment(
            @Parameter(description = "Community comment UUID", required = true)
            @PathVariable UUID commentId,
            @Valid @RequestBody UpdateCommunityCommentRequest request,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        communityRateLimitGuard.guardCommunityWrite(userId, httpRequest);
        CommunityCommentResponse updated = communityService.updatePostComment(commentId, userId, request);
        return ResponseEntity.ok(ApiResponse.ok("Community comment updated successfully", updated));
    }

    @DeleteMapping("/comments/{commentId}")
    @PreAuthorize("isAuthenticated()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    @Operation(
            summary = "Delete a Community Showcase comment",
            description = "Author-only deletion preserving level-1 active replies via `DELETED_PLACEHOLDER` when deleting a root comment and collapsing empty placeholders when the last reply disappears."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Community comment deleted successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid comment UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Not comment author or inactive account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Comment not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Placeholder or moderated comments cannot be deleted", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<CommunityCommentDeletionResponse>> deletePostComment(
            @Parameter(description = "Community comment UUID", required = true)
            @PathVariable UUID commentId,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        communityRateLimitGuard.guardCommunityWrite(userId, httpRequest);
        CommunityCommentDeletionResponse deleted = communityService.deletePostComment(commentId, userId);
        return ResponseEntity.ok(ApiResponse.ok("Community comment deleted successfully", deleted));
    }

    private static UUID requirePrincipalId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }

    private static boolean isAdmin(CooklyUserPrincipal principal) {
        return principal != null && principal.getAuthorities() != null
                && principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
    }
}
