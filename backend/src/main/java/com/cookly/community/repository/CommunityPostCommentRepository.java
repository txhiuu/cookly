package com.cookly.community.repository;

import com.cookly.community.entity.CommunityPostComment;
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
 * Persistence repository for 2-level {@link CommunityPostComment} trees (V15).
 */
public interface CommunityPostCommentRepository extends JpaRepository<CommunityPostComment, UUID> {

    @Query("SELECT c FROM CommunityPostComment c JOIN FETCH c.post JOIN FETCH c.author WHERE c.id = :commentId")
    Optional<CommunityPostComment> findByIdWithPostAndAuthor(@Param("commentId") UUID commentId);

    @Query(
            value = "SELECT * FROM community_post_comments WHERE id = :commentId FOR UPDATE",
            nativeQuery = true
    )
    Optional<CommunityPostComment> findByIdForUpdate(@Param("commentId") UUID commentId);

    @Query(
            value = "SELECT c FROM CommunityPostComment c JOIN FETCH c.author "
                    + "WHERE c.post.id = :postId AND c.parent IS NULL "
                    + "AND c.deletedAt IS NULL "
                    + "AND c.lifecycleStatus <> com.cookly.interaction.entity.CommentLifecycleStatus.DELETED",
            countQuery = "SELECT COUNT(c) FROM CommunityPostComment c "
                    + "WHERE c.post.id = :postId AND c.parent IS NULL "
                    + "AND c.deletedAt IS NULL "
                    + "AND c.lifecycleStatus <> com.cookly.interaction.entity.CommentLifecycleStatus.DELETED"
    )
    Page<CommunityPostComment> findRootCommentsByPostId(@Param("postId") UUID postId, Pageable pageable);

    @Query(
            "SELECT c FROM CommunityPostComment c JOIN FETCH c.author "
                    + "WHERE c.parent.id IN :parentIds "
                    + "AND c.deletedAt IS NULL "
                    + "AND c.lifecycleStatus = com.cookly.interaction.entity.CommentLifecycleStatus.ACTIVE "
                    + "ORDER BY c.createdAt ASC, c.id ASC"
    )
    List<CommunityPostComment> findActiveRepliesByParentIdIn(@Param("parentIds") Collection<UUID> parentIds);

    boolean existsByParent_IdAndDeletedAtIsNullAndLifecycleStatus(
            UUID parentId,
            CommentLifecycleStatus lifecycleStatus
    );

    @Query(
            value = "SELECT post_id AS \"postId\", COUNT(*) AS \"count\" "
                    + "FROM community_post_comments "
                    + "WHERE post_id IN :postIds AND deleted_at IS NULL AND lifecycle_status = 'ACTIVE' "
                    + "GROUP BY post_id",
            nativeQuery = true
    )
    List<PostCommentCountProjection> countActiveCommentsByPostIdIn(@Param("postIds") Collection<UUID> postIds);

    interface PostCommentCountProjection {
        UUID getPostId();

        long getCount();
    }
}
