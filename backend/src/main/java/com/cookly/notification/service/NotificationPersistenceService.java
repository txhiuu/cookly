package com.cookly.notification.service;

import com.cookly.common.event.CooklyNotificationEvent;

/**
 * Synchronous same-transaction notification writer triggered by domain events.
 */
public interface NotificationPersistenceService {

    /**
     * Persists a notification strictly within the caller's active database transaction
     * ({@code Propagation.MANDATORY}), suppressing self-triggered events and ignoring duplicate
     * {@code (userId, dedupKey)} keys cleanly.
     */
    void onNotificationEvent(CooklyNotificationEvent event);
}
