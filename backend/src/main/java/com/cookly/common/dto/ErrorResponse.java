package com.cookly.common.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Standard API error response matching docs/API_DOCUMENTATION.md.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
        boolean success,
        Instant timestamp,
        int status,
        String errorCode,
        String message,
        String path,
        List<FieldErrorDetail> fieldErrors
) {

    public record FieldErrorDetail(String field, String message) {
    }

    public static ErrorResponse of(int status, String errorCode, String message, String path) {
        return new ErrorResponse(false, Instant.now(), status, errorCode, message, path, null);
    }

    public static ErrorResponse of(
            int status,
            String errorCode,
            String message,
            String path,
            List<FieldErrorDetail> fieldErrors
    ) {
        return new ErrorResponse(false, Instant.now(), status, errorCode, message, path, fieldErrors);
    }
}
