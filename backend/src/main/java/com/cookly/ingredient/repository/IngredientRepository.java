package com.cookly.ingredient.repository;

import com.cookly.ingredient.entity.Ingredient;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface IngredientRepository extends JpaRepository<Ingredient, UUID>, JpaSpecificationExecutor<Ingredient> {

    Optional<Ingredient> findByIdAndDeletedAtIsNull(UUID id);

    Optional<Ingredient> findByIdAndActiveTrueAndDeletedAtIsNull(UUID id);

    Optional<Ingredient> findByCodeIgnoreCaseAndDeletedAtIsNull(String code);

    Optional<Ingredient> findByCodeIgnoreCaseAndActiveTrueAndDeletedAtIsNull(String code);

    Optional<Ingredient> findByNormalizedNameIgnoreCaseAndDeletedAtIsNull(String normalizedName);

    @Query("SELECT i FROM Ingredient i WHERE UPPER(i.code) IN :upperCodes AND i.active = true AND i.deletedAt IS NULL")
    List<Ingredient> findAllActiveByUpperCodes(@Param("upperCodes") Collection<String> upperCodes);

    @Query("SELECT i FROM Ingredient i WHERE UPPER(i.code) IN :upperCodes AND i.deletedAt IS NULL")
    List<Ingredient> findAllNonDeletedByUpperCodes(@Param("upperCodes") Collection<String> upperCodes);

    @Query("SELECT i FROM Ingredient i WHERE i.id IN :ids AND i.active = true AND i.deletedAt IS NULL")
    List<Ingredient> findAllActiveByIds(@Param("ids") Collection<UUID> ids);

    @Query("SELECT i FROM Ingredient i WHERE i.active = true AND i.deletedAt IS NULL AND LOWER(i.normalizedName) IN :normalizedNames")
    List<Ingredient> findAllActiveByLowerNormalizedNameIn(@Param("normalizedNames") Collection<String> normalizedNames);

    // Explicit native FOR UPDATE ensures strict PostgreSQL row-exclusive locking (blocking even FK FOR KEY SHARE)
    // because Hibernate 7 PostgreSQLDialect emits FOR NO KEY UPDATE for LockModeType.PESSIMISTIC_WRITE.
    @Query(
            value = "SELECT * FROM ingredients WHERE id = :id AND deleted_at IS NULL FOR UPDATE",
            nativeQuery = true
    )
    Optional<Ingredient> findByIdAndDeletedAtIsNullForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT i FROM Ingredient i WHERE i.id = :id AND i.deletedAt IS NULL")
    Optional<Ingredient> findByIdAndDeletedAtIsNullForShare(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT i FROM Ingredient i WHERE i.id IN :ids AND i.active = true AND i.deletedAt IS NULL ORDER BY i.id ASC")
    List<Ingredient> findAllActiveByIdsForShare(@Param("ids") Collection<UUID> ids);

    boolean existsByCodeIgnoreCaseAndDeletedAtIsNull(String code);

    boolean existsByCodeIgnoreCaseAndDeletedAtIsNullAndIdNot(String code, UUID id);

    boolean existsByNormalizedNameIgnoreCaseAndDeletedAtIsNull(String normalizedName);

    boolean existsByNormalizedNameIgnoreCaseAndDeletedAtIsNullAndIdNot(String normalizedName, UUID id);

    boolean existsByImagePublicId(String imagePublicId);

    @Query("SELECT DISTINCT i.imagePublicId FROM Ingredient i WHERE i.imagePublicId IN :publicIds")
    Set<String> findReferencedImagePublicIds(@Param("publicIds") Collection<String> publicIds);

    /**
     * Autocomplete and accent-insensitive fuzzy search backed by PostgreSQL {@code pg_trgm}
     * across both master ingredient canonical names/codes and active {@code ingredient_terms} aliases.
     * Callers pass an empty string {@code ""} for {@code groupFilter} when unfiltered to prevent untyped null SQL parameters.
     */
    @Query(
            value = """
                    SELECT i.*
                    FROM ingredients i
                    WHERE i.deleted_at IS NULL
                      AND (:activeOnly = FALSE OR i.is_active = TRUE)
                      AND (:groupFilter = '' OR i.ingredient_group = :groupFilter)
                      AND (
                            LOWER(i.normalized_name) LIKE CONCAT('%', :escapedNameLike, '%') ESCAPE '\\'
                            OR LOWER(i.code) LIKE CONCAT('%', :escapedCodeLike, '%') ESCAPE '\\'
                            OR similarity(LOWER(i.normalized_name), :normalizedQuery) >= :minSimilarity
                            OR EXISTS (
                                SELECT 1
                                FROM ingredient_terms it
                                WHERE it.ingredient_id = i.id
                                  AND it.deleted_at IS NULL
                                  AND it.term_type = 'ALIAS'
                                  AND (
                                        LOWER(it.normalized_term) LIKE CONCAT('%', :escapedNameLike, '%') ESCAPE '\\'
                                        OR similarity(LOWER(it.normalized_term), :normalizedQuery) >= :minSimilarity
                                  )
                            )
                      )
                    ORDER BY
                      CASE
                        WHEN LOWER(i.normalized_name) = :normalizedQuery THEN 0
                        WHEN LOWER(i.code) = :rawLowerQuery THEN 1
                        WHEN EXISTS (
                            SELECT 1 FROM ingredient_terms it
                            WHERE it.ingredient_id = i.id
                              AND it.deleted_at IS NULL
                              AND it.term_type = 'ALIAS'
                              AND LOWER(it.normalized_term) = :normalizedQuery
                        ) THEN 2
                        WHEN LOWER(i.normalized_name) LIKE CONCAT(:escapedNameLike, '%') ESCAPE '\\' THEN 3
                        WHEN LOWER(i.normalized_name) LIKE CONCAT('%', :escapedNameLike, '%') ESCAPE '\\' THEN 4
                        WHEN LOWER(i.code) LIKE CONCAT('%', :escapedCodeLike, '%') ESCAPE '\\' THEN 5
                        WHEN EXISTS (
                            SELECT 1 FROM ingredient_terms it
                            WHERE it.ingredient_id = i.id
                              AND it.deleted_at IS NULL
                              AND it.term_type = 'ALIAS'
                              AND LOWER(it.normalized_term) LIKE CONCAT('%', :escapedNameLike, '%') ESCAPE '\\'
                        ) THEN 6
                        ELSE 7
                      END ASC,
                      GREATEST(
                        similarity(LOWER(i.normalized_name), :normalizedQuery),
                        COALESCE((
                            SELECT MAX(similarity(LOWER(it.normalized_term), :normalizedQuery))
                            FROM ingredient_terms it
                            WHERE it.ingredient_id = i.id
                              AND it.deleted_at IS NULL
                              AND it.term_type = 'ALIAS'
                        ), 0.0)
                      ) DESC,
                      i.name ASC
                    """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM ingredients i
                    WHERE i.deleted_at IS NULL
                      AND (:activeOnly = FALSE OR i.is_active = TRUE)
                      AND (:groupFilter = '' OR i.ingredient_group = :groupFilter)
                      AND (
                            LOWER(i.normalized_name) LIKE CONCAT('%', :escapedNameLike, '%') ESCAPE '\\'
                            OR LOWER(i.code) LIKE CONCAT('%', :escapedCodeLike, '%') ESCAPE '\\'
                            OR similarity(LOWER(i.normalized_name), :normalizedQuery) >= :minSimilarity
                            OR EXISTS (
                                SELECT 1
                                FROM ingredient_terms it
                                WHERE it.ingredient_id = i.id
                                  AND it.deleted_at IS NULL
                                  AND it.term_type = 'ALIAS'
                                  AND (
                                        LOWER(it.normalized_term) LIKE CONCAT('%', :escapedNameLike, '%') ESCAPE '\\'
                                        OR similarity(LOWER(it.normalized_term), :normalizedQuery) >= :minSimilarity
                                  )
                            )
                      )
                    """,
            nativeQuery = true
    )
    Page<Ingredient> searchByKeywordTrgm(
            @Param("normalizedQuery") String normalizedQuery,
            @Param("escapedNameLike") String escapedNameLike,
            @Param("rawLowerQuery") String rawLowerQuery,
            @Param("escapedCodeLike") String escapedCodeLike,
            @Param("groupFilter") String groupFilter,
            @Param("activeOnly") boolean activeOnly,
            @Param("minSimilarity") double minSimilarity,
            Pageable pageable
    );

    @Query(value = """
            SELECT COUNT(*) FILTER (WHERE deleted_at IS NULL) AS "totalCount",
                   COUNT(*) FILTER (WHERE deleted_at IS NULL AND is_active = TRUE) AS "activeCount",
                   COUNT(*) FILTER (WHERE deleted_at IS NULL AND is_active = FALSE) AS "inactiveCount"
            FROM ingredients
            """, nativeQuery = true)
    IngredientAggregateCountsProjection fetchDashboardAggregateCounts();

    interface IngredientAggregateCountsProjection {
        long getTotalCount();
        long getActiveCount();
        long getInactiveCount();
    }
}
