package com.cookly.recipe.repository;

import com.cookly.recipe.entity.ModerationLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Append-only persistence repository for {@link ModerationLog} entries (V7, extended in V14).
 */
public interface ModerationLogRepository extends JpaRepository<ModerationLog, UUID> {

    @EntityGraph(attributePaths = {"actor"})
    Page<ModerationLog> findAllByRecipeIdAndReviewIdIsNullOrderByCreatedAtDescIdDesc(UUID recipeId, Pageable pageable);

    default Page<ModerationLog> findAllByRecipeIdOrderByCreatedAtDescIdDesc(UUID recipeId, Pageable pageable) {
        return findAllByRecipeIdAndReviewIdIsNullOrderByCreatedAtDescIdDesc(recipeId, pageable);
    }

    @EntityGraph(attributePaths = {"actor"})
    Page<ModerationLog> findAllByReviewIdOrderByCreatedAtDescIdDesc(UUID reviewId, Pageable pageable);
}
