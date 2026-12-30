package com.cookly.recipeimport.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.recipeimport.dto.ImportIssue;
import com.cookly.recipeimport.model.ImportBatchResultPayload;
import com.cookly.user.entity.User;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Bulk ZIP/Excel recipe import session persisted in {@code import_batches} (Flyway V9).
 */
@Entity
@Table(name = "import_batches")
public class ImportBatch extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by", nullable = false)
    private User uploadedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "confirmed_by")
    private User confirmedBy;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "archive_sha256", nullable = false, length = 64)
    private String archiveSha256;

    @Column(name = "archive_size_bytes", nullable = false)
    private long archiveSizeBytes;

    @Column(name = "staging_archive_key", length = 255)
    private String stagingArchiveKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private ImportBatchStatus status = ImportBatchStatus.PREVIEWED;

    @Column(name = "total_recipes", nullable = false)
    private int totalRecipes;

    @Column(name = "valid_count", nullable = false)
    private int validCount;

    @Column(name = "warning_count", nullable = false)
    private int warningCount;

    @Column(name = "error_count", nullable = false)
    private int errorCount;

    @Column(name = "can_confirm", nullable = false)
    private boolean canConfirm;

    @Column(name = "confirm_attempt_id")
    private UUID confirmAttemptId;

    @Column(name = "confirm_lease_expires_at")
    private Instant confirmLeaseExpiresAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "errors_json", columnDefinition = "jsonb")
    private List<ImportIssue> errorsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_json", columnDefinition = "jsonb")
    private ImportBatchResultPayload resultJson;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    @OneToMany(mappedBy = "batch", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("rowNumber ASC")
    private List<ImportBatchItem> items = new ArrayList<>();

    protected ImportBatch() {
    }

    public ImportBatch(
            User uploadedBy,
            String originalFilename,
            String archiveSha256,
            long archiveSizeBytes,
            String stagingArchiveKey,
            ImportBatchStatus status,
            int totalRecipes,
            int validCount,
            int warningCount,
            int errorCount,
            boolean canConfirm,
            Instant expiresAt,
            List<ImportIssue> errorsJson
    ) {
        this.uploadedBy = Objects.requireNonNull(uploadedBy, "uploadedBy must not be null");
        this.originalFilename = Objects.requireNonNull(originalFilename, "originalFilename must not be null");
        this.archiveSha256 = Objects.requireNonNull(archiveSha256, "archiveSha256 must not be null");
        this.archiveSizeBytes = archiveSizeBytes;
        this.status = Objects.requireNonNull(status, "status must not be null");
        if (this.status == ImportBatchStatus.PREVIEWED) {
            this.stagingArchiveKey = Objects.requireNonNull(stagingArchiveKey, "stagingArchiveKey must not be null for PREVIEWED");
        } else {
            this.stagingArchiveKey = stagingArchiveKey;
        }
        if (this.status == ImportBatchStatus.PREVIEW_FAILED && canConfirm) {
            throw new IllegalArgumentException("PREVIEW_FAILED batch must not be confirmable");
        }
        this.totalRecipes = totalRecipes;
        this.validCount = validCount;
        this.warningCount = warningCount;
        this.errorCount = errorCount;
        this.canConfirm = canConfirm;
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        this.errorsJson = errorsJson == null || errorsJson.isEmpty() ? null : new ArrayList<>(errorsJson);
    }

    public User getUploadedBy() {
        return uploadedBy;
    }

    public User getConfirmedBy() {
        return confirmedBy;
    }

    public void setConfirmedBy(User confirmedBy) {
        this.confirmedBy = confirmedBy;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getArchiveSha256() {
        return archiveSha256;
    }

    public long getArchiveSizeBytes() {
        return archiveSizeBytes;
    }

    public String getStagingArchiveKey() {
        return stagingArchiveKey;
    }

    public void setStagingArchiveKey(String stagingArchiveKey) {
        this.stagingArchiveKey = stagingArchiveKey;
    }

    public ImportBatchStatus getStatus() {
        return status;
    }

    public void setStatus(ImportBatchStatus status) {
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public int getTotalRecipes() {
        return totalRecipes;
    }

    public int getValidCount() {
        return validCount;
    }

    public int getWarningCount() {
        return warningCount;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public boolean isCanConfirm() {
        return canConfirm;
    }

    public void setCanConfirm(boolean canConfirm) {
        this.canConfirm = canConfirm;
    }

    public UUID getConfirmAttemptId() {
        return confirmAttemptId;
    }

    public void setConfirmAttemptId(UUID confirmAttemptId) {
        this.confirmAttemptId = confirmAttemptId;
    }

    public Instant getConfirmLeaseExpiresAt() {
        return confirmLeaseExpiresAt;
    }

    public void setConfirmLeaseExpiresAt(Instant confirmLeaseExpiresAt) {
        this.confirmLeaseExpiresAt = confirmLeaseExpiresAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public void setCancelledAt(Instant cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public List<ImportIssue> getErrorsJson() {
        return errorsJson == null ? List.of() : List.copyOf(errorsJson);
    }

    public ImportBatchResultPayload getResultJson() {
        return resultJson;
    }

    public void setResultJson(ImportBatchResultPayload resultJson) {
        this.resultJson = resultJson;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public long getVersion() {
        return version;
    }

    public List<ImportBatchItem> getItems() {
        return items;
    }

    public void addItem(ImportBatchItem item) {
        Objects.requireNonNull(item, "item must not be null");
        item.setBatch(this);
        this.items.add(item);
    }
}
