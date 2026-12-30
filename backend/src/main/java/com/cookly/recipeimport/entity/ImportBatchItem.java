package com.cookly.recipeimport.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipeimport.dto.ImportIssue;
import com.cookly.recipeimport.model.NormalizedImportPayload;
import com.cookly.recipeimport.model.UploadedImportMediaRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Per-recipe row state within an {@link ImportBatch} persisted in {@code import_batch_items} (Flyway V9).
 */
@Entity
@Table(name = "import_batch_items")
public class ImportBatchItem extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "batch_id", nullable = false)
    private ImportBatch batch;

    @Column(name = "row_number", nullable = false)
    private int rowNumber;

    @Column(name = "recipe_code", length = 64)
    private String recipeCode;

    @Column(name = "title", length = 200)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 20)
    private ImportBatchAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ImportBatchItemStatus status;

    @Column(name = "target_recipe_id")
    private UUID targetRecipeId;

    @Column(name = "target_recipe_version")
    private Long targetRecipeVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_status", length = 25)
    private RecipeStatus targetStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "normalized_payload_json", columnDefinition = "jsonb")
    private NormalizedImportPayload normalizedPayloadJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "uploaded_media_json", columnDefinition = "jsonb")
    private List<UploadedImportMediaRecord> uploadedMediaJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "errors_json", columnDefinition = "jsonb")
    private List<ImportIssue> errorsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "warnings_json", columnDefinition = "jsonb")
    private List<ImportIssue> warningsJson;

    protected ImportBatchItem() {
    }

    public ImportBatchItem(
            int rowNumber,
            String recipeCode,
            String title,
            ImportBatchAction action,
            ImportBatchItemStatus status,
            UUID targetRecipeId,
            Long targetRecipeVersion,
            RecipeStatus targetStatus,
            NormalizedImportPayload normalizedPayloadJson,
            List<ImportIssue> errorsJson,
            List<ImportIssue> warningsJson
    ) {
        this.rowNumber = rowNumber;
        this.recipeCode = recipeCode;
        this.title = title;
        this.action = Objects.requireNonNull(action, "action must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.targetRecipeId = targetRecipeId;
        this.targetRecipeVersion = targetRecipeVersion;
        this.targetStatus = targetStatus;
        this.normalizedPayloadJson = normalizedPayloadJson;
        this.errorsJson = errorsJson == null || errorsJson.isEmpty() ? null : new ArrayList<>(errorsJson);
        this.warningsJson = warningsJson == null || warningsJson.isEmpty() ? null : new ArrayList<>(warningsJson);
    }

    public ImportBatch getBatch() {
        return batch;
    }

    void setBatch(ImportBatch batch) {
        this.batch = batch;
    }

    public int getRowNumber() {
        return rowNumber;
    }

    public String getRecipeCode() {
        return recipeCode;
    }

    public String getTitle() {
        return title;
    }

    public ImportBatchAction getAction() {
        return action;
    }

    public void setAction(ImportBatchAction action) {
        this.action = Objects.requireNonNull(action, "action must not be null");
    }

    public ImportBatchItemStatus getStatus() {
        return status;
    }

    public void setStatus(ImportBatchItemStatus status) {
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public UUID getTargetRecipeId() {
        return targetRecipeId;
    }

    public void setTargetRecipeId(UUID targetRecipeId) {
        this.targetRecipeId = targetRecipeId;
    }

    public Long getTargetRecipeVersion() {
        return targetRecipeVersion;
    }

    public void setTargetRecipeVersion(Long targetRecipeVersion) {
        this.targetRecipeVersion = targetRecipeVersion;
    }

    public RecipeStatus getTargetStatus() {
        return targetStatus;
    }

    public NormalizedImportPayload getNormalizedPayloadJson() {
        return normalizedPayloadJson;
    }

    public List<UploadedImportMediaRecord> getUploadedMediaJson() {
        return uploadedMediaJson == null ? List.of() : List.copyOf(uploadedMediaJson);
    }

    public void setUploadedMediaJson(List<UploadedImportMediaRecord> uploadedMediaJson) {
        this.uploadedMediaJson = uploadedMediaJson == null || uploadedMediaJson.isEmpty()
                ? null
                : new ArrayList<>(uploadedMediaJson);
    }

    public List<ImportIssue> getErrorsJson() {
        return errorsJson == null ? List.of() : List.copyOf(errorsJson);
    }

    public List<ImportIssue> getWarningsJson() {
        return warningsJson == null ? List.of() : List.copyOf(warningsJson);
    }
}
