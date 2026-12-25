package com.cookly.auth.dto;

import com.cookly.auth.entity.DevicePlatform;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Local email/password registration payload shared by Web and Mobile.
 * Intentionally omits any role field so callers cannot escalate privileges.
 */
public record RegisterRequest(
        @NotBlank(message = "Email must not be blank")
        @Email(message = "Email must be a valid email address")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @Size(min = 3, max = 50, message = "Username must be between 3 and 50 characters")
        @Pattern(
                regexp = "^[a-zA-Z0-9._-]+$",
                message = "Username may only contain letters, digits, dots, underscores, and hyphens"
        )
        String username,

        @NotBlank(message = "Password must not be blank")
        @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
        @Schema(description = "Password (8-100 chars, at least 1 uppercase, 1 lowercase, and 1 digit)")
        String password,

        @NotBlank(message = "Full name must not be blank")
        @Size(max = 120, message = "Full name must not exceed 120 characters")
        String fullName,

        DevicePlatform devicePlatform
) {
}
