package com.cookly.auth.security;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Validated and parsed claims extracted from a Cookly JWT Access Token.
 * The roles claim is informational only; WP04-A2 loads authoritative authorities from PostgreSQL.
 * The auth_version claim is validated against live PostgreSQL users.auth_version for immediate revocation.
 */
public record AccessTokenClaims(
        UUID userId,
        String subject,
        String tokenId,
        String issuer,
        Set<String> audience,
        Instant issuedAt,
        Instant expiresAt,
        List<String> roles,
        long authVersion
) {

    public AccessTokenClaims {
        audience = audience == null ? Set.of() : Set.copyOf(audience);
        roles = roles == null ? List.of() : List.copyOf(roles);
    }

    public AccessTokenClaims(
            UUID userId,
            String subject,
            String tokenId,
            String issuer,
            Set<String> audience,
            Instant issuedAt,
            Instant expiresAt,
            List<String> roles
    ) {
        this(userId, subject, tokenId, issuer, audience, issuedAt, expiresAt, roles, 0L);
    }
}
