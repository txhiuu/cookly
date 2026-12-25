package com.cookly.auth.repository;

import com.cookly.auth.entity.AuthVerificationToken;
import com.cookly.auth.entity.VerificationTokenType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface AuthVerificationTokenRepository extends JpaRepository<AuthVerificationToken, UUID> {

    Optional<AuthVerificationToken> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AuthVerificationToken t where t.tokenHash = :tokenHash")
    Optional<AuthVerificationToken> findForUpdateByTokenHash(@Param("tokenHash") String tokenHash);

    Optional<AuthVerificationToken> findFirstByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
            UUID userId,
            VerificationTokenType tokenType
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AuthVerificationToken t
            set t.usedAt = :usedAt
            where t.user.id = :userId
              and t.tokenType = :tokenType
              and t.usedAt is null
            """)
    int markAllUnusedAsUsed(
            @Param("userId") UUID userId,
            @Param("tokenType") VerificationTokenType tokenType,
            @Param("usedAt") Instant usedAt
    );
}
