package com.cookly.interaction.service;

import com.cookly.interaction.dto.AdminReviewDetailResponse;
import com.cookly.interaction.dto.RestoreReviewRequest;
import com.cookly.interaction.dto.ReviewModerationLogResponse;
import com.cookly.user.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Administrative moderation service for {@code reviews} supporting R1-OPEN-01 review restore
 * and coordinated review hiding with serialized engagement stats recomputation.
 */
public interface ReviewModerationService {

    AdminReviewDetailResponse getAdminReviewDetail(UUID reviewId);

    AdminReviewDetailResponse restoreModeratedReview(
            UUID reviewId,
            UUID adminUserId,
            String ifMatchHeader,
            RestoreReviewRequest request
    );

    Page<ReviewModerationLogResponse> getReviewModerationLogs(UUID reviewId, Pageable pageable);

    /**
     * Hides a visible review under {@code recipe_engagement_stats FOR UPDATE} -> {@code reviews FOR UPDATE}
     * lock order and recomputes visible aggregate stats within the caller's active ACID transaction.
     *
     * @return pre-redaction snapshot text for report audit preservation
     */
    String hideReviewByModerationLocked(UUID reviewId, User admin, String reason);

    static String formatReviewSnapshot(short rating, String comment) {
        if (comment == null || comment.isBlank()) {
            return "Rating " + rating + "/5";
        }
        return "Rating " + rating + "/5: " + comment;
    }
}
