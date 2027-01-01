package com.cookly.moderation.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.community.entity.CommunityPost;
import com.cookly.community.entity.CommunityPostComment;
import com.cookly.interaction.entity.Comment;
import com.cookly.interaction.entity.Review;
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
 * Persistent user content report with typed {@code ON DELETE RESTRICT} target links
 * and immutable pre-moderation content snapshot (V15 {@code moderation_reports}).
 */
@Entity
@Table(name = "moderation_reports")
public class ModerationReport extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_id", nullable = false, updatable = false)
    private User reporter;

    @Column(name = "reporter_id", insertable = false, updatable = false)
    private UUID reporterId;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, updatable = false, length = 30)
    private ReportTargetType targetType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_recipe_id", updatable = false)
    private Recipe targetRecipe;

    @Column(name = "target_recipe_id", insertable = false, updatable = false)
    private UUID targetRecipeId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_review_id", updatable = false)
    private Review targetReview;

    @Column(name = "target_review_id", insertable = false, updatable = false)
    private UUID targetReviewId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_comment_id", updatable = false)
    private Comment targetComment;

    @Column(name = "target_comment_id", insertable = false, updatable = false)
    private UUID targetCommentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_community_comment_id", updatable = false)
    private CommunityPostComment targetCommunityComment;

    @Column(name = "target_community_comment_id", insertable = false, updatable = false)
    private UUID targetCommunityCommentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_community_post_id", updatable = false)
    private CommunityPost targetCommunityPost;

    @Column(name = "target_community_post_id", insertable = false, updatable = false)
    private UUID targetCommunityPostId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_author_id", nullable = false, updatable = false)
    private User targetAuthor;

    @Column(name = "target_author_id", insertable = false, updatable = false)
    private UUID targetAuthorId;

    @Column(name = "target_content_snapshot", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String targetContentSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_type", nullable = false, updatable = false, length = 30)
    private ReportReasonType reasonType;

    @Column(name = "reason_detail", updatable = false, columnDefinition = "TEXT")
    private String reasonDetail;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ReportStatus status = ReportStatus.OPEN;

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution_action", length = 30)
    private ReportModerationAction resolutionAction;

    @Column(name = "resolution_note", columnDefinition = "TEXT")
    private String resolutionNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resolved_by")
    private User resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    protected ModerationReport() {
    }

    private ModerationReport(
            User reporter,
            ReportTargetType targetType,
            Recipe targetRecipe,
            Review targetReview,
            Comment targetComment,
            CommunityPostComment targetCommunityComment,
            CommunityPost targetCommunityPost,
            User targetAuthor,
            String targetContentSnapshot,
            ReportReasonType reasonType,
            String reasonDetail
    ) {
        this.reporter = Objects.requireNonNull(reporter, "reporter must not be null");
        this.targetType = Objects.requireNonNull(targetType, "targetType must not be null");
        this.targetRecipe = targetRecipe;
        this.targetReview = targetReview;
        this.targetComment = targetComment;
        this.targetCommunityComment = targetCommunityComment;
        this.targetCommunityPost = targetCommunityPost;
        this.targetAuthor = Objects.requireNonNull(targetAuthor, "targetAuthor must not be null");
        this.targetContentSnapshot = Objects.requireNonNull(targetContentSnapshot, "targetContentSnapshot must not be null");
        this.reasonType = Objects.requireNonNull(reasonType, "reasonType must not be null");
        this.reasonDetail = reasonDetail;
        this.status = ReportStatus.OPEN;
    }

    public static ModerationReport forRecipe(
            User reporter,
            Recipe target,
            User targetAuthor,
            String snapshot,
            ReportReasonType reasonType,
            String reasonDetail
    ) {
        return new ModerationReport(
                reporter, ReportTargetType.RECIPE,
                Objects.requireNonNull(target, "target recipe must not be null"),
                null, null, null, null,
                targetAuthor, snapshot, reasonType, reasonDetail
        );
    }

    public static ModerationReport forReview(
            User reporter,
            Review target,
            User targetAuthor,
            String snapshot,
            ReportReasonType reasonType,
            String reasonDetail
    ) {
        return new ModerationReport(
                reporter, ReportTargetType.REVIEW,
                null, Objects.requireNonNull(target, "target review must not be null"),
                null, null, null,
                targetAuthor, snapshot, reasonType, reasonDetail
        );
    }

    public static ModerationReport forComment(
            User reporter,
            Comment target,
            User targetAuthor,
            String snapshot,
            ReportReasonType reasonType,
            String reasonDetail
    ) {
        return new ModerationReport(
                reporter, ReportTargetType.COMMENT,
                null, null,
                Objects.requireNonNull(target, "target comment must not be null"),
                null, null,
                targetAuthor, snapshot, reasonType, reasonDetail
        );
    }

    public static ModerationReport forCommunityComment(
            User reporter,
            CommunityPostComment target,
            User targetAuthor,
            String snapshot,
            ReportReasonType reasonType,
            String reasonDetail
    ) {
        return new ModerationReport(
                reporter, ReportTargetType.COMMUNITY_COMMENT,
                null, null, null,
                Objects.requireNonNull(target, "target community comment must not be null"),
                null,
                targetAuthor, snapshot, reasonType, reasonDetail
        );
    }

    public static ModerationReport forCommunityPost(
            User reporter,
            CommunityPost target,
            User targetAuthor,
            String snapshot,
            ReportReasonType reasonType,
            String reasonDetail
    ) {
        return new ModerationReport(
                reporter, ReportTargetType.COMMUNITY_POST,
                null, null, null, null,
                Objects.requireNonNull(target, "target community post must not be null"),
                targetAuthor, snapshot, reasonType, reasonDetail
        );
    }

    public void startReview() {
        this.status = ReportStatus.IN_REVIEW;
    }

    public void resolveHidden(ReportModerationAction action, String note, User admin, Instant resolvedAt) {
        if (action != ReportModerationAction.HIDE_TARGET && action != ReportModerationAction.ARCHIVE_RECIPE) {
            throw new IllegalArgumentException("Expected HIDE_TARGET or ARCHIVE_RECIPE action");
        }
        this.status = ReportStatus.RESOLVED_HIDDEN;
        this.resolutionAction = action;
        this.resolutionNote = note;
        this.resolvedBy = Objects.requireNonNull(admin, "admin must not be null");
        this.resolvedAt = Objects.requireNonNull(resolvedAt, "resolvedAt must not be null");
    }

    public void resolveDismissed(String note, User admin, Instant resolvedAt) {
        this.status = ReportStatus.RESOLVED_DISMISSED;
        this.resolutionAction = ReportModerationAction.DISMISS;
        this.resolutionNote = note;
        this.resolvedBy = Objects.requireNonNull(admin, "admin must not be null");
        this.resolvedAt = Objects.requireNonNull(resolvedAt, "resolvedAt must not be null");
    }

    public UUID resolveTargetId() {
        return switch (targetType) {
            case RECIPE -> getTargetRecipeId();
            case REVIEW -> getTargetReviewId();
            case COMMENT -> getTargetCommentId();
            case COMMUNITY_COMMENT -> getTargetCommunityCommentId();
            case COMMUNITY_POST -> getTargetCommunityPostId();
        };
    }

    public User getReporter() {
        return reporter;
    }

    public UUID getReporterId() {
        return reporterId != null ? reporterId : (reporter != null ? reporter.getId() : null);
    }

    public ReportTargetType getTargetType() {
        return targetType;
    }

    public Recipe getTargetRecipe() {
        return targetRecipe;
    }

    public UUID getTargetRecipeId() {
        return targetRecipeId != null ? targetRecipeId : (targetRecipe != null ? targetRecipe.getId() : null);
    }

    public Review getTargetReview() {
        return targetReview;
    }

    public UUID getTargetReviewId() {
        return targetReviewId != null ? targetReviewId : (targetReview != null ? targetReview.getId() : null);
    }

    public Comment getTargetComment() {
        return targetComment;
    }

    public UUID getTargetCommentId() {
        return targetCommentId != null ? targetCommentId : (targetComment != null ? targetComment.getId() : null);
    }

    public CommunityPostComment getTargetCommunityComment() {
        return targetCommunityComment;
    }

    public UUID getTargetCommunityCommentId() {
        return targetCommunityCommentId != null
                ? targetCommunityCommentId
                : (targetCommunityComment != null ? targetCommunityComment.getId() : null);
    }

    public CommunityPost getTargetCommunityPost() {
        return targetCommunityPost;
    }

    public UUID getTargetCommunityPostId() {
        return targetCommunityPostId != null
                ? targetCommunityPostId
                : (targetCommunityPost != null ? targetCommunityPost.getId() : null);
    }

    public User getTargetAuthor() {
        return targetAuthor;
    }

    public UUID getTargetAuthorId() {
        return targetAuthorId != null ? targetAuthorId : (targetAuthor != null ? targetAuthor.getId() : null);
    }

    public String getTargetContentSnapshot() {
        return targetContentSnapshot;
    }

    public ReportReasonType getReasonType() {
        return reasonType;
    }

    public String getReasonDetail() {
        return reasonDetail;
    }

    public ReportStatus getStatus() {
        return status;
    }

    public ReportModerationAction getResolutionAction() {
        return resolutionAction;
    }

    public String getResolutionNote() {
        return resolutionNote;
    }

    public User getResolvedBy() {
        return resolvedBy;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public long getVersion() {
        return version;
    }
}
