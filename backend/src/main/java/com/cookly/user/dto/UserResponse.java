package com.cookly.user.dto;

import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserStatus;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Safe user representation DTO; never exposes passwordHash or internal security secrets.
 */
public record UserResponse(
        UUID id,
        String email,
        String username,
        String fullName,
        String avatarUrl,
        String bio,
        UserStatus status,
        boolean emailVerified,
        Instant emailVerifiedAt,
        Instant lastLoginAt,
        Set<RoleName> roles,
        Instant createdAt,
        Instant updatedAt,
        long adminVersion
) {
}
