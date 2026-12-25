package com.cookly.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Input DTO for updating a user's profile fields.
 */
public record UpdateUserProfileRequest(
        @Size(min = 3, max = 50, message = "Username must be between 3 and 50 characters")
        @Pattern(
                regexp = "^[a-zA-Z0-9._-]+$",
                message = "Username may only contain letters, digits, dots, underscores, and hyphens"
        )
        String username,

        @NotBlank(message = "Full name must not be blank")
        @Size(max = 120, message = "Full name must not exceed 120 characters")
        String fullName,

        @Size(max = 1000, message = "Bio must not exceed 1000 characters")
        String bio,

        @Size(max = 2048, message = "Avatar URL must not exceed 2048 characters")
        String avatarUrl
) {
}
