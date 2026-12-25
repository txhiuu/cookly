package com.cookly.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * One-time password reset payload.
 * Supports optional confirmPassword validation when supplied by Web/Mobile clients.
 */
public record ResetPasswordRequest(
        @NotBlank(message = "Reset token must not be blank")
        @Size(max = 512, message = "Reset token must not exceed 512 characters")
        String token,

        @NotBlank(message = "New password must not be blank")
        @Schema(description = "New password (8-100 chars, at least 1 uppercase, 1 lowercase, and 1 digit)")
        String newPassword,

        @Schema(description = "Optional confirmation matching newPassword")
        String confirmPassword
) {
}
