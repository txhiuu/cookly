package com.cookly.auth.repository;

import com.cookly.auth.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Query("select rt.tokenFamilyId from RefreshToken rt where rt.tokenHash = :tokenHash")
    Optional<UUID> findTokenFamilyIdByTokenHash(@Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select rt from RefreshToken rt where rt.tokenHash = :tokenHash")
    Optional<RefreshToken> findForUpdateByTokenHash(@Param("tokenHash") String tokenHash);

    List<RefreshToken> findAllByTokenFamilyIdOrderByCreatedAtAsc(UUID tokenFamilyId);

    List<RefreshToken> findAllByUserIdOrderByCreatedAtAsc(UUID userId);

    long countByUserIdAndRevokedAtIsNullAndExpiresAtAfter(UUID userId, Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken rt
            set rt.revokedAt = :revokedAt,
                rt.revokedReason = :reason,
                rt.updatedAt = :revokedAt
            where rt.tokenFamilyId = :familyId
              and rt.revokedAt is null
            """)
    int revokeActiveTokensInFamily(
            @Param("familyId") UUID familyId,
            @Param("revokedAt") Instant revokedAt,
            @Param("reason") String reason
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken rt
            set rt.revokedAt = :revokedAt,
                rt.revokedReason = :reason,
                rt.updatedAt = :revokedAt
            where rt.user.id = :userId
              and rt.revokedAt is null
            """)
    int revokeAllActiveTokensByUserId(
            @Param("userId") UUID userId,
            @Param("revokedAt") Instant revokedAt,
            @Param("reason") String reason
    );
}
