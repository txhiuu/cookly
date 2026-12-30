package com.cookly.user.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL transaction-scoped advisory lock executor serializing Admin role/status transitions
 * that could leave the platform with zero active Admin accounts.
 */
@Component
public class PostgresAdminProtectionLockExecutor implements AdminProtectionLockExecutor {

    private static final long ADMIN_MUTATION_LOCK_KEY = 7_462_819_042_200_001L;

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public void acquireAdminMutationLock() {
        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(:lockKey)")
                .setParameter("lockKey", ADMIN_MUTATION_LOCK_KEY)
                .getSingleResult();
    }
}
