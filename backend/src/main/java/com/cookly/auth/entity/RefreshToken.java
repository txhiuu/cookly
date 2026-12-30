package com.cookly.auth.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * JPA entity mapped strictly to PostgreSQL `refresh_tokens` (V1).
 * Persists only the SHA-256 hex digest of high-entropy opaque tokens; raw tokens are never stored.
 */
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken extends BaseEntity {

    public static final String REASON_ROTATED = "ROTATED";
    public static final String REASON_REUSE_DETECTED = "REUSE_DETECTED";
    public static final String REASON_LOGOUT = "LOGOUT";
    public static final String REASON_LOGOUT_ALL = "LOGOUT_ALL";
    public static final String REASON_PASSWORD_RESET = "PASSWORD_RESET";
    public static final String REASON_PASSWORD_CHANGED = "PASSWORD_CHANGED";
    public static final String REASON_ADMIN_STATUS_CHANGE = "ADMIN_STATUS_CHANGE";
    public static final String REASON_ADMIN_ROLE_CHANGE = "ADMIN_ROLE_CHANGE";

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, length = 255, unique = true)
    private String tokenHash;

    @Column(name = "token_family_id", nullable = false)
    private UUID tokenFamilyId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replaced_by_token_id")
    private RefreshToken replacedByToken;

    @Enumerated(EnumType.STRING)
    @Column(name = "device_platform", nullable = false, length = 20)
    private DevicePlatform devicePlatform = DevicePlatform.WEB;

    @Column(name = "user_agent", length = 500)
    private String userAgent;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_reason", length = 100)
    private String revokedReason;

    protected RefreshToken() {
    }

    public RefreshToken(
            User user,
            String tokenHash,
            UUID tokenFamilyId,
            DevicePlatform devicePlatform,
            String userAgent,
            String ipAddress,
            Instant expiresAt
    ) {
        this.user = Objects.requireNonNull(user, "user must not be null");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        this.tokenFamilyId = Objects.requireNonNull(tokenFamilyId, "tokenFamilyId must not be null");
        this.devicePlatform = Objects.requireNonNull(devicePlatform, "devicePlatform must not be null");
        this.userAgent = userAgent;
        this.ipAddress = ipAddress;
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isActive(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }

    public void markRotated(RefreshToken replacement, Instant rotatedAt) {
        Objects.requireNonNull(replacement, "replacement token must not be null");
        if (Objects.equals(replacement.getId(), getId())) {
            throw new IllegalArgumentException("Refresh token cannot be replaced by itself");
        }
        this.replacedByToken = replacement;
        this.revokedAt = Objects.requireNonNull(rotatedAt, "rotatedAt must not be null");
        this.revokedReason = REASON_ROTATED;
    }

    public void revoke(Instant revokedAt, String reason) {
        this.revokedAt = Objects.requireNonNull(revokedAt, "revokedAt must not be null");
        this.revokedReason = reason;
    }

    public User getUser() {
        return user;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public UUID getTokenFamilyId() {
        return tokenFamilyId;
    }

    public RefreshToken getReplacedByToken() {
        return replacedByToken;
    }

    public DevicePlatform getDevicePlatform() {
        return devicePlatform;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevokedReason() {
        return revokedReason;
    }
}
