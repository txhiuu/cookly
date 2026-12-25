package com.cookly.auth.service;

import com.cookly.auth.entity.DevicePlatform;
import com.cookly.user.entity.User;

import java.util.UUID;

/**
 * Manages Opaque Refresh Token lifecycle: 256-bit issuance, SHA-256 storage,
 * pessimistic-locked rotation, concurrency grace handling, reuse family revocation,
 * and single/multi-device logout.
 */
public interface RefreshTokenService {

    record IssuedRefreshToken(
            String rawRefreshToken,
            UUID tokenFamilyId,
            long expiresInSeconds
    ) {
    }

    record RotatedRefreshToken(
            User user,
            String rawRefreshToken,
            UUID tokenFamilyId,
            long expiresInSeconds
    ) {
    }

    IssuedRefreshToken issueInitialToken(
            User user,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata
    );

    RotatedRefreshToken rotateRefreshToken(
            String rawRefreshToken,
            DevicePlatform requestedPlatform,
            UUID expectedWebSessionFamilyId,
            ClientRequestMetadata metadata
    );

    void revokeSessionByRefreshToken(
            UUID userId,
            String rawRefreshToken,
            DevicePlatform requestedPlatform,
            UUID expectedWebSessionFamilyId
    );

    int revokeAllUserTokens(UUID userId, String reason);
}
