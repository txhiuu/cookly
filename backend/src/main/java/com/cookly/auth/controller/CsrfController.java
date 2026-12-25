package com.cookly.auth.controller;

import com.cookly.auth.dto.CsrfTokenResponse;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.CsrfTokenService.CsrfContextType;
import com.cookly.auth.security.SecurityCookieUtils;
import com.cookly.auth.security.SecurityCookieUtils.CookieLookup;
import com.cookly.auth.security.SecurityErrorResponseWriter;
import com.cookly.common.dto.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Issues non-cached Signed Double-Submit CSRF tokens bound to a Host-only HttpOnly
 * pre-auth or authenticated refresh session cookie.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(
        name = "Authentication & Security",
        description = "Web CSRF bootstrap, registration, login, session rotation, email verification, password management, and Google OAuth endpoints"
)
public class CsrfController {

    private final CsrfTokenService csrfTokenService;
    private final SecurityErrorResponseWriter errorResponseWriter;

    public CsrfController(
            CsrfTokenService csrfTokenService,
            SecurityErrorResponseWriter errorResponseWriter
    ) {
        this.csrfTokenService = csrfTokenService;
        this.errorResponseWriter = errorResponseWriter;
    }

    @GetMapping("/csrf")
    @Operation(
            summary = "Issue Signed Double-Submit CSRF token for Web cookie flows",
            description = "Public (GUEST) non-cached bootstrap endpoint (`Cache-Control: no-store`). Issues an HMAC-SHA256 Signed Double-Submit CSRF token in JSON and sets Host-only `HttpOnly` session-binding (`__Host-cookly_sid` in production; `cookly_sid` in local HTTP dev) and CSRF (`__Host-cookly_csrf_token` in production; `cookly_csrf_token` in local HTTP dev) cookies. Does NOT require Bearer JWT."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<CsrfTokenResponse>> issueCsrfToken(
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        CookieLookup refreshCookie = SecurityCookieUtils.extractUniqueCookieValue(
                request, csrfTokenService.getRefreshCookieName());
        CookieLookup sessionCookie = SecurityCookieUtils.extractUniqueCookieValue(
                request, csrfTokenService.getSessionCookieName());
        CookieLookup csrfCookieLookup = SecurityCookieUtils.extractUniqueCookieValue(
                request, csrfTokenService.getCsrfCookieName());

        if (refreshCookie.isDuplicate() || sessionCookie.isDuplicate() || csrfCookieLookup.isDuplicate()) {
            reject(request, response, "Duplicate security cookie detected");
            return null;
        }

        CsrfContextType contextType;
        String sessionId;
        if (refreshCookie.isPresent()) {
            if (!sessionCookie.isPresent() || !csrfTokenService.isAuthSessionId(sessionCookie.value())) {
                reject(request, response, "Invalid or unbound authentication session");
                return null;
            }
            contextType = CsrfContextType.AUTH_SESSION;
            sessionId = sessionCookie.value();
        } else {
            contextType = CsrfContextType.PRE_AUTH;
            sessionId = csrfTokenService.generatePreAuthSessionId();
        }

        String signedToken = csrfTokenService.generateSignedToken(contextType, sessionId);
        ResponseCookie csrfCookie = csrfTokenService.buildCsrfCookie(signedToken);
        ResponseCookie bindingCookie = csrfTokenService.buildSessionBindingCookie(sessionId);
        CsrfTokenResponse payload = new CsrfTokenResponse(signedToken, csrfTokenService.getHeaderName());

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header(HttpHeaders.SET_COOKIE, bindingCookie.toString())
                .header(HttpHeaders.SET_COOKIE, csrfCookie.toString())
                .body(ApiResponse.ok("CSRF token issued", payload));
    }

    private void reject(
            HttpServletRequest request,
            HttpServletResponse response,
            String safeMessage
    ) throws IOException {
        SecurityContextHolder.clearContext();
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        response.setHeader(HttpHeaders.PRAGMA, "no-cache");
        errorResponseWriter.write(
                request,
                response,
                HttpServletResponse.SC_FORBIDDEN,
                CookieCsrfValidationFilter.ERROR_CODE_CSRF_TOKEN_INVALID,
                safeMessage
        );
    }
}
