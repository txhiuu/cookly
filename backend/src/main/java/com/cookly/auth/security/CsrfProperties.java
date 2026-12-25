package com.cookly.auth.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;

/**
 * Externalized HMAC-SHA256 signing configuration for Signed Double-Submit CSRF protection.
 * Must use a secret completely distinct from JWT_SECRET (minimum 256-bit Base64).
 */
@Validated
@ConfigurationProperties(prefix = "app.security.csrf")
public class CsrfProperties {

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

    @NotBlank(message = "app.security.csrf.secret must not be blank")
    private String secret;

    @PositiveOrZero(message = "app.security.csrf.clock-skew-seconds must be zero or positive")
    private long clockSkewSeconds = 0L;

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public long getClockSkewSeconds() {
        return clockSkewSeconds;
    }

    public void setClockSkewSeconds(long clockSkewSeconds) {
        this.clockSkewSeconds = clockSkewSeconds;
    }

    /**
     * Validates Base64 formatting, minimum 256-bit key length, byte diversity, and non-placeholder rules.
     * Never includes raw secret contents in exception messages or logs.
     */
    public byte[] validateAndDecodeSecret(boolean allowTestSecret) {
        if (clockSkewSeconds < 0) {
            throw new IllegalStateException("CSRF clock skew seconds must not be negative");
        }
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("CSRF_SECRET must be configured and non-empty");
        }

        String trimmedSecret = secret.trim();
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(trimmedSecret);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "CSRF_SECRET must be a valid Base64-encoded key of at least 256 bits (32 bytes)",
                    ex
            );
        }

        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("CSRF_SECRET must decode to at least 32 bytes (256 bits)");
        }
        if (countDistinctBytes(keyBytes) < MIN_DISTINCT_BYTES) {
            throw new IllegalStateException("CSRF_SECRET has insufficient byte entropy");
        }

        String lowerRaw = trimmedSecret.toLowerCase(Locale.ROOT);
        String lowerDecoded = new String(keyBytes, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);

        if (containsAnyMarker(lowerRaw, WEAK_PLACEHOLDER_MARKERS)
                || containsAnyMarker(lowerDecoded, WEAK_PLACEHOLDER_MARKERS)) {
            throw new IllegalStateException("CSRF_SECRET must not contain placeholder or default markers");
        }
        if (!allowTestSecret
                && (containsAnyMarker(lowerRaw, TEST_ONLY_MARKERS)
                || containsAnyMarker(lowerDecoded, TEST_ONLY_MARKERS))) {
            throw new IllegalStateException("Test-only CSRF_SECRET cannot be used outside the 'test' profile");
        }

        return keyBytes;
    }

    public void validateDistinctFromJwtSecret(JwtProperties jwtProperties, boolean allowTestSecret) {
        byte[] csrfKey = validateAndDecodeSecret(allowTestSecret);
        if (jwtProperties == null) {
            return;
        }
        byte[] jwtKey = jwtProperties.validateAndDecodeSecret(allowTestSecret);
        if (MessageDigest.isEqual(csrfKey, jwtKey)) {
            throw new IllegalStateException("CSRF_SECRET must be separate from JWT_SECRET");
        }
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
