package com.cookly.auth.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Resolves the trustworthy canonical client IP address from an incoming HTTP request.
 */
public interface ClientIpResolver {

    ClientIpResolutionResult resolve(HttpServletRequest request);

    default String resolveClientIp(HttpServletRequest request) {
        return resolve(request).clientIp();
    }
}
