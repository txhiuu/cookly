package com.cookly.admin.dto;

import com.cookly.user.entity.UserStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Administrative request body for transitioning a user account status with optimistic concurrency guard.
 */
public record UpdateAdminUserStatusRequest(
        @NotNull(message = "User status must not be null")
        UserStatus status,
        @NotNull(message = "Expected admin version must not be null")
        @Min(value = 0, message = "Expected admin version must be greater than or equal to 0")
        Long expectedAdminVersion
) {
}
