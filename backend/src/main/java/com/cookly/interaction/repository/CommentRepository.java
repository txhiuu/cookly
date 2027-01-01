package com.cookly.interaction.repository;

import com.cookly.interaction.entity.Comment;
import com.cookly.interaction.entity.CommentLifecycleStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence repository for 2-level {@link Comment} trees (V13 {@code comments}).
 */
public interface CommentRepository extends JpaRepository<Comment, UUID> {

    @Query("SELECT c FROM Comment c JOIN FETCH c.recipe JOIN FETCH c.author WHERE c.id = :commentId")
    Optional<Comment> findByIdWithRecipeAndAuthor(@Param("commentId") UUID commentId);

    @Query(
            value = "SELECT * FROM comments WHERE id = :commentId FOR UPDATE",
            nativeQuery = true
    )
    Optional<Comment> findByIdForUpdate(@Param("commentId") UUID commentId);

    @Query(
            value = "SELECT c FROM Comment c JOIN FETCH c.author "
                    + "WHERE c.recipe.id = :recipeId AND c.parent IS NULL "
                    + "AND c.deletedAt IS NULL "
                    + "AND c.lifecycleStatus <> com.cookly.interaction.entity.CommentLifecycleStatus.DELETED",
            countQuery = "SELECT COUNT(c) FROM Comment c "
                    + "WHERE c.recipe.id = :recipeId AND c.parent IS NULL "
                    + "AND c.deletedAt IS NULL "
                    + "AND c.lifecycleStatus <> com.cookly.interaction.entity.CommentLifecycleStatus.DELETED"
    )
    Page<Comment> findRootCommentsByRecipeId(@Param("recipeId") UUID recipeId, Pageable pageable);

    @Query(
            "SELECT c FROM Comment c JOIN FETCH c.author "
                    + "WHERE c.parent.id IN :parentIds "
                    + "AND c.deletedAt IS NULL "
                    + "AND c.lifecycleStatus = com.cookly.interaction.entity.CommentLifecycleStatus.ACTIVE "
                    + "ORDER BY c.createdAt ASC, c.id ASC"
    )
    List<Comment> findActiveRepliesByParentIdIn(@Param("parentIds") Collection<UUID> parentIds);

    boolean existsByParent_IdAndDeletedAtIsNullAndLifecycleStatus(
            UUID parentId,
            CommentLifecycleStatus lifecycleStatus
    );
}
