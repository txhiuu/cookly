package com.cookly.auth.security;

import com.cookly.auth.ratelimit.RateLimitOperation;
import com.cookly.auth.ratelimit.RateLimitPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;

/**
 * Externalized configuration for PostgreSQL distributed rate limiting (WP04-E2.2).
 * When enabled, requires a Base64-encoded 256-bit RATE_LIMIT_HMAC_SECRET completely distinct from
 * JWT_SECRET, CSRF_SECRET, and admin bootstrap secrets.
 */
@Validated
@ConfigurationProperties(prefix = "app.security.rate-limit")
public class RateLimitProperties {

    public static final int MIN_SECRET_BYTES = 32;
    private static final int MIN_DISTINCT_BYTES = 8;

    private static final Set<String> WEAK_PLACEHOLDER_MARKERS = Set.of(
            "change_me",
            "changeme",
            "replace_with",
            "placeholder",
            "your_secret",
            "your-secret",
            "secret_key",
            "default",
            "example",
            "sample"
    );

    private static final Set<String> TEST_ONLY_MARKERS = Set.of(
            "test-only",
            "test_only"
    );

    private boolean enabled = false;
    private String hmacSecret;
    private Policies policies = new Policies();
    private CleanupProperties cleanup = new CleanupProperties();
    private AbuseSignalProperties abuseSignal = new AbuseSignalProperties();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getHmacSecret() {
        return hmacSecret;
    }

    public void setHmacSecret(String hmacSecret) {
        this.hmacSecret = hmacSecret;
    }

    public Policies getPolicies() {
        return policies;
    }

    public void setPolicies(Policies policies) {
        this.policies = policies == null ? new Policies() : policies;
    }

    public CleanupProperties getCleanup() {
        return cleanup;
    }

    public void setCleanup(CleanupProperties cleanup) {
        this.cleanup = cleanup == null ? new CleanupProperties() : cleanup;
    }

    public AbuseSignalProperties getAbuseSignal() {
        return abuseSignal;
    }

    public void setAbuseSignal(AbuseSignalProperties abuseSignal) {
        this.abuseSignal = abuseSignal == null ? new AbuseSignalProperties() : abuseSignal;
    }

    public boolean isHmacSecretConfigured() {
        return hmacSecret != null && !hmacSecret.isBlank();
    }

    /**
     * Validates Base64 formatting, minimum 256-bit key length, byte entropy, and non-placeholder rules.
     * Never exposes raw secret contents in exception messages.
     */
    public byte[] validateAndDecodeHmacSecret(boolean allowTestSecret) {
        if (hmacSecret == null || hmacSecret.isBlank()) {
            throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET must be configured and non-empty when rate limiting is enabled");
        }

        String trimmedSecret = hmacSecret.trim();
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(trimmedSecret);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "RATE_LIMIT_HMAC_SECRET must be a valid Base64-encoded key of at least 256 bits (32 bytes)",
                    ex
            );
        }

        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET must decode to at least 32 bytes (256 bits)");
        }
        if (countDistinctBytes(keyBytes) < MIN_DISTINCT_BYTES) {
            throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET has insufficient byte entropy");
        }

        String lowerRaw = trimmedSecret.toLowerCase(Locale.ROOT);
        String lowerDecoded = new String(keyBytes, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);

        if (containsAnyMarker(lowerRaw, WEAK_PLACEHOLDER_MARKERS)
                || containsAnyMarker(lowerDecoded, WEAK_PLACEHOLDER_MARKERS)) {
            throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET must not contain placeholder or default markers");
        }
        if (!allowTestSecret
                && (containsAnyMarker(lowerRaw, TEST_ONLY_MARKERS)
                || containsAnyMarker(lowerDecoded, TEST_ONLY_MARKERS))) {
            throw new IllegalStateException("Test-only RATE_LIMIT_HMAC_SECRET cannot be used outside the 'test' profile");
        }

        return keyBytes;
    }

    public byte[] validateConfigurationAndDistinctness(
            JwtProperties jwtProperties,
            CsrfProperties csrfProperties,
            AdminBootstrapProperties adminBootstrapProperties,
            boolean allowTestSecret
    ) {
        if (!enabled) {
            if (isHmacSecretConfigured()) {
                // Validate format if explicitly provided even when disabled, while keeping startup unblocked if unset.
                return validateAndDecodeHmacSecret(allowTestSecret);
            }
            return null;
        }

        byte[] rateLimitKey = validateAndDecodeHmacSecret(allowTestSecret);
        if (jwtProperties != null && jwtProperties.getSecret() != null && !jwtProperties.getSecret().isBlank()) {
            byte[] jwtKey = jwtProperties.validateAndDecodeSecret(allowTestSecret);
            if (MessageDigest.isEqual(rateLimitKey, jwtKey)) {
                throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET must be separate from JWT_SECRET");
            }
        }
        if (csrfProperties != null && csrfProperties.getSecret() != null && !csrfProperties.getSecret().isBlank()) {
            byte[] csrfKey = csrfProperties.validateAndDecodeSecret(allowTestSecret);
            if (MessageDigest.isEqual(rateLimitKey, csrfKey)) {
                throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET must be separate from CSRF_SECRET");
            }
        }
        if (adminBootstrapProperties != null) {
            rejectMatchAgainstRawSecret("APP_BOOTSTRAP_ADMIN_SECRET", adminBootstrapProperties.getSecret(), rateLimitKey);
            rejectMatchAgainstRawSecret(
                    "APP_BOOTSTRAP_ADMIN_EXPECTED_SECRET",
                    adminBootstrapProperties.getExpectedSecret(),
                    rateLimitKey
            );
        }
        return rateLimitKey;
    }

    private void rejectMatchAgainstRawSecret(String otherName, String otherSecret, byte[] rateLimitKey) {
        if (otherSecret == null || otherSecret.isBlank()) {
            return;
        }
        String trimmedOther = otherSecret.trim();
        String trimmedRateLimit = hmacSecret.trim();
        if (MessageDigest.isEqual(sha256(trimmedRateLimit), sha256(trimmedOther))) {
            throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET must be separate from " + otherName);
        }
        try {
            byte[] decodedOther = Base64.getDecoder().decode(trimmedOther);
            if (MessageDigest.isEqual(rateLimitKey, decodedOther)) {
                throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET must be separate from " + otherName);
            }
        } catch (IllegalArgumentException ignored) {
            // Other secret need not be Base64-encoded; SHA-256 comparison above covers string equality.
        }
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 digest unavailable", ex);
        }
    }

    private static int countDistinctBytes(byte[] bytes) {
        boolean[] seen = new boolean[256];
        int distinct = 0;
        for (byte value : bytes) {
            int index = value & 0xFF;
            if (!seen[index]) {
                seen[index] = true;
                distinct++;
            }
        }
        return distinct;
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
        return "RateLimitProperties[enabled=" + enabled
                + ", hmacSecretConfigured=" + isHmacSecretConfigured() + "]";
    }

    public void validatePolicies() {
        if (policies == null) {
            throw new IllegalStateException("app.security.rate-limit.policies must not be null");
        }
        if (cleanup == null) {
            throw new IllegalStateException("app.security.rate-limit.cleanup must not be null");
        }
        if (abuseSignal == null) {
            throw new IllegalStateException("app.security.rate-limit.abuse-signal must not be null");
        }
        policies.validateAll();
        cleanup.validate();
        abuseSignal.validate();
    }

    /**
     * Centralized endpoint rate-limit policy specifications (WP04-E2.3).
     * All numeric bounds can be overridden per environment via {@code app.security.rate-limit.policies.*}.
     */
    public static class Policies {

        private PolicySpec loginIp = new PolicySpec(1, 10, 0.25, 1, 900, 0);
        private PolicySpec loginIpEmail = new PolicySpec(1, 5, 0.05, 1, 900, 60);
        private PolicySpec loginEmailSignal = new PolicySpec(1, 25, 0.2, 1, 1800, 0);

        private PolicySpec registerIp = new PolicySpec(1, 5, 0.02, 1, 3600, 0);
        private PolicySpec registerIpEmail = new PolicySpec(1, 3, 0.01, 1, 3600, 60);

        private PolicySpec refreshIp = new PolicySpec(1, 30, 0.5, 1, 900, 0);
        private PolicySpec refreshTokenFamily = new PolicySpec(1, 20, 0.5, 1, 900, 0);

        private PolicySpec googleOauthIp = new PolicySpec(1, 15, 0.25, 1, 900, 0);

        private PolicySpec emailVerifyIp = new PolicySpec(1, 10, 0.2, 1, 900, 0);

        private PolicySpec emailResendIp = new PolicySpec(1, 5, 0.02, 1, 3600, 60);
        private PolicySpec emailResendIpEmail = new PolicySpec(1, 3, 0.02, 1, 3600, 60);
        private PolicySpec emailResendEmailSignal = new PolicySpec(1, 20, 0.05, 1, 3600, 0);

        private PolicySpec passwordForgotIp = new PolicySpec(1, 5, 0.02, 1, 3600, 60);
        private PolicySpec passwordForgotIpEmail = new PolicySpec(1, 3, 0.02, 1, 3600, 60);
        private PolicySpec passwordForgotEmailSignal = new PolicySpec(1, 20, 0.05, 1, 3600, 0);

        private PolicySpec passwordResetIp = new PolicySpec(1, 5, 0.02, 1, 3600, 60);

        private PolicySpec passwordChangeUser = new PolicySpec(1, 5, 0.02, 1, 3600, 60);
        private PolicySpec passwordChangeIp = new PolicySpec(1, 15, 0.25, 1, 900, 0);

        private PolicySpec logoutUser = new PolicySpec(1, 20, 0.5, 1, 900, 0);
        private PolicySpec logoutIp = new PolicySpec(1, 30, 1.0, 1, 900, 0);

        private PolicySpec logoutAllUser = new PolicySpec(1, 10, 0.2, 1, 900, 0);
        private PolicySpec logoutAllIp = new PolicySpec(1, 20, 0.5, 1, 900, 0);

        private PolicySpec recipeSmartSearchIp = new PolicySpec(1, 30, 0.5, 1, 300, 0);
        private PolicySpec recipeWriteUser = new PolicySpec(1, 20, 0.25, 1, 900, 0);
        private PolicySpec recipeWriteIp = new PolicySpec(1, 40, 0.5, 1, 900, 0);

        private PolicySpec mediaUploadUser = new PolicySpec(1, 10, 0.25, 1, 900, 0);
        private PolicySpec mediaUploadIp = new PolicySpec(1, 25, 0.5, 1, 900, 0);

        private PolicySpec importPreviewUser = new PolicySpec(1, 5, 0.05, 1, 900, 0);
        private PolicySpec importPreviewIp = new PolicySpec(1, 10, 0.1, 1, 900, 0);
        private PolicySpec importConfirmUser = new PolicySpec(1, 5, 0.05, 1, 900, 0);
        private PolicySpec importConfirmIp = new PolicySpec(1, 10, 0.1, 1, 900, 0);

        private PolicySpec profileWriteUser = new PolicySpec(1, 10, 0.2, 1, 900, 0);
        private PolicySpec profileWriteIp = new PolicySpec(1, 20, 0.3, 1, 900, 0);
        private PolicySpec interactionWriteUser = new PolicySpec(1, 40, 1.0, 1, 300, 0);
        private PolicySpec interactionWriteIp = new PolicySpec(1, 60, 1.5, 1, 300, 0);

        private PolicySpec communityWriteUser = new PolicySpec(1, 25, 0.5, 1, 600, 0);
        private PolicySpec communityWriteIp = new PolicySpec(1, 45, 1.0, 1, 600, 0);
        private PolicySpec reportCreateUser = new PolicySpec(1, 15, 0.1, 1, 1800, 0);
        private PolicySpec reportCreateIp = new PolicySpec(1, 30, 0.25, 1, 1800, 0);
        private PolicySpec plannerWriteUser = new PolicySpec(1, 30, 0.75, 1, 600, 0);
        private PolicySpec plannerWriteIp = new PolicySpec(1, 60, 1.5, 1, 600, 0);

        public PolicySpec getLoginIp() { return loginIp; }
        public void setLoginIp(PolicySpec v) { if (v != null) this.loginIp = v; }
        public PolicySpec getLoginIpEmail() { return loginIpEmail; }
        public void setLoginIpEmail(PolicySpec v) { if (v != null) this.loginIpEmail = v; }
        public PolicySpec getLoginEmailSignal() { return loginEmailSignal; }
        public void setLoginEmailSignal(PolicySpec v) { if (v != null) this.loginEmailSignal = v; }
        public PolicySpec getRegisterIp() { return registerIp; }
        public void setRegisterIp(PolicySpec v) { if (v != null) this.registerIp = v; }
        public PolicySpec getRegisterIpEmail() { return registerIpEmail; }
        public void setRegisterIpEmail(PolicySpec v) { if (v != null) this.registerIpEmail = v; }
        public PolicySpec getRefreshIp() { return refreshIp; }
        public void setRefreshIp(PolicySpec v) { if (v != null) this.refreshIp = v; }
        public PolicySpec getRefreshTokenFamily() { return refreshTokenFamily; }
        public void setRefreshTokenFamily(PolicySpec v) { if (v != null) this.refreshTokenFamily = v; }
        public PolicySpec getGoogleOauthIp() { return googleOauthIp; }
        public void setGoogleOauthIp(PolicySpec v) { if (v != null) this.googleOauthIp = v; }
        public PolicySpec getEmailVerifyIp() { return emailVerifyIp; }
        public void setEmailVerifyIp(PolicySpec v) { if (v != null) this.emailVerifyIp = v; }
        public PolicySpec getEmailResendIp() { return emailResendIp; }
        public void setEmailResendIp(PolicySpec v) { if (v != null) this.emailResendIp = v; }
        public PolicySpec getEmailResendIpEmail() { return emailResendIpEmail; }
        public void setEmailResendIpEmail(PolicySpec v) { if (v != null) this.emailResendIpEmail = v; }
        public PolicySpec getEmailResendEmailSignal() { return emailResendEmailSignal; }
        public void setEmailResendEmailSignal(PolicySpec v) { if (v != null) this.emailResendEmailSignal = v; }
        public PolicySpec getPasswordForgotIp() { return passwordForgotIp; }
        public void setPasswordForgotIp(PolicySpec v) { if (v != null) this.passwordForgotIp = v; }
        public PolicySpec getPasswordForgotIpEmail() { return passwordForgotIpEmail; }
        public void setPasswordForgotIpEmail(PolicySpec v) { if (v != null) this.passwordForgotIpEmail = v; }
        public PolicySpec getPasswordForgotEmailSignal() { return passwordForgotEmailSignal; }
        public void setPasswordForgotEmailSignal(PolicySpec v) { if (v != null) this.passwordForgotEmailSignal = v; }
        public PolicySpec getPasswordResetIp() { return passwordResetIp; }
        public void setPasswordResetIp(PolicySpec v) { if (v != null) this.passwordResetIp = v; }
        public PolicySpec getPasswordChangeUser() { return passwordChangeUser; }
        public void setPasswordChangeUser(PolicySpec v) { if (v != null) this.passwordChangeUser = v; }
        public PolicySpec getPasswordChangeIp() { return passwordChangeIp; }
        public void setPasswordChangeIp(PolicySpec v) { if (v != null) this.passwordChangeIp = v; }
        public PolicySpec getLogoutUser() { return logoutUser; }
        public void setLogoutUser(PolicySpec v) { if (v != null) this.logoutUser = v; }
        public PolicySpec getLogoutIp() { return logoutIp; }
        public void setLogoutIp(PolicySpec v) { if (v != null) this.logoutIp = v; }
        public PolicySpec getLogoutAllUser() { return logoutAllUser; }
        public void setLogoutAllUser(PolicySpec v) { if (v != null) this.logoutAllUser = v; }
        public PolicySpec getLogoutAllIp() { return logoutAllIp; }
        public void setLogoutAllIp(PolicySpec v) { if (v != null) this.logoutAllIp = v; }
        public PolicySpec getRecipeSmartSearchIp() { return recipeSmartSearchIp; }
        public void setRecipeSmartSearchIp(PolicySpec v) { if (v != null) this.recipeSmartSearchIp = v; }
        public PolicySpec getRecipeWriteUser() { return recipeWriteUser; }
        public void setRecipeWriteUser(PolicySpec v) { if (v != null) this.recipeWriteUser = v; }
        public PolicySpec getRecipeWriteIp() { return recipeWriteIp; }
        public void setRecipeWriteIp(PolicySpec v) { if (v != null) this.recipeWriteIp = v; }
        public PolicySpec getMediaUploadUser() { return mediaUploadUser; }
        public void setMediaUploadUser(PolicySpec v) { if (v != null) this.mediaUploadUser = v; }
        public PolicySpec getMediaUploadIp() { return mediaUploadIp; }
        public void setMediaUploadIp(PolicySpec v) { if (v != null) this.mediaUploadIp = v; }
        public PolicySpec getImportPreviewUser() { return importPreviewUser; }
        public void setImportPreviewUser(PolicySpec v) { if (v != null) this.importPreviewUser = v; }
        public PolicySpec getImportPreviewIp() { return importPreviewIp; }
        public void setImportPreviewIp(PolicySpec v) { if (v != null) this.importPreviewIp = v; }
        public PolicySpec getImportConfirmUser() { return importConfirmUser; }
        public void setImportConfirmUser(PolicySpec v) { if (v != null) this.importConfirmUser = v; }
        public PolicySpec getImportConfirmIp() { return importConfirmIp; }
        public void setImportConfirmIp(PolicySpec v) { if (v != null) this.importConfirmIp = v; }
        public PolicySpec getProfileWriteUser() { return profileWriteUser; }
        public void setProfileWriteUser(PolicySpec v) { if (v != null) this.profileWriteUser = v; }
        public PolicySpec getProfileWriteIp() { return profileWriteIp; }
        public void setProfileWriteIp(PolicySpec v) { if (v != null) this.profileWriteIp = v; }
        public PolicySpec getInteractionWriteUser() { return interactionWriteUser; }
        public void setInteractionWriteUser(PolicySpec v) { if (v != null) this.interactionWriteUser = v; }
        public PolicySpec getInteractionWriteIp() { return interactionWriteIp; }
        public void setInteractionWriteIp(PolicySpec v) { if (v != null) this.interactionWriteIp = v; }
        public PolicySpec getCommunityWriteUser() { return communityWriteUser; }
        public void setCommunityWriteUser(PolicySpec v) { if (v != null) this.communityWriteUser = v; }
        public PolicySpec getCommunityWriteIp() { return communityWriteIp; }
        public void setCommunityWriteIp(PolicySpec v) { if (v != null) this.communityWriteIp = v; }
        public PolicySpec getReportCreateUser() { return reportCreateUser; }
        public void setReportCreateUser(PolicySpec v) { if (v != null) this.reportCreateUser = v; }
        public PolicySpec getReportCreateIp() { return reportCreateIp; }
        public void setReportCreateIp(PolicySpec v) { if (v != null) this.reportCreateIp = v; }
        public PolicySpec getPlannerWriteUser() { return plannerWriteUser; }
        public void setPlannerWriteUser(PolicySpec v) { if (v != null) this.plannerWriteUser = v; }
        public PolicySpec getPlannerWriteIp() { return plannerWriteIp; }
        public void setPlannerWriteIp(PolicySpec v) { if (v != null) this.plannerWriteIp = v; }

        public RateLimitPolicy toLoginIpPolicy() { return loginIp.toPolicy("LOGIN_IP", RateLimitOperation.LOGIN); }
        public RateLimitPolicy toLoginIpEmailPolicy() { return loginIpEmail.toPolicy("LOGIN_IP_EMAIL", RateLimitOperation.LOGIN); }
        public RateLimitPolicy toLoginEmailSignalPolicy() { return loginEmailSignal.toPolicy("LOGIN_EMAIL_SIGNAL", RateLimitOperation.LOGIN); }
        public RateLimitPolicy toRegisterIpPolicy() { return registerIp.toPolicy("REGISTER_IP", RateLimitOperation.REGISTER); }
        public RateLimitPolicy toRegisterIpEmailPolicy() { return registerIpEmail.toPolicy("REGISTER_IP_EMAIL", RateLimitOperation.REGISTER); }
        public RateLimitPolicy toRefreshIpPolicy() { return refreshIp.toPolicy("REFRESH_IP", RateLimitOperation.REFRESH); }
        public RateLimitPolicy toRefreshTokenFamilyPolicy() { return refreshTokenFamily.toPolicy("REFRESH_TOKEN_FAMILY", RateLimitOperation.REFRESH); }
        public RateLimitPolicy toGoogleOauthIpPolicy() { return googleOauthIp.toPolicy("GOOGLE_OAUTH_IP", RateLimitOperation.GOOGLE_OAUTH); }
        public RateLimitPolicy toEmailVerifyIpPolicy() { return emailVerifyIp.toPolicy("EMAIL_VERIFY_IP", RateLimitOperation.EMAIL_VERIFY); }
        public RateLimitPolicy toEmailResendIpPolicy() { return emailResendIp.toPolicy("EMAIL_RESEND_IP", RateLimitOperation.EMAIL_RESEND); }
        public RateLimitPolicy toEmailResendIpEmailPolicy() { return emailResendIpEmail.toPolicy("EMAIL_RESEND_IP_EMAIL", RateLimitOperation.EMAIL_RESEND); }
        public RateLimitPolicy toEmailResendEmailSignalPolicy() { return emailResendEmailSignal.toPolicy("EMAIL_RESEND_EMAIL_SIGNAL", RateLimitOperation.EMAIL_RESEND); }
        public RateLimitPolicy toPasswordForgotIpPolicy() { return passwordForgotIp.toPolicy("PASSWORD_FORGOT_IP", RateLimitOperation.PASSWORD_FORGOT); }
        public RateLimitPolicy toPasswordForgotIpEmailPolicy() { return passwordForgotIpEmail.toPolicy("PASSWORD_FORGOT_IP_EMAIL", RateLimitOperation.PASSWORD_FORGOT); }
        public RateLimitPolicy toPasswordForgotEmailSignalPolicy() { return passwordForgotEmailSignal.toPolicy("PASSWORD_FORGOT_EMAIL_SIGNAL", RateLimitOperation.PASSWORD_FORGOT); }
        public RateLimitPolicy toPasswordResetIpPolicy() { return passwordResetIp.toPolicy("PASSWORD_RESET_IP", RateLimitOperation.PASSWORD_RESET); }
        public RateLimitPolicy toPasswordChangeUserPolicy() { return passwordChangeUser.toPolicy("PASSWORD_CHANGE_USER", RateLimitOperation.PASSWORD_CHANGE); }
        public RateLimitPolicy toPasswordChangeIpPolicy() { return passwordChangeIp.toPolicy("PASSWORD_CHANGE_IP", RateLimitOperation.PASSWORD_CHANGE); }
        public RateLimitPolicy toLogoutUserPolicy() { return logoutUser.toPolicy("LOGOUT_USER", RateLimitOperation.LOGOUT); }
        public RateLimitPolicy toLogoutIpPolicy() { return logoutIp.toPolicy("LOGOUT_IP", RateLimitOperation.LOGOUT); }
        public RateLimitPolicy toLogoutAllUserPolicy() { return logoutAllUser.toPolicy("LOGOUT_ALL_USER", RateLimitOperation.LOGOUT_ALL); }
        public RateLimitPolicy toLogoutAllIpPolicy() { return logoutAllIp.toPolicy("LOGOUT_ALL_IP", RateLimitOperation.LOGOUT_ALL); }
        public RateLimitPolicy toRecipeSmartSearchIpPolicy() { return recipeSmartSearchIp.toPolicy("RECIPE_SMART_SEARCH_IP", RateLimitOperation.RECIPE_SMART_SEARCH); }
        public RateLimitPolicy toRecipeWriteUserPolicy() { return recipeWriteUser.toPolicy("RECIPE_WRITE_USER", RateLimitOperation.RECIPE_WRITE); }
        public RateLimitPolicy toRecipeWriteIpPolicy() { return recipeWriteIp.toPolicy("RECIPE_WRITE_IP", RateLimitOperation.RECIPE_WRITE); }
        public RateLimitPolicy toMediaUploadUserPolicy() { return mediaUploadUser.toPolicy("MEDIA_UPLOAD_USER", RateLimitOperation.MEDIA_UPLOAD); }
        public RateLimitPolicy toMediaUploadIpPolicy() { return mediaUploadIp.toPolicy("MEDIA_UPLOAD_IP", RateLimitOperation.MEDIA_UPLOAD); }
        public RateLimitPolicy toImportPreviewUserPolicy() { return importPreviewUser.toPolicy("IMPORT_PREVIEW_USER", RateLimitOperation.IMPORT_PREVIEW); }
        public RateLimitPolicy toImportPreviewIpPolicy() { return importPreviewIp.toPolicy("IMPORT_PREVIEW_IP", RateLimitOperation.IMPORT_PREVIEW); }
        public RateLimitPolicy toImportConfirmUserPolicy() { return importConfirmUser.toPolicy("IMPORT_CONFIRM_USER", RateLimitOperation.IMPORT_CONFIRM); }
        public RateLimitPolicy toImportConfirmIpPolicy() { return importConfirmIp.toPolicy("IMPORT_CONFIRM_IP", RateLimitOperation.IMPORT_CONFIRM); }
        public RateLimitPolicy toProfileWriteUserPolicy() { return profileWriteUser.toPolicy("PROFILE_WRITE_USER", RateLimitOperation.PROFILE_WRITE); }
        public RateLimitPolicy toProfileWriteIpPolicy() { return profileWriteIp.toPolicy("PROFILE_WRITE_IP", RateLimitOperation.PROFILE_WRITE); }
        public RateLimitPolicy toInteractionWriteUserPolicy() { return interactionWriteUser.toPolicy("INTERACTION_WRITE_USER", RateLimitOperation.INTERACTION_WRITE); }
        public RateLimitPolicy toInteractionWriteIpPolicy() { return interactionWriteIp.toPolicy("INTERACTION_WRITE_IP", RateLimitOperation.INTERACTION_WRITE); }
        public RateLimitPolicy toCommunityWriteUserPolicy() { return communityWriteUser.toPolicy("COMMUNITY_WRITE_USER", RateLimitOperation.COMMUNITY_WRITE); }
        public RateLimitPolicy toCommunityWriteIpPolicy() { return communityWriteIp.toPolicy("COMMUNITY_WRITE_IP", RateLimitOperation.COMMUNITY_WRITE); }
        public RateLimitPolicy toReportCreateUserPolicy() { return reportCreateUser.toPolicy("REPORT_CREATE_USER", RateLimitOperation.REPORT_CREATE); }
        public RateLimitPolicy toReportCreateIpPolicy() { return reportCreateIp.toPolicy("REPORT_CREATE_IP", RateLimitOperation.REPORT_CREATE); }
        public RateLimitPolicy toPlannerWriteUserPolicy() { return plannerWriteUser.toPolicy("PLANNER_WRITE_USER", RateLimitOperation.PLANNER_WRITE); }
        public RateLimitPolicy toPlannerWriteIpPolicy() { return plannerWriteIp.toPolicy("PLANNER_WRITE_IP", RateLimitOperation.PLANNER_WRITE); }

        public void validateAll() {
            toLoginIpPolicy();
            toLoginIpEmailPolicy();
            toLoginEmailSignalPolicy();
            toRegisterIpPolicy();
            toRegisterIpEmailPolicy();
            toRefreshIpPolicy();
            toRefreshTokenFamilyPolicy();
            toGoogleOauthIpPolicy();
            toEmailVerifyIpPolicy();
            toEmailResendIpPolicy();
            toEmailResendIpEmailPolicy();
            toEmailResendEmailSignalPolicy();
            toPasswordForgotIpPolicy();
            toPasswordForgotIpEmailPolicy();
            toPasswordForgotEmailSignalPolicy();
            toPasswordResetIpPolicy();
            toPasswordChangeUserPolicy();
            toPasswordChangeIpPolicy();
            toLogoutUserPolicy();
            toLogoutIpPolicy();
            toLogoutAllUserPolicy();
            toLogoutAllIpPolicy();
            toRecipeSmartSearchIpPolicy();
            toRecipeWriteUserPolicy();
            toRecipeWriteIpPolicy();
            toMediaUploadUserPolicy();
            toMediaUploadIpPolicy();
            toImportPreviewUserPolicy();
            toImportPreviewIpPolicy();
            toImportConfirmUserPolicy();
            toImportConfirmIpPolicy();
            toProfileWriteUserPolicy();
            toProfileWriteIpPolicy();
            toInteractionWriteUserPolicy();
            toInteractionWriteIpPolicy();
            toCommunityWriteUserPolicy();
            toCommunityWriteIpPolicy();
            toReportCreateUserPolicy();
            toReportCreateIpPolicy();
            toPlannerWriteUserPolicy();
            toPlannerWriteIpPolicy();
        }
    }

    public static class PolicySpec {

        private int policyVersion = 1;
        private double capacity = 10.0;
        private double refillRatePerSecond = 1.0;
        private double cost = 1.0;
        private long ttlSeconds = 900L;
        private long cooldownSeconds = 0L;

        public PolicySpec() {
        }

        public PolicySpec(
                int policyVersion,
                double capacity,
                double refillRatePerSecond,
                double cost,
                long ttlSeconds,
                long cooldownSeconds
        ) {
            this.policyVersion = policyVersion;
            this.capacity = capacity;
            this.refillRatePerSecond = refillRatePerSecond;
            this.cost = cost;
            this.ttlSeconds = ttlSeconds;
            this.cooldownSeconds = cooldownSeconds;
        }

        public int getPolicyVersion() { return policyVersion; }
        public void setPolicyVersion(int policyVersion) { this.policyVersion = policyVersion; }
        public double getCapacity() { return capacity; }
        public void setCapacity(double capacity) { this.capacity = capacity; }
        public double getRefillRatePerSecond() { return refillRatePerSecond; }
        public void setRefillRatePerSecond(double refillRatePerSecond) { this.refillRatePerSecond = refillRatePerSecond; }
        public double getCost() { return cost; }
        public void setCost(double cost) { this.cost = cost; }
        public long getTtlSeconds() { return ttlSeconds; }
        public void setTtlSeconds(long ttlSeconds) { this.ttlSeconds = ttlSeconds; }
        public long getCooldownSeconds() { return cooldownSeconds; }
        public void setCooldownSeconds(long cooldownSeconds) { this.cooldownSeconds = cooldownSeconds; }

        public RateLimitPolicy toPolicy(String policyName, RateLimitOperation operation) {
            return RateLimitPolicy.of(
                    policyName,
                    policyVersion,
                    operation,
                    capacity,
                    refillRatePerSecond,
                    cost,
                    Duration.ofSeconds(ttlSeconds),
                    Duration.ofSeconds(cooldownSeconds)
            );
        }
    }

    /**
     * Externalized configuration for bounded distributed rate-limit bucket cleanup (WP04-E2.4).
     */
    public static class CleanupProperties {

        public static final long DEFAULT_ADVISORY_LOCK_KEY = 7_462_819_042_200_001L;

        private boolean enabled = true;
        private long intervalMs = 60_000L;
        private long initialDelayMs = 60_000L;
        private int batchSize = 500;
        private int maxBatchesPerRun = 1;
        private long lockTimeoutMs = 1_000L;
        private long lockKey = DEFAULT_ADVISORY_LOCK_KEY;
        private long failureLogCooldownSeconds = 300L;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public long getIntervalMs() { return intervalMs; }
        public void setIntervalMs(long intervalMs) { this.intervalMs = intervalMs; }
        public long getInitialDelayMs() { return initialDelayMs; }
        public void setInitialDelayMs(long initialDelayMs) { this.initialDelayMs = initialDelayMs; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
        public int getMaxBatchesPerRun() { return maxBatchesPerRun; }
        public void setMaxBatchesPerRun(int maxBatchesPerRun) { this.maxBatchesPerRun = maxBatchesPerRun; }
        public long getLockTimeoutMs() { return lockTimeoutMs; }
        public void setLockTimeoutMs(long lockTimeoutMs) { this.lockTimeoutMs = lockTimeoutMs; }
        public long getLockKey() { return lockKey; }
        public void setLockKey(long lockKey) { this.lockKey = lockKey; }
        public long getFailureLogCooldownSeconds() { return failureLogCooldownSeconds; }
        public void setFailureLogCooldownSeconds(long failureLogCooldownSeconds) { this.failureLogCooldownSeconds = failureLogCooldownSeconds; }

        public void validate() {
            if (intervalMs < 1_000L || intervalMs > 86_400_000L) {
                throw new IllegalArgumentException("cleanup.intervalMs must be between 1000 and 86400000");
            }
            if (initialDelayMs < 0L || initialDelayMs > 86_400_000L) {
                throw new IllegalArgumentException("cleanup.initialDelayMs must be between 0 and 86400000");
            }
            if (batchSize < 1 || batchSize > 10_000) {
                throw new IllegalArgumentException("cleanup.batchSize must be between 1 and 10000");
            }
            if (maxBatchesPerRun < 1 || maxBatchesPerRun > 100) {
                throw new IllegalArgumentException("cleanup.maxBatchesPerRun must be between 1 and 100");
            }
            if (lockTimeoutMs < 100L || lockTimeoutMs > 60_000L) {
                throw new IllegalArgumentException("cleanup.lockTimeoutMs must be between 100 and 60000");
            }
            if (lockKey == 0L) {
                throw new IllegalArgumentException("cleanup.lockKey must not be 0");
            }
            if (failureLogCooldownSeconds < 0L || failureLogCooldownSeconds > 86_400L) {
                throw new IllegalArgumentException("cleanup.failureLogCooldownSeconds must be between 0 and 86400");
            }
        }
    }

    /**
     * Externalized abuse-signal alert suppression settings shared across instances via PostgreSQL (WP04-E2.4).
     */
    public static class AbuseSignalProperties {

        private long alertSuppressionSeconds = 300L;

        public long getAlertSuppressionSeconds() { return alertSuppressionSeconds; }
        public void setAlertSuppressionSeconds(long alertSuppressionSeconds) { this.alertSuppressionSeconds = alertSuppressionSeconds; }

        public void validate() {
            if (alertSuppressionSeconds < 0L || alertSuppressionSeconds > 86_400L) {
                throw new IllegalArgumentException("abuseSignal.alertSuppressionSeconds must be between 0 and 86400");
            }
        }
    }
}
