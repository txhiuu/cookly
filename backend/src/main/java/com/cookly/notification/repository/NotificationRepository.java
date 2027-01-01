package com.cookly.notification.repository;

import com.cookly.notification.entity.Notification;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence gateway for user-scoped in-app notifications, atomic idempotent insert,
 * and batched retention cleanup.
 */
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    long countByUserIdAndReadFalse(UUID userId);

    Page<Notification> findAllByUserId(UUID userId, Pageable pageable);

    Page<Notification> findAllByUserIdAndReadFalse(UUID userId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT n FROM Notification n WHERE n.id = :id AND n.userId = :userId")
    Optional<Notification> findByIdAndUserIdForUpdate(@Param("id") UUID id, @Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query(
            value = """
                    INSERT INTO notifications (
                        id, user_id, actor_id, event_type, title, message,
                        reference_type, reference_id, action_url, dedup_key,
                        is_read, read_at, created_at
                    )
                    VALUES (
                        :id, :userId, :actorId, :eventType, :title, :message,
                        :referenceType, :referenceId, :actionUrl, :dedupKey,
                        FALSE, NULL, :createdAt
                    )
                    ON CONFLICT (user_id, dedup_key) WHERE dedup_key IS NOT NULL
                    DO NOTHING
                    """,
            nativeQuery = true
    )
    int insertIgnoreDuplicate(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("actorId") UUID actorId,
            @Param("eventType") String eventType,
            @Param("title") String title,
            @Param("message") String message,
            @Param("referenceType") String referenceType,
            @Param("referenceId") UUID referenceId,
            @Param("actionUrl") String actionUrl,
            @Param("dedupKey") String dedupKey,
            @Param("createdAt") Instant createdAt
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Notification n
            SET n.read = true,
                n.readAt = COALESCE(n.readAt, :readAt)
            WHERE n.userId = :userId AND n.read = false
            """)
    int markAllAsReadByUserId(@Param("userId") UUID userId, @Param("readAt") Instant readAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            value = """
                    DELETE FROM notifications
                    WHERE id IN (
                        SELECT id
                        FROM notifications
                        WHERE is_read = TRUE AND created_at < :cutoff
                        ORDER BY created_at ASC, id ASC
                        LIMIT :batchSize
                    )
                    """,
            nativeQuery = true
    )
    int deleteReadBatchOlderThan(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);
}
