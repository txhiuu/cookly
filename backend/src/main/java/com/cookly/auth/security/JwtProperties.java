package com.cookly.auth.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;

/**
 * Externalized JWT configuration properties loaded from environment variables.
 */
@Validated
@ConfigurationProperties(prefix = "app.security.jwt")
public class JwtProperties {

    public static final int MIN_SECRET_BYTES = 32;
    private static final int MIN_DISTINCT_BYTES = 8;

    private static final Set<String> WEAK_PLACEHOLDER_MARKERS = Set.of(
            "change_me",
            "changeme",
            "replace_with",
            "placeholder",
            "your_secret",
            "your-secret",
            "secret_key",
            "default",
            "example",
            "sample"
    );

    private static final Set<String> TEST_ONLY_MARKERS = Set.of(
            "test-only",
            "test_only"
    );

    @NotBlank(message = "app.security.jwt.secret must not be blank")
    private String secret;

    @NotBlank(message = "app.security.jwt.issuer must not be blank")
    private String issuer = "cookly-api";

    @NotBlank(message = "app.security.jwt.audience must not be blank")
    private String audience = "cookly-clients";

    @Positive(message = "app.security.jwt.access-expiration-seconds must be positive")
    private long accessExpirationSeconds = 900L;

    @Positive(message = "app.security.jwt.refresh-expiration-seconds must be positive")
    private long refreshExpirationSeconds = 604800L;

    @PositiveOrZero(message = "app.security.jwt.clock-skew-seconds must be zero or positive")
    private long clockSkewSeconds = 0L;

    @PositiveOrZero(message = "app.security.jwt.refresh-concurrency-grace-seconds must be zero or positive")
    private long refreshConcurrencyGraceSeconds = 5L;

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public String getAudience() {
        return audience;
    }

    public void setAudience(String audience) {
        this.audience = audience;
    }

    public long getAccessExpirationSeconds() {
        return accessExpirationSeconds;
    }

    public void setAccessExpirationSeconds(long accessExpirationSeconds) {
        this.accessExpirationSeconds = accessExpirationSeconds;
    }

    public long getRefreshExpirationSeconds() {
        return refreshExpirationSeconds;
    }

    public void setRefreshExpirationSeconds(long refreshExpirationSeconds) {
        this.refreshExpirationSeconds = refreshExpirationSeconds;
    }

    public long getClockSkewSeconds() {
        return clockSkewSeconds;
    }

    public void setClockSkewSeconds(long clockSkewSeconds) {
        this.clockSkewSeconds = clockSkewSeconds;
    }

    public long getRefreshConcurrencyGraceSeconds() {
        return refreshConcurrencyGraceSeconds;
    }

    public void setRefreshConcurrencyGraceSeconds(long refreshConcurrencyGraceSeconds) {
        this.refreshConcurrencyGraceSeconds = refreshConcurrencyGraceSeconds;
    }

    /**
     * Validates all JWT configuration fields and returns decoded HS256 secret bytes.
     * Never includes the raw secret value in thrown exception messages.
     */
    public byte[] validateAndDecodeSecret(boolean allowTestSecret) {
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException("JWT issuer must not be blank");
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalStateException("JWT audience must not be blank");
        }
        if (accessExpirationSeconds <= 0) {
            throw new IllegalStateException("JWT access expiration must be positive");
        }
        if (refreshExpirationSeconds <= 0) {
            throw new IllegalStateException("JWT refresh expiration must be positive");
        }
        if (clockSkewSeconds < 0) {
            throw new IllegalStateException("JWT clock skew seconds must not be negative");
        }
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET must be configured and non-empty");
        }

        String trimmedSecret = secret.trim();
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(trimmedSecret);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "JWT_SECRET must be a valid Base64-encoded key of at least 256 bits (32 bytes)",
                    ex
            );
        }

        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must decode to at least 32 bytes (256 bits)");
        }
        if (countDistinctBytes(keyBytes) < MIN_DISTINCT_BYTES) {
            throw new IllegalStateException("JWT_SECRET has insufficient byte entropy");
        }

        String lowerRaw = trimmedSecret.toLowerCase(Locale.ROOT);
        String lowerDecoded = new String(keyBytes, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);

        if (containsAnyMarker(lowerRaw, WEAK_PLACEHOLDER_MARKERS)
                || containsAnyMarker(lowerDecoded, WEAK_PLACEHOLDER_MARKERS)) {
            throw new IllegalStateException("JWT_SECRET must not contain placeholder or default markers");
        }
        if (!allowTestSecret
                && (containsAnyMarker(lowerRaw, TEST_ONLY_MARKERS)
                || containsAnyMarker(lowerDecoded, TEST_ONLY_MARKERS))) {
            throw new IllegalStateException("Test-only JWT_SECRET cannot be used outside the 'test' profile");
        }

        return keyBytes;
    }

    private static int countDistinctBytes(byte[] bytes) {
        boolean[] seen = new boolean[256];
        int distinct = 0;
        for (byte value : bytes) {
            int index = value & 0xFF;
            if (!seen[index]) {
                seen[index] = true;
                distinct++;
            }
        }
        return distinct;
    }

    private static boolean containsAnyMarker(String candidate, Set<String> markers) {
        for (String marker : markers) {
            if (candidate.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
