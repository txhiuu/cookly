package com.cookly.moderation.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.config.OpenApiConfig;
import com.cookly.moderation.dto.CreateReportRequest;
import com.cookly.moderation.dto.ReportReceiptResponse;
import com.cookly.moderation.security.ReportRateLimitGuard;
import com.cookly.moderation.service.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

/**
 * Authenticated user endpoint for submitting content moderation reports against publicly visible resources.
 */
@RestController
@RequestMapping("/api/v1/reports")
@Validated
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Content Reports",
        description = "Authenticated content reporting endpoints for published recipes, visible reviews, active comments, and community showcase posts"
)
public class ReportController {

    private final ReportService reportService;
    private final ReportRateLimitGuard reportRateLimitGuard;

    public ReportController(ReportService reportService, ReportRateLimitGuard reportRateLimitGuard) {
        this.reportService = reportService;
        this.reportRateLimitGuard = reportRateLimitGuard;
    }

    @PostMapping
    @Operation(
            summary = "Submit a content moderation report",
            description = "Files a moderation report for `RECIPE`, `REVIEW`, `COMMENT`, `COMMUNITY_COMMENT`, or `COMMUNITY_POST`. Preserves a target content snapshot, rejects self-reports (`422 SELF_REPORT_NOT_ALLOWED`), prevents duplicate open reports by the same reporter (`409 REPORT_ALREADY_OPEN`), and never auto-hides targets or deducts recipe ratings before Admin review."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Report submitted successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid payload or HTML markup in reasonDetail", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Locked or disabled account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Reported target does not exist or is not publicly visible", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Active report already exists for this user and target (`REPORT_ALREADY_OPEN`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Reporter owns the target content (`SELF_REPORT_NOT_ALLOWED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "429",
                    description = "Rate limit exceeded (`RATE_LIMIT_EXCEEDED`)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<ReportReceiptResponse>> createReport(
            @Valid @RequestBody CreateReportRequest request,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        UUID reporterId = principal.getId();
        reportRateLimitGuard.guardReportCreate(reporterId, httpRequest);
        ReportReceiptResponse created = reportService.createReport(reporterId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/admin/moderation/reports/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location)
                .body(ApiResponse.ok("Report submitted successfully", created));
    }
}
