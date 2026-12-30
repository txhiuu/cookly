package com.cookly.user.mapper;

import com.cookly.user.dto.UserResponse;
import com.cookly.user.dto.UserSummaryResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserRole;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Maps User JPA entities to safe DTO projections without exposing passwordHash.
 */
@Component
public class UserMapper {

    public UserResponse toResponse(User user) {
        Set<RoleName> roles = user.getUserRoles().stream()
                .map(UserRole::getRole)
                .map(role -> role.getName())
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(RoleName.class)));
        return toResponse(user, Set.copyOf(roles));
    }

    public UserResponse toResponse(User user, Set<RoleName> roles) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getUsername(),
                user.getFullName(),
                user.getAvatarUrl(),
                user.getBio(),
                user.getStatus(),
                user.isEmailVerified(),
                user.getEmailVerifiedAt(),
                user.getLastLoginAt(),
                roles == null ? Set.of() : Set.copyOf(roles),
                user.getCreatedAt(),
                user.getUpdatedAt(),
                user.getAdminVersion()
        );
    }

    public UserSummaryResponse toSummaryResponse(User user) {
        return new UserSummaryResponse(
                user.getId(),
                user.getUsername(),
                user.getFullName(),
                user.getAvatarUrl(),
                user.getBio()
        );
    }
}
