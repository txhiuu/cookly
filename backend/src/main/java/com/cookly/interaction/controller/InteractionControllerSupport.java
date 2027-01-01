package com.cookly.interaction.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.UnauthorizedException;

import java.util.UUID;

final class InteractionControllerSupport {

    private InteractionControllerSupport() {
    }

    static UUID requirePrincipalId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }

    static UUID optionalPrincipalId(CooklyUserPrincipal principal) {
        return principal != null ? principal.getId() : null;
    }
}
