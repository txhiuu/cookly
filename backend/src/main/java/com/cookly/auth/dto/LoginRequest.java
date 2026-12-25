package com.cookly.auth.dto;

import com.cookly.auth.entity.DevicePlatform;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Email/password login request shared by Web and Mobile clients.
 */
public record LoginRequest(
        @NotBlank(message = "Email must not be blank")
        @Email(message = "Email must be a valid email address")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @NotBlank(message = "Password must not be blank")
        @Size(max = 100, message = "Password must not exceed 100 characters")
        String password,

        DevicePlatform devicePlatform
) {
}
