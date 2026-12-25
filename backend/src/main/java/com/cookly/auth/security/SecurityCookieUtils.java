package com.cookly.auth.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;

import java.util.Enumeration;
import java.util.Objects;

/**
 * Parses request cookies safely while detecting duplicate cookie names and
 * header-vs-container mismatches indicative of cookie injection or tossing attacks.
 */
public final class SecurityCookieUtils {

    private SecurityCookieUtils() {
    }

    public enum CookiePresence {
        ABSENT,
        PRESENT,
        DUPLICATE
    }

    public record CookieLookup(CookiePresence presence, String value) {

        public boolean isAbsent() {
            return presence == CookiePresence.ABSENT;
        }

        public boolean isPresent() {
            return presence == CookiePresence.PRESENT && value != null && !value.isBlank();
        }

        public boolean isDuplicate() {
            return presence == CookiePresence.DUPLICATE;
        }
    }

    /**
     * Looks up a single exact-match cookie across both raw HTTP Cookie headers and
     * Servlet {@link HttpServletRequest#getCookies()}. Rejects any ambiguity with
     * {@link CookiePresence#DUPLICATE}.
     */
    public static CookieLookup extractUniqueCookieValue(HttpServletRequest request, String cookieName) {
        if (request == null || cookieName == null || cookieName.isBlank()) {
            return new CookieLookup(CookiePresence.ABSENT, null);
        }

        int headerMatches = 0;
        String headerValue = null;
        Enumeration<String> cookieHeaders = request.getHeaders(HttpHeaders.COOKIE);
        if (cookieHeaders != null) {
            while (cookieHeaders.hasMoreElements()) {
                String rawHeader = cookieHeaders.nextElement();
                if (rawHeader == null || rawHeader.isBlank()) {
                    continue;
                }
                String[] pairs = rawHeader.split(";");
                for (String pair : pairs) {
                    int eqIndex = pair.indexOf('=');
                    if (eqIndex <= 0) {
                        continue;
                    }
                    String candidateName = pair.substring(0, eqIndex).trim();
                    if (cookieName.equals(candidateName)) {
                        headerMatches++;
                        headerValue = pair.substring(eqIndex + 1).trim();
                        if (headerMatches > 1) {
                            return new CookieLookup(CookiePresence.DUPLICATE, null);
                        }
                    }
                }
            }
        }

        int servletMatches = 0;
        String servletValue = null;
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (cookie != null && cookieName.equals(cookie.getName())) {
                    servletMatches++;
                    servletValue = cookie.getValue();
                    if (servletMatches > 1) {
                        return new CookieLookup(CookiePresence.DUPLICATE, null);
                    }
                }
            }
        }

        if (headerMatches == 1 && servletMatches == 1) {
            if (!Objects.equals(headerValue, servletValue)) {
                return new CookieLookup(CookiePresence.DUPLICATE, null);
            }
            return new CookieLookup(CookiePresence.PRESENT, headerValue);
        }
        if (headerMatches == 1) {
            return new CookieLookup(CookiePresence.PRESENT, headerValue);
        }
        if (servletMatches == 1) {
            return new CookieLookup(CookiePresence.PRESENT, servletValue);
        }
        return new CookieLookup(CookiePresence.ABSENT, null);
    }
}
