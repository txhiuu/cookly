package com.cookly.media.service;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Versioned structured failure and compensation recovery payload persisted in {@code media_assets.last_error}
 * under V6 schema whenever the storage provider reports a mismatched {@code public_id} during upload.
 * Parsed strictly without polymorphic typing, payload-bounded, and safe against secret or malformed log disclosure.
 */
public record MediaMismatchRecoveryDetails(
        int schemaVersion,
        String failureType,
        String operation,
        String expectedPublicId,
        String providerReportedPublicId,
        boolean withinNamespace,
        String compensationStatus,
        String detailCode,
        Instant recordedAt
) {

    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final int MAX_PAYLOAD_LENGTH = 4096;
    public static final String FAILURE_TYPE_PUBLIC_ID_MISMATCH = "PUBLIC_ID_MISMATCH";
    public static final String STATUS_DESTROY_SUCCEEDED = "DESTROY_SUCCEEDED";
    public static final String STATUS_DESTROY_RETURNED_NOT_FOUND = "DESTROY_RETURNED_NOT_FOUND";
    public static final String STATUS_DESTROY_FAILED = "DESTROY_FAILED";
    public static final String STATUS_SKIPPED_OUTSIDE_NAMESPACE = "SKIPPED_OUTSIDE_NAMESPACE";
    public static final String STATUS_SKIPPED_MISSING_ACTUAL_ID = "SKIPPED_MISSING_ACTUAL_ID";
    public static final String STATUS_SKIPPED_COLLIDES_WITH_EXISTING_ASSET = "SKIPPED_COLLIDES_WITH_EXISTING_ASSET";
    public static final String STATUS_DELETE_FAILED_MANUAL_INTERVENTION = "DELETE_FAILED_MANUAL_INTERVENTION";

    private static final ObjectMapper STRICT_MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    public MediaMismatchRecoveryDetails {
        if (schemaVersion < 0 || schemaVersion > CURRENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported recovery schemaVersion: " + schemaVersion);
        }
        schemaVersion = schemaVersion == 0 ? CURRENT_SCHEMA_VERSION : schemaVersion;
        failureType = requireNonBlank(failureType, "failureType");
        operation = requireNonBlank(operation, "operation");
        expectedPublicId = requireNonBlank(expectedPublicId, "expectedPublicId");
        compensationStatus = requireNonBlank(compensationStatus, "compensationStatus");
        recordedAt = Objects.requireNonNull(recordedAt, "recordedAt must not be null");
    }

    public static MediaMismatchRecoveryDetails forPublicIdMismatch(
            String expectedPublicId,
            String providerReportedPublicId,
            boolean withinNamespace,
            String compensationStatus,
            String detailCode,
            Instant recordedAt
    ) {
        return new MediaMismatchRecoveryDetails(
                CURRENT_SCHEMA_VERSION,
                FAILURE_TYPE_PUBLIC_ID_MISMATCH,
                "upload",
                expectedPublicId,
                providerReportedPublicId,
                withinNamespace,
                compensationStatus,
                detailCode,
                recordedAt
        );
    }

    public MediaMismatchRecoveryDetails withOutcome(
            String newCompensationStatus,
            String newDetailCode,
            Instant updatedAt
    ) {
        return new MediaMismatchRecoveryDetails(
                CURRENT_SCHEMA_VERSION,
                failureType,
                operation,
                expectedPublicId,
                providerReportedPublicId,
                withinNamespace,
                newCompensationStatus,
                newDetailCode,
                updatedAt
        );
    }

    public String toJson() {
        String json = STRICT_MAPPER.writeValueAsString(this);
        if (json.length() > MAX_PAYLOAD_LENGTH) {
            throw new IllegalStateException("Serialized recovery payload exceeds maximum safe length");
        }
        return json;
    }

    public static Optional<MediaMismatchRecoveryDetails> tryParse(String rawLastError) {
        if (parseForRecovery(rawLastError) instanceof ParsedRecoveryPayload.Valid(MediaMismatchRecoveryDetails valid)) {
            return Optional.of(valid);
        }
        return Optional.empty();
    }

    public static ParsedRecoveryPayload parseForRecovery(String rawLastError) {
        if (rawLastError == null || rawLastError.isBlank()) {
            return new ParsedRecoveryPayload.None();
        }
        String trimmed = rawLastError.trim();
        boolean looksJsonOrMismatch = trimmed.startsWith("{")
                || trimmed.startsWith("[")
                || trimmed.contains(FAILURE_TYPE_PUBLIC_ID_MISMATCH);
        if (!looksJsonOrMismatch) {
            return new ParsedRecoveryPayload.PlainNote();
        }
        if (trimmed.length() > MAX_PAYLOAD_LENGTH || !trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return new ParsedRecoveryPayload.Malformed("MALFORMED_RECOVERY_ENVELOPE");
        }
        try {
            MediaMismatchRecoveryDetails parsed =
                    STRICT_MAPPER.readValue(trimmed, MediaMismatchRecoveryDetails.class);
            if (!FAILURE_TYPE_PUBLIC_ID_MISMATCH.equals(parsed.failureType())) {
                return new ParsedRecoveryPayload.Malformed("UNSUPPORTED_RECOVERY_FAILURE_TYPE");
            }
            return new ParsedRecoveryPayload.Valid(parsed);
        } catch (RuntimeException ex) {
            return new ParsedRecoveryPayload.Malformed("MALFORMED_RECOVERY_JSON");
        }
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.trim();
    }

    public sealed interface ParsedRecoveryPayload
            permits ParsedRecoveryPayload.None,
            ParsedRecoveryPayload.PlainNote,
            ParsedRecoveryPayload.Valid,
            ParsedRecoveryPayload.Malformed {

        record None() implements ParsedRecoveryPayload {
        }

        record PlainNote() implements ParsedRecoveryPayload {
        }

        record Valid(MediaMismatchRecoveryDetails details) implements ParsedRecoveryPayload {
        }

        record Malformed(String reasonCode) implements ParsedRecoveryPayload {
        }
    }
}
