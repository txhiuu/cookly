package com.cookly.user.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UpdateUserProfileRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    public UserServiceImpl(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserMapper userMapper,
            PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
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

        String fullName = NormalizationUtils.trimToNull(request.fullName());
        if (fullName == null) {
            throw new BadRequestException("Full name must not be blank");
        }

        String normalizedUsername = NormalizationUtils.trimToNull(request.username());
        if (normalizedUsername != null && userRepository.existsByUsernameIgnoreCaseAndIdNot(normalizedUsername, userId)) {
            throw new DuplicateResourceException("Username is already taken");
        }

        user.setFullName(fullName);
        user.setUsername(normalizedUsername);
        user.setBio(NormalizationUtils.trimToNull(request.bio()));
        user.setAvatarUrl(NormalizationUtils.trimToNull(request.avatarUrl()));

        User saved = userRepository.save(user);
        return userMapper.toResponse(saved);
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
}
