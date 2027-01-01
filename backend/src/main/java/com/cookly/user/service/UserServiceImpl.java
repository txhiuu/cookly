package com.cookly.user.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.common.util.PaginationUtils;
import com.cookly.common.util.PostgresConstraintUtils;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UpdateUserProfileRequest;
import com.cookly.user.dto.UserDashboardStatistics;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserRole;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.repository.UserRoleRepository;
import com.cookly.user.repository.UserSpecifications;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class UserServiceImpl implements UserService {

    private static final Sort ADMIN_DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ADMIN_ALLOWED_SORT_FIELDS = Set.of(
            "createdAt",
            "updatedAt",
            "email",
            "username",
            "fullName",
            "status",
            "emailVerified",
            "lastLoginAt",
            "id"
    );

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final UserRoleRepository userRoleRepository;
    private final AdminProtectionLockExecutor adminProtectionLockExecutor;

    public UserServiceImpl(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserMapper userMapper,
            PasswordEncoder passwordEncoder
    ) {
        this(
                userRepository,
                roleRepository,
                userMapper,
                passwordEncoder,
                null,
                () -> {}
        );
    }

    @Autowired
    public UserServiceImpl(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserMapper userMapper,
            PasswordEncoder passwordEncoder,
            UserRoleRepository userRoleRepository,
            AdminProtectionLockExecutor adminProtectionLockExecutor
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.userRoleRepository = userRoleRepository;
        this.adminProtectionLockExecutor = adminProtectionLockExecutor != null
                ? adminProtectionLockExecutor
                : () -> {};
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getById(UUID userId) {
        User user = findActiveRecordOrThrow(userId);
        return userMapper.toResponse(user);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getByEmail(String email) {
        String normalizedEmail = NormalizationUtils.normalizeEmail(email);
        if (normalizedEmail == null) {
            throw new BadRequestException("Email must not be blank");
        }
        User user = userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return userMapper.toResponse(user);
    }

    @Override
    @Transactional
    public UserResponse createUser(CreateUserRequest request) {
        String normalizedEmail = NormalizationUtils.normalizeEmail(request.email());
        if (normalizedEmail == null) {
            throw new BadRequestException("Email must not be blank");
        }
        String normalizedUsername = NormalizationUtils.trimToNull(request.username());
        String fullName = NormalizationUtils.trimToNull(request.fullName());
        if (fullName == null) {
            throw new BadRequestException("Full name must not be blank");
        }

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateResourceException("Email is already registered");
        }
        if (normalizedUsername != null && userRepository.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw new DuplicateResourceException("Username is already taken");
        }

        String passwordHash = null;
        if (request.rawPassword() != null) {
            if (request.rawPassword().isBlank()) {
                throw new BadRequestException("Password must not be blank when provided");
            }
            passwordHash = passwordEncoder.encode(request.rawPassword());
        }

        // Standard user creation always assigns only USER; elevated roles require explicit assignRole.
        Role defaultUserRole = roleRepository.findByName(RoleName.USER)
                .orElseThrow(() -> new ResourceNotFoundException("System role USER is not configured"));

        User user = new User(normalizedEmail, normalizedUsername, passwordHash, fullName);
        user.assignRole(defaultUserRole);

        User saved = userRepository.save(user);
        return userMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public UserResponse updateProfile(UUID userId, UpdateUserProfileRequest request) {
        User user = findActiveRecordOrThrow(userId);
        ensureAccountIsActive(user);

        String fullName = NormalizationUtils.rejectHtmlMarkup(
                NormalizationUtils.collapseWhitespace(request.fullName()),
                "fullName"
        );
        if (fullName == null) {
            throw new BadRequestException("Full name must not be blank");
        }

        String normalizedUsername = NormalizationUtils.trimToNull(request.username());
        if (normalizedUsername != null && userRepository.existsByUsernameIgnoreCaseAndIdNot(normalizedUsername, userId)) {
            throw new DuplicateResourceException("USERNAME_ALREADY_EXISTS", "Username is already taken");
        }

        String normalizedBio = NormalizationUtils.rejectHtmlMarkup(
                NormalizationUtils.trimToNull(request.bio()),
                "bio"
        );
        String rawAvatarUrl = NormalizationUtils.trimToNull(request.avatarUrl());
        String normalizedAvatarUrl = rawAvatarUrl != null
                ? NormalizationUtils.normalizeHttpUrl(rawAvatarUrl, "avatarUrl")
                : null;

        user.setFullName(fullName);
        user.setUsername(normalizedUsername);
        user.setBio(normalizedBio);
        user.setAvatarUrl(normalizedAvatarUrl);

        try {
            User saved = userRepository.saveAndFlush(user);
            return userMapper.toResponse(saved);
        } catch (DataIntegrityViolationException ex) {
            Optional<String> constraint = PostgresConstraintUtils.findUniqueConstraintViolationName(ex);
            if (constraint.isPresent() && constraint.get().contains("uq_users_username_lower")) {
                throw new DuplicateResourceException("USERNAME_ALREADY_EXISTS", "Username is already taken");
            }
            throw ex;
        }
    }

    @Override
    @Transactional
    public UserResponse assignRole(UUID userId, RoleName roleName) {
        if (roleName == null) {
            throw new BadRequestException("Role name must not be null");
        }
        User user = findActiveRecordOrThrow(userId);
        ensureAccountIsActive(user);

        Role role = roleRepository.findByName(roleName)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found: " + roleName));

        user.assignRole(role);
        User saved = userRepository.save(user);
        return userMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public UserResponse removeRole(UUID userId, RoleName roleName) {
        if (roleName == null) {
            throw new BadRequestException("Role name must not be null");
        }
        User user = findActiveRecordOrThrow(userId);

        boolean hasRole = user.getUserRoles().stream()
                .anyMatch(ur -> ur.getRole().getName() == roleName);
        if (!hasRole) {
            throw new ResourceNotFoundException("User does not hold role: " + roleName);
        }
        if (user.getUserRoles().size() <= 1) {
            throw new BadRequestException("User must retain at least one role");
        }

        user.removeRole(roleName);
        User saved = userRepository.save(user);
        return userMapper.toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isUserActive(UUID userId) {
        return userRepository.existsByIdAndStatusAndDeletedAtIsNull(userId, UserStatus.ACTIVE);
    }

    @Override
    @Transactional(readOnly = true)
    public void assertUserActive(UUID userId) {
        User user = userRepository.findByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        ensureAccountIsActive(user);
    }

    private User findActiveRecordOrThrow(UUID userId) {
        if (userId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        return userRepository.findWithRolesByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private void ensureAccountIsActive(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ForbiddenException("User account is " + user.getStatus().name());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Page<UserResponse> searchUsersForAdmin(
            String keyword,
            UserStatus status,
            RoleName role,
            Boolean emailVerified,
            Pageable pageable
    ) {
        Pageable normalizedPageable = PaginationUtils.normalizePageable(
                pageable,
                ADMIN_DEFAULT_SORT,
                ADMIN_ALLOWED_SORT_FIELDS,
                "user"
        );
        Page<User> users = userRepository.findAll(
                UserSpecifications.buildAdminFilter(keyword, status, role, emailVerified),
                normalizedPageable
        );
        List<UUID> userIds = users.getContent().stream()
                .map(User::getId)
                .toList();
        Map<UUID, Set<RoleName>> rolesByUserId = new LinkedHashMap<>();
        if (!userIds.isEmpty()) {
            for (UserRole userRole : userRoleRepository.findAllWithRoleByUserIdIn(userIds)) {
                rolesByUserId.computeIfAbsent(userRole.getId().getUserId(), ignored -> EnumSet.noneOf(RoleName.class))
                        .add(userRole.getRole().getName());
            }
        }
        return users.map(user -> userMapper.toResponse(
                user,
                Collections.unmodifiableSet(rolesByUserId.getOrDefault(user.getId(), EnumSet.noneOf(RoleName.class)))
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getByIdForAdmin(UUID userId) {
        return userMapper.toResponse(findActiveRecordOrThrow(userId));
    }

    @Override
    @Transactional
    public AdminUserStatusChangeResult updateUserStatusByAdmin(
            UUID targetUserId,
            UserStatus newStatus,
            Long expectedAdminVersion,
            UUID actorAdminId
    ) {
        if (targetUserId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        if (newStatus == null) {
            throw new BadRequestException("User status must not be null");
        }
        if (actorAdminId == null) {
            throw new BadRequestException("Administrator ID must not be null");
        }
        validateExpectedAdminVersion(expectedAdminVersion);

        adminProtectionLockExecutor.acquireAdminMutationLock();
        User targetUser = userRepository.findByIdAndDeletedAtIsNullForUpdate(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("USER_NOT_FOUND", "User not found"));

        assertAdminVersionMatches(expectedAdminVersion, targetUser);

        if (targetUser.getId().equals(actorAdminId) && newStatus != UserStatus.ACTIVE) {
            throw new UnprocessableEntityException(
                    "SELF_ADMIN_ACTION_NOT_ALLOWED",
                    "Administrators cannot lock or disable their own account"
            );
        }

        Set<RoleName> currentRoles = userRoleRepository.findRoleNamesByUserId(targetUserId);
        if (currentRoles.contains(RoleName.ADMIN)
                && targetUser.getStatus() == UserStatus.ACTIVE
                && newStatus != UserStatus.ACTIVE) {
            long activeAdmins = userRoleRepository.countActiveNonDeletedUsersByRoleName(RoleName.ADMIN);
            if (activeAdmins <= 1L) {
                throw new ConflictException(
                        "LAST_ACTIVE_ADMIN_REQUIRED",
                        "At least one active administrator account must remain active"
                );
            }
        }

        if (targetUser.getStatus() == newStatus) {
            return new AdminUserStatusChangeResult(
                    userMapper.toResponse(targetUser, currentRoles),
                    false
            );
        }

        targetUser.setStatus(newStatus);
        targetUser.incrementAuthVersion();
        targetUser.incrementAdminVersion();
        targetUser = userRepository.saveAndFlush(targetUser);

        boolean revokeTokens = newStatus != UserStatus.ACTIVE;
        return new AdminUserStatusChangeResult(
                userMapper.toResponse(targetUser, currentRoles),
                revokeTokens
        );
    }

    @Override
    @Transactional
    public AdminUserRolesChangeResult replaceUserRolesByAdmin(
            UUID targetUserId,
            Set<RoleName> requestedRoles,
            Long expectedAdminVersion,
            UUID actorAdminId
    ) {
        if (targetUserId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        if (actorAdminId == null) {
            throw new BadRequestException("Administrator ID must not be null");
        }
        validateExpectedAdminVersion(expectedAdminVersion);
        if (requestedRoles == null || requestedRoles.isEmpty()) {
            throw new BadRequestException("ROLES_REQUIRED", "At least one role must be assigned");
        }
        Set<RoleName> targetRoles = EnumSet.noneOf(RoleName.class);
        for (RoleName roleName : requestedRoles) {
            if (roleName == null) {
                throw new BadRequestException("ROLES_INVALID", "Role entries must not be null");
            }
            targetRoles.add(roleName);
        }

        adminProtectionLockExecutor.acquireAdminMutationLock();
        User targetUser = userRepository.findByIdAndDeletedAtIsNullForUpdate(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("USER_NOT_FOUND", "User not found"));

        assertAdminVersionMatches(expectedAdminVersion, targetUser);

        if (targetUser.getId().equals(actorAdminId) && !targetRoles.contains(RoleName.ADMIN)) {
            throw new UnprocessableEntityException(
                    "SELF_ADMIN_ACTION_NOT_ALLOWED",
                    "Administrators cannot remove their own ADMIN role"
            );
        }

        Set<RoleName> currentRoles = userRoleRepository.findRoleNamesByUserId(targetUserId);
        if (currentRoles.contains(RoleName.ADMIN)
                && !targetRoles.contains(RoleName.ADMIN)
                && targetUser.getStatus() == UserStatus.ACTIVE) {
            long activeAdmins = userRoleRepository.countActiveNonDeletedUsersByRoleName(RoleName.ADMIN);
            if (activeAdmins <= 1L) {
                throw new ConflictException(
                        "LAST_ACTIVE_ADMIN_REQUIRED",
                        "Cannot remove ADMIN role from the last active administrator"
                );
            }
        }

        if (currentRoles.equals(targetRoles)) {
            return new AdminUserRolesChangeResult(
                    userMapper.toResponse(targetUser, Collections.unmodifiableSet(currentRoles)),
                    false
            );
        }

        boolean removedAny = false;
        for (RoleName existingRole : currentRoles) {
            if (!targetRoles.contains(existingRole)) {
                targetUser.removeRole(existingRole);
                removedAny = true;
            }
        }
        if (removedAny) {
            userRepository.saveAndFlush(targetUser);
        }

        for (RoleName desiredRole : targetRoles) {
            if (!currentRoles.contains(desiredRole)) {
                Role role = roleRepository.findByName(desiredRole)
                        .orElseThrow(() -> new ResourceNotFoundException("Role not found: " + desiredRole));
                targetUser.assignRole(role);
            }
        }

        targetUser.incrementAuthVersion();
        targetUser.incrementAdminVersion();
        targetUser = userRepository.saveAndFlush(targetUser);
        return new AdminUserRolesChangeResult(
                userMapper.toResponse(targetUser, Collections.unmodifiableSet(targetRoles)),
                true
        );
    }

    private static void validateExpectedAdminVersion(Long expectedAdminVersion) {
        if (expectedAdminVersion == null || expectedAdminVersion < 0L) {
            throw new BadRequestException(
                    "ADMIN_VERSION_INVALID",
                    "Expected admin version must be provided and non-negative"
            );
        }
    }

    private static void assertAdminVersionMatches(Long expectedAdminVersion, User targetUser) {
        if (!Objects.equals(expectedAdminVersion, targetUser.getAdminVersion())) {
            throw new ConflictException(
                    "USER_VERSION_CONFLICT",
                    "User administrative state has changed concurrently (expected adminVersion "
                            + expectedAdminVersion + ", current " + targetUser.getAdminVersion()
                            + "). Refresh the user record and retry."
            );
        }
    }

    @Override
    @Transactional(readOnly = true)
    public UserDashboardStatistics getAdminUserStatistics() {
        UserRepository.UserAggregateCountsProjection counts = userRepository.fetchDashboardAggregateCounts();
        long activeAdmins = userRoleRepository.countActiveNonDeletedUsersByRoleName(RoleName.ADMIN);
        return new UserDashboardStatistics(
                counts.getTotalUsers(),
                counts.getActiveUsers(),
                counts.getLockedUsers(),
                counts.getDisabledUsers(),
                counts.getEmailVerifiedUsers(),
                activeAdmins
        );
    }
}
