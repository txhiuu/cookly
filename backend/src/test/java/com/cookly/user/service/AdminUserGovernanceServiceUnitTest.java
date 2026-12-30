package com.cookly.user.service;

import com.cookly.admin.service.AdminUserServiceImpl;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.service.RefreshTokenService;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.repository.UserRoleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminUserGovernanceServiceUnitTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private UserRoleRepository userRoleRepository;
    @Mock
    private AdminProtectionLockExecutor lockExecutor;
    @Mock
    private RefreshTokenService refreshTokenService;

    private UserServiceImpl userService;
    private AdminUserServiceImpl adminUserService;

    @BeforeEach
    void setUp() {
        UserMapper userMapper = new UserMapper();
        userService = new UserServiceImpl(
                userRepository,
                roleRepository,
                userMapper,
                passwordEncoder,
                userRoleRepository,
                lockExecutor
        );
        adminUserService = new AdminUserServiceImpl(userService, refreshTokenService);
    }

    @Test
    void shouldRejectSelfLockSelfDisableAndLastActiveAdminAndRevokeTokensOnLock() {
        UUID adminId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User adminUser = userWithId(adminId, "admin@cookly.vn", UserStatus.ACTIVE);
        User targetUser = userWithId(targetId, "member@cookly.vn", UserStatus.ACTIVE);

        when(userRepository.findByIdAndDeletedAtIsNullForUpdate(adminId)).thenReturn(Optional.of(adminUser));
        assertThatThrownBy(() -> adminUserService.updateUserStatus(adminId, UserStatus.LOCKED, 0L, adminId))
                .isInstanceOf(UnprocessableEntityException.class)
                .extracting(ex -> ((UnprocessableEntityException) ex).getErrorCode())
                .isEqualTo("SELF_ADMIN_ACTION_NOT_ALLOWED");
        verify(lockExecutor).acquireAdminMutationLock();
        verifyNoInteractions(refreshTokenService);

        UUID otherAdminId = UUID.randomUUID();
        User otherAdmin = userWithId(otherAdminId, "only.admin@cookly.vn", UserStatus.ACTIVE);
        when(userRepository.findByIdAndDeletedAtIsNullForUpdate(otherAdminId)).thenReturn(Optional.of(otherAdmin));
        when(userRoleRepository.findRoleNamesByUserId(otherAdminId)).thenReturn(Set.of(RoleName.ADMIN, RoleName.USER));
        when(userRoleRepository.countActiveNonDeletedUsersByRoleName(RoleName.ADMIN)).thenReturn(1L);

        assertThatThrownBy(() -> adminUserService.updateUserStatus(otherAdminId, UserStatus.DISABLED, 0L, adminId))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("LAST_ACTIVE_ADMIN_REQUIRED");
        verifyNoInteractions(refreshTokenService);

        when(userRepository.findByIdAndDeletedAtIsNullForUpdate(targetId)).thenReturn(Optional.of(targetUser));
        when(userRoleRepository.findRoleNamesByUserId(targetId)).thenReturn(Set.of(RoleName.USER));
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        // No-op status update (ACTIVE -> ACTIVE) keeps adminVersion and authVersion unchanged
        UserResponse noOpStatus = adminUserService.updateUserStatus(targetId, UserStatus.ACTIVE, 0L, adminId);
        assertThat(noOpStatus.adminVersion()).isZero();
        assertThat(targetUser.getAuthVersion()).isZero();
        verify(refreshTokenService, never()).revokeAllUserTokens(any(), any());

        UserResponse locked = adminUserService.updateUserStatus(targetId, UserStatus.LOCKED, 0L, adminId);
        assertThat(locked.status()).isEqualTo(UserStatus.LOCKED);
        assertThat(locked.adminVersion()).isEqualTo(1L);
        assertThat(targetUser.getAuthVersion()).isEqualTo(1L);
        assertThat(targetUser.getAdminVersion()).isEqualTo(1L);
        verify(refreshTokenService).revokeAllUserTokens(targetId, RefreshToken.REASON_ADMIN_STATUS_CHANGE);
    }

    @Test
    void shouldProtectSelfAndLastAdminOnRoleReplacementAndSkipNoOpTokenRevocation() {
        UUID adminId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User adminUser = userWithId(adminId, "admin@cookly.vn", UserStatus.ACTIVE);
        User targetUser = userWithId(targetId, "member@cookly.vn", UserStatus.ACTIVE);

        assertThatThrownBy(() -> adminUserService.replaceUserRoles(targetId, Set.of(), 0L, adminId))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> adminUserService.replaceUserRoles(targetId, Set.of(RoleName.USER), null, adminId))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("ADMIN_VERSION_INVALID");
        assertThatThrownBy(() -> adminUserService.updateUserStatus(targetId, UserStatus.LOCKED, -1L, adminId))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("ADMIN_VERSION_INVALID");

        UUID missingId = UUID.randomUUID();
        when(userRepository.findByIdAndDeletedAtIsNullForUpdate(missingId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> adminUserService.replaceUserRoles(missingId, Set.of(RoleName.USER), 0L, adminId))
                .isInstanceOf(ResourceNotFoundException.class);

        when(userRepository.findByIdAndDeletedAtIsNullForUpdate(adminId)).thenReturn(Optional.of(adminUser));
        assertThatThrownBy(() -> adminUserService.replaceUserRoles(adminId, Set.of(RoleName.USER), 0L, adminId))
                .isInstanceOf(UnprocessableEntityException.class)
                .extracting(ex -> ((UnprocessableEntityException) ex).getErrorCode())
                .isEqualTo("SELF_ADMIN_ACTION_NOT_ALLOWED");

        // Idempotent role replacement should neither bump authVersion/adminVersion nor revoke refresh tokens
        when(userRepository.findByIdAndDeletedAtIsNullForUpdate(targetId)).thenReturn(Optional.of(targetUser));
        when(userRoleRepository.findRoleNamesByUserId(targetId)).thenReturn(Set.of(RoleName.USER));
        UserResponse unchanged = adminUserService.replaceUserRoles(targetId, Set.of(RoleName.USER), 0L, adminId);
        assertThat(unchanged.roles()).containsExactly(RoleName.USER);
        assertThat(unchanged.adminVersion()).isZero();
        assertThat(targetUser.getAuthVersion()).isZero();
        verify(refreshTokenService, never()).revokeAllUserTokens(any(), any());

        // Role elevation bumps authVersion & adminVersion once and revokes tokens with ADMIN_ROLE_CHANGE
        Role adminRole = mock(Role.class);
        when(roleRepository.findByName(RoleName.ADMIN)).thenReturn(Optional.of(adminRole));
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponse promoted = adminUserService.replaceUserRoles(targetId, Set.of(RoleName.USER, RoleName.ADMIN), 0L, adminId);
        assertThat(promoted.roles()).containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);
        assertThat(promoted.adminVersion()).isEqualTo(1L);
        assertThat(targetUser.getAuthVersion()).isEqualTo(1L);
        assertThat(targetUser.getAdminVersion()).isEqualTo(1L);
        verify(refreshTokenService).revokeAllUserTokens(targetId, RefreshToken.REASON_ADMIN_ROLE_CHANGE);

        // Stale role or status attempt fails with 409 USER_VERSION_CONFLICT and zero side effects
        assertThatThrownBy(() -> adminUserService.replaceUserRoles(targetId, Set.of(RoleName.USER), 0L, adminId))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("USER_VERSION_CONFLICT");
        assertThatThrownBy(() -> adminUserService.updateUserStatus(targetId, UserStatus.DISABLED, 0L, adminId))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("USER_VERSION_CONFLICT");
        assertThat(targetUser.getAdminVersion()).isEqualTo(1L);
        assertThat(targetUser.getAuthVersion()).isEqualTo(1L);
        verify(refreshTokenService, never()).revokeAllUserTokens(targetId, RefreshToken.REASON_ADMIN_STATUS_CHANGE);
    }

    private static User userWithId(UUID id, String email, UserStatus status) {
        User user = new User(email, null, "$2a$10$hash", "Test User");
        ReflectionTestUtils.setField(user, "id", id);
        user.setStatus(status);
        return user;
    }
}
