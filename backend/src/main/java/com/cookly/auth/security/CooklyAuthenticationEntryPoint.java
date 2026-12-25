package com.cookly.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Produces standardized JSON ErrorResponse payloads for unauthenticated requests
 * and Bearer authentication failures propagated by JwtAuthenticationFilter.
 */
@Component
public class CooklyAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final SecurityErrorResponseWriter errorResponseWriter;

    public CooklyAuthenticationEntryPoint(SecurityErrorResponseWriter errorResponseWriter) {
        this.errorResponseWriter = errorResponseWriter;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException
    ) throws IOException {
        int status = resolveStatus(request, authException);
        String errorCode = resolveErrorCode(request, authException, status);
        String message = resolveSafeMessage(errorCode);

        errorResponseWriter.write(request, response, status, errorCode, message);
    }

    private static int resolveStatus(HttpServletRequest request, AuthenticationException authException) {
        Object attrStatus = request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_STATUS_ATTRIBUTE);
        if (attrStatus instanceof Integer statusInt
                && (statusInt == HttpServletResponse.SC_UNAUTHORIZED || statusInt == HttpServletResponse.SC_FORBIDDEN)) {
            return statusInt;
        }
        AuthenticationException effectiveException = resolveEffectiveException(request, authException);
        if (effectiveException instanceof LockedException || effectiveException instanceof DisabledException) {
            return HttpServletResponse.SC_FORBIDDEN;
        }
        return HttpServletResponse.SC_UNAUTHORIZED;
    }

    private static String resolveErrorCode(
            HttpServletRequest request,
            AuthenticationException authException,
            int status
    ) {
        Object attrCode = request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_CODE_ATTRIBUTE);
        if (attrCode instanceof String code && !code.isBlank()) {
            return code;
        }
        AuthenticationException effectiveException = resolveEffectiveException(request, authException);
        if (effectiveException instanceof LockedException) {
            return JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_LOCKED;
        }
        if (effectiveException instanceof DisabledException) {
            return JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_DISABLED;
        }
        return status == HttpServletResponse.SC_FORBIDDEN ? "FORBIDDEN" : "UNAUTHORIZED";
    }

    private static AuthenticationException resolveEffectiveException(
            HttpServletRequest request,
            AuthenticationException fallback
    ) {
        Object attrEx = request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_EXCEPTION_ATTRIBUTE);
        if (attrEx instanceof AuthenticationException failureException) {
            return failureException;
        }
        return fallback;
    }

    private static String resolveSafeMessage(String errorCode) {
        return switch (errorCode) {
            case JwtAuthenticationFilter.ERROR_CODE_INVALID_TOKEN -> "Invalid or expired access token";
            case JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_LOCKED -> "User account is locked";
            case JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_DISABLED -> "User account is disabled";
            case "FORBIDDEN" -> "Access denied";
            default -> "Authentication is required to access this resource";
        };
    }
}
