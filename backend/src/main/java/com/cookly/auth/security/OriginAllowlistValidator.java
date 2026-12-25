package com.cookly.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Validates browser Origin and fallback Referer headers using strict scheme, host, and port matching
 * against `app.cors.allowed-origins`. Rejects wildcards, "null", spoofed authority strings, and prefix tricks.
 */
@Component
public class OriginAllowlistValidator {

    private final List<String> allowedOrigins;
    private final Set<CanonicalOrigin> allowedCanonicalOrigins;

    public OriginAllowlistValidator(
            @Value("${app.cors.allowed-origins:http://localhost:3000}") String allowedOriginsConfig
    ) {
        this.allowedOrigins = parseAllowedOrigins(allowedOriginsConfig);
        this.allowedCanonicalOrigins = this.allowedOrigins.stream()
                .map(origin -> parseCanonicalOrigin(origin, false))
                .collect(Collectors.toUnmodifiableSet());
    }

    public List<String> getAllowedOrigins() {
        return allowedOrigins;
    }

    /**
     * Parses and validates configured CORS/Origin allowlist entries.
     * Wildcard origins are rejected to keep credentialed cross-origin flows secure.
     */
    public static List<String> parseAllowedOrigins(String rawAllowedOrigins) {
        if (rawAllowedOrigins == null || rawAllowedOrigins.isBlank()) {
            return List.of();
        }
        List<String> origins = Arrays.stream(rawAllowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();

        for (String origin : origins) {
            if (origin.contains("*")) {
                throw new IllegalStateException("Wildcard CORS origin '*' is not allowed when allowCredentials is true");
            }
            if (parseCanonicalOrigin(origin, false) == null) {
                throw new IllegalStateException("Invalid CORS allowed origin configuration: " + origin);
            }
        }
        return origins;
    }

    /**
     * Checks Origin first; if absent, falls back to Referer. Rejects missing both, "null", or multi-header ambiguity.
     */
    public boolean isRequestOriginAllowed(HttpServletRequest request) {
        String singleOrigin = extractSingleHeader(request.getHeaders(HttpHeaders.ORIGIN));
        if (singleOrigin != null) {
            CanonicalOrigin candidate = parseCanonicalOrigin(singleOrigin, false);
            return candidate != null && allowedCanonicalOrigins.contains(candidate);
        }
        if (hasHeader(request, HttpHeaders.ORIGIN)) {
            return false;
        }

        String singleReferer = extractSingleHeader(request.getHeaders(HttpHeaders.REFERER));
        if (singleReferer != null) {
            CanonicalOrigin candidate = parseCanonicalOrigin(singleReferer, true);
            return candidate != null && allowedCanonicalOrigins.contains(candidate);
        }
        return false;
    }

    public boolean hasOriginOrReferer(HttpServletRequest request) {
        return hasHeader(request, HttpHeaders.ORIGIN) || hasHeader(request, HttpHeaders.REFERER);
    }

    private static boolean hasHeader(HttpServletRequest request, String headerName) {
        Enumeration<String> values = request.getHeaders(headerName);
        return values != null && values.hasMoreElements();
    }

    private static String extractSingleHeader(Enumeration<String> values) {
        if (values == null || !values.hasMoreElements()) {
            return null;
        }
        String first = values.nextElement();
        if (values.hasMoreElements()) {
            return null;
        }
        return first;
    }

    static CanonicalOrigin parseCanonicalOrigin(String rawValue, boolean allowPathAndQuery) {
        if (rawValue == null) {
            return null;
        }
        String trimmed = rawValue.trim();
        if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed) || trimmed.contains("*")) {
            return null;
        }

        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException ex) {
            return null;
        }

        String scheme = uri.getScheme();
        if (scheme == null) {
            return null;
        }
        String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
        if (!"http".equals(normalizedScheme) && !"https".equals(normalizedScheme)) {
            return null;
        }

        if (uri.getRawUserInfo() != null) {
            return null;
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return null;
        }

        if (!allowPathAndQuery) {
            if ((uri.getRawPath() != null && !uri.getRawPath().isEmpty())
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null) {
                return null;
            }
        }

        int port = uri.getPort();
        if (port == -1) {
            port = "https".equals(normalizedScheme) ? 443 : 80;
        } else if (port < 1 || port > 65535) {
            return null;
        }

        return new CanonicalOrigin(normalizedScheme, host.toLowerCase(Locale.ROOT), port);
    }

    record CanonicalOrigin(String scheme, String host, int port) {
    }
}
