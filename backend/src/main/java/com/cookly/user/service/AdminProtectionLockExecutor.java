package com.cookly.user.service;

/**
 * Transaction-scoped mutual exclusion lock for safety-critical Admin governance mutations
 * such as preventing concurrent revocation or disabling of the last active Admin.
 */
public interface AdminProtectionLockExecutor {

    void acquireAdminMutationLock();
}
