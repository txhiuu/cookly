package com.cookly.media.service;

import java.util.Optional;
import java.util.UUID;

/**
 * Port resolved outside the {@code media} module so {@code media} remains decoupled
 * from {@code user} persistence and domain entities when authorizing internal uploads.
 */
public interface MediaActorAuthorizationPort {

    /**
     * Resolves current account active state and administrative privileges for an internal upload caller.
     */
    Optional<MediaActorAuthority> findActorAuthority(UUID actorId);

    /**
     * Immutable actor authorization snapshot used exclusively by trusted internal upload paths.
     */
    record MediaActorAuthority(UUID actorId, boolean active, boolean admin) {
    }
}
