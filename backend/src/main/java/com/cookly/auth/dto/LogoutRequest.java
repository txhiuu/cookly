package com.cookly.auth.dto;

import jakarta.validation.constraints.Size;

/**
 * Single-device logout payload for native Mobile JSON body transport.
 * Web clients use the HttpOnly refresh cookie + Signed Double-Submit CSRF header.
 */
public record LogoutRequest(
        @Size(max = 512, message = "Refresh token length is invalid")
        String refreshToken
) {
}
