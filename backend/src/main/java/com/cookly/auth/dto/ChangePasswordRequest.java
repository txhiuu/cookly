package com.cookly.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Authenticated password update payload.
 * Intentionally omits any userId field; target identity always comes from SecurityContextHolder.
 */
public record ChangePasswordRequest(
        @NotBlank(message = "Current password must not be blank")
        String currentPassword,

        @NotBlank(message = "New password must not be blank")
        @Schema(description = "New password (8-100 chars, at least 1 uppercase, 1 lowercase, and 1 digit)")
        String newPassword,

        @NotBlank(message = "Confirm password must not be blank")
        String confirmPassword
) {
}
