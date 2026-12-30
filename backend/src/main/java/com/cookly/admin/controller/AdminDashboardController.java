package com.cookly.admin.controller;

import com.cookly.admin.dto.AdminDashboardSummaryResponse;
import com.cookly.admin.service.AdminDashboardService;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative (ROLE_ADMIN) dashboard summary analytics endpoint.
 */
@RestController
@RequestMapping("/api/v1/admin/dashboard")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Admin Dashboard",
        description = "Administrative (ROLE_ADMIN) aggregated platform analytics and moderation queue summary endpoints"
)
public class AdminDashboardController {

    private static final int DEFAULT_QUEUE_LIMIT = 5;
    private static final int MAX_QUEUE_LIMIT = 20;

    private final AdminDashboardService adminDashboardService;

    public AdminDashboardController(AdminDashboardService adminDashboardService) {
        this.adminDashboardService = adminDashboardService;
    }

    @GetMapping("/summary")
    @Operation(
            summary = "Get administrative dashboard summary analytics (Admin)",
            description = "Returns aggregate metrics across recipes, users, catalog taxonomies, media asset lifecycle states, and the oldest PENDING_REVIEW moderation queue items.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Dashboard summary retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid queueLimit parameter (must be between 1 and 20)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<AdminDashboardSummaryResponse>> getSummary(
            @Parameter(description = "Maximum number of oldest PENDING_REVIEW recipes to include (1..20)", example = "5")
            @RequestParam(name = "queueLimit", defaultValue = "" + DEFAULT_QUEUE_LIMIT)
            @Min(value = 1, message = "queueLimit must be at least 1")
            @Max(value = MAX_QUEUE_LIMIT, message = "queueLimit must not exceed " + MAX_QUEUE_LIMIT)
            int queueLimit
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Dashboard summary retrieved successfully",
                adminDashboardService.getSummary(queueLimit)
        ));
    }
}
