package com.cookly.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a conditional write endpoint requires an HTTP {@code If-Match} precondition header
 * that was omitted or left blank (HTTP 428 Precondition Required).
 */
public class PreconditionRequiredException extends BusinessException {

    public PreconditionRequiredException(String message) {
        this("PRECONDITION_REQUIRED", message);
    }

    public PreconditionRequiredException(String errorCode, String message) {
        super(HttpStatus.PRECONDITION_REQUIRED, errorCode, message);
    }
}
