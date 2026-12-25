package com.cookly.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for consuming a one-time email verification token.
 */
public record VerifyEmailRequest(
        @NotBlank(message = "Verification token must not be blank")
        @Size(max = 512, message = "Verification token length is invalid")
        String token
) {
}
