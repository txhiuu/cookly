package com.cookly.auth.entity;

/**
 * Authentication identity provider matching PostgreSQL `user_auth_identities.provider`.
 */
public enum AuthProvider {
    LOCAL,
    GOOGLE
}
