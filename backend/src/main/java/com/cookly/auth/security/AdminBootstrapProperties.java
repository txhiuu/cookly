package com.cookly.auth.security;

import com.cookly.common.util.NormalizationUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Externalized configuration for one-time environment-gated first ADMIN bootstrap (WP04-E1).
 * Never stores default admin credentials and never includes sensitive fields in exception messages.
 */
@Validated
@ConfigurationProperties(prefix = "app.security.bootstrap-admin")
public class AdminBootstrapProperties {

    public static final int MAX_EMAIL_LENGTH = 255;
    public static final int MAX_FULL_NAME_LENGTH = 120;
    public static final int MIN_USERNAME_LENGTH = 3;
    public static final int MAX_USERNAME_LENGTH = 50;
    public static final int MIN_SECRET_LENGTH = 32;

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]+$");

    private static final Set<String> WEAK_PLACEHOLDER_MARKERS = Set.of(
            "change_me",
            "changeme",
            "replace_with",
            "placeholder",
            "your_password",
            "your-password",
            "your_secret",
            "your-secret",
            "admin123",
            "password123",
            "cookly-admin",
            "cookly_admin",
            "default",
            "example",
            "sample"
    );

    private static final Set<String> TEST_ONLY_MARKERS = Set.of(
            "test-only",
            "test_only"
    );

    private boolean enabled = false;
    private String email;
    private String password;
    private String fullName;
    private String username;
    private String secret;
    private String expectedSecret;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public String getExpectedSecret() {
        return expectedSecret;
    }

    public void setExpectedSecret(String expectedSecret) {
        this.expectedSecret = expectedSecret;
    }

    public String getNormalizedEmail() {
        return NormalizationUtils.normalizeEmail(email);
    }

    public String getNormalizedFullName() {
        return NormalizationUtils.trimToNull(fullName);
    }

    public String getNormalizedUsername() {
        return NormalizationUtils.trimToNull(username);
    }

    public boolean isSecretVerificationConfigured() {
        return NormalizationUtils.trimToNull(expectedSecret) != null;
    }

    /**
     * Validates bootstrap configuration fail-fast before any database access occurs.
     * Returns immediately as a no-op when bootstrap is disabled.
     */
    public void validateConfiguration(boolean allowTestCredentials) {
        if (!enabled) {
            return;
        }

        String normalizedEmail = getNormalizedEmail();
        if (normalizedEmail == null || normalizedEmail.length() > MAX_EMAIL_LENGTH
                || !EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
            throw new IllegalStateException("APP_BOOTSTRAP_ADMIN_EMAIL must be a valid email address");
        }

        String normalizedFullName = getNormalizedFullName();
        if (normalizedFullName == null || normalizedFullName.length() > MAX_FULL_NAME_LENGTH) {
            throw new IllegalStateException(
                    "APP_BOOTSTRAP_ADMIN_FULL_NAME must be non-blank and at most " + MAX_FULL_NAME_LENGTH + " characters"
            );
        }

        String normalizedUsername = getNormalizedUsername();
        if (normalizedUsername != null) {
            int len = normalizedUsername.length();
            if (len < MIN_USERNAME_LENGTH || len > MAX_USERNAME_LENGTH
                    || !USERNAME_PATTERN.matcher(normalizedUsername).matches()) {
                throw new IllegalStateException(
                        "APP_BOOTSTRAP_ADMIN_USERNAME must be 3-50 characters using letters, digits, dots, underscores, or hyphens"
                );
            }
        }

        validateAdminPassword(allowTestCredentials);
        validateBootstrapSecrets(allowTestCredentials);
    }

    private void validateAdminPassword(boolean allowTestCredentials) {
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("APP_BOOTSTRAP_ADMIN_PASSWORD must be configured when admin bootstrap is enabled");
        }
        PasswordPolicyValidator.validateAdminPasswordOrThrow(password);

        String lowerPassword = password.toLowerCase(Locale.ROOT);
        if (containsAnyMarker(lowerPassword, WEAK_PLACEHOLDER_MARKERS)) {
            throw new IllegalStateException("APP_BOOTSTRAP_ADMIN_PASSWORD must not contain placeholder or weak default markers");
        }
        if (!allowTestCredentials && containsAnyMarker(lowerPassword, TEST_ONLY_MARKERS)) {
            throw new IllegalStateException("Test-only APP_BOOTSTRAP_ADMIN_PASSWORD cannot be used outside the 'test' profile");
        }
    }

    private void validateBootstrapSecrets(boolean allowTestCredentials) {
        String trimmedExpected = NormalizationUtils.trimToNull(expectedSecret);
        String trimmedProvided = NormalizationUtils.trimToNull(secret);

        if (trimmedExpected != null) {
            validateSecretStrength("APP_BOOTSTRAP_ADMIN_EXPECTED_SECRET", trimmedExpected, allowTestCredentials);
            if (trimmedProvided == null) {
                throw new IllegalStateException(
                        "APP_BOOTSTRAP_ADMIN_SECRET must be provided when expected bootstrap secret gate is configured"
                );
            }
            validateSecretStrength("APP_BOOTSTRAP_ADMIN_SECRET", trimmedProvided, allowTestCredentials);
            if (!constantTimeEquals(trimmedExpected, trimmedProvided)) {
                throw new IllegalStateException("Admin bootstrap secret verification failed");
            }
        } else if (trimmedProvided != null) {
            validateSecretStrength("APP_BOOTSTRAP_ADMIN_SECRET", trimmedProvided, allowTestCredentials);
        }
    }

    private static void validateSecretStrength(String envName, String value, boolean allowTestCredentials) {
        if (value.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(envName + " must be at least " + MIN_SECRET_LENGTH + " characters");
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (containsAnyMarker(lower, WEAK_PLACEHOLDER_MARKERS)) {
            throw new IllegalStateException(envName + " must not contain placeholder or weak default markers");
        }
        if (!allowTestCredentials && containsAnyMarker(lower, TEST_ONLY_MARKERS)) {
            throw new IllegalStateException("Test-only " + envName + " cannot be used outside the 'test' profile");
        }
    }

    private static boolean constantTimeEquals(String left, String right) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] leftHash = digest.digest(left.getBytes(StandardCharsets.UTF_8));
            byte[] rightHash = digest.digest(right.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(leftHash, rightHash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 digest unavailable", ex);
        }
    }

    private static boolean containsAnyMarker(String candidate, Set<String> markers) {
        for (String marker : markers) {
            if (candidate.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return "AdminBootstrapProperties[enabled=" + enabled
                + ", secretVerificationConfigured=" + isSecretVerificationConfigured() + "]";
    }
}
