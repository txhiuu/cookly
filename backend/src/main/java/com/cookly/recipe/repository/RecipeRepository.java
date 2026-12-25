package com.cookly.recipe.repository;

import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence and specification repository for {@link Recipe} aggregate roots.
 */
public interface RecipeRepository extends JpaRepository<Recipe, UUID>, JpaSpecificationExecutor<Recipe> {

    Optional<Recipe> findByIdAndDeletedAtIsNull(UUID id);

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

    Optional<Recipe> findBySlugIgnoreCaseAndDeletedAtIsNull(String slug);

    Optional<Recipe> findByRecipeCodeIgnoreCase(String recipeCode);

    Optional<Recipe> findByRecipeCodeIgnoreCaseAndDeletedAtIsNull(String recipeCode);

    boolean existsByRecipeCodeIgnoreCase(String recipeCode);

    boolean existsBySlugIgnoreCaseAndDeletedAtIsNull(String slug);

    boolean existsBySlugIgnoreCaseAndDeletedAtIsNullAndIdNot(String slug, UUID id);

    boolean existsByCategoryIdAndDeletedAtIsNull(UUID categoryId);
}
