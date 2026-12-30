package com.cookly.admin.controller;

import com.cookly.admin.dto.UpdateAdminUserRolesRequest;
import com.cookly.admin.dto.UpdateAdminUserStatusRequest;
import com.cookly.admin.service.AdminUserService;
import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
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
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Administrative (ROLE_ADMIN) user listing, account status, and role governance endpoints.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Admin Users",
        description = "Administrative (ROLE_ADMIN) user directory search, account locking/disabling, and RBAC role assignment endpoints"
)
public class AdminUserController {

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ADMIN_USER_SORT_FIELDS = Set.of(
            "createdAt",
            "updatedAt",
            "email",
            "username",
            "fullName",
            "status",
            "emailVerified",
            "lastLoginAt",
            "id"
    );

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    @Operation(
            summary = "List and filter platform users (Admin)",
            description = "Returns paginated non-deleted users with RBAC roles and safe profile metadata; never exposes password hashes or auth tokens.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME),
            parameters = {
                    @Parameter(
                            name = "sort",
                            in = ParameterIn.QUERY,
                            description = "Sorting criteria in `property,(asc|desc)` format (repeatable). Allowed fields: `createdAt`, `updatedAt`, `email`, `username`, `fullName`, `status`, `emailVerified`, `lastLoginAt`, `id`. Default: `createdAt,desc`, `id,asc`.",
                            schema = @Schema(type = "string", example = "createdAt,desc")
                    )
            }
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Users retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid filter, pagination, or unsupported sort field", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<UserResponse>>> listUsers(
            @Parameter(description = "Optional keyword matching email, username, or fullName (case-insensitive)")
            @RequestParam(name = "q", required = false)
            String q,
            @Parameter(description = "Optional account status filter")
            @RequestParam(name = "status", required = false)
            UserStatus status,
            @Parameter(description = "Optional assigned role filter")
            @RequestParam(name = "role", required = false)
            RoleName role,
            @Parameter(description = "Optional email verification status filter")
            @RequestParam(name = "emailVerified", required = false)
            Boolean emailVerified,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..100)", example = "20")
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = PaginationUtils.MAX_PAGE_SIZE, message = "Page size must not exceed " + PaginationUtils.MAX_PAGE_SIZE)
            int size,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request.getParameterValues("sort"),
                DEFAULT_SORT,
                ADMIN_USER_SORT_FIELDS,
                "user"
        );
        Page<UserResponse> result = adminUserService.searchUsers(
                q,
                status,
                role,
                emailVerified,
                PageRequest.of(page, size, sort)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Users retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get user detail by UUID (Admin)",
            description = "Retrieves safe account metadata and assigned roles for a non-deleted user.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "User retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID path parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "User not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<UserResponse>> getUser(
            @Parameter(description = "Target user UUID", required = true)
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(ApiResponse.ok("User retrieved successfully", adminUserService.getUser(id)));
    }

    @PatchMapping("/{id}/status")
    @Operation(
            summary = "Update user account status (Admin)",
            description = "Transitions a user account among `ACTIVE`, `LOCKED`, and `DISABLED`. Requires matching `expectedAdminVersion` (409 `USER_VERSION_CONFLICT` when stale), enforces self-lock/disable protection (422), last-active-admin protection (409 `LAST_ACTIVE_ADMIN_REQUIRED`), bumps `adminVersion` & `authVersion` on effective mutations, and revokes active refresh tokens when locking or disabling.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "User status updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID, missing/negative expectedAdminVersion, or invalid request payload", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "User not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Stale expectedAdminVersion (USER_VERSION_CONFLICT) or cannot lock/disable the last active administrator (LAST_ACTIVE_ADMIN_REQUIRED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Administrator cannot lock or disable their own account (SELF_ADMIN_ACTION_NOT_ALLOWED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<UserResponse>> updateUserStatus(
            @Parameter(description = "Target user UUID", required = true)
            @PathVariable UUID id,
            @Valid @RequestBody UpdateAdminUserStatusRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UserResponse updated = adminUserService.updateUserStatus(
                id,
                request.status(),
                request.expectedAdminVersion(),
                requireAdminId(principal)
        );
        return ResponseEntity.ok(ApiResponse.ok("User status updated successfully", updated));
    }

    @PutMapping("/{id}/roles")
    @Operation(
            summary = "Replace user assigned roles (Admin)",
            description = "Atomically replaces the user's RBAC role set (`USER`, `ADMIN`). Requires matching `expectedAdminVersion` (409 `USER_VERSION_CONFLICT` when stale), enforces self-demote protection (422), concurrent-safe last-active-admin protection (409 `LAST_ACTIVE_ADMIN_REQUIRED`), bumps `adminVersion` & `authVersion` on effective changes, and revokes active refresh tokens when roles change.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "User roles updated successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid UUID, missing/negative expectedAdminVersion, or empty roles payload", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "User or role not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Stale expectedAdminVersion (USER_VERSION_CONFLICT) or cannot demote the last active administrator (LAST_ACTIVE_ADMIN_REQUIRED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Administrator cannot remove their own ADMIN role (SELF_ADMIN_ACTION_NOT_ALLOWED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<UserResponse>> replaceUserRoles(
            @Parameter(description = "Target user UUID", required = true)
            @PathVariable UUID id,
            @Valid @RequestBody UpdateAdminUserRolesRequest request,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UserResponse updated = adminUserService.replaceUserRoles(
                id,
                request.roles(),
                request.expectedAdminVersion(),
                requireAdminId(principal)
        );
        return ResponseEntity.ok(ApiResponse.ok("User roles updated successfully", updated));
    }

    private static UUID requireAdminId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }
}
