package com.cookly.auth.service;

import com.cookly.auth.security.GoogleOAuthProperties;
import com.cookly.common.exception.ServiceUnavailableException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.NormalizationUtils;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Verifies Google ID Tokens using Google's official {@link GoogleIdTokenVerifier}
 * (RS256 signature verification via Google certs, issuer, audience allowlist, exp/iat),
 * plus strict enforcement of subject, email syntax, and {@code email_verified = true}.
 */
@Service
public class GoogleIdTokenVerifierServiceImpl implements GoogleTokenVerifierService {

    private static final Logger log = LoggerFactory.getLogger(GoogleIdTokenVerifierServiceImpl.class);

    private static final String EXPECTED_ALGORITHM = "RS256";
    private static final String ERROR_CODE_INVALID_GOOGLE_TOKEN = "INVALID_GOOGLE_TOKEN";
    private static final String ERROR_CODE_GOOGLE_UNAVAILABLE = "GOOGLE_AUTH_UNAVAILABLE";
    private static final String ERROR_CODE_NOT_CONFIGURED = "GOOGLE_OAUTH_NOT_CONFIGURED";
    private static final int MAX_TOKEN_LENGTH = 8192;
    private static final int MAX_SUB_LENGTH = 255;
    private static final int MAX_EMAIL_LENGTH = 255;
    private static final int MAX_FULL_NAME_LENGTH = 120;
    private static final int MAX_AVATAR_URL_LENGTH = 2048;
    private static final Pattern SIMPLE_EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final GoogleOAuthProperties properties;
    private final JsonFactory jsonFactory;

    @Autowired
    public GoogleIdTokenVerifierServiceImpl(
            GoogleIdTokenVerifier googleIdTokenVerifier,
            GoogleOAuthProperties properties
    ) {
        this(googleIdTokenVerifier, properties, GsonFactory.getDefaultInstance());
    }

    GoogleIdTokenVerifierServiceImpl(
            GoogleIdTokenVerifier googleIdTokenVerifier,
            GoogleOAuthProperties properties,
            JsonFactory jsonFactory
    ) {
        this.googleIdTokenVerifier = googleIdTokenVerifier;
        this.properties = properties;
        this.jsonFactory = jsonFactory;
    }

    @Override
    public VerifiedGoogleUser verify(String rawIdToken) {
        List<String> configuredClientIds = properties.getNormalizedClientIds();
        if (!properties.isEnabled() || configuredClientIds.isEmpty()) {
            throw new ServiceUnavailableException(
                    ERROR_CODE_NOT_CONFIGURED,
                    "Google OAuth login is not configured"
            );
        }

        if (rawIdToken == null || rawIdToken.isBlank() || rawIdToken.length() > MAX_TOKEN_LENGTH) {
            throw invalidTokenException("Invalid or expired Google ID token");
        }
        String trimmedToken = rawIdToken.trim();
        if (!hasThreeNonEmptySegments(trimmedToken)) {
            throw invalidTokenException("Invalid or expired Google ID token");
        }

        GoogleIdToken idToken = parseToken(trimmedToken);
        validateHeaderAndTimestamps(idToken);

        final boolean verified;
        try {
            verified = googleIdTokenVerifier.verify(idToken);
        } catch (IOException ex) {
            log.warn("Failed to fetch Google public certificates during ID token verification: {}", ex.getMessage());
            throw new ServiceUnavailableException(
                    ERROR_CODE_GOOGLE_UNAVAILABLE,
                    "Unable to verify Google identity at this time"
            );
        } catch (GeneralSecurityException ex) {
            log.warn("Cryptographic verification error during Google ID token validation: {}", ex.getMessage());
            throw new ServiceUnavailableException(
                    ERROR_CODE_GOOGLE_UNAVAILABLE,
                    "Unable to verify Google identity at this time"
            );
        }

        if (!verified) {
            throw invalidTokenException("Invalid or expired Google ID token");
        }

        GoogleIdToken.Payload payload = idToken.getPayload();
        String sub = NormalizationUtils.trimToNull(payload.getSubject());
        if (sub == null || sub.length() > MAX_SUB_LENGTH) {
            throw invalidTokenException("Google ID token is missing a valid subject");
        }

        if (!Boolean.TRUE.equals(payload.getEmailVerified())) {
            throw invalidTokenException("Google account email must be verified");
        }

        String normalizedEmail = NormalizationUtils.normalizeEmail(payload.getEmail());
        if (normalizedEmail == null
                || normalizedEmail.length() > MAX_EMAIL_LENGTH
                || !SIMPLE_EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
            throw invalidTokenException("Google ID token does not contain a valid email");
        }

        String fullName = resolveFullName(payload.get("name"), normalizedEmail);
        String avatarUrl = sanitizeAvatarUrl(payload.get("picture"));

        return new VerifiedGoogleUser(sub, normalizedEmail, true, fullName, avatarUrl);
    }

    private GoogleIdToken parseToken(String trimmedToken) {
        try {
            GoogleIdToken parsed = GoogleIdToken.parse(jsonFactory, trimmedToken);
            if (parsed == null || parsed.getHeader() == null || parsed.getPayload() == null) {
                throw invalidTokenException("Invalid or expired Google ID token");
            }
            return parsed;
        } catch (IOException | IllegalArgumentException ex) {
            throw invalidTokenException("Invalid or expired Google ID token");
        }
    }

    private static void validateHeaderAndTimestamps(GoogleIdToken idToken) {
        String alg = idToken.getHeader().getAlgorithm();
        byte[] signatureBytes = idToken.getSignatureBytes();
        if (!EXPECTED_ALGORITHM.equals(alg) || signatureBytes == null || signatureBytes.length == 0) {
            throw invalidTokenException("Invalid or expired Google ID token");
        }

        GoogleIdToken.Payload payload = idToken.getPayload();
        Long exp = payload.getExpirationTimeSeconds();
        Long iat = payload.getIssuedAtTimeSeconds();
        if (exp == null || iat == null || exp <= iat) {
            throw invalidTokenException("Invalid or expired Google ID token");
        }
    }

    private static boolean hasThreeNonEmptySegments(String token) {
        int firstDot = token.indexOf('.');
        if (firstDot <= 0) {
            return false;
        }
        int secondDot = token.indexOf('.', firstDot + 1);
        if (secondDot <= firstDot + 1 || secondDot >= token.length() - 1) {
            return false;
        }
        return token.indexOf('.', secondDot + 1) < 0;
    }

    private static String resolveFullName(Object rawName, String normalizedEmail) {
        String candidate = rawName instanceof String nameStr
                ? stripControlCharacters(nameStr).trim()
                : "";
        if (candidate.isEmpty()) {
            int atIndex = normalizedEmail.indexOf('@');
            String localPart = atIndex > 0 ? normalizedEmail.substring(0, atIndex) : "";
            candidate = stripControlCharacters(localPart).trim();
        }
        if (candidate.isEmpty()) {
            candidate = "Cookly Member";
        }
        return candidate.length() > MAX_FULL_NAME_LENGTH
                ? candidate.substring(0, MAX_FULL_NAME_LENGTH)
                : candidate;
    }

    private static String sanitizeAvatarUrl(Object rawPicture) {
        if (!(rawPicture instanceof String picture) || picture.isBlank() || picture.length() > MAX_AVATAR_URL_LENGTH) {
            return null;
        }
        try {
            URI uri = URI.create(picture.trim());
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isBlank()) {
                return uri.toString();
            }
            return null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String stripControlCharacters(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (!Character.isISOControl(ch)) {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static UnauthorizedException invalidTokenException(String message) {
        return new UnauthorizedException(ERROR_CODE_INVALID_GOOGLE_TOKEN, message);
    }
}
