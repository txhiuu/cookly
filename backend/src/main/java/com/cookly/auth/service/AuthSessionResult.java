package com.cookly.auth.service;

import com.cookly.auth.entity.DevicePlatform;
import com.cookly.user.dto.UserResponse;

import java.util.UUID;

/**
 * Internal authentication result separating session/token creation from HTTP cookie transport.
 */
public record AuthSessionResult(
        String accessToken,
        long accessExpiresIn,
        String rawRefreshToken,
        long refreshExpiresIn,
        UUID tokenFamilyId,
        DevicePlatform devicePlatform,
        UserResponse user,
        boolean emailVerificationRequired
) {
}
