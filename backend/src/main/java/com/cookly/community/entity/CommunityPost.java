package com.cookly.community.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.recipe.entity.Recipe;
import com.cookly.user.entity.User;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Recipe-linked Community Showcase post entity mapped strictly to {@code community_posts} (V15).
 */
@Entity
@Table(name = "community_posts")
public class CommunityPost extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false, updatable = false)
    private Recipe recipe;

    @Column(name = "recipe_id", insertable = false, updatable = false)
    private UUID recipeId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    private User author;

    @Column(name = "author_id", insertable = false, updatable = false)
    private UUID authorId;

    @Column(name = "recipe_title_snapshot", nullable = false, length = 200)
    private String recipeTitleSnapshot;

    @Column(name = "title", length = 200)
    private String title;

    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CommunityPostStatus status = CommunityPostStatus.ACTIVE;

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

    @OneToMany(mappedBy = "post", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("displayOrder ASC")
    private List<CommunityPostImage> images = new ArrayList<>();

    protected CommunityPost() {
    }

    public CommunityPost(Recipe recipe, User author, String recipeTitleSnapshot, String title, String content) {
        this.recipe = Objects.requireNonNull(recipe, "recipe must not be null");
        this.author = Objects.requireNonNull(author, "author must not be null");
        this.recipeTitleSnapshot = Objects.requireNonNull(recipeTitleSnapshot, "recipeTitleSnapshot must not be null");
        this.title = title;
        this.content = Objects.requireNonNull(content, "content must not be null");
        this.status = CommunityPostStatus.ACTIVE;
    }

    public void editContent(String title, String content, Instant editedAt) {
        this.title = title;
        this.content = Objects.requireNonNull(content, "content must not be null");
        this.editedAt = Objects.requireNonNull(editedAt, "editedAt must not be null");
    }

    public void markSoftDeleted(Instant deletedAt) {
        this.status = CommunityPostStatus.DELETED;
        this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
    }

    public void hideByModeration(User moderator, String reason, Instant moderatedAt) {
        this.status = CommunityPostStatus.HIDDEN_BY_MODERATION;
        this.moderationReason = reason;
        this.moderatedBy = moderator;
        this.moderatedAt = Objects.requireNonNull(moderatedAt, "moderatedAt must not be null");
        this.deletedAt = null;
    }

    public void addImage(CommunityPostImage image) {
        Objects.requireNonNull(image, "image must not be null");
        image.assignPost(this);
        this.images.add(image);
    }

    public boolean isActive() {
        return deletedAt == null && status == CommunityPostStatus.ACTIVE;
    }

    public boolean isDeleted() {
        return deletedAt != null || status == CommunityPostStatus.DELETED;
    }

    public boolean isHiddenByModeration() {
        return status == CommunityPostStatus.HIDDEN_BY_MODERATION;
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public UUID getRecipeId() {
        return recipeId != null ? recipeId : (recipe != null ? recipe.getId() : null);
    }

    public User getAuthor() {
        return author;
    }

    public UUID getAuthorId() {
        return authorId != null ? authorId : (author != null ? author.getId() : null);
    }

    public String getRecipeTitleSnapshot() {
        return recipeTitleSnapshot;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }

    public CommunityPostStatus getStatus() {
        return status;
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

    public List<CommunityPostImage> getImages() {
        return images;
    }
}
