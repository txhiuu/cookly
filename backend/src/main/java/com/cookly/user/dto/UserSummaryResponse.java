package com.cookly.user.dto;

import java.util.UUID;

/**
 * Lightweight public author/member summary DTO excluding private email and account status.
 */
public record UserSummaryResponse(
        UUID id,
        String username,
        String fullName,
        String avatarUrl,
        String bio
) {
}
