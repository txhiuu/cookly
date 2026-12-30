package com.cookly.recipeimport.repository;

import com.cookly.recipeimport.entity.ImportBatch;
import com.cookly.recipeimport.entity.ImportBatchStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence repository for {@link ImportBatch} lifecycle, history pagination,
 * pessimistic row locking, and multi-instance cleanup scheduling.
 */
public interface ImportBatchRepository extends JpaRepository<ImportBatch, UUID> {

    @Query(
            value = "SELECT * FROM import_batches WHERE id = :id FOR UPDATE",
            nativeQuery = true
    )
    Optional<ImportBatch> findByIdForUpdate(@Param("id") UUID id);

    @EntityGraph(attributePaths = {"uploadedBy", "confirmedBy"})
    Optional<ImportBatch> findWithActorsById(UUID id);

    @EntityGraph(attributePaths = {"uploadedBy", "confirmedBy"})
    Page<ImportBatch> findAllWithActorsByStatusOrderByCreatedAtDescIdAsc(ImportBatchStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"uploadedBy", "confirmedBy"})
    Page<ImportBatch> findAllWithActorsByOrderByCreatedAtDescIdAsc(Pageable pageable);

    @Query(
            value = "SELECT pg_try_advisory_xact_lock(:lockKey)",
            nativeQuery = true
    )
    boolean tryAcquireAdvisoryXactLock(@Param("lockKey") long lockKey);

    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value = """
                    UPDATE import_batches
                    SET confirm_lease_expires_at = :newLeaseExpiresAt,
                        version = version + 1,
                        updated_at = CURRENT_TIMESTAMP
                    WHERE id = :batchId
                      AND status = 'CONFIRMING'
                      AND confirm_attempt_id = :attemptId
                      AND confirm_lease_expires_at > :now
                    """,
            nativeQuery = true
    )
    int renewConfirmLeaseIfOwned(
            @org.springframework.data.repository.query.Param("batchId") UUID batchId,
            @org.springframework.data.repository.query.Param("attemptId") UUID attemptId,
            @org.springframework.data.repository.query.Param("now") Instant now,
            @org.springframework.data.repository.query.Param("newLeaseExpiresAt") Instant newLeaseExpiresAt
    );

    @Query(
            value = """
                    SELECT id FROM import_batches
                    WHERE status IN ('PREVIEWED', 'PREVIEW_FAILED')
                      AND expires_at < :now
                    ORDER BY expires_at ASC, id ASC
                    LIMIT :limit
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    List<UUID> findExpiredPreviewBatchIdsForUpdateSkipLocked(
            @Param("now") Instant now,
            @Param("limit") int limit
    );

    @Query(
            value = """
                    SELECT id FROM import_batches
                    WHERE status = 'CONFIRMING'
                      AND confirm_lease_expires_at < :now
                    ORDER BY confirm_lease_expires_at ASC, id ASC
                    LIMIT :limit
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    List<UUID> findStaleConfirmingBatchIdsForUpdateSkipLocked(
            @Param("now") Instant now,
            @Param("limit") int limit
    );

    @Query(
            value = """
                    SELECT id FROM import_batches
                    WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED')
                      AND staging_archive_key IS NOT NULL
                      AND expires_at < :now
                    ORDER BY expires_at ASC, id ASC
                    LIMIT :limit
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    List<UUID> findTerminalBatchIdsWithOrphanStagingArchive(
            @Param("now") Instant now,
            @Param("limit") int limit
    );
}
