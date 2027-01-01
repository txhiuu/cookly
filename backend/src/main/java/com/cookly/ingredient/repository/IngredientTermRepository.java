package com.cookly.ingredient.repository;

import com.cookly.ingredient.entity.IngredientTerm;
import com.cookly.ingredient.entity.IngredientTermType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence repository for unified ingredient canonical and alias terms ({@code ingredient_terms}).
 */
public interface IngredientTermRepository extends JpaRepository<IngredientTerm, UUID> {

    @Query("""
            SELECT t FROM IngredientTerm t
            WHERE t.ingredient.id = :ingredientId
              AND t.deletedAt IS NULL
            ORDER BY t.termType ASC, t.displayTerm ASC, t.id ASC
            """)
    List<IngredientTerm> findAllActiveByIngredientId(@Param("ingredientId") UUID ingredientId);

    @Query("""
            SELECT t FROM IngredientTerm t
            WHERE t.ingredient.id = :ingredientId
              AND t.termType = :termType
              AND t.deletedAt IS NULL
            """)
    Optional<IngredientTerm> findActiveByIngredientIdAndType(
            @Param("ingredientId") UUID ingredientId,
            @Param("termType") IngredientTermType termType
    );

    @Query("""
            SELECT t FROM IngredientTerm t
            WHERE t.ingredient.id IN :ingredientIds
              AND t.termType = com.cookly.ingredient.entity.IngredientTermType.ALIAS
              AND t.deletedAt IS NULL
            ORDER BY t.ingredient.id ASC, t.displayTerm ASC, t.id ASC
            """)
    List<IngredientTerm> findAllActiveAliasesByIngredientIdIn(@Param("ingredientIds") Collection<UUID> ingredientIds);

    @Query("""
            SELECT COUNT(t) > 0 FROM IngredientTerm t
            WHERE t.deletedAt IS NULL
              AND LOWER(t.normalizedTerm) = LOWER(:normalizedTerm)
            """)
    boolean existsActiveByNormalizedTerm(@Param("normalizedTerm") String normalizedTerm);

    @Query("""
            SELECT COUNT(t) > 0 FROM IngredientTerm t
            WHERE t.deletedAt IS NULL
              AND LOWER(t.normalizedTerm) = LOWER(:normalizedTerm)
              AND t.ingredient.id <> :ingredientId
            """)
    boolean existsActiveByNormalizedTermAndIngredientIdNot(
            @Param("normalizedTerm") String normalizedTerm,
            @Param("ingredientId") UUID ingredientId
    );

    @Query("""
            SELECT COUNT(t) > 0 FROM IngredientTerm t
            WHERE t.deletedAt IS NULL
              AND LOWER(t.normalizedTerm) IN :normalizedTerms
            """)
    boolean existsActiveByLowerNormalizedTermIn(@Param("normalizedTerms") Collection<String> normalizedTerms);

    @Query("""
            SELECT COUNT(t) > 0 FROM IngredientTerm t
            WHERE t.deletedAt IS NULL
              AND LOWER(t.normalizedTerm) IN :normalizedTerms
              AND t.ingredient.id <> :ingredientId
            """)
    boolean existsActiveByLowerNormalizedTermInAndIngredientIdNot(
            @Param("normalizedTerms") Collection<String> normalizedTerms,
            @Param("ingredientId") UUID ingredientId
    );

    /**
     * Single-roundtrip exact B-Tree lookup via {@code uq_ingredient_terms_norm_active} and
     * {@code uq_ingredient_terms_one_canonical} resolving both requested ingredient IDs and
     * normalized canonical/alias names against active, non-deleted master ingredients.
     */
    @Query("""
            SELECT t FROM IngredientTerm t
            JOIN FETCH t.ingredient i
            WHERE t.deletedAt IS NULL
              AND i.deletedAt IS NULL
              AND i.active = TRUE
              AND (
                  (:hasIds = TRUE AND i.id IN :ids AND t.termType = com.cookly.ingredient.entity.IngredientTermType.CANONICAL)
                  OR (:hasTerms = TRUE AND LOWER(t.normalizedTerm) IN :terms)
              )
            """)
    List<IngredientTerm> findAllUsableByIngredientIdsOrLowerNormalizedTerms(
            @Param("hasIds") boolean hasIds,
            @Param("ids") Collection<UUID> ids,
            @Param("hasTerms") boolean hasTerms,
            @Param("terms") Collection<String> terms
    );

    /**
     * Exact B-Tree lookup via {@code uq_ingredient_terms_norm_active} returning active terms
     * bound only to active, non-deleted master ingredients (WP05-5.2A Smart Search Phase 1).
     */
    @Query("""
            SELECT t FROM IngredientTerm t
            JOIN FETCH t.ingredient i
            WHERE t.deletedAt IS NULL
              AND i.deletedAt IS NULL
              AND i.active = TRUE
              AND LOWER(t.normalizedTerm) IN :normalizedTerms
            """)
    List<IngredientTerm> findAllUsableByLowerNormalizedTermIn(@Param("normalizedTerms") Collection<String> normalizedTerms);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE IngredientTerm t
            SET t.deletedAt = :deletedAt,
                t.updatedAt = :deletedAt
            WHERE t.ingredient.id = :ingredientId
              AND t.deletedAt IS NULL
            """)
    int softDeleteAllActiveByIngredientId(
            @Param("ingredientId") UUID ingredientId,
            @Param("deletedAt") Instant deletedAt
    );
}
