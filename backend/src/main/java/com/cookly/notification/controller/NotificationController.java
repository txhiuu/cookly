package com.cookly.notification.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.config.OpenApiConfig;
import com.cookly.notification.dto.NotificationDtos;
import com.cookly.notification.service.NotificationService;
import com.cookly.notification.service.NotificationServiceImpl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Authenticated Web In-App Notification Center REST API ({@code OPD-09} / {@code ADR-043}).
 * Supports lightweight unread polling ({@code Cache-Control: no-store}), paginated retrieval,
 * owner-scoped mark-as-read, and bulk mark-all-as-read.
 */
@RestController
@RequestMapping("/api/v1/notifications")
@Validated
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Notifications",
        description = "Authenticated in-app notifications polling, listing, and read-state management"
)
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/unread-count")
    @Operation(
            summary = "Get unread notification count for lightweight polling",
            description = "Returns the authenticated user's unread in-app notification count with Cache-Control: no-store."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Unread notification count retrieved"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Account locked or disabled", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<NotificationDtos.UnreadNotificationCountResponse>> getUnreadCount(
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(
                        "Unread notification count retrieved successfully",
                        notificationService.getUnreadCount(userId)
                ));
    }

    @GetMapping
    @Operation(
            summary = "List authenticated user's notifications with pagination",
            description = "Lists newest-first notifications owned strictly by the authenticated caller, supporting optional unreadOnly filter."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Notifications retrieved"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid pagination parameters", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Account locked or disabled", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<NotificationDtos.NotificationListResponse>> listNotifications(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @Parameter(description = "Return only unread notifications", example = "false")
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..50)", example = "20")
            @RequestParam(defaultValue = "" + NotificationServiceImpl.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = NotificationServiceImpl.MAX_PAGE_SIZE, message = "Page size must not exceed " + NotificationServiceImpl.MAX_PAGE_SIZE)
            int size
    ) {
        UUID userId = requirePrincipalId(principal);
        NotificationDtos.NotificationListResponse result = notificationService.listNotifications(
                userId,
                unreadOnly,
                page,
                size
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok("Notifications retrieved successfully", result));
    }

    @PatchMapping("/{id}/read")
    @Operation(
            summary = "Mark a single notification as read (Owner)",
            description = "Idempotently marks a notification owned by the caller as read. Returns 404 NOTIFICATION_NOT_FOUND when missing or owned by another user."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Notification marked as read"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid notification UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Account locked or disabled", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "NOTIFICATION_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<NotificationDtos.NotificationResponse>> markAsRead(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID id
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "Notification marked as read",
                notificationService.markAsRead(userId, id)
        ));
    }

    @PatchMapping("/read-all")
    @Operation(
            summary = "Mark all unread notifications as read",
            description = "Marks every unread notification belonging to the authenticated caller as read."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "All unread notifications marked as read"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Account locked or disabled", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<NotificationDtos.MarkAllNotificationsReadResponse>> markAllAsRead(
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "All unread notifications marked as read",
                notificationService.markAllAsRead(userId)
        ));
    }

    private static UUID requirePrincipalId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authenticated user principal is required");
        }
        return principal.getId();
    }
}
