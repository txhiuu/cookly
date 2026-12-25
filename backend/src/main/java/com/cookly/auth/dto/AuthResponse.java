package com.cookly.auth.dto;

import com.cookly.user.dto.UserResponse;

/**
 * Unified authentication response shared across Web and Mobile.
 * For Web cookie transport, `refreshToken` is always null (delivered via HttpOnly cookie),
 * while `csrfToken` provides the newly bound AUTH_SESSION token on login/register.
 * For native Mobile transport, `refreshToken` is populated for SecureStore persistence.
 */
public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        String refreshToken,
        String csrfToken,
        UserResponse user,
        boolean emailVerificationRequired
) {
}
