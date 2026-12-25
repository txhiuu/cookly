package com.cookly.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Input DTO for creating a new user account.
 * Deliberately excludes any role field so callers cannot self-assign privileged roles.
 */
public record CreateUserRequest(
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

        @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
        String rawPassword,

        @NotBlank(message = "Full name must not be blank")
        @Size(max = 120, message = "Full name must not exceed 120 characters")
        String fullName
) {
}
