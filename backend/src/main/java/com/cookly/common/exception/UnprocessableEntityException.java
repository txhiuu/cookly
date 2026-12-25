package com.cookly.common.exception;

import org.springframework.http.HttpStatus;

/**
 * HTTP 422 exception for domain state-transition or workflow completeness violations.
 */
public class UnprocessableEntityException extends BusinessException {

    public UnprocessableEntityException(String errorCode, String message) {
        super(HttpStatus.valueOf(422), errorCode, message);
    }
}
