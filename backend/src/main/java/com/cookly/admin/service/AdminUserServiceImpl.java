package com.cookly.admin.service;

import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.service.RefreshTokenService;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.service.UserService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

/**
 * Coordinates cross-module Admin user governance (`user` + `auth` refresh token revocation)
 * while keeping {@code user} decoupled from {@code auth}.
 */
@Service
public class AdminUserServiceImpl implements AdminUserService {

    private final UserService userService;
    private final RefreshTokenService refreshTokenService;

    public AdminUserServiceImpl(
            UserService userService,
            RefreshTokenService refreshTokenService
    ) {
        this.userService = userService;
        this.refreshTokenService = refreshTokenService;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserResponse> searchUsers(
            String keyword,
            UserStatus status,
            RoleName role,
            Boolean emailVerified,
            Pageable pageable
    ) {
        return userService.searchUsersForAdmin(keyword, status, role, emailVerified, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getUser(UUID userId) {
        return userService.getByIdForAdmin(userId);
    }

    @Override
    @Transactional
    public UserResponse updateUserStatus(
            UUID targetUserId,
            UserStatus status,
            Long expectedAdminVersion,
            UUID actorAdminId
    ) {
        UserService.AdminUserStatusChangeResult result =
                userService.updateUserStatusByAdmin(targetUserId, status, expectedAdminVersion, actorAdminId);
        if (result.revokeTokens()) {
            refreshTokenService.revokeAllUserTokens(targetUserId, RefreshToken.REASON_ADMIN_STATUS_CHANGE);
        }
        return result.user();
    }

    @Override
    @Transactional
    public UserResponse replaceUserRoles(
            UUID targetUserId,
            Set<RoleName> roles,
            Long expectedAdminVersion,
            UUID actorAdminId
    ) {
        UserService.AdminUserRolesChangeResult result =
                userService.replaceUserRolesByAdmin(targetUserId, roles, expectedAdminVersion, actorAdminId);
        if (result.revokeTokens()) {
            refreshTokenService.revokeAllUserTokens(targetUserId, RefreshToken.REASON_ADMIN_ROLE_CHANGE);
        }
        return result.user();
    }
}
