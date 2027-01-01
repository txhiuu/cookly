package com.cookly.recipe.repository;

import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence and specification repository for {@link Recipe} aggregate roots.
 */
public interface RecipeRepository extends JpaRepository<Recipe, UUID>, JpaSpecificationExecutor<Recipe>, RecipeSmartSearchRepository {

    Optional<Recipe> findByIdAndDeletedAtIsNull(UUID id);

    @EntityGraph(attributePaths = {"category", "author"})
    @Query("SELECT r FROM Recipe r WHERE r.id IN :ids AND r.status = com.cookly.recipe.entity.RecipeStatus.PUBLISHED AND r.deletedAt IS NULL")
    List<Recipe> findAllPublishedWithDetailsByIdIn(@Param("ids") Collection<UUID> ids);

    @EntityGraph(attributePaths = {"category", "author"})
    @Query("SELECT r FROM Recipe r WHERE r.id IN :ids")
    List<Recipe> findAllWithDetailsByIdIn(@Param("ids") Collection<UUID> ids);

    @EntityGraph(attributePaths = {"category", "author", "reviewedBy"})
    Optional<Recipe> findWithDetailsByIdAndDeletedAtIsNull(UUID id);

    @EntityGraph(attributePaths = {"category", "author"})
    Optional<Recipe> findWithDetailsByIdAndDeletedAtIsNullAndStatus(UUID id, RecipeStatus status);

    @EntityGraph(attributePaths = {"category", "author"})
    Optional<Recipe> findWithDetailsBySlugIgnoreCaseAndDeletedAtIsNullAndStatus(String slug, RecipeStatus status);

    @EntityGraph(attributePaths = {"category", "author"})
    @Query("SELECT r FROM Recipe r WHERE r.status = :status AND r.deletedAt IS NULL ORDER BY r.publishedAt DESC, r.id ASC")
    List<Recipe> findAllWithDetailsByStatusAndDeletedAtIsNull(@Param("status") RecipeStatus status);

    // Explicit native FOR UPDATE ensures strict PostgreSQL row locking because Hibernate 7
    // emits FOR NO KEY UPDATE for LockModeType.PESSIMISTIC_WRITE.
    @Query(
            value = "SELECT * FROM recipes WHERE id = :id AND deleted_at IS NULL FOR UPDATE",
            nativeQuery = true
    )
    Optional<Recipe> findByIdAndDeletedAtIsNullForUpdate(@Param("id") UUID id);

    @Query(
            value = "SELECT * FROM recipes WHERE id = :id FOR UPDATE",
            nativeQuery = true
    )
    Optional<Recipe> findByIdForUpdate(@Param("id") UUID id);

    Optional<Recipe> findBySlugIgnoreCaseAndDeletedAtIsNull(String slug);

    Optional<Recipe> findByRecipeCodeIgnoreCase(String recipeCode);

    Optional<Recipe> findByRecipeCodeIgnoreCaseAndDeletedAtIsNull(String recipeCode);

    @Query("SELECT r FROM Recipe r LEFT JOIN FETCH r.category WHERE UPPER(r.recipeCode) IN :upperCodes")
    List<Recipe> findAllByUpperRecipeCodesWithCategory(@Param("upperCodes") Collection<String> upperCodes);

    @Query("SELECT r FROM Recipe r WHERE LOWER(r.slug) IN :lowerSlugs AND r.deletedAt IS NULL")
    List<Recipe> findAllActiveByLowerSlugs(@Param("lowerSlugs") Collection<String> lowerSlugs);

    boolean existsByRecipeCodeIgnoreCase(String recipeCode);

    boolean existsByRecipeCodeIgnoreCaseAndIdNot(String recipeCode, UUID id);

    boolean existsBySlugIgnoreCaseAndDeletedAtIsNull(String slug);

    boolean existsBySlugIgnoreCaseAndDeletedAtIsNullAndIdNot(String slug, UUID id);

    boolean existsByCategoryIdAndDeletedAtIsNull(UUID categoryId);

    @Modifying
    @Query("UPDATE Recipe r SET r.version = r.version + 1, r.updatedAt = :updatedAt WHERE r.id = :id AND r.version = :version")
    int incrementVersionIfUnchanged(
            @Param("id") UUID id,
            @Param("version") long version,
            @Param("updatedAt") Instant updatedAt
    );

    Page<Recipe> findAllByStatusAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(RecipeStatus status, Pageable pageable);

    @Query("""
            SELECT
                COALESCE(SUM(CASE WHEN r.deletedAt IS NULL AND r.status = com.cookly.recipe.entity.RecipeStatus.DRAFT THEN 1L ELSE 0L END), 0L) AS draftCount,
                COALESCE(SUM(CASE WHEN r.deletedAt IS NULL AND r.status = com.cookly.recipe.entity.RecipeStatus.PENDING_REVIEW THEN 1L ELSE 0L END), 0L) AS pendingReviewCount,
                COALESCE(SUM(CASE WHEN r.deletedAt IS NULL AND r.status = com.cookly.recipe.entity.RecipeStatus.PUBLISHED THEN 1L ELSE 0L END), 0L) AS publishedCount,
                COALESCE(SUM(CASE WHEN r.deletedAt IS NULL AND r.status = com.cookly.recipe.entity.RecipeStatus.REJECTED THEN 1L ELSE 0L END), 0L) AS rejectedCount,
                COALESCE(SUM(CASE WHEN r.deletedAt IS NULL AND r.status = com.cookly.recipe.entity.RecipeStatus.ARCHIVED THEN 1L ELSE 0L END), 0L) AS archivedCount,
                COALESCE(SUM(CASE WHEN r.deletedAt IS NOT NULL THEN 1L ELSE 0L END), 0L) AS deletedCount,
                COALESCE(SUM(CASE WHEN r.deletedAt IS NULL AND r.sourceType = com.cookly.recipe.entity.RecipeSourceType.MANUAL THEN 1L ELSE 0L END), 0L) AS manualCount,
                COALESCE(SUM(CASE WHEN r.deletedAt IS NULL AND r.sourceType = com.cookly.recipe.entity.RecipeSourceType.IMPORT THEN 1L ELSE 0L END), 0L) AS importCount,
                COALESCE(SUM(CASE WHEN r.deletedAt IS NULL AND r.sourceType = com.cookly.recipe.entity.RecipeSourceType.USER_SUBMISSION THEN 1L ELSE 0L END), 0L) AS userSubmissionCount
            FROM Recipe r
            """)
    RecipeAggregateCountsProjection fetchDashboardAggregateCounts();

    interface RecipeAggregateCountsProjection {
        long getDraftCount();

        long getPendingReviewCount();

        long getPublishedCount();

        long getRejectedCount();

        long getArchivedCount();

        long getDeletedCount();

        long getManualCount();

        long getImportCount();

        long getUserSubmissionCount();
    }
}
