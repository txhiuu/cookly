package com.cookly.recipe.repository;

import com.cookly.recipe.entity.RecipeImage;
import com.cookly.recipe.entity.RecipeImageType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Persistence repository for {@link RecipeImage} entities.
 */
public interface RecipeImageRepository extends JpaRepository<RecipeImage, UUID> {

    List<RecipeImage> findAllByRecipeIdOrderBySortOrderAsc(UUID recipeId);

    List<RecipeImage> findAllByRecipeIdInOrderBySortOrderAsc(Collection<UUID> recipeIds);

    Optional<RecipeImage> findByRecipeIdAndPrimaryTrue(UUID recipeId);

    Optional<RecipeImage> findFirstByRecipeIdAndImageTypeOrderBySortOrderAsc(UUID recipeId, RecipeImageType imageType);

    boolean existsByCloudinaryPublicId(String cloudinaryPublicId);

    @Query("SELECT DISTINCT ri.cloudinaryPublicId FROM RecipeImage ri WHERE ri.cloudinaryPublicId IN :publicIds")
    Set<String> findReferencedPublicIds(@Param("publicIds") Collection<String> publicIds);
}
