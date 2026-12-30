package com.cookly.common.exception;

import org.springframework.http.HttpStatus;

/**
 * HTTP 413 exception for uploaded archives or payloads exceeding size boundaries.
 */
public class PayloadTooLargeException extends BusinessException {

    public PayloadTooLargeException(String errorCode, String message) {
        super(HttpStatus.PAYLOAD_TOO_LARGE, errorCode, message);
    }
}
