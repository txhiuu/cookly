package com.cookly.auth.bootstrap;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;

/**
 * Uses a PostgreSQL transaction-scoped advisory lock ({@code pg_advisory_xact_lock}) so concurrent
 * application instances starting simultaneously serialize safely without holding locks after commit/rollback.
 */
@Component
public class PostgresBootstrapLockExecutor implements BootstrapLockExecutor {

    static final long FIRST_ADMIN_BOOTSTRAP_LOCK_KEY = 7_462_819_042_100_001L;

    private final EntityManager entityManager;

    public PostgresBootstrapLockExecutor(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void acquireAdminBootstrapLock() {
        Session session = entityManager.unwrap(Session.class);
        session.doWork(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                statement.setLong(1, FIRST_ADMIN_BOOTSTRAP_LOCK_KEY);
                statement.execute();
            }
        });
    }
}
