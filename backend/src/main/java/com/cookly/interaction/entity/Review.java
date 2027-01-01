package com.cookly.interaction.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.recipe.entity.Recipe;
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
 * Persistent recipe review & star rating mapped strictly to PostgreSQL {@code reviews} (V13).
 * At most one non-deleted row may exist per {@code (recipe_id, user_id)}.
 */
@Entity
@Table(name = "reviews")
public class Review extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false, updatable = false)
    private Recipe recipe;

    @Column(name = "recipe_id", insertable = false, updatable = false)
    private UUID recipeId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Column(name = "user_id", insertable = false, updatable = false)
    private UUID userId;

    @Column(name = "rating", nullable = false)
    private short rating;

    @Column(name = "comment", columnDefinition = "TEXT")
    private String comment;

    @Enumerated(EnumType.STRING)
    @Column(name = "moderation_status", nullable = false, length = 30)
    private ReviewModerationStatus moderationStatus = ReviewModerationStatus.VISIBLE;

    @Column(name = "moderation_reason", columnDefinition = "TEXT")
    private String moderationReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "moderated_by")
    private User moderatedBy;

    @Column(name = "moderated_at")
    private Instant moderatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected Review() {
    }

    public Review(Recipe recipe, User user, short rating, String comment) {
        this.recipe = Objects.requireNonNull(recipe, "recipe must not be null");
        this.user = Objects.requireNonNull(user, "user must not be null");
        setRating(rating);
        this.comment = comment;
        this.moderationStatus = ReviewModerationStatus.VISIBLE;
    }

    public void updateContent(short rating, String comment) {
        setRating(rating);
        this.comment = comment;
    }

    public void softDelete(Instant deletedAt) {
        if (this.deletedAt == null) {
            this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        }
    }

    public void hideByModeration(User moderator, String reason, Instant moderatedAt) {
        this.moderationStatus = ReviewModerationStatus.HIDDEN_BY_MODERATION;
        this.moderatedBy = moderator;
        this.moderationReason = reason;
        this.moderatedAt = Objects.requireNonNull(moderatedAt, "moderatedAt must not be null");
    }

    /**
     * Restores a moderation-hidden review to public {@code VISIBLE} status (R1-OPEN-01).
     * Never used for user soft-deleted rows.
     */
    public void restoreByModeration() {
        this.moderationStatus = ReviewModerationStatus.VISIBLE;
        this.moderatedBy = null;
        this.moderationReason = null;
        this.moderatedAt = null;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public boolean isVisible() {
        return deletedAt == null && moderationStatus == ReviewModerationStatus.VISIBLE;
    }

    public boolean isHiddenByModeration() {
        return moderationStatus == ReviewModerationStatus.HIDDEN_BY_MODERATION;
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public UUID getRecipeId() {
        return recipeId != null ? recipeId : (recipe != null ? recipe.getId() : null);
    }

    public User getUser() {
        return user;
    }

    public UUID getUserId() {
        return userId != null ? userId : (user != null ? user.getId() : null);
    }

    public short getRating() {
        return rating;
    }

    public void setRating(short rating) {
        if (rating < 1 || rating > 5) {
            throw new IllegalArgumentException("rating must be between 1 and 5");
        }
        this.rating = rating;
    }

    public String getComment() {
        return comment;
    }

    public ReviewModerationStatus getModerationStatus() {
        return moderationStatus;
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

    public long getVersion() {
        return version;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }
}
