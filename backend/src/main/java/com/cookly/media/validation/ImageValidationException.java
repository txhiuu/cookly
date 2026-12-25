package com.cookly.media.validation;

import com.cookly.common.exception.BusinessException;
import org.springframework.http.HttpStatus;

/**
 * Validation failure thrown when an uploaded image violates size, format, magic-byte,
 * MIME-consistency, dimension, pixel-budget, or decoder integrity checks.
 */
public class ImageValidationException extends BusinessException {

    public ImageValidationException(HttpStatus status, String errorCode, String message) {
        super(status, errorCode, message);
    }

    public ImageValidationException(HttpStatus status, String errorCode, String message, Throwable cause) {
        super(status, errorCode, message);
        if (cause != null) {
            initCause(cause);
        }
    }
}
