package com.cookly.auth.bootstrap;

/**
 * Coordinates cross-instance exclusive locking around the first ADMIN bootstrap transaction.
 */
@FunctionalInterface
public interface BootstrapLockExecutor {

    void acquireAdminBootstrapLock();
}
