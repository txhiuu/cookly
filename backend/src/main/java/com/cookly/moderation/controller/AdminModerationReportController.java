package com.cookly.moderation.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.HttpPreconditionSupport;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.moderation.dto.AdminModerationReportDetailResponse;
import com.cookly.moderation.dto.AdminModerationReportSummaryResponse;
import com.cookly.moderation.dto.ModerateReportRequest;
import com.cookly.moderation.entity.ReportReasonType;
import com.cookly.moderation.entity.ReportStatus;
import com.cookly.moderation.entity.ReportTargetType;
import com.cookly.moderation.service.ReportEtagSupport;
import com.cookly.moderation.service.ReportService;
import com.cookly.moderation.service.ReportServiceImpl;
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
import org.springframework.data.domain.Sort;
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
import java.util.Set;
import java.util.UUID;

/**
 * Administrative ({@code ROLE_ADMIN}) FIFO report triage and target moderation endpoints
 * protected by strong HTTP {@code ETag} / {@code If-Match} optimistic concurrency control.
 */
@RestController
@RequestMapping("/api/v1/admin/moderation/reports")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Admin Report Moderation",
        description = "Administrative (ROLE_ADMIN) FIFO moderation queue, report evidence detail, and conditional triage (If-Match ETag)"
)
public class AdminModerationReportController {

    private static final Sort DEFAULT_FIFO_SORT = Sort.by(
            Sort.Order.asc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "updatedAt", "status", "targetType", "id");

    private final ReportService reportService;

    public AdminModerationReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    @Operation(
            summary = "List and filter content moderation reports FIFO (Admin)",
            description = "Returns paginated user moderation reports sorted FIFO (`createdAt,asc`) by default, filterable by `status`, `targetType`, and `reasonType`.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME),
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Optional sort (`createdAt,asc|desc`, `updatedAt`, `status`, `targetType`). Default FIFO: `createdAt,asc`.",
                            schema = @Schema(type = "string", example = "createdAt,asc")
                    )
            }
    )
    public ResponseEntity<ApiResponse<List<AdminModerationReportSummaryResponse>>> listReports(
            @RequestParam(required = false) ReportStatus status,
            @RequestParam(required = false) ReportTargetType targetType,
            @RequestParam(required = false) ReportReasonType reasonType,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @RequestParam(defaultValue = "" + ReportServiceImpl.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = ReportServiceImpl.MAX_PAGE_SIZE, message = "Page size must not exceed " + ReportServiceImpl.MAX_PAGE_SIZE)
            int size,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request != null ? request.getParameterValues("sort") : null,
                DEFAULT_FIFO_SORT,
                ALLOWED_SORT_FIELDS,
                "report"
        );
        Page<AdminModerationReportSummaryResponse> result = reportService.getAdminReports(
                status,
                targetType,
                reasonType,
                PageRequest.of(page, size, sort)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Moderation reports retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get report detail with preserved evidence snapshot and strong ETag (Admin)",
            description = "Retrieves the full administrative view of a content report including preserved evidence snapshot, live target state, immutable `report_moderation_logs`, and strong `ETag` (`\"rpt-<32hex>\"`).",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Report detail retrieved successfully",
                    headers = @Header(name = HttpHeaders.ETAG, description = "Strong ETag representing current report state", schema = @Schema(type = "string"))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid report UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Report not found (`REPORT_NOT_FOUND`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<AdminModerationReportDetailResponse>> getReportDetail(
            @Parameter(description = "Moderation report UUID", required = true)
            @PathVariable UUID id
    ) {
        AdminModerationReportDetailResponse detail = reportService.getAdminReportDetail(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, ReportEtagSupport.fromDetailResponse(detail))
                .body(ApiResponse.ok("Moderation report retrieved successfully", detail));
    }

    @PatchMapping("/{id}")
    @Operation(
            summary = "Moderate or triage a content report (Admin)",
            description = "Applies `START_REVIEW`, `HIDE_TARGET`, `ARCHIVE_RECIPE`, or `DISMISS` using strong HTTP `If-Match` concurrency protection (`428` missing, `400` malformed, `412` stale). Hiding reviews locks `recipe_engagement_stats FOR UPDATE` before `reviews` without mutating `recipes.version`; archiving recipes writes both V8 `moderation_logs` and V15 `report_moderation_logs`.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Report moderated successfully",
                    headers = @Header(name = HttpHeaders.ETAG, description = "Updated strong entity-tag after moderation action", schema = @Schema(type = "string"))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID, HTML in note, or malformed If-Match (`INVALID_IF_MATCH`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Report or target not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "412", description = "Stale If-Match ETag (`PRECONDITION_FAILED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Invalid report state transition, disallowed action for targetType, or target already moderated/unavailable", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "428", description = "Missing or blank If-Match precondition header (`PRECONDITION_REQUIRED`)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<AdminModerationReportDetailResponse>> moderateReport(
            @Parameter(description = "Moderation report UUID", required = true)
            @PathVariable UUID id,
            @Parameter(
                    name = HttpHeaders.IF_MATCH,
                    in = ParameterIn.HEADER,
                    description = "Strong ETag retrieved from GET /api/v1/admin/moderation/reports/{id}",
                    required = true,
                    schema = @Schema(type = "string")
            )
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody ModerateReportRequest request,
            HttpServletRequest httpRequest,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        AdminModerationReportDetailResponse updated = reportService.moderateReport(
                id,
                principal.getId(),
                HttpPreconditionSupport.resolveIfMatchHeader(ifMatch, httpRequest),
                request
        );
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, ReportEtagSupport.fromDetailResponse(updated))
                .body(ApiResponse.ok("Moderation report updated successfully", updated));
    }
}
