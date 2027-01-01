package com.cookly.community.repository;

import com.cookly.community.entity.CommunityPost;
import com.cookly.community.entity.CommunityPostStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence gateway for recipe-linked {@link CommunityPost} records (V15).
 */
public interface CommunityPostRepository extends JpaRepository<CommunityPost, UUID> {

    boolean existsByIdAndDeletedAtIsNullAndStatus(UUID id, CommunityPostStatus status);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE CommunityPost p SET p.version = p.version + 1, p.updatedAt = :updatedAt WHERE p.id = :id AND p.version = :version")
    int incrementVersionIfUnchanged(
            @Param("id") UUID id,
            @Param("version") long version,
            @Param("updatedAt") Instant updatedAt
    );

    @Query(
            value = "SELECT p FROM CommunityPost p JOIN FETCH p.author JOIN FETCH p.recipe "
                    + "WHERE p.deletedAt IS NULL AND p.status = com.cookly.community.entity.CommunityPostStatus.ACTIVE",
            countQuery = "SELECT COUNT(p) FROM CommunityPost p "
                    + "WHERE p.deletedAt IS NULL AND p.status = com.cookly.community.entity.CommunityPostStatus.ACTIVE"
    )
    Page<CommunityPost> findActivePosts(Pageable pageable);

    @Query(
            value = "SELECT p FROM CommunityPost p JOIN FETCH p.author JOIN FETCH p.recipe "
                    + "WHERE p.recipe.id = :recipeId AND p.deletedAt IS NULL "
                    + "AND p.status = com.cookly.community.entity.CommunityPostStatus.ACTIVE",
            countQuery = "SELECT COUNT(p) FROM CommunityPost p "
                    + "WHERE p.recipe.id = :recipeId AND p.deletedAt IS NULL "
                    + "AND p.status = com.cookly.community.entity.CommunityPostStatus.ACTIVE"
    )
    Page<CommunityPost> findActivePostsByRecipeId(@Param("recipeId") UUID recipeId, Pageable pageable);

    @Query("SELECT p FROM CommunityPost p JOIN FETCH p.author JOIN FETCH p.recipe WHERE p.id = :postId")
    Optional<CommunityPost> findByIdWithAuthorAndRecipe(@Param("postId") UUID postId);

    @Query(
            value = "SELECT * FROM community_posts WHERE id = :postId FOR UPDATE",
            nativeQuery = true
    )
    Optional<CommunityPost> findByIdForUpdate(@Param("postId") UUID postId);
}
