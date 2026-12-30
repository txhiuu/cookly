package com.cookly.admin.service;

import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Set;
import java.util.UUID;

/**
 * Administrative user management facade coordinating user governance mutations
 * with immediate refresh-token revocation inside a single transaction boundary.
 */
public interface AdminUserService {

    Page<UserResponse> searchUsers(
            String keyword,
            UserStatus status,
            RoleName role,
            Boolean emailVerified,
            Pageable pageable
    );

    UserResponse getUser(UUID userId);

    UserResponse updateUserStatus(UUID targetUserId, UserStatus status, Long expectedAdminVersion, UUID actorAdminId);

    UserResponse replaceUserRoles(UUID targetUserId, Set<RoleName> roles, Long expectedAdminVersion, UUID actorAdminId);
}
