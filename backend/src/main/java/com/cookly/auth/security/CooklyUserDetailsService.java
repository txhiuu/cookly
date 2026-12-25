package com.cookly.auth.security;

import com.cookly.common.util.NormalizationUtils;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Loads Cookly security principals and authoritative RBAC roles directly from PostgreSQL.
 * JWT role claims are never consulted as an authority source.
 */
@Service
@Transactional(readOnly = true)
public class CooklyUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public CooklyUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Loads a non-deleted principal by normalized case-insensitive email along with roles in one query.
     * Intended for credential-based authentication providers (WP04-B).
     */
    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        String normalizedEmail = NormalizationUtils.normalizeEmail(email);
        if (normalizedEmail == null) {
            throw new UsernameNotFoundException("User account could not be found");
        }

        User user = userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull(normalizedEmail)
                .orElseThrow(() -> new UsernameNotFoundException("User account could not be found"));

        return CooklyUserPrincipal.from(user);
    }

    /**
     * Loads a non-deleted principal by UUID with fresh PostgreSQL roles (single EntityGraph fetch).
     */
    public CooklyUserPrincipal loadUserById(UUID userId) throws UsernameNotFoundException {
        if (userId == null) {
            throw new UsernameNotFoundException("User account could not be found");
        }

        User user = userRepository.findWithRolesByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new UsernameNotFoundException("User account could not be found"));

        return CooklyUserPrincipal.from(user);
    }

    /**
     * Loads a non-deleted, ACTIVE principal by UUID for JWT request authentication.
     * Rejects LOCKED, DISABLED, missing, or soft-deleted users regardless of JWT expiration.
     */
    public CooklyUserPrincipal loadActiveUserById(UUID userId) {
        CooklyUserPrincipal principal = loadUserById(userId);
        assertPrincipalActive(principal);
        return principal;
    }

    private static void assertPrincipalActive(CooklyUserPrincipal principal) {
        if (principal.isDeleted()) {
            throw new UsernameNotFoundException("User account could not be found");
        }
        if (principal.isActiveAccount()) {
            return;
        }
        if (principal.getStatus() == UserStatus.LOCKED) {
            throw new LockedException("User account is locked");
        }
        throw new DisabledException("User account is disabled");
    }
}
