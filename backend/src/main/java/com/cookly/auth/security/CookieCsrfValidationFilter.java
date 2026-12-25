package com.cookly.auth.security;

import com.cookly.auth.security.CsrfTokenService.CsrfContextType;
import com.cookly.auth.security.CsrfTokenService.CsrfValidationResult;
import com.cookly.auth.security.SecurityCookieUtils.CookieLookup;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Enforces Origin/Referer allowlist, duplicate cookie rejection, and HMAC-SHA256 Signed
 * Double-Submit CSRF protection bound to PRE_AUTH or AUTH_SESSION cookies on Web flows,
 * while allowing stateless Bearer-only and native Mobile token flows.
 */
@Component
public class CookieCsrfValidationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(CookieCsrfValidationFilter.class);

    public static final String HEADER_CLIENT_PLATFORM = "X-Client-Platform";
    public static final String ERROR_CODE_ORIGIN_NOT_ALLOWED = "ORIGIN_NOT_ALLOWED";
    public static final String ERROR_CODE_CSRF_TOKEN_INVALID = "CSRF_TOKEN_INVALID";

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final Set<String> MOBILE_NATIVE_PLATFORMS = Set.of("IOS", "ANDROID");

    private final CsrfTokenService csrfTokenService;
    private final OriginAllowlistValidator originAllowlistValidator;
    private final SecurityErrorResponseWriter errorResponseWriter;

    private final RequestMatcher preAuthCookieEndpoints;
    private final RequestMatcher refreshEndpoint;
    private final RequestMatcher logoutEndpoint;
    private final RequestMatcher logoutAllEndpoint;

    public CookieCsrfValidationFilter(
            CsrfTokenService csrfTokenService,
            OriginAllowlistValidator originAllowlistValidator,
            SecurityErrorResponseWriter errorResponseWriter
    ) {
        this.csrfTokenService = csrfTokenService;
        this.originAllowlistValidator = originAllowlistValidator;
        this.errorResponseWriter = errorResponseWriter;

        PathPatternRequestMatcher.Builder matcherBuilder = PathPatternRequestMatcher.withDefaults();
        this.preAuthCookieEndpoints = new OrRequestMatcher(
                matcherBuilder.matcher(HttpMethod.POST, "/api/v1/auth/login"),
                matcherBuilder.matcher(HttpMethod.POST, "/api/v1/auth/register"),
                matcherBuilder.matcher(HttpMethod.POST, "/api/v1/auth/oauth/google")
        );
        this.refreshEndpoint = matcherBuilder.matcher(HttpMethod.POST, "/api/v1/auth/refresh");
        this.logoutEndpoint = matcherBuilder.matcher(HttpMethod.POST, "/api/v1/auth/logout");
        this.logoutAllEndpoint = matcherBuilder.matcher(HttpMethod.POST, "/api/v1/auth/logout-all");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (isSafeMethod(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        CookieLookup refreshCookie = SecurityCookieUtils.extractUniqueCookieValue(
                request, csrfTokenService.getRefreshCookieName());
        CookieLookup sessionCookie = SecurityCookieUtils.extractUniqueCookieValue(
                request, csrfTokenService.getSessionCookieName());
        CookieLookup csrfCookie = SecurityCookieUtils.extractUniqueCookieValue(
                request, csrfTokenService.getCsrfCookieName());

        if (refreshCookie.isDuplicate() || sessionCookie.isDuplicate() || csrfCookie.isDuplicate()) {
            reject(request, response, ERROR_CODE_CSRF_TOKEN_INVALID, "Duplicate security cookie detected");
            return;
        }

        if (!requiresCsrfAndOriginValidation(request, refreshCookie, sessionCookie, csrfCookie)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!originAllowlistValidator.isRequestOriginAllowed(request)) {
            reject(request, response, ERROR_CODE_ORIGIN_NOT_ALLOWED, "Request origin is not permitted");
            return;
        }

        CsrfContextType expectedContext = resolveExpectedContext(request, refreshCookie);
        String headerToken = request.getHeader(csrfTokenService.getHeaderName());
        CsrfValidationResult validationResult = csrfTokenService.validateSignedDoubleSubmit(
                csrfCookie.value(),
                headerToken,
                expectedContext,
                sessionCookie.value()
        );
        if (!validationResult.isValid()) {
            reject(request, response, ERROR_CODE_CSRF_TOKEN_INVALID, validationResult.safeReason());
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean requiresCsrfAndOriginValidation(
            HttpServletRequest request,
            CookieLookup refreshCookie,
            CookieLookup sessionCookie,
            CookieLookup csrfCookie
    ) {
        if (refreshCookie.isPresent()) {
            // Any request carrying the Auth Cookie must pass Origin + CSRF regardless of X-Client-Platform.
            return true;
        }

        boolean hasAnyCsrfOrSessionCookie = csrfCookie.isPresent() || sessionCookie.isPresent();
        boolean isPreAuthEndpoint = preAuthCookieEndpoints.matches(request);
        boolean isRefreshRequest = refreshEndpoint.matches(request);
        boolean isLogoutRequest = logoutEndpoint.matches(request);
        boolean isLogoutAllRequest = logoutAllEndpoint.matches(request);

        if (!isPreAuthEndpoint && !isRefreshRequest && !isLogoutRequest && !isLogoutAllRequest) {
            return false;
        }

        // Native mobile Bearer/body flows without cookies can still invoke logout-all cleanly.
        if (isLogoutAllRequest) {
            return false;
        }

        // Unauthenticated POST /logout (no cookies and no Bearer header) should still hit AuthenticationEntryPoint (401).
        if (isLogoutRequest && !hasAnyCsrfOrSessionCookie && !hasBearerAuthorization(request)) {
            return false;
        }

        // Native mobile requests without cookies and without browser Origin/Referer use JSON body / Bearer flows.
        boolean isNativeMobileTransport = !hasAnyCsrfOrSessionCookie
                && isDeclaredMobilePlatform(request)
                && !originAllowlistValidator.hasOriginOrReferer(request);

        return !isNativeMobileTransport;
    }

    private CsrfContextType resolveExpectedContext(HttpServletRequest request, CookieLookup refreshCookie) {
        if (refreshCookie.isPresent()
                || refreshEndpoint.matches(request)
                || logoutEndpoint.matches(request)
                || logoutAllEndpoint.matches(request)) {
            return CsrfContextType.AUTH_SESSION;
        }
        return CsrfContextType.PRE_AUTH;
    }

    private void reject(
            HttpServletRequest request,
            HttpServletResponse response,
            String errorCode,
            String safeMessage
    ) throws IOException {
        SecurityContextHolder.clearContext();
        log.debug("Rejected request by CookieCsrfValidationFilter with code={}", errorCode);
        errorResponseWriter.write(request, response, HttpServletResponse.SC_FORBIDDEN, errorCode, safeMessage);
    }

    private static boolean isSafeMethod(String method) {
        return method != null && SAFE_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }

    private static boolean isDeclaredMobilePlatform(HttpServletRequest request) {
        String platform = request.getHeader(HEADER_CLIENT_PLATFORM);
        return platform != null && MOBILE_NATIVE_PLATFORMS.contains(platform.trim().toUpperCase(Locale.ROOT));
    }

    private static boolean hasBearerAuthorization(HttpServletRequest request) {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || authHeader.isBlank()) {
            return false;
        }
        String trimmed = authHeader.trim();
        return trimmed.length() >= JwtAuthenticationFilter.BEARER_PREFIX.length()
                && trimmed.regionMatches(true, 0, JwtAuthenticationFilter.BEARER_PREFIX, 0, JwtAuthenticationFilter.BEARER_PREFIX.length());
    }
}
