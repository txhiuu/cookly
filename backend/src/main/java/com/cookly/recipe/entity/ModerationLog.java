package com.cookly.recipe.entity;

import com.cookly.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.Hibernate;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only immutable audit log entry capturing recipe moderation transitions (V7)
 * and review restore transitions (V14).
 */
@Entity
@Table(name = "moderation_logs")
@Immutable
public class ModerationLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false, updatable = false)
    private Recipe recipe;

    @Column(name = "review_id", updatable = false)
    private UUID reviewId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_id", nullable = false, updatable = false)
    private User actor;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 30)
    private ModerationAction action;

    @Column(name = "from_status", updatable = false, length = 25)
    private String fromStatus;

    @Column(name = "to_status", nullable = false, updatable = false, length = 25)
    private String toStatus;

    @Column(name = "reason", updatable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ModerationLog() {
    }

    public ModerationLog(
            Recipe recipe,
            User actor,
            ModerationAction action,
            RecipeStatus fromStatus,
            RecipeStatus toStatus,
            String reason,
            Instant createdAt
    ) {
        if (Objects.requireNonNull(action, "action must not be null") == ModerationAction.RESTORE_REVIEW) {
            throw new IllegalArgumentException("Use ModerationLog.forReviewRestore for review restore entries");
        }
        this.recipe = Objects.requireNonNull(recipe, "recipe must not be null");
        this.reviewId = null;
        this.actor = Objects.requireNonNull(actor, "actor must not be null");
        this.action = action;
        this.fromStatus = fromStatus != null ? fromStatus.name() : null;
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus must not be null").name();
        this.reason = reason;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    private ModerationLog(
            Recipe recipe,
            UUID reviewId,
            User actor,
            ModerationAction action,
            String fromStatus,
            String toStatus,
            String reason,
            Instant createdAt
    ) {
        this.recipe = Objects.requireNonNull(recipe, "recipe must not be null");
        this.reviewId = Objects.requireNonNull(reviewId, "reviewId must not be null");
        this.actor = Objects.requireNonNull(actor, "actor must not be null");
        this.action = Objects.requireNonNull(action, "action must not be null");
        this.fromStatus = Objects.requireNonNull(fromStatus, "fromStatus must not be null");
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus must not be null");
        this.reason = reason;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    /**
     * Constructs an immutable V14 review-restore audit row linked to both the review and parent recipe.
     */
    public static ModerationLog forReviewRestore(
            Recipe recipe,
            UUID reviewId,
            User actor,
            String fromStatus,
            String toStatus,
            String reason,
            Instant createdAt
    ) {
        return new ModerationLog(
                recipe,
                reviewId,
                actor,
                ModerationAction.RESTORE_REVIEW,
                fromStatus,
                toStatus,
                reason,
                createdAt
        );
    }

    public UUID getId() {
        return id;
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public UUID getReviewId() {
        return reviewId;
    }

    public User getActor() {
        return actor;
    }

    public ModerationAction getAction() {
        return action;
    }

    public RecipeStatus getFromStatus() {
        if (fromStatus == null || reviewId != null) {
            return null;
        }
        return RecipeStatus.valueOf(fromStatus);
    }

    public RecipeStatus getToStatus() {
        if (reviewId != null) {
            return null;
        }
        return RecipeStatus.valueOf(toStatus);
    }

    public String getFromStatusValue() {
        return fromStatus;
    }

    public String getToStatusValue() {
        return toStatus;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) {
            return false;
        }
        ModerationLog that = (ModerationLog) o;
        return id != null && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }
}
