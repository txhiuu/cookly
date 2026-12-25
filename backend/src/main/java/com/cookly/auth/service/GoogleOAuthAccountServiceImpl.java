package com.cookly.auth.service;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Transactional Google OAuth account lookup, safe account linking, and registration.
 * Uses {@link Propagation#REQUIRES_NEW} so unique-constraint races on concurrent first logins
 * roll back cleanly and allow an immediate deterministic retry against committed rows.
 */
@Service
public class GoogleOAuthAccountServiceImpl implements GoogleOAuthAccountService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserAuthIdentityRepository userAuthIdentityRepository;
    private final Clock clock;

    public GoogleOAuthAccountServiceImpl(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserAuthIdentityRepository userAuthIdentityRepository,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userAuthIdentityRepository = userAuthIdentityRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID resolveOrLinkGoogleUser(VerifiedGoogleUser verified) {
        Objects.requireNonNull(verified, "verified Google user must not be null");
        if (!verified.emailVerified()) {
            throw new UnauthorizedException("INVALID_GOOGLE_TOKEN", "Google account email must be verified");
        }

        Instant now = clock.instant();

        // 1. Existing GOOGLE subject link always resolves to its exact linked Cookly user.
        Optional<UserAuthIdentity> existingIdentity = userAuthIdentityRepository
                .findWithUserByProviderAndProviderUserId(AuthProvider.GOOGLE, verified.sub());
        if (existingIdentity.isPresent()) {
            UserAuthIdentity identity = existingIdentity.get();
            User linkedUser = identity.getUser();
            assertUserLoginAllowed(linkedUser);

            identity.markUsed(now, verified.email());
            linkedUser.setLastLoginAt(now);
            userAuthIdentityRepository.saveAndFlush(identity);
            userRepository.saveAndFlush(linkedUser);
            return linkedUser.getId();
        }

        // 2. Otherwise inspect normalized email across all users (including soft-deleted rows).
        Optional<User> existingUserOpt = userRepository.findWithRolesByEmailIgnoreCase(verified.email());
        if (existingUserOpt.isPresent()) {
            return linkVerifiedExistingUser(existingUserOpt.get(), verified, now);
        }

        // 3. Brand-new Google user: passwordHash remains null and default USER role is loaded from DB.
        return createGoogleUser(verified, now);
    }

    private UUID linkVerifiedExistingUser(User existingUser, VerifiedGoogleUser verified, Instant now) {
        assertUserLoginAllowed(existingUser);

        // Pre-Account Hijacking defense: never auto-link to an unverified LOCAL account.
        if (!existingUser.isEmailVerified()) {
            throw new ConflictException(
                    "ACCOUNT_LINK_REQUIRES_VERIFICATION",
                    "Existing account requires email verification before linking Google login"
            );
        }

        if (userAuthIdentityRepository.existsByUserIdAndProvider(existingUser.getId(), AuthProvider.GOOGLE)) {
            throw new ConflictException(
                    "GOOGLE_ACCOUNT_MISMATCH",
                    "A different Google account is already linked to this user"
            );
        }

        UserAuthIdentity googleIdentity = new UserAuthIdentity(
                existingUser,
                AuthProvider.GOOGLE,
                verified.sub(),
                verified.email(),
                now
        );
        userAuthIdentityRepository.saveAndFlush(googleIdentity);

        existingUser.setLastLoginAt(now);
        userRepository.saveAndFlush(existingUser);
        return existingUser.getId();
    }

    private UUID createGoogleUser(VerifiedGoogleUser verified, Instant now) {
        Role defaultUserRole = roleRepository.findByName(RoleName.USER)
                .orElseThrow(() -> new ResourceNotFoundException("System role USER is not configured"));

        User user = new User(verified.email(), null, null, verified.fullName());
        user.markEmailVerified(now);
        if (verified.avatarUrl() != null) {
            user.setAvatarUrl(verified.avatarUrl());
        }
        user.setLastLoginAt(now);
        user.assignRole(defaultUserRole);
        User savedUser = userRepository.saveAndFlush(user);

        UserAuthIdentity googleIdentity = new UserAuthIdentity(
                savedUser,
                AuthProvider.GOOGLE,
                verified.sub(),
                verified.email(),
                now
        );
        userAuthIdentityRepository.saveAndFlush(googleIdentity);
        return savedUser.getId();
    }

    private static void assertUserLoginAllowed(User user) {
        if (user == null || user.isDeleted()) {
            throw new UnauthorizedException("ACCOUNT_UNAVAILABLE", "User account is no longer active");
        }
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new ForbiddenException("ACCOUNT_LOCKED", "User account is locked");
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is disabled");
        }
    }
}
