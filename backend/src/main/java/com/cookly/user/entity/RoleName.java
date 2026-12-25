package com.cookly.user.entity;

/**
 * Persisted RBAC roles stored in PostgreSQL `roles` table.
 * GUEST represents an unauthenticated request state and is not stored in the database.
 */
public enum RoleName {
    USER,
    ADMIN
}
