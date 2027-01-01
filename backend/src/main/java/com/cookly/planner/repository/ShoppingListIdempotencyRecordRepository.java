package com.cookly.planner.repository;

import com.cookly.planner.entity.ShoppingListIdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ShoppingListIdempotencyRecordRepository extends JpaRepository<ShoppingListIdempotencyRecord, UUID> {

    Optional<ShoppingListIdempotencyRecord> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    @Modifying(clearAutomatically = false, flushAutomatically = true)
    @Query("DELETE FROM ShoppingListIdempotencyRecord r WHERE r.userId = :userId AND r.idempotencyKey = :key")
    void deleteByUserIdAndIdempotencyKey(@Param("userId") UUID userId, @Param("key") String key);

    @Modifying(clearAutomatically = false, flushAutomatically = true)
    @Query("DELETE FROM ShoppingListIdempotencyRecord r WHERE r.expiresAt <= :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
