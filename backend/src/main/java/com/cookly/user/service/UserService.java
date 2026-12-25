package com.cookly.user.service;

import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UpdateUserProfileRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;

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
}
