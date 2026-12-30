package com.cookly.recipeimport.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Security-hardened configuration properties for Admin bulk ZIP/Excel recipe imports.
 * Externalizes staging location, batch quotas, archive bomb limits, OOXML parser limits,
 * stale confirm recovery lease, and cleanup scheduler behavior.
 */
@Validated
@ConfigurationProperties(prefix = "app.import")
public class RecipeImportProperties {

    @NotBlank(message = "app.import.staging-dir must not be blank")
    private String stagingDir = System.getProperty("java.io.tmpdir") + "/cookly/import-staging";

    @Positive(message = "app.import.preview-ttl-hours must be positive")
    private long previewTtlHours = 24L;

    @Positive(message = "app.import.confirming-lease-seconds must be positive")
    private long confirmingLeaseSeconds = 300L;

    @Positive(message = "app.import.max-recipes-per-batch must be positive")
    private int maxRecipesPerBatch = 200;

    @Positive(message = "app.import.max-error-rows-stored must be positive")
    private int maxErrorRowsStored = 500;

    @Valid
    @NotNull
    private ZipProperties zip = new ZipProperties();

    @Valid
    @NotNull
    private WorkbookProperties workbook = new WorkbookProperties();

    @Valid
    @NotNull
    private CleanupProperties cleanup = new CleanupProperties();

    @Valid
    @NotNull
    private StorageProperties storage = new StorageProperties();

    public String getStagingDir() {
        return stagingDir;
    }

    public void setStagingDir(String stagingDir) {
        this.stagingDir = stagingDir;
    }

    public long getPreviewTtlHours() {
        return previewTtlHours;
    }

    public void setPreviewTtlHours(long previewTtlHours) {
        this.previewTtlHours = previewTtlHours;
    }

    public long getConfirmingLeaseSeconds() {
        return confirmingLeaseSeconds;
    }

    public void setConfirmingLeaseSeconds(long confirmingLeaseSeconds) {
        this.confirmingLeaseSeconds = confirmingLeaseSeconds;
    }

    public int getMaxRecipesPerBatch() {
        return maxRecipesPerBatch;
    }

    public void setMaxRecipesPerBatch(int maxRecipesPerBatch) {
        this.maxRecipesPerBatch = maxRecipesPerBatch;
    }

    public int getMaxErrorRowsStored() {
        return maxErrorRowsStored;
    }

    public void setMaxErrorRowsStored(int maxErrorRowsStored) {
        this.maxErrorRowsStored = maxErrorRowsStored;
    }

    public ZipProperties getZip() {
        return zip;
    }

    public void setZip(ZipProperties zip) {
        this.zip = zip == null ? new ZipProperties() : zip;
    }

    public WorkbookProperties getWorkbook() {
        return workbook;
    }

    public void setWorkbook(WorkbookProperties workbook) {
        this.workbook = workbook == null ? new WorkbookProperties() : workbook;
    }

    public CleanupProperties getCleanup() {
        return cleanup;
    }

    public void setCleanup(CleanupProperties cleanup) {
        this.cleanup = cleanup == null ? new CleanupProperties() : cleanup;
    }

    public StorageProperties getStorage() {
        return storage;
    }

    public void setStorage(StorageProperties storage) {
        this.storage = storage == null ? new StorageProperties() : storage;
    }

    public Path resolveNormalizedStagingPath() {
        if (stagingDir == null || stagingDir.isBlank()) {
            throw new IllegalStateException("app.import.staging-dir must not be blank");
        }
        return Path.of(stagingDir.trim()).toAbsolutePath().normalize();
    }

    /**
     * Validates archive limits, workbook constraints, staging path isolation,
     * and production fail-closed cleanup invariants.
     */
    public void validateConfiguration(boolean prodProfile) {
        if (zip == null || workbook == null || cleanup == null || storage == null) {
            throw new IllegalStateException("app.import subsections must not be null");
        }
        String rawStagingDir = stagingDir == null ? "" : stagingDir.trim();
        if (rawStagingDir.isEmpty()) {
            throw new IllegalStateException("app.import.staging-dir must not be blank");
        }
        Path stagingPath = resolveNormalizedStagingPath();
        String lowerPath = stagingPath.toString().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (lowerPath.contains("/src/main/resources/static")
                || lowerPath.contains("/src/main/resources/public")
                || lowerPath.contains("/resources/static")
                || lowerPath.contains("/resources/public")
                || lowerPath.contains("/web/public")) {
            throw new IllegalStateException("app.import.staging-dir must reside outside web-served directories");
        }
        if (zip.getMaxEntryBytes() > zip.getMaxExpandedBytes()) {
            throw new IllegalStateException("app.import.zip.max-entry-bytes must not exceed max-expanded-bytes");
        }
        if (zip.getMaxWorkbookBytes() > zip.getMaxExpandedBytes()) {
            throw new IllegalStateException("app.import.zip.max-workbook-bytes must not exceed max-expanded-bytes");
        }
        if (cleanup.getBatchSize() <= 0 || cleanup.getLockTimeoutMs() <= 0) {
            throw new IllegalStateException("app.import.cleanup batch-size and lock-timeout-ms must be positive");
        }
        if (prodProfile) {
            if (!Path.of(rawStagingDir).isAbsolute()) {
                throw new IllegalStateException(
                        "app.import.staging-dir must be an absolute path backed by persistent storage in production"
                );
            }
            if (isEphemeralTempPath(stagingPath, lowerPath)) {
                throw new IllegalStateException(
                        "app.import.staging-dir must not use java.io.tmpdir or ephemeral temp directories in production"
                );
            }
            if (!storage.isDurableStorageConfirmed()) {
                throw new IllegalStateException(
                        "APP_IMPORT_DURABLE_STORAGE_CONFIRMED must be set to true in production to confirm app.import.staging-dir uses durable persistent storage"
                );
            }
            if (!cleanup.isEnabled()) {
                throw new IllegalStateException(
                        "APP_IMPORT_CLEANUP_ENABLED must be true in production so expired staging archives and stale confirmations are reclaimed"
                );
            }
        }
    }

    private static boolean isEphemeralTempPath(Path stagingPath, String normalizedLowerSlashPath) {
        String javaTmp = System.getProperty("java.io.tmpdir");
        if (javaTmp != null && !javaTmp.isBlank()) {
            Path tmpRoot = Path.of(javaTmp.trim()).toAbsolutePath().normalize();
            if (stagingPath.startsWith(tmpRoot)) {
                return true;
            }
        }
        return normalizedLowerSlashPath.equals("/tmp")
                || normalizedLowerSlashPath.startsWith("/tmp/")
                || normalizedLowerSlashPath.endsWith("/tmp")
                || normalizedLowerSlashPath.contains("/tmp/")
                || normalizedLowerSlashPath.equals("/var/tmp")
                || normalizedLowerSlashPath.startsWith("/var/tmp/")
                || normalizedLowerSlashPath.equals("/dev/shm")
                || normalizedLowerSlashPath.startsWith("/dev/shm/")
                || normalizedLowerSlashPath.endsWith("/temp")
                || normalizedLowerSlashPath.contains("/temp/");
    }

    public static class StorageProperties {

        private boolean durableStorageConfirmed = false;

        public boolean isDurableStorageConfirmed() {
            return durableStorageConfirmed;
        }

        public void setDurableStorageConfirmed(boolean durableStorageConfirmed) {
            this.durableStorageConfirmed = durableStorageConfirmed;
        }
    }

    public static class ZipProperties {

        @Positive(message = "app.import.zip.max-compressed-bytes must be positive")
        private long maxCompressedBytes = 52_428_800L;

        @Positive(message = "app.import.zip.max-expanded-bytes must be positive")
        private long maxExpandedBytes = 157_286_400L;

        @Positive(message = "app.import.zip.max-entries must be positive")
        private int maxEntries = 1000;

        @Positive(message = "app.import.zip.max-entry-bytes must be positive")
        private long maxEntryBytes = 10_485_760L;

        @Positive(message = "app.import.zip.max-workbook-bytes must be positive")
        private long maxWorkbookBytes = 15_728_640L;

        @Positive(message = "app.import.zip.max-compression-ratio must be positive")
        private double maxCompressionRatio = 100.0d;

        @Min(value = 1, message = "app.import.zip.max-path-depth must be at least 1")
        private int maxPathDepth = 6;

        public long getMaxCompressedBytes() {
            return maxCompressedBytes;
        }

        public void setMaxCompressedBytes(long maxCompressedBytes) {
            this.maxCompressedBytes = maxCompressedBytes;
        }

        public long getMaxExpandedBytes() {
            return maxExpandedBytes;
        }

        public void setMaxExpandedBytes(long maxExpandedBytes) {
            this.maxExpandedBytes = maxExpandedBytes;
        }

        public int getMaxEntries() {
            return maxEntries;
        }

        public void setMaxEntries(int maxEntries) {
            this.maxEntries = maxEntries;
        }

        public long getMaxEntryBytes() {
            return maxEntryBytes;
        }

        public void setMaxEntryBytes(long maxEntryBytes) {
            this.maxEntryBytes = maxEntryBytes;
        }

        public long getMaxWorkbookBytes() {
            return maxWorkbookBytes;
        }

        public void setMaxWorkbookBytes(long maxWorkbookBytes) {
            this.maxWorkbookBytes = maxWorkbookBytes;
        }

        public double getMaxCompressionRatio() {
            return maxCompressionRatio;
        }

        public void setMaxCompressionRatio(double maxCompressionRatio) {
            this.maxCompressionRatio = maxCompressionRatio;
        }

        public int getMaxPathDepth() {
            return maxPathDepth;
        }

        public void setMaxPathDepth(int maxPathDepth) {
            this.maxPathDepth = maxPathDepth;
        }
    }

    public static class WorkbookProperties {

        @Positive(message = "app.import.workbook.max-rows-per-sheet must be positive")
        private int maxRowsPerSheet = 5000;

        @DecimalMin(value = "0.001", message = "app.import.workbook.poi-min-inflate-ratio must be >= 0.001")
        @DecimalMax(value = "1.0", message = "app.import.workbook.poi-min-inflate-ratio must be <= 1.0")
        private double poiMinInflateRatio = 0.01d;

        @Positive(message = "app.import.workbook.poi-max-entry-size-bytes must be positive")
        private long poiMaxEntrySizeBytes = 10_485_760L;

        @Positive(message = "app.import.workbook.poi-max-file-count must be positive")
        private long poiMaxFileCount = 1000L;

        public int getMaxRowsPerSheet() {
            return maxRowsPerSheet;
        }

        public void setMaxRowsPerSheet(int maxRowsPerSheet) {
            this.maxRowsPerSheet = maxRowsPerSheet;
        }

        public double getPoiMinInflateRatio() {
            return poiMinInflateRatio;
        }

        public void setPoiMinInflateRatio(double poiMinInflateRatio) {
            this.poiMinInflateRatio = poiMinInflateRatio;
        }

        public long getPoiMaxEntrySizeBytes() {
            return poiMaxEntrySizeBytes;
        }

        public void setPoiMaxEntrySizeBytes(long poiMaxEntrySizeBytes) {
            this.poiMaxEntrySizeBytes = poiMaxEntrySizeBytes;
        }

        public long getPoiMaxFileCount() {
            return poiMaxFileCount;
        }

        public void setPoiMaxFileCount(long poiMaxFileCount) {
            this.poiMaxFileCount = poiMaxFileCount;
        }
    }

    public static class CleanupProperties {

        private boolean enabled = true;

        @Positive(message = "app.import.cleanup.initial-delay-ms must be positive")
        private long initialDelayMs = 120_000L;

        @Positive(message = "app.import.cleanup.fixed-delay-ms must be positive")
        private long fixedDelayMs = 300_000L;

        @Positive(message = "app.import.cleanup.batch-size must be positive")
        private int batchSize = 50;

        private long lockKey = 91_472_041L;

        @Positive(message = "app.import.cleanup.lock-timeout-ms must be positive")
        private long lockTimeoutMs = 1000L;

        @Min(value = 0, message = "app.import.cleanup.failure-log-cooldown-seconds must be >= 0")
        private long failureLogCooldownSeconds = 300L;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getInitialDelayMs() {
            return initialDelayMs;
        }

        public void setInitialDelayMs(long initialDelayMs) {
            this.initialDelayMs = initialDelayMs;
        }

        public long getFixedDelayMs() {
            return fixedDelayMs;
        }

        public void setFixedDelayMs(long fixedDelayMs) {
            this.fixedDelayMs = fixedDelayMs;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public long getLockKey() {
            return lockKey;
        }

        public void setLockKey(long lockKey) {
            this.lockKey = lockKey;
        }

        public long getLockTimeoutMs() {
            return lockTimeoutMs;
        }

        public void setLockTimeoutMs(long lockTimeoutMs) {
            this.lockTimeoutMs = lockTimeoutMs;
        }

        public long getFailureLogCooldownSeconds() {
            return failureLogCooldownSeconds;
        }

        public void setFailureLogCooldownSeconds(long failureLogCooldownSeconds) {
            this.failureLogCooldownSeconds = failureLogCooldownSeconds;
        }
    }
}
