package com.cookly.auth.security;

import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CooklyUserDetailsServiceTest {

    @Mock
    private UserRepository userRepository;

    private CooklyUserDetailsService userDetailsService;

    @BeforeEach
    void setUp() {
        userDetailsService = new CooklyUserDetailsService(userRepository);
    }

    @Test
    void shouldLoadUserByEmailCaseInsensitivelyWithUserRoleAndHidePasswordHashFromToStringAndJson() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = buildUser(userId, "chef@cookly.vn", "$2a$10$secretHashValueNeverLeak", UserStatus.ACTIVE, RoleName.USER);

        when(userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull("chef@cookly.vn"))
                .thenReturn(Optional.of(user));

        UserDetails loaded = userDetailsService.loadUserByUsername("  Chef@COOKLY.vn ");

        assertThat(loaded).isInstanceOf(CooklyUserPrincipal.class);
        CooklyUserPrincipal principal = (CooklyUserPrincipal) loaded;
        assertThat(principal.getId()).isEqualTo(userId);
        assertThat(principal.getUsername()).isEqualTo("chef@cookly.vn");
        assertThat(principal.getPassword()).isEqualTo("$2a$10$secretHashValueNeverLeak");
        assertThat(principal.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
        assertThat(principal.isEnabled()).isTrue();
        assertThat(principal.isAccountNonLocked()).isTrue();
        assertThat(principal.toString()).doesNotContain("secretHashValueNeverLeak");

        // Even if accidentally passed to Jackson, passwordHash must never serialize
        String json = new ObjectMapper().writeValueAsString(principal);
        assertThat(json).doesNotContain("secretHashValueNeverLeak").doesNotContain("password");

        verify(userRepository).findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull("chef@cookly.vn");
    }

    @Test
    void shouldLoadUserByUuidAndMapAdminAuthoritiesAndReflectRoleChangesOnReload() {
        UUID userId = UUID.randomUUID();
        User standardUser = buildUser(userId, "chef@cookly.vn", "hash", UserStatus.ACTIVE, RoleName.USER);
        User promotedAdmin = buildUser(userId, "chef@cookly.vn", "hash", UserStatus.ACTIVE, RoleName.USER, RoleName.ADMIN);

        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(userId))
                .thenReturn(Optional.of(standardUser))
                .thenReturn(Optional.of(promotedAdmin));

        CooklyUserPrincipal firstLoad = userDetailsService.loadActiveUserById(userId);
        assertThat(firstLoad.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");

        CooklyUserPrincipal reloaded = userDetailsService.loadActiveUserById(userId);
        assertThat(reloaded.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    void shouldThrowUsernameNotFoundForMissingNullOrSoftDeletedUsers() {
        UUID missingId = UUID.randomUUID();
        when(userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull("missing@cookly.vn"))
                .thenReturn(Optional.empty());
        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(missingId))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("missing@cookly.vn"))
                .isInstanceOf(UsernameNotFoundException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain("missing@cookly.vn"));
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("   "))
                .isInstanceOf(UsernameNotFoundException.class);
        assertThatThrownBy(() -> userDetailsService.loadActiveUserById(missingId))
                .isInstanceOf(UsernameNotFoundException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(missingId.toString()));
        assertThatThrownBy(() -> userDetailsService.loadActiveUserById(null))
                .isInstanceOf(UsernameNotFoundException.class);

        // Defense-in-depth if a soft-deleted entity is ever returned
        UUID softDeletedId = UUID.randomUUID();
        User softDeleted = buildUser(softDeletedId, "deleted@cookly.vn", "hash", UserStatus.DISABLED, RoleName.USER);
        softDeleted.softDelete();
        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(softDeletedId))
                .thenReturn(Optional.of(softDeleted));

        assertThatThrownBy(() -> userDetailsService.loadActiveUserById(softDeletedId))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void shouldRejectLockedAndDisabledUsersForJwtValidationAndExposeStatusFlagsForLogin() {
        UUID lockedId = UUID.randomUUID();
        User lockedUser = buildUser(lockedId, "locked@cookly.vn", "hash", UserStatus.LOCKED, RoleName.USER);
        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(lockedId))
                .thenReturn(Optional.of(lockedUser));
        when(userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull("locked@cookly.vn"))
                .thenReturn(Optional.of(lockedUser));

        UserDetails lockedLoginPrincipal = userDetailsService.loadUserByUsername("locked@cookly.vn");
        assertThat(lockedLoginPrincipal.isAccountNonLocked()).isFalse();
        assertThat(lockedLoginPrincipal.isEnabled()).isFalse();

        assertThatThrownBy(() -> userDetailsService.loadActiveUserById(lockedId))
                .isInstanceOf(LockedException.class);

        UUID disabledId = UUID.randomUUID();
        User disabledUser = buildUser(disabledId, "disabled@cookly.vn", "hash", UserStatus.DISABLED, RoleName.USER);
        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(disabledId))
                .thenReturn(Optional.of(disabledUser));
        when(userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull("disabled@cookly.vn"))
                .thenReturn(Optional.of(disabledUser));

        UserDetails disabledLoginPrincipal = userDetailsService.loadUserByUsername("disabled@cookly.vn");
        assertThat(disabledLoginPrincipal.isAccountNonLocked()).isTrue();
        assertThat(disabledLoginPrincipal.isEnabled()).isFalse();

        assertThatThrownBy(() -> userDetailsService.loadActiveUserById(disabledId))
                .isInstanceOf(DisabledException.class);
    }

    private static User buildUser(
            UUID id,
            String email,
            String passwordHash,
            UserStatus status,
            RoleName... roles
    ) {
        User user = new User(email, null, passwordHash, "Cookly Chef");
        ReflectionTestUtils.setField(user, "id", id);
        user.setStatus(status);
        for (RoleName roleName : roles) {
            Role role = new Role(roleName, roleName.name());
            ReflectionTestUtils.setField(role, "id", UUID.randomUUID());
            user.assignRole(role);
        }
        return user;
    }
}
