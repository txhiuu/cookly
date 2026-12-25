package com.cookly.media.provider;

import com.cookly.common.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.Objects;

/**
 * Provider abstraction exception isolating upstream storage failures from domain services
 * without exposing API secrets or internal signatures.
 */
public class MediaStorageException extends BusinessException {

    private final MediaStorageErrorKind errorKind;
    private final String operation;
    private final String expectedPublicId;
    private final String providerReportedPublicId;

    public MediaStorageException(
            MediaStorageErrorKind errorKind,
            HttpStatus status,
            String errorCode,
            String message
    ) {
        this(errorKind, status, errorCode, message, null, null, null, null);
    }

    public MediaStorageException(
            MediaStorageErrorKind errorKind,
            HttpStatus status,
            String errorCode,
            String message,
            Throwable cause
    ) {
        this(errorKind, status, errorCode, message, null, null, null, cause);
    }

    public MediaStorageException(
            MediaStorageErrorKind errorKind,
            HttpStatus status,
            String errorCode,
            String message,
            String operation,
            String expectedPublicId,
            String providerReportedPublicId,
            Throwable cause
    ) {
        super(status, errorCode, message);
        this.errorKind = Objects.requireNonNull(errorKind, "errorKind must not be null");
        this.operation = trimNullable(operation);
        this.expectedPublicId = trimNullable(expectedPublicId);
        this.providerReportedPublicId = trimNullable(providerReportedPublicId);
        if (cause != null) {
            initCause(cause);
        }
    }

    public MediaStorageErrorKind getErrorKind() {
        return errorKind;
    }

    public String getOperation() {
        return operation;
    }

    public String getExpectedPublicId() {
        return expectedPublicId;
    }

    public String getProviderReportedPublicId() {
        return providerReportedPublicId;
    }

    private static String trimNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
