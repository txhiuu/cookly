package com.cookly.recipe.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * PostgreSQL SQL-pushdown implementation for Smart Ingredient Search scoring &amp; pagination.
 * Keeps scoring, required-only aggregation ({@code is_optional = FALSE}), non-empty requirement
 * filtering ({@code total_required > 0}), deterministic ordering, and {@code LIMIT/OFFSET} inside SQL
 * so only the requested page (&lt;= 50 recipes) is hydrated in JVM memory.
 */
public class RecipeSmartSearchRepositoryImpl implements RecipeSmartSearchRepository {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Page<SmartRecipeScoreRow> findSmartIngredientMatches(
            Collection<UUID> matchedMasterIds,
            Collection<String> unlinkedFallbackNormalizedNames,
            Pageable pageable
    ) {
        boolean hasMasterIds = matchedMasterIds != null && !matchedMasterIds.isEmpty();
        boolean hasUnlinkedNames = unlinkedFallbackNormalizedNames != null && !unlinkedFallbackNormalizedNames.isEmpty();

        if (!hasMasterIds && !hasUnlinkedNames) {
            return Page.empty(pageable);
        }

        String riMatchPredicate = buildMatchPredicate("ri", hasMasterIds, hasUnlinkedNames);
        String hitMatchPredicate = buildMatchPredicate("ri_hit", hasMasterIds, hasUnlinkedNames);

        String pageSql = """
                WITH candidate_recipes AS (
                    SELECT
                        r.id AS recipe_id,
                        r.published_at AS published_at,
                        COUNT(*) AS total_required,
                        COUNT(*) FILTER (WHERE (%s)) AS matched_count
                    FROM recipes r
                    JOIN recipe_ingredients ri
                      ON ri.recipe_id = r.id
                    WHERE r.status = 'PUBLISHED'
                      AND r.deleted_at IS NULL
                      AND ri.is_optional = FALSE
                      AND EXISTS (
                          SELECT 1
                          FROM recipe_ingredients ri_hit
                          WHERE ri_hit.recipe_id = r.id
                            AND ri_hit.is_optional = FALSE
                            AND (%s)
                      )
                    GROUP BY r.id, r.published_at
                    HAVING COUNT(*) > 0
                       AND COUNT(*) FILTER (WHERE (%s)) > 0
                )
                SELECT
                    recipe_id,
                    matched_count,
                    total_required,
                    (total_required - matched_count) AS missing_count,
                    ROUND((matched_count::numeric / total_required::numeric), 4) AS match_ratio,
                    COUNT(*) OVER() AS total_matches
                FROM candidate_recipes
                ORDER BY
                    match_ratio DESC,
                    missing_count ASC,
                    matched_count DESC,
                    published_at DESC NULLS LAST,
                    recipe_id ASC
                LIMIT :limit OFFSET :offset
                """.formatted(riMatchPredicate, hitMatchPredicate, riMatchPredicate);

        Query pageQuery = entityManager.createNativeQuery(pageSql);
        bindFilterParameters(pageQuery, matchedMasterIds, unlinkedFallbackNormalizedNames);
        pageQuery.setParameter("limit", pageable.getPageSize());
        pageQuery.setParameter("offset", pageable.getOffset());

        @SuppressWarnings("unchecked")
        List<Object[]> rawRows = pageQuery.getResultList();

        if (rawRows.isEmpty()) {
            long totalCount = pageable.getOffset() == 0
                    ? 0L
                    : executeCount(hitMatchPredicate, matchedMasterIds, unlinkedFallbackNormalizedNames);
            return new PageImpl<>(List.of(), pageable, totalCount);
        }

        List<SmartRecipeScoreRow> rows = new ArrayList<>(rawRows.size());
        long totalMatches = 0L;
        for (Object[] row : rawRows) {
            UUID recipeId = row[0] instanceof UUID uuid ? uuid : UUID.fromString(row[0].toString());
            int matchedCount = ((Number) row[1]).intValue();
            int totalRequired = ((Number) row[2]).intValue();
            int missingCount = ((Number) row[3]).intValue();
            BigDecimal matchRatio = row[4] instanceof BigDecimal bd ? bd : new BigDecimal(row[4].toString());
            totalMatches = ((Number) row[5]).longValue();
            rows.add(new SmartRecipeScoreRow(recipeId, matchedCount, totalRequired, missingCount, matchRatio));
        }
        return new PageImpl<>(rows, pageable, totalMatches);
    }

    private long executeCount(
            String hitMatchPredicate,
            Collection<UUID> matchedMasterIds,
            Collection<String> unlinkedFallbackNormalizedNames
    ) {
        String countSql = """
                SELECT COUNT(*)
                FROM recipes r
                WHERE r.status = 'PUBLISHED'
                  AND r.deleted_at IS NULL
                  AND EXISTS (
                      SELECT 1
                      FROM recipe_ingredients ri_hit
                      WHERE ri_hit.recipe_id = r.id
                        AND ri_hit.is_optional = FALSE
                        AND (%s)
                  )
                """.formatted(hitMatchPredicate);
        Query countQuery = entityManager.createNativeQuery(countSql);
        bindFilterParameters(countQuery, matchedMasterIds, unlinkedFallbackNormalizedNames);
        Number count = (Number) countQuery.getSingleResult();
        return count == null ? 0L : count.longValue();
    }

    private static String buildMatchPredicate(
            String tableAlias,
            boolean hasMasterIds,
            boolean hasUnlinkedNames
    ) {
        List<String> clauses = new ArrayList<>(2);
        if (hasMasterIds) {
            clauses.add(tableAlias + ".ingredient_id IN (:masterIds)");
        }
        if (hasUnlinkedNames) {
            // Restrict normalized-name fallback strictly to legacy unlinked lines (ingredient_id IS NULL)
            // so linked recipe_ingredients never bypass inactive or soft-deleted master Ingredient state.
            clauses.add("(" + tableAlias + ".ingredient_id IS NULL AND cookly_normalize_search_text("
                    + tableAlias + ".ingredient_name) IN (:unlinkedNames))");
        }
        return String.join(" OR ", clauses);
    }

    private static void bindFilterParameters(
            Query query,
            Collection<UUID> matchedMasterIds,
            Collection<String> unlinkedFallbackNormalizedNames
    ) {
        if (matchedMasterIds != null && !matchedMasterIds.isEmpty()) {
            query.setParameter("masterIds", matchedMasterIds);
        }
        if (unlinkedFallbackNormalizedNames != null && !unlinkedFallbackNormalizedNames.isEmpty()) {
            query.setParameter("unlinkedNames", unlinkedFallbackNormalizedNames);
        }
    }
}
