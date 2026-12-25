package com.cookly.media.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Externalized media storage and Cloudinary configuration properties.
 * Credentials are never logged, exposed in exceptions, or allowed as placeholders when enabled.
 */
@Validated
@ConfigurationProperties(prefix = "app.media")
public class MediaProperties {

    private static final int UPLOAD_LEASE_SAFETY_MARGIN_SECONDS = 30;
    private static final int MAX_ROOT_FOLDER_LENGTH = 100;
    private static final Pattern ROOT_FOLDER_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9/_-]*$");

    private static final Set<String> PLACEHOLDER_MARKERS = Set.of(
            "change_me",
            "changeme",
            "replace_with",
            "placeholder",
            "your_cloud",
            "your-cloud",
            "your_api",
            "your-api",
            "api_secret",
            "default",
            "example",
            "sample"
    );

    private static final Set<String> TEST_ONLY_MARKERS = Set.of(
            "test-only",
            "test_only"
    );

    private boolean enabled = false;

    private boolean strictAssetVerification = false;

    @NotBlank(message = "app.media.root-folder must not be blank")
    private String rootFolder = "cookly/dev";

    @Positive(message = "app.media.max-file-size-bytes must be positive")
    private long maxFileSizeBytes = 5_242_880L;

    @Positive(message = "app.media.max-image-width must be positive")
    private int maxImageWidth = 4096;

    @Positive(message = "app.media.max-image-height must be positive")
    private int maxImageHeight = 4096;

    @Positive(message = "app.media.max-image-pixels must be positive")
    private long maxImagePixels = 16_777_216L;

    @Positive(message = "app.media.staged-ttl-hours must be positive")
    private int stagedTtlHours = 24;

    @Positive(message = "app.media.upload-lease-seconds must be positive")
    private int uploadLeaseSeconds = 120;

    @Valid
    private CloudinaryProperties cloudinary = new CloudinaryProperties();

    @Valid
    private CleanupProperties cleanup = new CleanupProperties();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isStrictAssetVerification() {
        return strictAssetVerification;
    }

    public void setStrictAssetVerification(boolean strictAssetVerification) {
        this.strictAssetVerification = strictAssetVerification;
    }

    public String getRootFolder() {
        return rootFolder;
    }

    public void setRootFolder(String rootFolder) {
        this.rootFolder = rootFolder;
    }

    public long getMaxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    public void setMaxFileSizeBytes(long maxFileSizeBytes) {
        this.maxFileSizeBytes = maxFileSizeBytes;
    }

    public int getMaxImageWidth() {
        return maxImageWidth;
    }

    public void setMaxImageWidth(int maxImageWidth) {
        this.maxImageWidth = maxImageWidth;
    }

    public int getMaxImageHeight() {
        return maxImageHeight;
    }

    public void setMaxImageHeight(int maxImageHeight) {
        this.maxImageHeight = maxImageHeight;
    }

    public long getMaxImagePixels() {
        return maxImagePixels;
    }

    public void setMaxImagePixels(long maxImagePixels) {
        this.maxImagePixels = maxImagePixels;
    }

    public int getStagedTtlHours() {
        return stagedTtlHours;
    }

    public void setStagedTtlHours(int stagedTtlHours) {
        this.stagedTtlHours = stagedTtlHours;
    }

    public int getUploadLeaseSeconds() {
        return uploadLeaseSeconds;
    }

    public void setUploadLeaseSeconds(int uploadLeaseSeconds) {
        this.uploadLeaseSeconds = uploadLeaseSeconds;
    }

    public CloudinaryProperties getCloudinary() {
        return cloudinary;
    }

    public void setCloudinary(CloudinaryProperties cloudinary) {
        this.cloudinary = cloudinary == null ? new CloudinaryProperties() : cloudinary;
    }

    public CleanupProperties getCleanup() {
        return cleanup;
    }

    public void setCleanup(CleanupProperties cleanup) {
        this.cleanup = cleanup == null ? new CleanupProperties() : cleanup;
    }

    public String getNormalizedRootFolder() {
        return validateAndNormalizeRootFolder(rootFolder);
    }

    /**
     * Validates media constraints, fail-fast credential checks when enabled,
     * and production hardening invariants. Never leaks secrets in exception messages.
     */
    public void validateConfiguration(boolean prodProfile, boolean allowTestValues) {
        if (cloudinary == null) {
            throw new IllegalStateException("app.media.cloudinary section must not be null");
        }
        if (cleanup == null) {
            throw new IllegalStateException("app.media.cleanup section must not be null");
        }
        String normalizedRoot = validateAndNormalizeRootFolder(rootFolder);
        this.rootFolder = normalizedRoot;

        if (maxFileSizeBytes <= 0) {
            throw new IllegalStateException("APP_MEDIA_MAX_FILE_SIZE_BYTES must be positive");
        }
        if (maxImageWidth <= 0 || maxImageHeight <= 0 || maxImagePixels <= 0) {
            throw new IllegalStateException("Image dimension and pixel limits must be positive");
        }
        if (stagedTtlHours <= 0) {
            throw new IllegalStateException("APP_MEDIA_STAGED_TTL_HOURS must be positive");
        }
        if (cloudinary.getConnectTimeoutSeconds() <= 0 || cloudinary.getReadTimeoutSeconds() <= 0) {
            throw new IllegalStateException("Cloudinary connect and read timeout seconds must be positive");
        }
        int minUploadLease = cloudinary.getConnectTimeoutSeconds()
                + cloudinary.getReadTimeoutSeconds()
                + UPLOAD_LEASE_SAFETY_MARGIN_SECONDS;
        if (uploadLeaseSeconds < minUploadLease) {
            throw new IllegalStateException(
                    "APP_MEDIA_UPLOAD_LEASE_SECONDS must be at least connectTimeout + readTimeout + "
                            + UPLOAD_LEASE_SAFETY_MARGIN_SECONDS + " seconds (" + minUploadLease + "s)"
            );
        }
        validateCleanupConfiguration(minUploadLease);

        if (prodProfile) {
            if (!strictAssetVerification) {
                throw new IllegalStateException(
                        "APP_MEDIA_STRICT_ASSET_VERIFICATION must be true in production"
                );
            }
            if (!cloudinary.isSecure()) {
                throw new IllegalStateException("CLOUDINARY_SECURE must be true in production");
            }
            if (isLocalDefaultFolder(normalizedRoot)) {
                throw new IllegalStateException(
                        "CLOUDINARY_ROOT_FOLDER must not use local dev/test folder defaults in production"
                );
            }
        }

        if (!enabled) {
            return;
        }

        if (prodProfile && !cleanup.isEnabled()) {
            throw new IllegalStateException(
                    "APP_MEDIA_CLEANUP_ENABLED must be true in production when APP_MEDIA_ENABLED=true"
            );
        }
        if (!cloudinary.isSecure()) {
            throw new IllegalStateException("CLOUDINARY_SECURE must be true when media storage is enabled");
        }
        validateCredential("CLOUDINARY_CLOUD_NAME", cloudinary.getCloudName(), allowTestValues);
        validateCredential("CLOUDINARY_API_KEY", cloudinary.getApiKey(), allowTestValues);
        validateCredential("CLOUDINARY_API_SECRET", cloudinary.getApiSecret(), allowTestValues);
        if (cloudinary.getFolderMode() == null) {
            throw new IllegalStateException(
                    "CLOUDINARY_FOLDER_MODE must be configured as FIXED or DYNAMIC when APP_MEDIA_ENABLED=true"
            );
        }
    }

    private static String validateAndNormalizeRootFolder(String rawFolder) {
        if (rawFolder == null || rawFolder.isBlank()) {
            throw new IllegalStateException("CLOUDINARY_ROOT_FOLDER must not be blank");
        }
        String normalized = rawFolder.trim();
        if (normalized.length() > MAX_ROOT_FOLDER_LENGTH
                || normalized.contains("..")
                || normalized.contains("//")
                || normalized.endsWith("/")
                || !ROOT_FOLDER_PATTERN.matcher(normalized).matches()) {
            throw new IllegalStateException(
                    "CLOUDINARY_ROOT_FOLDER must match lowercase alphanumeric path format (e.g. cookly/prod)"
            );
        }
        return normalized;
    }

    private static boolean isLocalDefaultFolder(String folder) {
        String lower = folder.toLowerCase(Locale.ROOT);
        return "cookly/dev".equals(lower)
                || lower.startsWith("cookly/dev/")
                || "cookly/test".equals(lower)
                || lower.startsWith("cookly/test/")
                || "dev".equals(lower)
                || "test".equals(lower);
    }

    private static void validateCredential(String envName, String rawValue, boolean allowTestValues) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new IllegalStateException(
                    envName + " must be configured and non-empty when APP_MEDIA_ENABLED=true"
            );
        }
        String trimmed = rawValue.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (String marker : PLACEHOLDER_MARKERS) {
            if (lower.contains(marker)) {
                throw new IllegalStateException(envName + " must not contain placeholder or default markers");
            }
        }
        if (!allowTestValues) {
            for (String marker : TEST_ONLY_MARKERS) {
                if (lower.contains(marker)) {
                    throw new IllegalStateException(envName + " must not contain test-only markers outside test profile");
                }
            }
        }
    }

    @Override
    public String toString() {
        return "MediaProperties{"
                + "enabled=" + enabled
                + ", strictAssetVerification=" + strictAssetVerification
                + ", rootFolder='" + rootFolder + '\''
                + ", maxFileSizeBytes=" + maxFileSizeBytes
                + ", maxImageWidth=" + maxImageWidth
                + ", maxImageHeight=" + maxImageHeight
                + ", maxImagePixels=" + maxImagePixels
                + ", stagedTtlHours=" + stagedTtlHours
                + ", uploadLeaseSeconds=" + uploadLeaseSeconds
                + ", cloudinary=" + cloudinary
                + ", cleanup=" + cleanup
                + '}';
    }

    private void validateCleanupConfiguration(int minLeaseSeconds) {
        if (cleanup.getInitialDelayMs() <= 0 || cleanup.getFixedDelayMs() <= 0) {
            throw new IllegalStateException("Media cleanup initial-delay-ms and fixed-delay-ms must be positive");
        }
        if (cleanup.getBatchSize() < 1 || cleanup.getBatchSize() > 1000) {
            throw new IllegalStateException("APP_MEDIA_CLEANUP_BATCH_SIZE must be between 1 and 1000");
        }
        if (cleanup.getUploadRecoveryGraceSeconds() < 0 || cleanup.getStagedCleanupDelaySeconds() < 0) {
            throw new IllegalStateException("Media cleanup grace/delay seconds must be non-negative");
        }
        if (cleanup.getDeleteBackoffBaseSeconds() < 1 || cleanup.getMaxDeleteAttempts() < 1) {
            throw new IllegalStateException("Media cleanup backoff base and max attempts must be >= 1");
        }
        if (cleanup.getSchedulerLeaseSeconds() < minLeaseSeconds) {
            throw new IllegalStateException(
                    "APP_MEDIA_CLEANUP_SCHEDULER_LEASE_SECONDS must be at least connectTimeout + readTimeout + "
                            + UPLOAD_LEASE_SAFETY_MARGIN_SECONDS + " seconds (" + minLeaseSeconds + "s)"
            );
        }
        if (cleanup.getLockKey() == 0L) {
            throw new IllegalStateException("Media cleanup advisory lockKey must not be 0");
        }
        if (cleanup.getLockTimeoutMs() < 100L || cleanup.getLockTimeoutMs() > 60_000L) {
            throw new IllegalStateException("Media cleanup lockTimeoutMs must be between 100 and 60000");
        }
        if (cleanup.getFailureLogCooldownSeconds() < 0L) {
            throw new IllegalStateException("Media cleanup failureLogCooldownSeconds must be non-negative");
        }
    }

    public static class CleanupProperties {

        private boolean enabled = true;
        private boolean triggerAfterCommit = true;

        @Positive(message = "app.media.cleanup.initial-delay-ms must be positive")
        private long initialDelayMs = 60_000L;

        @Positive(message = "app.media.cleanup.fixed-delay-ms must be positive")
        private long fixedDelayMs = 60_000L;

        @Min(value = 1, message = "app.media.cleanup.batch-size must be at least 1")
        @Max(value = 1000, message = "app.media.cleanup.batch-size must not exceed 1000")
        private int batchSize = 50;

        @Min(value = 0, message = "app.media.cleanup.upload-recovery-grace-seconds must be non-negative")
        private int uploadRecoveryGraceSeconds = 30;

        @Min(value = 0, message = "app.media.cleanup.staged-cleanup-delay-seconds must be non-negative")
        private int stagedCleanupDelaySeconds = 0;

        @Min(value = 1, message = "app.media.cleanup.delete-backoff-base-seconds must be at least 1")
        private int deleteBackoffBaseSeconds = 60;

        @Min(value = 1, message = "app.media.cleanup.max-delete-attempts must be at least 1")
        private int maxDeleteAttempts = 5;

        @Min(value = 1, message = "app.media.cleanup.scheduler-lease-seconds must be at least 1")
        private int schedulerLeaseSeconds = 120;

        private long lockKey = 91_472_031L;

        @Min(value = 100, message = "app.media.cleanup.lock-timeout-ms must be at least 100")
        @Max(value = 60_000, message = "app.media.cleanup.lock-timeout-ms must not exceed 60000")
        private long lockTimeoutMs = 1_000L;

        @Min(value = 0, message = "app.media.cleanup.failure-log-cooldown-seconds must be non-negative")
        private long failureLogCooldownSeconds = 300L;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isTriggerAfterCommit() {
            return triggerAfterCommit;
        }

        public void setTriggerAfterCommit(boolean triggerAfterCommit) {
            this.triggerAfterCommit = triggerAfterCommit;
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

        public int getUploadRecoveryGraceSeconds() {
            return uploadRecoveryGraceSeconds;
        }

        public void setUploadRecoveryGraceSeconds(int uploadRecoveryGraceSeconds) {
            this.uploadRecoveryGraceSeconds = uploadRecoveryGraceSeconds;
        }

        public int getStagedCleanupDelaySeconds() {
            return stagedCleanupDelaySeconds;
        }

        public void setStagedCleanupDelaySeconds(int stagedCleanupDelaySeconds) {
            this.stagedCleanupDelaySeconds = stagedCleanupDelaySeconds;
        }

        public int getDeleteBackoffBaseSeconds() {
            return deleteBackoffBaseSeconds;
        }

        public void setDeleteBackoffBaseSeconds(int deleteBackoffBaseSeconds) {
            this.deleteBackoffBaseSeconds = deleteBackoffBaseSeconds;
        }

        public int getMaxDeleteAttempts() {
            return maxDeleteAttempts;
        }

        public void setMaxDeleteAttempts(int maxDeleteAttempts) {
            this.maxDeleteAttempts = maxDeleteAttempts;
        }

        public int getSchedulerLeaseSeconds() {
            return schedulerLeaseSeconds;
        }

        public void setSchedulerLeaseSeconds(int schedulerLeaseSeconds) {
            this.schedulerLeaseSeconds = schedulerLeaseSeconds;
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

        @Override
        public String toString() {
            return "CleanupProperties{"
                    + "enabled=" + enabled
                    + ", triggerAfterCommit=" + triggerAfterCommit
                    + ", batchSize=" + batchSize
                    + ", uploadRecoveryGraceSeconds=" + uploadRecoveryGraceSeconds
                    + ", stagedCleanupDelaySeconds=" + stagedCleanupDelaySeconds
                    + ", deleteBackoffBaseSeconds=" + deleteBackoffBaseSeconds
                    + ", maxDeleteAttempts=" + maxDeleteAttempts
                    + ", schedulerLeaseSeconds=" + schedulerLeaseSeconds
                    + '}';
        }
    }

    public static class CloudinaryProperties {

        private String cloudName;
        private String apiKey;
        private String apiSecret;
        private CloudinaryFolderMode folderMode;
        private boolean secure = true;

        @Positive(message = "app.media.cloudinary.connect-timeout-seconds must be positive")
        private int connectTimeoutSeconds = 10;

        @Positive(message = "app.media.cloudinary.read-timeout-seconds must be positive")
        private int readTimeoutSeconds = 30;

        public String getCloudName() {
            return cloudName;
        }

        public void setCloudName(String cloudName) {
            this.cloudName = cloudName;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getApiSecret() {
            return apiSecret;
        }

        public void setApiSecret(String apiSecret) {
            this.apiSecret = apiSecret;
        }

        public CloudinaryFolderMode getFolderMode() {
            return folderMode;
        }

        public void setFolderMode(CloudinaryFolderMode folderMode) {
            this.folderMode = folderMode;
        }

        public boolean isSecure() {
            return secure;
        }

        public void setSecure(boolean secure) {
            this.secure = secure;
        }

        public int getConnectTimeoutSeconds() {
            return connectTimeoutSeconds;
        }

        public void setConnectTimeoutSeconds(int connectTimeoutSeconds) {
            this.connectTimeoutSeconds = connectTimeoutSeconds;
        }

        public int getReadTimeoutSeconds() {
            return readTimeoutSeconds;
        }

        public void setReadTimeoutSeconds(int readTimeoutSeconds) {
            this.readTimeoutSeconds = readTimeoutSeconds;
        }

        @Override
        public String toString() {
            return "CloudinaryProperties{"
                    + "cloudNameConfigured=" + (cloudName != null && !cloudName.isBlank())
                    + ", apiKeyConfigured=" + (apiKey != null && !apiKey.isBlank())
                    + ", apiSecretConfigured=" + (apiSecret != null && !apiSecret.isBlank())
                    + ", folderMode=" + folderMode
                    + ", secure=" + secure
                    + ", connectTimeoutSeconds=" + connectTimeoutSeconds
                    + ", readTimeoutSeconds=" + readTimeoutSeconds
                    + '}';
        }
    }
}
