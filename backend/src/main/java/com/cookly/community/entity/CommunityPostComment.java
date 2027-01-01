package com.cookly.community.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Two-level threaded comment on a {@link CommunityPost} mapped to {@code community_post_comments} (V15).
 */
@Entity
@Table(name = "community_post_comments")
public class CommunityPostComment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false, updatable = false)
    private CommunityPost post;

    @Column(name = "post_id", insertable = false, updatable = false)
    private UUID postId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    private User author;

    @Column(name = "author_id", insertable = false, updatable = false)
    private UUID authorId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id", updatable = false)
    private CommunityPostComment parent;

    @Column(name = "parent_id", insertable = false, updatable = false)
    private UUID parentId;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "lifecycle_status", nullable = false, length = 30)
    private CommentLifecycleStatus lifecycleStatus = CommentLifecycleStatus.ACTIVE;

    @Column(name = "moderation_reason", columnDefinition = "TEXT")
    private String moderationReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "moderated_by")
    private User moderatedBy;

    @Column(name = "moderated_at")
    private Instant moderatedAt;

    @Column(name = "edited_at")
    private Instant editedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected CommunityPostComment() {
    }

    public CommunityPostComment(CommunityPost post, User author, CommunityPostComment parent, String content) {
        this.post = Objects.requireNonNull(post, "post must not be null");
        this.author = Objects.requireNonNull(author, "author must not be null");
        this.parent = parent;
        this.content = Objects.requireNonNull(content, "content must not be null");
        this.lifecycleStatus = CommentLifecycleStatus.ACTIVE;
    }

    public void editContent(String content, Instant editedAt) {
        this.content = Objects.requireNonNull(content, "content must not be null");
        this.editedAt = Objects.requireNonNull(editedAt, "editedAt must not be null");
    }

    public void markDeletedPlaceholder() {
        this.lifecycleStatus = CommentLifecycleStatus.DELETED_PLACEHOLDER;
        this.content = null;
        this.deletedAt = null;
    }

    public void markSoftDeleted(Instant deletedAt) {
        this.lifecycleStatus = CommentLifecycleStatus.DELETED;
        this.content = null;
        this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
    }

    public void hideByModeration(User moderator, String reason, Instant moderatedAt) {
        this.lifecycleStatus = CommentLifecycleStatus.HIDDEN_BY_MODERATION;
        this.content = null;
        this.moderationReason = reason;
        this.moderatedBy = moderator;
        this.moderatedAt = Objects.requireNonNull(moderatedAt, "moderatedAt must not be null");
        this.deletedAt = null;
    }

    public boolean isRoot() {
        return getParentId() == null;
    }

    public boolean isActive() {
        return deletedAt == null && lifecycleStatus == CommentLifecycleStatus.ACTIVE;
    }

    public boolean isDeleted() {
        return deletedAt != null || lifecycleStatus == CommentLifecycleStatus.DELETED;
    }

    public boolean isPlaceholder() {
        return lifecycleStatus == CommentLifecycleStatus.DELETED_PLACEHOLDER
                || lifecycleStatus == CommentLifecycleStatus.HIDDEN_BY_MODERATION;
    }

    public CommunityPost getPost() {
        return post;
    }

    public UUID getPostId() {
        return postId != null ? postId : (post != null ? post.getId() : null);
    }

    public User getAuthor() {
        return author;
    }

    public UUID getAuthorId() {
        return authorId != null ? authorId : (author != null ? author.getId() : null);
    }

    public CommunityPostComment getParent() {
        return parent;
    }

    public UUID getParentId() {
        return parentId != null ? parentId : (parent != null ? parent.getId() : null);
    }

    public String getContent() {
        return content;
    }

    public CommentLifecycleStatus getLifecycleStatus() {
        return lifecycleStatus;
    }

    public String getModerationReason() {
        return moderationReason;
    }

    public User getModeratedBy() {
        return moderatedBy;
    }

    public Instant getModeratedAt() {
        return moderatedAt;
    }

    public Instant getEditedAt() {
        return editedAt;
    }

    public long getVersion() {
        return version;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }
}
