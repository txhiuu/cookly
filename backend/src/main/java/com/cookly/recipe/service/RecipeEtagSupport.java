package com.cookly.recipe.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.PreconditionFailedException;
import com.cookly.common.exception.PreconditionRequiredException;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Server-side strong opaque HTTP {@code ETag} generator and strict {@code If-Match}
 * parser/comparator for conditional recipe moderation operations.
 */
public final class RecipeEtagSupport {

    private static final String DOMAIN_PREFIX = "cookly:recipe-etag:v1:";
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private RecipeEtagSupport() {
    }

    /**
     * Computes a strong opaque HTTP entity-tag from persisted recipe revision state.
     */
    public static String fromRecipe(Recipe recipe) {
        if (recipe == null || recipe.getId() == null || recipe.getStatus() == null) {
            throw new IllegalArgumentException("Recipe entity must have non-null id and status to compute ETag");
        }
        return computeStrongEtag(recipe.getId(), recipe.getVersion(), recipe.getStatus());
    }

    /**
     * Computes the exact matching strong opaque HTTP entity-tag from a mapped detail response.
     */
    public static String fromDetailResponse(RecipeDetailResponse detail) {
        if (detail == null || detail.id() == null || detail.status() == null) {
            throw new IllegalArgumentException("Recipe detail must have non-null id and status to compute ETag");
        }
        return computeStrongEtag(detail.id(), detail.version(), detail.status());
    }

    static String computeStrongEtag(UUID recipeId, long version, RecipeStatus status) {
        if (recipeId == null || status == null) {
            throw new IllegalArgumentException("Recipe id and status must not be null");
        }
        String canonical = DOMAIN_PREFIX + recipeId + ":" + version + ":" + status.name();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            // 16 bytes (32 hex chars) provides 128-bit collision resistance in a compact opaque strong ETag.
            String opaqueHex = HEX_FORMAT.formatHex(hash, 0, 16);
            return "\"rcp-" + opaqueHex + "\"";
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

    /**
     * Verifies a validated single strong entity-tag against the locked recipe's current strong ETag.
     *
     * @throws PreconditionFailedException if the client's ETag is stale (HTTP 412)
     */
    public static void assertMatchesCurrent(String clientStrongEtag, Recipe recipe) {
        String currentEtag = fromRecipe(recipe);
        if (!matchesStrong(clientStrongEtag, currentEtag)) {
            throw new PreconditionFailedException(
                    "Recipe has changed since the supplied ETag. Refresh the recipe and try again."
            );
        }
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
}
