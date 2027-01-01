package com.cookly.interaction.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.util.HttpPreconditionSupport;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.interaction.dto.AdminReviewDetailResponse;
import com.cookly.interaction.dto.RestoreReviewRequest;
import com.cookly.interaction.dto.ReviewModerationLogResponse;
import com.cookly.interaction.service.ReviewEtagSupport;
import com.cookly.interaction.service.ReviewModerationService;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Administrative ({@code ROLE_ADMIN}) review moderation endpoints implementing R1-OPEN-01
 * conditional review restore with strong HTTP {@code ETag} / {@code If-Match}.
 */
@RestController
@RequestMapping("/api/v1/admin/moderation/reviews")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Admin Review Moderation",
        description = "Administrative (ROLE_ADMIN) review detail, conditional restore (If-Match ETag), and V14 review audit endpoints"
)
public class AdminModerationReviewController {

    private final ReviewModerationService reviewModerationService;

    public AdminModerationReviewController(ReviewModerationService reviewModerationService) {
        this.reviewModerationService = reviewModerationService;
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get review moderation detail with strong ETag (Admin)",
            description = "Retrieves the full administrative view of a recipe review (including hidden or user-deleted state) and exposes the current strong `ETag` (`\"rev-<32hex>\"`) required for conditional restore.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Review detail retrieved successfully",
                    headers = @Header(name = HttpHeaders.ETAG, description = "Strong ETag representing current review moderation revision", schema = @Schema(type = "string"))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid review UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Review not found (`REVIEW_NOT_FOUND`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<AdminReviewDetailResponse>> getReviewDetail(
            @Parameter(description = "Review UUID", required = true)
            @PathVariable UUID id
    ) {
        AdminReviewDetailResponse detail = reviewModerationService.getAdminReviewDetail(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, ReviewEtagSupport.fromDetailResponse(detail))
                .body(ApiResponse.ok("Review retrieved successfully", detail));
    }

    @PatchMapping("/{id}/restore")
    @Operation(
            summary = "Restore a moderation-hidden review to VISIBLE (Admin)",
            description = "Transitions a `HIDDEN_BY_MODERATION` review back to `VISIBLE`, acquires `recipe_engagement_stats FOR UPDATE` before `reviews FOR UPDATE`, recomputes visible recipe ratings in the same transaction without altering `recipes.version`, and records an immutable `RESTORE_REVIEW` log in `moderation_logs`. Rejects user-deleted reviews (`422 REVIEW_DELETED_CANNOT_BE_RESTORED`) and requires a matching strong HTTP `If-Match` ETag.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Review restored successfully",
                    headers = @Header(name = HttpHeaders.ETAG, description = "Updated strong entity-tag after restoration", schema = @Schema(type = "string"))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID, HTML in reason, or malformed If-Match (`INVALID_IF_MATCH`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Review not found (`REVIEW_NOT_FOUND`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "412", description = "Stale If-Match ETag (`PRECONDITION_FAILED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "User soft-deleted (`REVIEW_DELETED_CANNOT_BE_RESTORED`) or not hidden (`REVIEW_NOT_HIDDEN`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "428", description = "Missing or blank If-Match header (`PRECONDITION_REQUIRED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<AdminReviewDetailResponse>> restoreReview(
            @Parameter(description = "Review UUID", required = true)
            @PathVariable UUID id,
            @Parameter(
                    name = HttpHeaders.IF_MATCH,
                    in = ParameterIn.HEADER,
                    description = "Strong ETag retrieved from GET /api/v1/admin/moderation/reviews/{id}",
                    required = true,
                    schema = @Schema(type = "string")
            )
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody(required = false) RestoreReviewRequest request,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        AdminReviewDetailResponse restored = reviewModerationService.restoreModeratedReview(
                id,
                InteractionControllerSupport.requirePrincipalId(principal),
                HttpPreconditionSupport.resolveIfMatchHeader(ifMatch, httpRequest),
                request
        );
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, ReviewEtagSupport.fromDetailResponse(restored))
                .body(ApiResponse.ok("Review restored successfully", restored));
    }

    @GetMapping("/{id}/moderation-logs")
    @Operation(
            summary = "Get immutable review-restore moderation logs (Admin)",
            description = "Returns paginated append-only `RESTORE_REVIEW` history entries recorded in `moderation_logs` (V14) for the specified review.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    public ResponseEntity<ApiResponse<List<ReviewModerationLogResponse>>> getReviewModerationLogs(
            @Parameter(description = "Review UUID", required = true)
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = PaginationUtils.MAX_PAGE_SIZE, message = "Page size must not exceed " + PaginationUtils.MAX_PAGE_SIZE)
            int size
    ) {
        Page<ReviewModerationLogResponse> result = reviewModerationService.getReviewModerationLogs(
                id,
                PageRequest.of(page, size)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Review moderation logs retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }
}
