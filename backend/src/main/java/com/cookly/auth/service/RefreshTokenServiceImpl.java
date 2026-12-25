package com.cookly.auth.service;

import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.common.exception.BusinessException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenServiceImpl.class);

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final JwtProperties jwtProperties;
    private final Clock clock;

    public RefreshTokenServiceImpl(
            RefreshTokenRepository refreshTokenRepository,
            UserRepository userRepository,
            JwtProperties jwtProperties,
            Clock clock
    ) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.userRepository = userRepository;
        this.jwtProperties = jwtProperties;
        this.clock = clock;
    }

    @Override
    @Transactional
    public IssuedRefreshToken issueInitialToken(
            User user,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata
    ) {
        Objects.requireNonNull(user, "user must not be null");
        Objects.requireNonNull(devicePlatform, "devicePlatform must not be null");

        Instant now = clock.instant();
        long ttlSeconds = jwtProperties.getRefreshExpirationSeconds();
        UUID tokenFamilyId = UUID.randomUUID();
        String rawRefreshToken = TokenHashUtils.generateOpaqueToken();
        String tokenHash = TokenHashUtils.sha256(rawRefreshToken);

        RefreshToken entity = new RefreshToken(
                user,
                tokenHash,
                tokenFamilyId,
                devicePlatform,
                metadata != null ? metadata.userAgent() : null,
                metadata != null ? metadata.ipAddress() : null,
                now.plusSeconds(ttlSeconds)
        );
        refreshTokenRepository.saveAndFlush(entity);

        return new IssuedRefreshToken(rawRefreshToken, tokenFamilyId, ttlSeconds);
    }

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public RotatedRefreshToken rotateRefreshToken(
            String rawRefreshToken,
            DevicePlatform requestedPlatform,
            UUID expectedWebSessionFamilyId,
            ClientRequestMetadata metadata
    ) {
        Objects.requireNonNull(requestedPlatform, "requestedPlatform must not be null");
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new UnauthorizedException("REFRESH_TOKEN_INVALID", "Refresh token is missing or invalid");
        }

        String tokenHash = TokenHashUtils.sha256(rawRefreshToken.trim());
        RefreshToken existing = refreshTokenRepository.findForUpdateByTokenHash(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("REFRESH_TOKEN_INVALID", "Invalid refresh token"));

        Instant now = clock.instant();

        if (existing.isRevoked()) {
            handleRevokedRefreshTokenAttempt(existing, requestedPlatform, expectedWebSessionFamilyId, now);
        }

        if (expectedWebSessionFamilyId != null && !expectedWebSessionFamilyId.equals(existing.getTokenFamilyId())) {
            throw new ForbiddenException("CSRF_TOKEN_INVALID", "Refresh session binding mismatch");
        }

        if (existing.getDevicePlatform() != requestedPlatform) {
            throw new UnauthorizedException("REFRESH_TOKEN_INVALID", "Refresh token platform mismatch");
        }

        if (existing.isExpired(now)) {
            throw new UnauthorizedException("REFRESH_TOKEN_EXPIRED", "Refresh token has expired");
        }

        User liveUser = userRepository.findWithRolesByIdAndDeletedAtIsNull(existing.getUser().getId())
                .orElseThrow(() -> new UnauthorizedException("REFRESH_TOKEN_INVALID", "Invalid refresh token"));
        assertUserActiveForRefresh(liveUser);

        long ttlSeconds = jwtProperties.getRefreshExpirationSeconds();
        String rawNewToken = TokenHashUtils.generateOpaqueToken();
        String newTokenHash = TokenHashUtils.sha256(rawNewToken);

        RefreshToken replacement = new RefreshToken(
                liveUser,
                newTokenHash,
                existing.getTokenFamilyId(),
                existing.getDevicePlatform(),
                metadata != null ? metadata.userAgent() : existing.getUserAgent(),
                metadata != null ? metadata.ipAddress() : existing.getIpAddress(),
                now.plusSeconds(ttlSeconds)
        );
        RefreshToken savedReplacement = refreshTokenRepository.saveAndFlush(replacement);
        existing.markRotated(savedReplacement, now);
        refreshTokenRepository.saveAndFlush(existing);

        return new RotatedRefreshToken(liveUser, rawNewToken, existing.getTokenFamilyId(), ttlSeconds);
    }

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public void revokeSessionByRefreshToken(
            UUID userId,
            String rawRefreshToken,
            DevicePlatform requestedPlatform,
            UUID expectedWebSessionFamilyId
    ) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(requestedPlatform, "requestedPlatform must not be null");
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new UnauthorizedException("REFRESH_TOKEN_INVALID", "Refresh token is missing or invalid");
        }

        String tokenHash = TokenHashUtils.sha256(rawRefreshToken.trim());
        RefreshToken existing = refreshTokenRepository.findForUpdateByTokenHash(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("REFRESH_TOKEN_INVALID", "Invalid refresh token"));

        if (!existing.getUser().getId().equals(userId)) {
            throw new ForbiddenException("FORBIDDEN", "Cannot revoke a session belonging to another user");
        }

        if (expectedWebSessionFamilyId != null && !expectedWebSessionFamilyId.equals(existing.getTokenFamilyId())) {
            throw new ForbiddenException("CSRF_TOKEN_INVALID", "Refresh session binding mismatch");
        }

        if (existing.getDevicePlatform() != requestedPlatform) {
            throw new UnauthorizedException("REFRESH_TOKEN_INVALID", "Refresh token platform mismatch");
        }

        Instant now = clock.instant();
        if (existing.isRevoked()) {
            String reason = existing.getRevokedReason();
            if (RefreshToken.REASON_LOGOUT.equals(reason) || RefreshToken.REASON_LOGOUT_ALL.equals(reason)) {
                return;
            }
            int revokedCount = refreshTokenRepository.revokeActiveTokensInFamily(
                    existing.getTokenFamilyId(),
                    now,
                    RefreshToken.REASON_REUSE_DETECTED
            );
            log.warn("Detected replay of already-revoked refresh token during logout (familyId={}, revokedCount={})",
                    existing.getTokenFamilyId(), revokedCount);
            throw new UnauthorizedException("REFRESH_TOKEN_REUSED", "Refresh token reuse detected; session family revoked");
        }

        refreshTokenRepository.revokeActiveTokensInFamily(
                existing.getTokenFamilyId(),
                now,
                RefreshToken.REASON_LOGOUT
        );
    }

    @Override
    @Transactional
    public int revokeAllUserTokens(UUID userId, String reason) {
        Objects.requireNonNull(userId, "userId must not be null");
        return refreshTokenRepository.revokeAllActiveTokensByUserId(userId, clock.instant(), reason);
    }

    private void handleRevokedRefreshTokenAttempt(
            RefreshToken existing,
            DevicePlatform requestedPlatform,
            UUID expectedWebSessionFamilyId,
            Instant now
    ) {
        RefreshToken replacement = existing.getReplacedByToken();
        long graceSeconds = jwtProperties.getRefreshConcurrencyGraceSeconds();

        boolean rotatedNormally = RefreshToken.REASON_ROTATED.equals(existing.getRevokedReason())
                && replacement != null
                && replacement.isActive(now);
        boolean withinGraceWindow = graceSeconds > 0
                && existing.getRevokedAt() != null
                && !now.isAfter(existing.getRevokedAt().plusSeconds(graceSeconds));
        boolean matchesSessionAndPlatform = existing.getDevicePlatform() == requestedPlatform
                && (expectedWebSessionFamilyId == null || expectedWebSessionFamilyId.equals(existing.getTokenFamilyId()));

        if (rotatedNormally && withinGraceWindow && matchesSessionAndPlatform) {
            throw new ConflictException(
                    "REFRESH_CONCURRENT_CONFLICT",
                    "Refresh token was concurrently rotated; retry using the latest session token"
            );
        }

        int revokedCount = refreshTokenRepository.revokeActiveTokensInFamily(
                existing.getTokenFamilyId(),
                now,
                RefreshToken.REASON_REUSE_DETECTED
        );
        log.warn("Refresh token reuse detected; revoked active family tokens (familyId={}, revokedCount={})",
                existing.getTokenFamilyId(), revokedCount);
        throw new UnauthorizedException(
                "REFRESH_TOKEN_REUSED",
                "Refresh token reuse detected; session family revoked"
        );
    }

    private static void assertUserActiveForRefresh(User user) {
        if (user.isDeleted()) {
            throw new UnauthorizedException("REFRESH_TOKEN_INVALID", "Invalid refresh token");
        }
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new ForbiddenException("ACCOUNT_LOCKED", "User account is locked");
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is disabled");
        }
    }
}
