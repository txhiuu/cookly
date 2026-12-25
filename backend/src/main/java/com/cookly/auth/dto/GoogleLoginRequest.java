package com.cookly.auth.dto;

import com.cookly.auth.entity.DevicePlatform;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Unified Google OAuth login payload shared by Web and Mobile.
 * User identity is resolved exclusively from the Backend-verified Google ID Token;
 * never accepts a client-supplied userId, email, or role.
 */
public record GoogleLoginRequest(
        @NotBlank(message = "Google ID token must not be blank")
        @Size(max = 8192, message = "Google ID token exceeds maximum supported length")
        @Schema(description = "Google OIDC ID token issued to Web, iOS, or Android client")
        String idToken,

        DevicePlatform devicePlatform
) {
}
