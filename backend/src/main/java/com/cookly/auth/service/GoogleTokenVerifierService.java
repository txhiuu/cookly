package com.cookly.auth.service;

/**
 * Cryptographically verifies Google ID Tokens on the Backend before any account linking or login.
 */
public interface GoogleTokenVerifierService {

    VerifiedGoogleUser verify(String rawIdToken);
}
