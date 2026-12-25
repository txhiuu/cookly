package com.cookly.auth.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Cryptographic helpers for high-entropy opaque tokens and SHA-256 hash storage.
 * Raw tokens must never be logged or persisted in plain text.
 */
public final class TokenHashUtils {

    public static final int DEFAULT_TOKEN_BYTE_LENGTH = 32;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private TokenHashUtils() {
    }

    /**
     * Generates a URL-safe Base64URL opaque token with at least 256 bits of CSPRNG entropy.
     */
    public static String generateOpaqueToken() {
        return generateOpaqueToken(DEFAULT_TOKEN_BYTE_LENGTH);
    }

    /**
     * Generates a URL-safe Base64URL opaque token using the requested byte length (>= 32 bytes).
     */
    public static String generateOpaqueToken(int byteLength) {
        if (byteLength < DEFAULT_TOKEN_BYTE_LENGTH) {
            throw new IllegalArgumentException("Opaque token byte length must be at least 32 bytes (256 bits)");
        }
        byte[] randomBytes = new byte[byteLength];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    /**
     * Computes the lowercase hexadecimal SHA-256 digest of a raw opaque token.
     */
    public static String sha256(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Token must not be null or blank");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashedBytes = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HEX_FORMAT.formatHex(hashedBytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", ex);
        }
    }

    /**
     * Compares a raw opaque token against a stored SHA-256 hex digest in constant time.
     */
    public static boolean matches(String rawToken, String expectedHash) {
        if (rawToken == null || rawToken.isBlank() || expectedHash == null || expectedHash.isBlank()) {
            return false;
        }
        String actualHash = sha256(rawToken);
        byte[] actualBytes = actualHash.getBytes(StandardCharsets.UTF_8);
        byte[] expectedBytes = expectedHash.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(actualBytes, expectedBytes);
    }
}
