package com.cookly.user.entity;

/**
 * Account lifecycle statuses synchronized with V1 CHECK constraint on `users.status`.
 */
public enum UserStatus {
    ACTIVE,
    LOCKED,
    DISABLED
}
