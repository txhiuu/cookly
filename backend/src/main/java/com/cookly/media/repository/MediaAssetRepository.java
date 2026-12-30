package com.cookly.media.repository;

import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence repository for {@link MediaAsset} entities mapped to {@code media_assets} (V6).
 */
public interface MediaAssetRepository extends JpaRepository<MediaAsset, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM MediaAsset m WHERE m.id = :id")
    Optional<MediaAsset> findByIdForUpdate(@Param("id") UUID id);

    Optional<MediaAsset> findByPublicId(String publicId);

    @Query(
            value = "SELECT * FROM media_assets WHERE public_id = :publicId FOR UPDATE",
            nativeQuery = true
    )
    Optional<MediaAsset> findByPublicIdForUpdate(@Param("publicId") String publicId);

    @Query(
            value = "SELECT * FROM media_assets WHERE public_id IN (:publicIds) ORDER BY public_id ASC FOR UPDATE",
            nativeQuery = true
    )
    List<MediaAsset> findAllByPublicIdInOrderByPublicIdAscForUpdate(@Param("publicIds") Collection<String> publicIds);

    @Query(
            value = """
                    SELECT *
                    FROM media_assets
                    WHERE status = 'UPLOAD_PENDING'
                      AND upload_lease_expires_at <= :now
                      AND (next_delete_attempt_at IS NULL OR next_delete_attempt_at <= :now)
                    ORDER BY upload_lease_expires_at ASC, created_at ASC
                    FOR UPDATE SKIP LOCKED
                    LIMIT :batchSize
                    """,
            nativeQuery = true
    )
    List<MediaAsset> findDueUploadPendingForUpdateSkipLocked(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(
            value = """
                    SELECT *
                    FROM media_assets
                    WHERE status = 'STAGED'
                      AND staged_expires_at <= :now
                    ORDER BY staged_expires_at ASC, created_at ASC
                    FOR UPDATE SKIP LOCKED
                    LIMIT :batchSize
                    """,
            nativeQuery = true
    )
    List<MediaAsset> findDueStagedExpiredForUpdateSkipLocked(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(
            value = """
                    SELECT *
                    FROM media_assets
                    WHERE status = 'DELETE_PENDING'
                      AND (next_delete_attempt_at IS NULL OR next_delete_attempt_at <= :now)
                    ORDER BY next_delete_attempt_at ASC NULLS FIRST, created_at ASC
                    FOR UPDATE SKIP LOCKED
                    LIMIT :batchSize
                    """,
            nativeQuery = true
    )
    List<MediaAsset> findDueDeletePendingForUpdateSkipLocked(
            @Param("now") Instant now,
            @Param("batchSize") int batchSize
    );

    @Query(
            value = """
                    SELECT *
                    FROM media_assets
                    WHERE id IN (:ids)
                      AND status = 'DELETE_PENDING'
                      AND (next_delete_attempt_at IS NULL OR next_delete_attempt_at <= :now)
                    ORDER BY public_id ASC
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    List<MediaAsset> findSpecificDueDeletePendingForUpdateSkipLocked(
            @Param("ids") Collection<UUID> ids,
            @Param("now") Instant now
    );

    boolean existsByPublicIdAndIdNotAndStatusNot(String publicId, UUID id, MediaAssetStatus status);

    List<MediaAsset> findAllByPublicIdIn(Collection<String> publicIds);

    List<MediaAsset> findAllByUploadedByAndStatus(UUID uploadedBy, MediaAssetStatus status);

    List<MediaAsset> findAllByUploadedByAndAssetScopeAndStatus(
            UUID uploadedBy,
            MediaAssetScope assetScope,
            MediaAssetStatus status
    );

    List<MediaAsset> findAllByStatusAndUploadLeaseExpiresAtBefore(MediaAssetStatus status, Instant cutoff);

    List<MediaAsset> findAllByStatusAndStagedExpiresAtBefore(MediaAssetStatus status, Instant cutoff);

    List<MediaAsset> findAllByStatusAndNextDeleteAttemptAtBefore(MediaAssetStatus status, Instant cutoff);

    @Query(value = """
            SELECT COUNT(*) AS "totalCount",
                   COUNT(*) FILTER (WHERE status = 'UPLOAD_PENDING') AS "uploadPendingCount",
                   COUNT(*) FILTER (WHERE status = 'STAGED') AS "stagedCount",
                   COUNT(*) FILTER (WHERE status = 'ATTACHED') AS "attachedCount",
                   COUNT(*) FILTER (WHERE status = 'DELETE_PENDING') AS "deletePendingCount",
                   COUNT(*) FILTER (WHERE status = 'DELETED') AS "deletedCount",
                   COUNT(*) FILTER (WHERE status = 'DELETE_FAILED') AS "deleteFailedCount"
            FROM media_assets
            """, nativeQuery = true)
    MediaAggregateCountsProjection fetchDashboardAggregateCounts();

    interface MediaAggregateCountsProjection {
        long getTotalCount();
        long getUploadPendingCount();
        long getStagedCount();
        long getAttachedCount();
        long getDeletePendingCount();
        long getDeletedCount();
        long getDeleteFailedCount();
    }
}
