package com.cookly.auth.dto;

/**
 * Bootstrap response returning an opaque high-entropy CSRF token and expected HTTP header name.
 */
public record CsrfTokenResponse(
        String token,
        String headerName
) {
}
