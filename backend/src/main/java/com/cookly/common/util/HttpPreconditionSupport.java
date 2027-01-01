package com.cookly.common.util;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.PreconditionRequiredException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;

/**
 * Shared RFC 9110 strong opaque HTTP {@code ETag} generator and {@code If-Match} precondition
 * parser/comparator reused cleanly across Recipe, Review, and Report moderation resources.
 */
public final class HttpPreconditionSupport {

    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private HttpPreconditionSupport() {
    }

    /**
     * Generates a 128-bit SHA-256 strong double-quoted opaque ETag formatted as {@code "<prefix>-<32hex>"}.
     */
    public static String computeSha256StrongEtag(String prefixTag, String canonicalInput) {
        if (prefixTag == null || prefixTag.isBlank()) {
            throw new IllegalArgumentException("ETag prefixTag must not be blank");
        }
        if (canonicalInput == null || canonicalInput.isBlank()) {
            throw new IllegalArgumentException("ETag canonicalInput must not be blank");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonicalInput.getBytes(StandardCharsets.UTF_8));
            String opaqueHex = HEX_FORMAT.formatHex(hash, 0, 16);
            return "\"" + prefixTag + "-" + opaqueHex + "\"";
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable for ETag generation", ex);
        }
    }

    /**
     * Parses and validates that {@code rawIfMatch} contains exactly one strong double-quoted ETag.
     *
     * @throws PreconditionRequiredException if header is absent or blank (HTTP 428)
     * @throws BadRequestException with {@code INVALID_IF_MATCH} if header is malformed, weak, wildcard, or multi-valued (HTTP 400)
     */
    public static String parseSingleStrongEtag(String rawIfMatch) {
        if (rawIfMatch == null || rawIfMatch.isBlank()) {
            throw new PreconditionRequiredException("If-Match header with a strong ETag is required");
        }
        String trimmed = rawIfMatch.trim();
        if ("*".equals(trimmed)) {
            throw new BadRequestException(
                    "INVALID_IF_MATCH",
                    "Wildcard If-Match '*' is not supported; supply the current strong ETag"
            );
        }
        if (trimmed.regionMatches(true, 0, "W/", 0, 2)) {
            throw new BadRequestException(
                    "INVALID_IF_MATCH",
                    "Weak ETag is not permitted in If-Match; supply a strong double-quoted ETag"
            );
        }
        if (trimmed.length() < 2 || trimmed.charAt(0) != '"' || trimmed.charAt(trimmed.length() - 1) != '"') {
            throw new BadRequestException(
                    "INVALID_IF_MATCH",
                    "If-Match must contain a single strong double-quoted ETag"
            );
        }
        for (int i = 1; i < trimmed.length() - 1; i++) {
            char ch = trimmed.charAt(i);
            // Reject embedded quotes, whitespace, commas/multiple tags, backslash escapes, and control characters.
            if (ch < 0x21 || ch > 0x7E || ch == '"' || ch == '\\') {
                throw new BadRequestException(
                        "INVALID_IF_MATCH",
                        "If-Match must contain a valid single strong double-quoted ETag"
                );
            }
        }
        return trimmed;
    }

    public static boolean matchesStrong(String clientStrongEtag, String currentStrongEtag) {
        if (clientStrongEtag == null || currentStrongEtag == null) {
            return false;
        }
        return MessageDigest.isEqual(
                clientStrongEtag.getBytes(StandardCharsets.UTF_8),
                currentStrongEtag.getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String resolveIfMatchHeader(String rawHeaderValue, HttpServletRequest request) {
        if (request != null) {
            Enumeration<String> headerValues = request.getHeaders(HttpHeaders.IF_MATCH);
            if (headerValues != null) {
                List<String> values = Collections.list(headerValues);
                if (values.size() > 1) {
                    throw new BadRequestException(
                            "INVALID_IF_MATCH",
                            "Multiple If-Match headers are not allowed"
                    );
                }
                if (values.size() == 1) {
                    return values.getFirst();
                }
            }
        }
        return rawHeaderValue;
    }
}
