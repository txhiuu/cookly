package com.cookly.auth.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

import java.util.Locale;
import java.util.Set;

/**
 * Externalized cookie properties for Web refresh token, stable session binding, and Signed CSRF cookies.
 * Production enforces HTTPS Secure=true and __Host- cookie prefix rules on CSRF/session cookies.
 */
@Validated
@ConfigurationProperties(prefix = "app.security.cookies")
public class AuthCookieProperties {

    public static final String HOST_COOKIE_PREFIX = "__Host-";
    private static final Set<String> ALLOWED_SAME_SITE = Set.of("Lax", "Strict", "None");

    @Valid
    private RefreshCookie refresh = new RefreshCookie();

    @Valid
    private SessionCookie session = new SessionCookie();

    @Valid
    private CsrfCookie csrf = new CsrfCookie();

    public RefreshCookie getRefresh() {
        return refresh;
    }

    public void setRefresh(RefreshCookie refresh) {
        this.refresh = refresh;
    }

    public SessionCookie getSession() {
        return session;
    }

    public void setSession(SessionCookie session) {
        this.session = session;
    }

    public CsrfCookie getCsrf() {
        return csrf;
    }

    public void setCsrf(CsrfCookie csrf) {
        this.csrf = csrf;
    }

    public void validate(boolean prodProfile) {
        if (refresh == null || session == null || csrf == null) {
            throw new IllegalStateException("Cookie configuration sections must not be null");
        }
        refresh.setSameSite(normalizeSameSite(refresh.getSameSite()));
        session.setSameSite(normalizeSameSite(session.getSameSite()));
        csrf.setSameSite(normalizeSameSite(csrf.getSameSite()));

        validateNameAndPath("Refresh", refresh.getName(), refresh.getPath());
        validateNameAndPath("Session", session.getName(), session.getPath());
        validateNameAndPath("CSRF", csrf.getName(), csrf.getPath());

        if (csrf.getHeaderName() == null || csrf.getHeaderName().isBlank()) {
            throw new IllegalStateException("CSRF header name must not be blank");
        }
        if (session.getMaxAgeSeconds() <= 0) {
            throw new IllegalStateException("Session binding cookie max-age-seconds must be positive");
        }
        if (csrf.getMaxAgeSeconds() <= 0) {
            throw new IllegalStateException("CSRF cookie max-age-seconds must be positive");
        }

        validateHostPrefix("Refresh", refresh.getName(), refresh.isSecure(), refresh.getPath(), refresh.getDomain());
        validateHostPrefix("Session", session.getName(), session.isSecure(), session.getPath(), null);
        validateHostPrefix("CSRF", csrf.getName(), csrf.isSecure(), csrf.getPath(), null);

        if ("None".equals(refresh.getSameSite()) && !refresh.isSecure()) {
            throw new IllegalStateException("Refresh cookie with SameSite=None requires Secure=true");
        }
        if ("None".equals(session.getSameSite()) && !session.isSecure()) {
            throw new IllegalStateException("Session cookie with SameSite=None requires Secure=true");
        }
        if ("None".equals(csrf.getSameSite()) && !csrf.isSecure()) {
            throw new IllegalStateException("CSRF cookie with SameSite=None requires Secure=true");
        }

        if (prodProfile) {
            if (!refresh.isSecure() || !session.isSecure() || !csrf.isSecure()) {
                throw new IllegalStateException("Auth, session, and CSRF cookies must enforce Secure=true in production");
            }
            if (!csrf.getName().startsWith(HOST_COOKIE_PREFIX) || !"/".equals(csrf.getPath())) {
                throw new IllegalStateException("Production CSRF cookie must use __Host- prefix with Path=/");
            }
            if (!session.getName().startsWith(HOST_COOKIE_PREFIX) || !"/".equals(session.getPath())) {
                throw new IllegalStateException("Production session binding cookie must use __Host- prefix with Path=/");
            }
        }
    }

    private static void validateNameAndPath(String label, String name, String path) {
        if (name == null || name.isBlank()) {
            throw new IllegalStateException(label + " cookie name must not be blank");
        }
        if (path == null || !path.startsWith("/")) {
            throw new IllegalStateException(label + " cookie path must start with '/'");
        }
    }

    private static void validateHostPrefix(
            String label,
            String name,
            boolean secure,
            String path,
            String domain
    ) {
        if (!name.startsWith(HOST_COOKIE_PREFIX)) {
            return;
        }
        if (!secure) {
            throw new IllegalStateException(label + " cookie with __Host- prefix requires Secure=true");
        }
        if (!"/".equals(path)) {
            throw new IllegalStateException(label + " cookie with __Host- prefix requires Path=/");
        }
        if (StringUtils.hasText(domain)) {
            throw new IllegalStateException(label + " cookie with __Host- prefix must be Host-only (no Domain)");
        }
    }

    private static String normalizeSameSite(String sameSite) {
        if (sameSite == null || sameSite.isBlank()) {
            throw new IllegalStateException("Cookie SameSite attribute must not be blank");
        }
        String trimmed = sameSite.trim().toLowerCase(Locale.ROOT);
        String normalized = switch (trimmed) {
            case "lax" -> "Lax";
            case "strict" -> "Strict";
            case "none" -> "None";
            default -> throw new IllegalStateException("Unsupported SameSite cookie attribute: " + sameSite);
        };
        if (!ALLOWED_SAME_SITE.contains(normalized)) {
            throw new IllegalStateException("Unsupported SameSite cookie attribute: " + sameSite);
        }
        return normalized;
    }

    public static class RefreshCookie {

        @NotBlank
        private String name = "cookly_refresh_token";

        @NotBlank
        private String path = "/api/v1/auth";

        private boolean secure = true;

        @NotBlank
        private String sameSite = "Lax";

        private String domain;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public boolean isSecure() {
            return secure;
        }

        public void setSecure(boolean secure) {
            this.secure = secure;
        }

        public String getSameSite() {
            return sameSite;
        }

        public void setSameSite(String sameSite) {
            this.sameSite = sameSite;
        }

        public String getDomain() {
            return domain;
        }

        public void setDomain(String domain) {
            this.domain = domain;
        }
    }

    public static class SessionCookie {

        @NotBlank
        private String name = "__Host-cookly_sid";

        @NotBlank
        private String path = "/";

        private boolean secure = true;

        @NotBlank
        private String sameSite = "Lax";

        private long maxAgeSeconds = 604800L;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public boolean isSecure() {
            return secure;
        }

        public void setSecure(boolean secure) {
            this.secure = secure;
        }

        public String getSameSite() {
            return sameSite;
        }

        public void setSameSite(String sameSite) {
            this.sameSite = sameSite;
        }

        public long getMaxAgeSeconds() {
            return maxAgeSeconds;
        }

        public void setMaxAgeSeconds(long maxAgeSeconds) {
            this.maxAgeSeconds = maxAgeSeconds;
        }
    }

    public static class CsrfCookie {

        @NotBlank
        private String name = "__Host-cookly_csrf_token";

        @NotBlank
        private String headerName = "X-CSRF-TOKEN";

        @NotBlank
        private String path = "/";

        private boolean secure = true;

        @NotBlank
        private String sameSite = "Lax";

        private long maxAgeSeconds = 7200L;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getHeaderName() {
            return headerName;
        }

        public void setHeaderName(String headerName) {
            this.headerName = headerName;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public boolean isSecure() {
            return secure;
        }

        public void setSecure(boolean secure) {
            this.secure = secure;
        }

        public String getSameSite() {
            return sameSite;
        }

        public void setSameSite(String sameSite) {
            this.sameSite = sameSite;
        }

        public long getMaxAgeSeconds() {
            return maxAgeSeconds;
        }

        public void setMaxAgeSeconds(long maxAgeSeconds) {
            this.maxAgeSeconds = maxAgeSeconds;
        }
    }
}
