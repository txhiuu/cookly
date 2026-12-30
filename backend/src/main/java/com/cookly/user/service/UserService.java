package com.cookly.user.service;

import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UpdateUserProfileRequest;
import com.cookly.user.dto.UserDashboardStatistics;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Set;
import java.util.UUID;

/**
 * Core user account management and role assignment service boundary.
 */
public interface UserService {

    UserResponse getById(UUID userId);

    UserResponse getByEmail(String email);

    UserResponse createUser(CreateUserRequest request);

    UserResponse updateProfile(UUID userId, UpdateUserProfileRequest request);

    UserResponse assignRole(UUID userId, RoleName roleName);

    UserResponse removeRole(UUID userId, RoleName roleName);

    boolean isUserActive(UUID userId);

    void assertUserActive(UUID userId);

    Page<UserResponse> searchUsersForAdmin(
            String keyword,
            UserStatus status,
            RoleName role,
            Boolean emailVerified,
            Pageable pageable
    );

    UserResponse getByIdForAdmin(UUID userId);

    AdminUserStatusChangeResult updateUserStatusByAdmin(
            UUID targetUserId,
            UserStatus newStatus,
            Long expectedAdminVersion,
            UUID actorAdminId
    );

    AdminUserRolesChangeResult replaceUserRolesByAdmin(
            UUID targetUserId,
            Set<RoleName> requestedRoles,
            Long expectedAdminVersion,
            UUID actorAdminId
    );

    UserDashboardStatistics getAdminUserStatistics();

    record AdminUserStatusChangeResult(UserResponse user, boolean revokeTokens) {
    }

    record AdminUserRolesChangeResult(UserResponse user, boolean revokeTokens) {
    }
}
