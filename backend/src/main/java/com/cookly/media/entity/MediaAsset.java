package com.cookly.media.entity;

import com.cookly.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistent media asset record mapped strictly to PostgreSQL {@code media_assets} (V6).
 * Tracks ownership ({@code uploadedBy}), scope, server-assigned {@code publicId}, and
 * durable crash-recovery/outbox states without coupling {@code media} to {@code user}.
 */
@Entity
@Table(name = "media_assets")
public class MediaAsset extends BaseEntity {

    public static final String IMAGE_RESOURCE_TYPE = "image";

    @Column(name = "public_id", nullable = false, length = 255, unique = true)
    private String publicId;

    @Column(name = "secure_url", columnDefinition = "TEXT")
    private String secureUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "asset_scope", nullable = false, length = 30)
    private MediaAssetScope assetScope;

    @Column(name = "resource_type", nullable = false, length = 20)
    private String resourceType = IMAGE_RESOURCE_TYPE;

    @Column(name = "format", length = 20)
    private String format;

    @Column(name = "width")
    private Integer width;

    @Column(name = "height")
    private Integer height;

    @Column(name = "bytes")
    private Long bytes;

    @Column(name = "uploaded_by", nullable = false, updatable = false)
    private UUID uploadedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private MediaAssetStatus status;

    @Column(name = "upload_lease_expires_at")
    private Instant uploadLeaseExpiresAt;

    @Column(name = "staged_expires_at")
    private Instant stagedExpiresAt;

    @Column(name = "attached_at")
    private Instant attachedAt;

    @Column(name = "delete_attempts", nullable = false)
    private int deleteAttempts = 0;

    @Column(name = "next_delete_attempt_at")
    private Instant nextDeleteAttemptAt;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected MediaAsset() {
    }

    private MediaAsset(
            String publicId,
            MediaAssetScope assetScope,
            UUID uploadedBy,
            MediaAssetStatus status,
            Instant uploadLeaseExpiresAt
    ) {
        this.publicId = requireNonBlank(publicId, "publicId");
        this.assetScope = Objects.requireNonNull(assetScope, "assetScope must not be null");
        this.resourceType = IMAGE_RESOURCE_TYPE;
        this.uploadedBy = Objects.requireNonNull(uploadedBy, "uploadedBy must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.uploadLeaseExpiresAt = uploadLeaseExpiresAt;
    }

    /**
     * Reserves a durable {@code UPLOAD_PENDING} row prior to executing the external Cloudinary HTTP call.
     */
    public static MediaAsset createUploadPending(
            String publicId,
            MediaAssetScope assetScope,
            UUID uploadedBy,
            Instant uploadLeaseExpiresAt
    ) {
        Objects.requireNonNull(uploadLeaseExpiresAt, "uploadLeaseExpiresAt must not be null");
        return new MediaAsset(
                publicId,
                assetScope,
                uploadedBy,
                MediaAssetStatus.UPLOAD_PENDING,
                uploadLeaseExpiresAt
        );
    }

    public void markStaged(
            String secureUrl,
            String format,
            int width,
            int height,
            long bytes,
            Instant stagedExpiresAt
    ) {
        if (this.status != MediaAssetStatus.UPLOAD_PENDING) {
            throw new IllegalStateException("Only UPLOAD_PENDING assets can transition to STAGED");
        }
        String cleanUrl = requireNonBlank(secureUrl, "secureUrl");
        if (!cleanUrl.toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw new IllegalArgumentException("secureUrl must use https scheme");
        }
        String cleanFormat = requireNonBlank(format, "format").toLowerCase(Locale.ROOT);
        if (width <= 0 || height <= 0 || bytes <= 0) {
            throw new IllegalArgumentException("Image dimensions and byte count must be positive");
        }
        this.secureUrl = cleanUrl;
        this.format = cleanFormat;
        this.width = width;
        this.height = height;
        this.bytes = bytes;
        this.uploadLeaseExpiresAt = null;
        this.stagedExpiresAt = Objects.requireNonNull(stagedExpiresAt, "stagedExpiresAt must not be null");
        this.status = MediaAssetStatus.STAGED;
    }

    public void markAttached(Instant attachedAt) {
        if (this.status != MediaAssetStatus.STAGED && this.status != MediaAssetStatus.ATTACHED) {
            throw new IllegalStateException("Only STAGED or ATTACHED assets can be attached");
        }
        if (this.secureUrl == null || this.format == null || this.width == null || this.height == null || this.bytes == null) {
            throw new IllegalStateException("Asset metadata must be populated before attaching");
        }
        this.status = MediaAssetStatus.ATTACHED;
        this.stagedExpiresAt = null;
        if (this.attachedAt == null) {
            this.attachedAt = Objects.requireNonNull(attachedAt, "attachedAt must not be null");
        }
    }

    public void markDeletePending(Instant nextDeleteAttemptAt, String reason) {
        if (this.status == MediaAssetStatus.DELETED) {
            throw new IllegalStateException("Deleted asset cannot transition back to DELETE_PENDING");
        }
        this.status = MediaAssetStatus.DELETE_PENDING;
        this.uploadLeaseExpiresAt = null;
        this.stagedExpiresAt = null;
        this.nextDeleteAttemptAt = Objects.requireNonNull(nextDeleteAttemptAt, "nextDeleteAttemptAt must not be null");
        this.lastError = trimNullable(reason);
    }

    public void markDeletePendingFromAttachedRelease(Instant nextDeleteAttemptAt) {
        if (this.status != MediaAssetStatus.ATTACHED) {
            throw new IllegalStateException("Only ATTACHED assets can be released to DELETE_PENDING");
        }
        markDeletePending(nextDeleteAttemptAt, "Released unreferenced asset");
    }

    public void markDeletePendingFromStagedExpiry(Instant nextDeleteAttemptAt) {
        if (this.status != MediaAssetStatus.STAGED) {
            throw new IllegalStateException("Only STAGED assets can transition to DELETE_PENDING on expiry");
        }
        markDeletePending(nextDeleteAttemptAt, "Staged asset expired before attachment");
    }

    public void extendDeleteClaimLease(Instant leaseExpiresAt) {
        if (this.status != MediaAssetStatus.DELETE_PENDING) {
            throw new IllegalStateException("Only DELETE_PENDING assets can extend delete worker lease");
        }
        this.nextDeleteAttemptAt = Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt must not be null");
    }

    public void extendUploadRecoveryLease(Instant leaseExpiresAt) {
        if (this.status != MediaAssetStatus.UPLOAD_PENDING) {
            throw new IllegalStateException("Only UPLOAD_PENDING assets can extend recovery worker lease");
        }
        Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt must not be null");
        this.uploadLeaseExpiresAt = leaseExpiresAt;
        this.nextDeleteAttemptAt = leaseExpiresAt;
    }

    public void markUploadReconciledDeleted(Instant deletedAt, String structuredAuditNote) {
        if (this.status != MediaAssetStatus.UPLOAD_PENDING) {
            throw new IllegalStateException("Only UPLOAD_PENDING assets can complete upload reconciliation deletion");
        }
        this.status = MediaAssetStatus.DELETED;
        this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        this.uploadLeaseExpiresAt = null;
        this.stagedExpiresAt = null;
        this.nextDeleteAttemptAt = null;
        this.lastError = trimNullable(structuredAuditNote);
    }

    public void recordUploadRecoveryRetry(
            Instant nextAttemptAt,
            String errorSummary,
            int maxAttempts,
            boolean allowPreserveStructuredError
    ) {
        if (this.status != MediaAssetStatus.UPLOAD_PENDING) {
            throw new IllegalStateException("Only UPLOAD_PENDING assets can record upload recovery attempts");
        }
        this.deleteAttempts++;
        if (errorSummary != null && (!allowPreserveStructuredError || !isStructuredMismatchRecoveryError(this.lastError))) {
            this.lastError = trimNullable(errorSummary);
        }
        if (maxAttempts > 0 && this.deleteAttempts >= maxAttempts) {
            this.status = MediaAssetStatus.DELETE_FAILED;
            this.uploadLeaseExpiresAt = null;
            this.stagedExpiresAt = null;
            this.nextDeleteAttemptAt = null;
        } else {
            Objects.requireNonNull(nextAttemptAt, "nextAttemptAt must not be null");
            this.uploadLeaseExpiresAt = nextAttemptAt;
            this.nextDeleteAttemptAt = nextAttemptAt;
        }
    }

    public void markDeleteFailedFromPendingRecovery(String structuredOrSafeError) {
        this.status = MediaAssetStatus.DELETE_FAILED;
        this.uploadLeaseExpiresAt = null;
        this.stagedExpiresAt = null;
        this.nextDeleteAttemptAt = null;
        if (structuredOrSafeError != null) {
            this.lastError = trimNullable(structuredOrSafeError);
        }
    }

    public void recordDeleteRetryFailure(Instant nextDeleteAttemptAt, String errorSummary, int maxAttempts) {
        if (this.status != MediaAssetStatus.DELETE_PENDING) {
            throw new IllegalStateException("Only DELETE_PENDING assets can record delete failures");
        }
        this.deleteAttempts++;
        this.lastError = trimNullable(errorSummary);
        if (maxAttempts > 0 && this.deleteAttempts >= maxAttempts) {
            this.status = MediaAssetStatus.DELETE_FAILED;
            this.nextDeleteAttemptAt = null;
        } else {
            this.nextDeleteAttemptAt = Objects.requireNonNull(nextDeleteAttemptAt, "nextDeleteAttemptAt must not be null");
        }
    }

    public void markDeleted(Instant deletedAt) {
        this.status = MediaAssetStatus.DELETED;
        this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        this.uploadLeaseExpiresAt = null;
        this.stagedExpiresAt = null;
        this.nextDeleteAttemptAt = null;
        this.lastError = null;
    }

    public void recordPendingUploadFailureNote(String errorSummary) {
        if (this.status == MediaAssetStatus.UPLOAD_PENDING && !isStructuredMismatchRecoveryError(this.lastError)) {
            this.lastError = trimNullable(errorSummary);
        }
    }

    public void recordMismatchRecoveryPending(String structuredPayload) {
        if (this.status != MediaAssetStatus.UPLOAD_PENDING) {
            throw new IllegalStateException("Only UPLOAD_PENDING assets can record mismatch recovery state");
        }
        this.lastError = requireNonBlank(structuredPayload, "structuredPayload");
    }

    public void markUploadMismatchCompensatedDeleted(Instant deletedAt, String structuredAuditPayload) {
        if (this.status != MediaAssetStatus.UPLOAD_PENDING) {
            throw new IllegalStateException("Only UPLOAD_PENDING assets can be compensated as deleted");
        }
        this.status = MediaAssetStatus.DELETED;
        this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        this.uploadLeaseExpiresAt = null;
        this.stagedExpiresAt = null;
        this.nextDeleteAttemptAt = null;
        this.lastError = requireNonBlank(structuredAuditPayload, "structuredAuditPayload");
    }

    private static boolean isStructuredMismatchRecoveryError(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        return trimmed.startsWith("{") && trimmed.contains("\"PUBLIC_ID_MISMATCH\"");
    }

    public void markUploadRejected(Instant deletedAt, String errorSummary) {
        if (this.status != MediaAssetStatus.UPLOAD_PENDING) {
            throw new IllegalStateException("Only UPLOAD_PENDING assets can be rejected as deleted");
        }
        this.status = MediaAssetStatus.DELETED;
        this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        this.uploadLeaseExpiresAt = null;
        this.stagedExpiresAt = null;
        this.nextDeleteAttemptAt = null;
        this.lastError = trimNullable(errorSummary);
    }

    public void markDeleteFailed(String errorSummary) {
        this.status = MediaAssetStatus.DELETE_FAILED;
        this.nextDeleteAttemptAt = null;
        this.lastError = trimNullable(errorSummary);
    }

    public String getPublicId() {
        return publicId;
    }

    public String getSecureUrl() {
        return secureUrl;
    }

    public MediaAssetScope getAssetScope() {
        return assetScope;
    }

    public String getResourceType() {
        return resourceType;
    }

    public String getFormat() {
        return format;
    }

    public Integer getWidth() {
        return width;
    }

    public Integer getHeight() {
        return height;
    }

    public Long getBytes() {
        return bytes;
    }

    public UUID getUploadedBy() {
        return uploadedBy;
    }

    public MediaAssetStatus getStatus() {
        return status;
    }

    public Instant getUploadLeaseExpiresAt() {
        return uploadLeaseExpiresAt;
    }

    public Instant getStagedExpiresAt() {
        return stagedExpiresAt;
    }

    public Instant getAttachedAt() {
        return attachedAt;
    }

    public int getDeleteAttempts() {
        return deleteAttempts;
    }

    public Instant getNextDeleteAttemptAt() {
        return nextDeleteAttemptAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.trim();
    }

    private static String trimNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    public String toString() {
        return "MediaAsset{"
                + "id=" + getId()
                + ", publicId='" + publicId + '\''
                + ", assetScope=" + assetScope
                + ", status=" + status
                + ", uploadedBy=" + uploadedBy
                + '}';
    }
}
