package com.cookly.auth.security;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Externalized lifetime and cooldown settings for one-time verification and reset tokens.
 */
@Validated
@ConfigurationProperties(prefix = "app.security.verification")
public class AuthVerificationProperties {

    @Positive(message = "app.security.verification.email-expiration-seconds must be positive")
    private long emailExpirationSeconds = 86400L;

    @Positive(message = "app.security.verification.password-reset-expiration-seconds must be positive")
    private long passwordResetExpirationSeconds = 900L;

    @PositiveOrZero(message = "app.security.verification.resend-cooldown-seconds must be zero or positive")
    private long resendCooldownSeconds = 60L;

    public long getEmailExpirationSeconds() {
        return emailExpirationSeconds;
    }

    public void setEmailExpirationSeconds(long emailExpirationSeconds) {
        this.emailExpirationSeconds = emailExpirationSeconds;
    }

    public long getPasswordResetExpirationSeconds() {
        return passwordResetExpirationSeconds;
    }

    public void setPasswordResetExpirationSeconds(long passwordResetExpirationSeconds) {
        this.passwordResetExpirationSeconds = passwordResetExpirationSeconds;
    }

    public long getResendCooldownSeconds() {
        return resendCooldownSeconds;
    }

    public void setResendCooldownSeconds(long resendCooldownSeconds) {
        this.resendCooldownSeconds = resendCooldownSeconds;
    }
}
