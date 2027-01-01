package com.cookly.notification.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration properties for in-app notification retention and cleanup scheduling.
 */
@Validated
@ConfigurationProperties(prefix = "app.notifications")
public class NotificationProperties {

    @NotNull
    @Valid
    private Cleanup cleanup = new Cleanup();

    public Cleanup getCleanup() {
        return cleanup;
    }

    public void setCleanup(Cleanup cleanup) {
        this.cleanup = cleanup != null ? cleanup : new Cleanup();
    }

    public static class Cleanup {

        private boolean enabled = true;

        @Min(value = 1, message = "Notification read retention days must be at least 1")
        private int readRetentionDays = 90;

        @Min(value = 1, message = "Notification cleanup batch size must be at least 1")
        private int batchSize = 500;

        @Min(value = 1, message = "Notification cleanup max batches per run must be at least 1")
        private int maxBatchesPerRun = 10;

        @Min(value = 1000, message = "Notification cleanup intervalMs must be at least 1000")
        private long intervalMs = 3_600_000L;

        @Min(value = 0, message = "Notification cleanup initialDelayMs must not be negative")
        private long initialDelayMs = 180_000L;

        @Min(value = 1, message = "Notification cleanup failureLogCooldownSeconds must be at least 1")
        private long failureLogCooldownSeconds = 300L;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getReadRetentionDays() {
            return readRetentionDays;
        }

        public void setReadRetentionDays(int readRetentionDays) {
            this.readRetentionDays = readRetentionDays;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public int getMaxBatchesPerRun() {
            return maxBatchesPerRun;
        }

        public void setMaxBatchesPerRun(int maxBatchesPerRun) {
            this.maxBatchesPerRun = maxBatchesPerRun;
        }

        public long getIntervalMs() {
            return intervalMs;
        }

        public void setIntervalMs(long intervalMs) {
            this.intervalMs = intervalMs;
        }

        public long getInitialDelayMs() {
            return initialDelayMs;
        }

        public void setInitialDelayMs(long initialDelayMs) {
            this.initialDelayMs = initialDelayMs;
        }

        public long getFailureLogCooldownSeconds() {
            return failureLogCooldownSeconds;
        }

        public void setFailureLogCooldownSeconds(long failureLogCooldownSeconds) {
            this.failureLogCooldownSeconds = failureLogCooldownSeconds;
        }
    }
}
