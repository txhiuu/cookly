package com.cookly.auth.dto;

/**
 * Summary response for global multi-device logout.
 */
public record LogoutAllResponse(
        int revokedSessions
) {
}
