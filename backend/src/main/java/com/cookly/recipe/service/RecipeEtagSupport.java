package com.cookly.recipe.service;

import com.cookly.common.exception.PreconditionFailedException;
import com.cookly.common.util.HttpPreconditionSupport;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeStatus;

import java.util.UUID;

/**
 * Server-side strong opaque HTTP {@code ETag} generator and strict {@code If-Match}
 * parser/comparator for conditional recipe moderation operations.
 */
public final class RecipeEtagSupport {

    private static final String DOMAIN_PREFIX = "cookly:recipe-etag:v1:";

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
        return HttpPreconditionSupport.computeSha256StrongEtag("rcp", canonical);
    }

    /**
     * Parses and validates that {@code rawIfMatch} contains exactly one strong double-quoted ETag.
     */
    public static String parseSingleStrongEtag(String rawIfMatch) {
        return HttpPreconditionSupport.parseSingleStrongEtag(rawIfMatch);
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
        return HttpPreconditionSupport.matchesStrong(clientStrongEtag, currentStrongEtag);
    }
}
