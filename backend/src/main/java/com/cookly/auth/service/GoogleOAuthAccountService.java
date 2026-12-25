package com.cookly.auth.service;

import java.util.UUID;

/**
 * Resolves or safely links a verified Google account to a persistent Cookly {@code User}
 * inside an isolated database transaction so concurrent uniqueness races recover cleanly.
 */
public interface GoogleOAuthAccountService {

    UUID resolveOrLinkGoogleUser(VerifiedGoogleUser verifiedGoogleUser);
}
