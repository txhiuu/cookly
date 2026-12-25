package com.cookly.auth.dto;

import jakarta.validation.constraints.Size;

/**
 * Refresh token rotation request for native Mobile JSON body transport.
 * Web clients omit the body and transmit the refresh token via HttpOnly cookie.
 */
public record RefreshTokenRequest(
        @Size(max = 512, message = "Refresh token length is invalid")
        String refreshToken
) {
}
