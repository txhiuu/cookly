package com.cookly.interaction.service;

import com.cookly.common.exception.PreconditionFailedException;
import com.cookly.common.util.HttpPreconditionSupport;
import com.cookly.interaction.dto.AdminReviewDetailResponse;
import com.cookly.interaction.entity.Review;
import com.cookly.interaction.entity.ReviewModerationStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Strong opaque HTTP {@code ETag} generator and {@code If-Match} validator
 * for Admin Review moderation and restore endpoints (R1-OPEN-01).
 */
public final class ReviewEtagSupport {

    private static final String DOMAIN_PREFIX = "cookly:review-etag:v1:";

    private ReviewEtagSupport() {
    }

    public static String fromReview(Review review) {
        if (review == null || review.getId() == null || review.getModerationStatus() == null) {
            throw new IllegalArgumentException("Review must have non-null id and moderationStatus to compute ETag");
        }
        return computeStrongEtag(review.getId(), review.getVersion(), review.getModerationStatus(), review.getDeletedAt());
    }

    public static String fromDetailResponse(AdminReviewDetailResponse detail) {
        if (detail == null || detail.id() == null || detail.moderationStatus() == null) {
            throw new IllegalArgumentException("Review detail must have non-null id and moderationStatus to compute ETag");
        }
        return computeStrongEtag(detail.id(), detail.version(), detail.moderationStatus(), detail.deletedAt());
    }

    public static String computeStrongEtag(
            UUID reviewId,
            long version,
            ReviewModerationStatus moderationStatus,
            Instant deletedAt
    ) {
        if (reviewId == null || moderationStatus == null) {
            throw new IllegalArgumentException("Review id and moderationStatus must not be null");
        }
        String deletedToken = deletedAt != null ? deletedAt.toString() : "active";
        String canonical = DOMAIN_PREFIX + reviewId + ":" + version + ":" + moderationStatus.name() + ":" + deletedToken;
        return HttpPreconditionSupport.computeSha256StrongEtag("rev", canonical);
    }

    public static String parseSingleStrongEtag(String rawIfMatch) {
        return HttpPreconditionSupport.parseSingleStrongEtag(rawIfMatch);
    }

    public static void assertMatchesCurrent(String clientStrongEtag, Review review) {
        String currentEtag = fromReview(review);
        if (!HttpPreconditionSupport.matchesStrong(clientStrongEtag, currentEtag)) {
            throw new PreconditionFailedException(
                    "Review has changed since the supplied ETag. Refresh the review and try again."
            );
        }
    }
}
