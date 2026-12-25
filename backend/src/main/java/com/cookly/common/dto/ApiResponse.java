package com.cookly.common.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

/**
 * Standard API response envelope matching docs/API_DOCUMENTATION.md.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        Instant timestamp,
        String message,
        T data,
        PageMeta meta
) {

    public static ApiResponse<Void> ok(String message) {
        return new ApiResponse<>(true, Instant.now(), message, null, null);
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, Instant.now(), message, data, null);
    }

    public static <T> ApiResponse<T> ok(String message, T data, PageMeta meta) {
        return new ApiResponse<>(true, Instant.now(), message, data, meta);
    }
}
