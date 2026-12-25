package com.cookly.auth.bootstrap;

/**
 * Performs one-time environment-gated bootstrap of the first system ADMIN account.
 */
public interface AdminBootstrapService {

    AdminBootstrapResult bootstrapIfEnabled();
}
