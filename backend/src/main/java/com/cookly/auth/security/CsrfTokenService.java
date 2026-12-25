package com.cookly.auth.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Generates and verifies Signed Double-Submit CSRF tokens bound to a pre-auth or
 * authenticated refresh session context using HMAC-SHA256 and constant-time checks.
 * Never persists CSRF tokens in PostgreSQL or HTTP session, and never logs raw tokens or keys.
 */
@Service
public class CsrfTokenService {

    public static final String TOKEN_VERSION = "v1";
    public static final String PRE_AUTH_SID_PREFIX = "pre_";
    public static final String AUTH_SESSION_SID_PREFIX = "auth_";

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_NONCE_BYTES = TokenHashUtils.DEFAULT_TOKEN_BYTE_LENGTH;
    private static final int HMAC_SHA256_BYTES = 32;
    private static final int MAX_TOKEN_LENGTH = 512;

    private static final Pattern SAFE_TOKEN_CHARS = Pattern.compile("^[A-Za-z0-9._-]+$");
    private static final Pattern BASE64_URL_PATTERN = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final Pattern UNSIGNED_DECIMAL_PATTERN = Pattern.compile("^[0-9]{1,19}$");
    private static final Pattern PRE_AUTH_SID_PATTERN = Pattern.compile("^pre_[A-Za-z0-9_-]{43,128}$");
    private static final Pattern AUTH_SESSION_SID_PATTERN = Pattern.compile("^auth_[A-Za-z0-9_-]{36,128}$");

    private final AuthCookieProperties cookieProperties;
    private final SecretKeySpec hmacSigningKey;
    private final long clockSkewSeconds;
    private final Clock clock;

    @Autowired
    public CsrfTokenService(
            AuthCookieProperties cookieProperties,
            CsrfProperties csrfProperties,
            Environment environment,
            Clock clock
    ) {
        this(
                cookieProperties,
                csrfProperties,
                environment != null && environment.acceptsProfiles(Profiles.of("test")),
                clock
        );
    }

    public CsrfTokenService(
            AuthCookieProperties cookieProperties,
            CsrfProperties csrfProperties,
            boolean allowTestSecret,
            Clock clock
    ) {
        this.cookieProperties = cookieProperties;
        byte[] keyBytes = csrfProperties.validateAndDecodeSecret(allowTestSecret);
        this.hmacSigningKey = new SecretKeySpec(keyBytes, HMAC_ALGORITHM);
        this.clockSkewSeconds = csrfProperties.getClockSkewSeconds();
        this.clock = clock;
    }

    public enum CsrfContextType {
        PRE_AUTH("pre", "PRE_AUTH:"),
        AUTH_SESSION("auth", "AUTH_SESSION:");

        private final String code;
        private final String bindingPrefix;

        CsrfContextType(String code, String bindingPrefix) {
            this.code = code;
            this.bindingPrefix = bindingPrefix;
        }

        public String code() {
            return code;
        }

        public String bindingPrefix() {
            return bindingPrefix;
        }
    }

    public enum CsrfValidationStatus {
        VALID,
        MISSING_OR_MALFORMED,
        MISMATCH,
        MISSING_SIGNATURE,
        INVALID_SIGNATURE,
        CONTEXT_MISMATCH,
        EXPIRED
    }

    public record CsrfValidationResult(CsrfValidationStatus status, String safeReason) {
        public boolean isValid() {
            return status == CsrfValidationStatus.VALID;
        }
    }

    public String getHeaderName() {
        return cookieProperties.getCsrf().getHeaderName();
    }

    public String getCsrfCookieName() {
        return cookieProperties.getCsrf().getName();
    }

    public String getSessionCookieName() {
        return cookieProperties.getSession().getName();
    }

    public String getRefreshCookieName() {
        return cookieProperties.getRefresh().getName();
    }

    public String generatePreAuthSessionId() {
        return PRE_AUTH_SID_PREFIX + TokenHashUtils.generateOpaqueToken();
    }

    public String formatAuthSessionId(UUID tokenFamilyId) {
        if (tokenFamilyId == null) {
            throw new IllegalArgumentException("tokenFamilyId must not be null");
        }
        return AUTH_SESSION_SID_PREFIX + tokenFamilyId;
    }

    public boolean isPreAuthSessionId(String sessionId) {
        return sessionId != null && PRE_AUTH_SID_PATTERN.matcher(sessionId).matches();
    }

    public boolean isAuthSessionId(String sessionId) {
        return sessionId != null && AUTH_SESSION_SID_PATTERN.matcher(sessionId).matches();
    }

    public boolean isValidSessionIdForContext(CsrfContextType contextType, String sessionId) {
        if (contextType == null || sessionId == null) {
            return false;
        }
        return switch (contextType) {
            case PRE_AUTH -> isPreAuthSessionId(sessionId);
            case AUTH_SESSION -> isAuthSessionId(sessionId);
        };
    }

    /**
     * Generates a Signed Double-Submit CSRF token cryptographically bound to
     * the specified pre-auth or authenticated session context via HMAC-SHA256.
     */
    public String generateSignedToken(CsrfContextType contextType, String sessionId) {
        if (!isValidSessionIdForContext(contextType, sessionId)) {
            throw new IllegalArgumentException("Invalid session binding identifier for CSRF context");
        }
        long issuedAt = clock.instant().getEpochSecond();
        long expiresAt = issuedAt + cookieProperties.getCsrf().getMaxAgeSeconds();
        String nonce = TokenHashUtils.generateOpaqueToken();

        String unsignedPayload = TOKEN_VERSION
                + "." + contextType.code()
                + "." + issuedAt
                + "." + expiresAt
                + "." + nonce;

        byte[] signatureBytes = computeHmac(unsignedPayload, contextType, sessionId);
        String signature = Base64.getUrlEncoder().withoutPadding().encodeToString(signatureBytes);
        return unsignedPayload + "." + signature;
    }

    /**
     * Validates a Signed Double-Submit CSRF cookie + header pair against the expected
     * session context, verifying structure, signature presence, constant-time cookie/header
     * parity, context parity, HMAC-SHA256 signature, and expiration window.
     */
    public CsrfValidationResult validateSignedDoubleSubmit(
            String cookieToken,
            String headerToken,
            CsrfContextType expectedContextType,
            String sessionId
    ) {
        if (!hasSafeSyntax(cookieToken) || !hasSafeSyntax(headerToken)) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.MISSING_OR_MALFORMED,
                    "Missing or malformed CSRF token"
            );
        }

        String[] cookieParts = cookieToken.split("\\.", -1);
        String[] headerParts = headerToken.split("\\.", -1);
        if (isMissingSignatureParts(cookieParts) || isMissingSignatureParts(headerParts)) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.MISSING_SIGNATURE,
                    "CSRF token signature is missing or invalid"
            );
        }

        if (cookieParts.length != 6 || headerParts.length != 6) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.MISSING_OR_MALFORMED,
                    "Malformed CSRF token structure"
            );
        }

        byte[] cookieBytes = cookieToken.getBytes(StandardCharsets.UTF_8);
        byte[] headerBytes = headerToken.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(cookieBytes, headerBytes)) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.MISMATCH,
                    "Invalid or missing CSRF token"
            );
        }

        if (!isValidSessionIdForContext(expectedContextType, sessionId)) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.CONTEXT_MISMATCH,
                    "CSRF session context mismatch"
            );
        }

        String version = cookieParts[0];
        String contextCode = cookieParts[1];
        String issuedAtRaw = cookieParts[2];
        String expiresAtRaw = cookieParts[3];
        String nonce = cookieParts[4];
        String signatureEncoded = cookieParts[5];

        if (!TOKEN_VERSION.equals(version)
                || !UNSIGNED_DECIMAL_PATTERN.matcher(issuedAtRaw).matches()
                || !UNSIGNED_DECIMAL_PATTERN.matcher(expiresAtRaw).matches()
                || !isValidDecodedLength(nonce, MIN_NONCE_BYTES)) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.MISSING_OR_MALFORMED,
                    "Malformed CSRF token payload"
            );
        }

        if (signatureEncoded.isBlank() || !BASE64_URL_PATTERN.matcher(signatureEncoded).matches()) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.MISSING_SIGNATURE,
                    "CSRF token signature is missing or invalid"
            );
        }

        if (!expectedContextType.code().equals(contextCode)) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.CONTEXT_MISMATCH,
                    "CSRF token context mismatch"
            );
        }

        byte[] providedSig;
        try {
            providedSig = Base64.getUrlDecoder().decode(signatureEncoded);
        } catch (IllegalArgumentException ex) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.INVALID_SIGNATURE,
                    "Invalid CSRF token signature"
            );
        }
        if (providedSig.length != HMAC_SHA256_BYTES) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.INVALID_SIGNATURE,
                    "Invalid CSRF token signature"
            );
        }

        String unsignedPayload = version + "." + contextCode + "." + issuedAtRaw + "." + expiresAtRaw + "." + nonce;
        byte[] expectedSig = computeHmac(unsignedPayload, expectedContextType, sessionId);
        if (!MessageDigest.isEqual(expectedSig, providedSig)) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.INVALID_SIGNATURE,
                    "Invalid CSRF token signature"
            );
        }

        long issuedAt;
        long expiresAt;
        try {
            issuedAt = Long.parseLong(issuedAtRaw);
            expiresAt = Long.parseLong(expiresAtRaw);
        } catch (NumberFormatException ex) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.MISSING_OR_MALFORMED,
                    "Invalid CSRF timestamps"
            );
        }

        long now = clock.instant().getEpochSecond();
        if (expiresAt <= issuedAt || now + clockSkewSeconds < issuedAt || now - clockSkewSeconds > expiresAt) {
            return new CsrfValidationResult(
                    CsrfValidationStatus.EXPIRED,
                    "CSRF token has expired"
            );
        }

        return new CsrfValidationResult(CsrfValidationStatus.VALID, "Valid CSRF token");
    }

    public ResponseCookie buildCsrfCookie(String token) {
        AuthCookieProperties.CsrfCookie csrf = cookieProperties.getCsrf();
        return ResponseCookie.from(csrf.getName(), token)
                .httpOnly(true)
                .secure(csrf.isSecure())
                .path(csrf.getPath())
                .sameSite(csrf.getSameSite())
                .maxAge(Duration.ofSeconds(csrf.getMaxAgeSeconds()))
                .build();
    }

    public ResponseCookie clearCsrfCookie() {
        AuthCookieProperties.CsrfCookie csrf = cookieProperties.getCsrf();
        return ResponseCookie.from(csrf.getName(), "")
                .httpOnly(true)
                .secure(csrf.isSecure())
                .path(csrf.getPath())
                .sameSite(csrf.getSameSite())
                .maxAge(Duration.ZERO)
                .build();
    }

    public ResponseCookie buildSessionBindingCookie(String sessionId) {
        AuthCookieProperties.SessionCookie session = cookieProperties.getSession();
        return ResponseCookie.from(session.getName(), sessionId)
                .httpOnly(true)
                .secure(session.isSecure())
                .path(session.getPath())
                .sameSite(session.getSameSite())
                .maxAge(Duration.ofSeconds(session.getMaxAgeSeconds()))
                .build();
    }

    public ResponseCookie clearSessionBindingCookie() {
        AuthCookieProperties.SessionCookie session = cookieProperties.getSession();
        return ResponseCookie.from(session.getName(), "")
                .httpOnly(true)
                .secure(session.isSecure())
                .path(session.getPath())
                .sameSite(session.getSameSite())
                .maxAge(Duration.ZERO)
                .build();
    }

    public ResponseCookie buildRefreshCookie(String rawRefreshToken, long maxAgeSeconds) {
        AuthCookieProperties.RefreshCookie refresh = cookieProperties.getRefresh();
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(refresh.getName(), rawRefreshToken)
                .httpOnly(true)
                .secure(refresh.isSecure())
                .path(refresh.getPath())
                .sameSite(refresh.getSameSite())
                .maxAge(Duration.ofSeconds(maxAgeSeconds));
        if (StringUtils.hasText(refresh.getDomain())) {
            builder.domain(refresh.getDomain().trim());
        }
        return builder.build();
    }

    public ResponseCookie clearRefreshCookie() {
        AuthCookieProperties.RefreshCookie refresh = cookieProperties.getRefresh();
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(refresh.getName(), "")
                .httpOnly(true)
                .secure(refresh.isSecure())
                .path(refresh.getPath())
                .sameSite(refresh.getSameSite())
                .maxAge(Duration.ZERO);
        if (StringUtils.hasText(refresh.getDomain())) {
            builder.domain(refresh.getDomain().trim());
        }
        return builder.build();
    }

    private byte[] computeHmac(String unsignedPayload, CsrfContextType contextType, String sessionId) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(hmacSigningKey);
            String boundMessage = unsignedPayload + "|" + contextType.bindingPrefix() + sessionId;
            return mac.doFinal(boundMessage.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("Failed to initialize HmacSHA256 for CSRF signing", ex);
        }
    }

    private static boolean hasSafeSyntax(String token) {
        return token != null
                && !token.isBlank()
                && token.length() <= MAX_TOKEN_LENGTH
                && SAFE_TOKEN_CHARS.matcher(token).matches();
    }

    private static boolean isMissingSignatureParts(String[] parts) {
        return parts.length == 1
                || parts.length == 5
                || (parts.length == 6 && parts[5].isBlank());
    }

    private static boolean isValidDecodedLength(String encoded, int minBytes) {
        if (encoded == null || !BASE64_URL_PATTERN.matcher(encoded).matches()) {
            return false;
        }
        try {
            return Base64.getUrlDecoder().decode(encoded).length >= minBytes;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
