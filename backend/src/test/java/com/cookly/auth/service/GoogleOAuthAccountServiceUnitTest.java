package com.cookly.auth.service;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GoogleOAuthAccountServiceUnitTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private UserAuthIdentityRepository userAuthIdentityRepository;

    private Clock fixedClock;
    private GoogleOAuthAccountServiceImpl accountService;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-12-25T05:00:00Z"), ZoneOffset.UTC);
        accountService = new GoogleOAuthAccountServiceImpl(
                userRepository,
                roleRepository,
                userAuthIdentityRepository,
                fixedClock
        );

        lenient().when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) {
                ReflectionTestUtils.setField(u, "id", UUID.randomUUID());
            }
            return u;
        });
        lenient().when(userAuthIdentityRepository.saveAndFlush(any(UserAuthIdentity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void shouldCreatePasswordlessVerifiedUserWithUserRoleWhenGoogleSubAndEmailAreNew() {
        Role userRole = new Role(RoleName.USER, "Standard user");
        when(userAuthIdentityRepository.findWithUserByProviderAndProviderUserId(AuthProvider.GOOGLE, "sub-new"))
                .thenReturn(Optional.empty());
        when(userRepository.findWithRolesByEmailIgnoreCase("fresh.google@cookly.vn"))
                .thenReturn(Optional.empty());
        when(roleRepository.findByName(RoleName.USER)).thenReturn(Optional.of(userRole));

        UUID userId = accountService.resolveOrLinkGoogleUser(
                new VerifiedGoogleUser("sub-new", "fresh.google@cookly.vn", true, "Fresh Google", "https://example.com/pic.jpg")
        );

        assertThat(userId).isNotNull();

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(userCaptor.capture());
        User created = userCaptor.getValue();
        assertThat(created.getEmail()).isEqualTo("fresh.google@cookly.vn");
        assertThat(created.getPasswordHash()).isNull();
        assertThat(created.getUsername()).isNull();
        assertThat(created.isEmailVerified()).isTrue();
        assertThat(created.getEmailVerifiedAt()).isEqualTo(fixedClock.instant());
        assertThat(created.getLastLoginAt()).isEqualTo(fixedClock.instant());
        assertThat(created.getAvatarUrl()).isEqualTo("https://example.com/pic.jpg");
        assertThat(created.getUserRoles()).hasSize(1);

        ArgumentCaptor<UserAuthIdentity> identityCaptor = ArgumentCaptor.forClass(UserAuthIdentity.class);
        verify(userAuthIdentityRepository).saveAndFlush(identityCaptor.capture());
        UserAuthIdentity savedIdentity = identityCaptor.getValue();
        assertThat(savedIdentity.getProvider()).isEqualTo(AuthProvider.GOOGLE);
        assertThat(savedIdentity.getProviderUserId()).isEqualTo("sub-new");
        assertThat(savedIdentity.getProviderEmail()).isEqualTo("fresh.google@cookly.vn");
    }

    @Test
    void shouldRejectPreAccountHijackingOnUnverifiedLocalAccountAndRejectMismatchGoogleSub() {
        User unverifiedLocal = new User("victim@cookly.vn", null, "bcrypt", "Victim User");
        UUID victimId = UUID.randomUUID();
        ReflectionTestUtils.setField(unverifiedLocal, "id", victimId);

        when(userAuthIdentityRepository.findWithUserByProviderAndProviderUserId(AuthProvider.GOOGLE, "attacker-sub"))
                .thenReturn(Optional.empty());
        when(userRepository.findWithRolesByEmailIgnoreCase("victim@cookly.vn"))
                .thenReturn(Optional.of(unverifiedLocal));

        assertThatThrownBy(() -> accountService.resolveOrLinkGoogleUser(
                new VerifiedGoogleUser("attacker-sub", "victim@cookly.vn", true, "Attacker", null)
        )).isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "ACCOUNT_LINK_REQUIRES_VERIFICATION");
        verify(userAuthIdentityRepository, never()).saveAndFlush(any());

        User verifiedExisting = new User("existing@cookly.vn", null, "bcrypt", "Existing");
        UUID existingId = UUID.randomUUID();
        ReflectionTestUtils.setField(verifiedExisting, "id", existingId);
        verifiedExisting.markEmailVerified(fixedClock.instant());
        when(userAuthIdentityRepository.findWithUserByProviderAndProviderUserId(AuthProvider.GOOGLE, "different-sub"))
                .thenReturn(Optional.empty());
        when(userRepository.findWithRolesByEmailIgnoreCase("existing@cookly.vn"))
                .thenReturn(Optional.of(verifiedExisting));
        when(userAuthIdentityRepository.existsByUserIdAndProvider(existingId, AuthProvider.GOOGLE)).thenReturn(true);

        assertThatThrownBy(() -> accountService.resolveOrLinkGoogleUser(
                new VerifiedGoogleUser("different-sub", "existing@cookly.vn", true, "Other", null)
        )).isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "GOOGLE_ACCOUNT_MISMATCH");
    }

    @Test
    void shouldRejectLockedDisabledAndSoftDeletedLinkedOrEmailMatchedUsers() {
        UUID lockedId = UUID.randomUUID();
        User lockedUser = new User("locked@cookly.vn", null, null, "Locked");
        ReflectionTestUtils.setField(lockedUser, "id", lockedId);
        lockedUser.setStatus(UserStatus.LOCKED);
        UserAuthIdentity lockedIdentity = new UserAuthIdentity(
                lockedUser, AuthProvider.GOOGLE, "sub-locked", "locked@cookly.vn", null
        );
        when(userAuthIdentityRepository.findWithUserByProviderAndProviderUserId(AuthProvider.GOOGLE, "sub-locked"))
                .thenReturn(Optional.of(lockedIdentity));

        assertThatThrownBy(() -> accountService.resolveOrLinkGoogleUser(
                new VerifiedGoogleUser("sub-locked", "locked@cookly.vn", true, "Locked", null)
        )).isInstanceOf(ForbiddenException.class)
                .hasFieldOrPropertyWithValue("errorCode", "ACCOUNT_LOCKED");

        User disabledUser = new User("disabled@cookly.vn", null, null, "Disabled");
        disabledUser.setStatus(UserStatus.DISABLED);
        disabledUser.markEmailVerified(fixedClock.instant());
        when(userAuthIdentityRepository.findWithUserByProviderAndProviderUserId(AuthProvider.GOOGLE, "sub-disabled"))
                .thenReturn(Optional.empty());
        when(userRepository.findWithRolesByEmailIgnoreCase("disabled@cookly.vn"))
                .thenReturn(Optional.of(disabledUser));

        assertThatThrownBy(() -> accountService.resolveOrLinkGoogleUser(
                new VerifiedGoogleUser("sub-disabled", "disabled@cookly.vn", true, "Disabled", null)
        )).isInstanceOf(ForbiddenException.class)
                .hasFieldOrPropertyWithValue("errorCode", "ACCOUNT_DISABLED");

        User softDeleted = new User("deleted@cookly.vn", null, null, "Deleted");
        softDeleted.softDelete();
        when(userAuthIdentityRepository.findWithUserByProviderAndProviderUserId(AuthProvider.GOOGLE, "sub-deleted"))
                .thenReturn(Optional.empty());
        when(userRepository.findWithRolesByEmailIgnoreCase("deleted@cookly.vn"))
                .thenReturn(Optional.of(softDeleted));

        assertThatThrownBy(() -> accountService.resolveOrLinkGoogleUser(
                new VerifiedGoogleUser("sub-deleted", "deleted@cookly.vn", true, "Deleted", null)
        )).isInstanceOf(UnauthorizedException.class)
                .hasFieldOrPropertyWithValue("errorCode", "ACCOUNT_UNAVAILABLE");
    }
}
