package com.cookly.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when the client's supplied {@code If-Match} strong ETag does not match
 * the server's current persisted representation (HTTP 412 Precondition Failed).
 */
public class PreconditionFailedException extends BusinessException {

    public PreconditionFailedException(String message) {
        this("PRECONDITION_FAILED", message);
    }

    public PreconditionFailedException(String errorCode, String message) {
        super(HttpStatus.PRECONDITION_FAILED, errorCode, message);
    }
}
