package com.cookly.media.provider;

/**
 * Structured classification of media storage provider failures without exposing provider secrets.
 */
public enum MediaStorageErrorKind {
    IO_ERROR,
    TIMEOUT,
    UPSTREAM_SERVER_ERROR,
    AUTHENTICATION_ERROR,
    INVALID_REQUEST,
    RATE_LIMITED,
    INVALID_CONFIGURATION,
    UNEXPECTED_RESPONSE,
    DISABLED
}
