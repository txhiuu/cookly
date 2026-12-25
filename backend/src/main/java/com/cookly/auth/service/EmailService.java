package com.cookly.auth.service;

/**
 * Outbound transactional email delivery abstraction.
 * Must never fake delivery or leak tokens/credentials into logs.
 */
public interface EmailService {

    boolean isMailEnabled();

    void sendEmailVerification(String recipientEmail, String fullName, String rawVerificationToken);

    void sendPasswordReset(String recipientEmail, String fullName, String rawResetToken);
}
