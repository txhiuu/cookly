package com.cookly.admin.dto;

import com.cookly.user.entity.RoleName;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

/**
 * Administrative request body for atomically replacing a user's assigned RBAC roles with optimistic concurrency guard.
 */
public record UpdateAdminUserRolesRequest(
        @NotNull(message = "Roles must not be null")
        @NotEmpty(message = "At least one role must be assigned")
        Set<@NotNull(message = "Role name must not be null") RoleName> roles,
        @NotNull(message = "Expected admin version must not be null")
        @Min(value = 0, message = "Expected admin version must be greater than or equal to 0")
        Long expectedAdminVersion
) {
}
