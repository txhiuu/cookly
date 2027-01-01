package com.cookly.user.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.cookly.common.util.PostgresConstraintUtils;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.SQLException;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceUnitTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private UserServiceImpl userService;

    @BeforeEach
    void setUp() {
        userService = new UserServiceImpl(userRepository, roleRepository, new UserMapper(), passwordEncoder);
    }

    @Test
    void shouldCreateUserWithDefaultUserRoleAndEncodedPassword() {
        Role userRole = new Role(RoleName.USER, "Standard member");
        when(userRepository.existsByEmailIgnoreCase("chef@cookly.vn")).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("chef_an")).thenReturn(false);
        when(passwordEncoder.encode("SecretPass123")).thenReturn("$2a$10$encoded");
        when(roleRepository.findByName(RoleName.USER)).thenReturn(Optional.of(userRole));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateUserRequest request = new CreateUserRequest("  Chef@Cookly.vn ", " chef_an ", "SecretPass123", "Chef An");
        UserResponse response = userService.createUser(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();

        assertThat(saved.getEmail()).isEqualTo("chef@cookly.vn");
        assertThat(saved.getUsername()).isEqualTo("chef_an");
        assertThat(saved.getPasswordHash()).isEqualTo("$2a$10$encoded");
        assertThat(response.roles()).containsExactly(RoleName.USER);
        assertThat(response.email()).isEqualTo("chef@cookly.vn");
    }

    @Test
    void shouldAllowNullUsername_whenCreatingUser() {
        Role userRole = new Role(RoleName.USER, "Standard member");
        when(userRepository.existsByEmailIgnoreCase("oauth@cookly.vn")).thenReturn(false);
        when(roleRepository.findByName(RoleName.USER)).thenReturn(Optional.of(userRole));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponse response = userService.createUser(new CreateUserRequest("oauth@cookly.vn", null, null, "OAuth User"));

        assertThat(response.username()).isNull();
        assertThat(response.roles()).containsExactly(RoleName.USER);
    }

    @Test
    void shouldThrowDuplicateResource_whenEmailAlreadyExists() {
        when(userRepository.existsByEmailIgnoreCase("chef@cookly.vn")).thenReturn(true);

        assertThatThrownBy(() -> userService.createUser(
                new CreateUserRequest("CHEF@COOKLY.VN", "new_name", "SecretPass123", "Chef")
        )).isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void shouldThrowDuplicateResource_whenUsernameAlreadyExists() {
        when(userRepository.existsByEmailIgnoreCase("chef2@cookly.vn")).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("taken_name")).thenReturn(true);

        assertThatThrownBy(() -> userService.createUser(
                new CreateUserRequest("chef2@cookly.vn", "taken_name", "SecretPass123", "Chef 2")
        )).isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void shouldAssignAndRemoveRole_whileProtectingLastRole() {
        UUID userId = UUID.randomUUID();
        Role userRole = new Role(RoleName.USER, "User");
        Role adminRole = new Role(RoleName.ADMIN, "Admin");
        User user = new User("admin.candidate@cookly.vn", "cook_admin", "$2a$10$hash", "Cook Admin");
        user.assignRole(userRole);

        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(user));
        when(roleRepository.findByName(RoleName.ADMIN)).thenReturn(Optional.of(adminRole));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponse withAdmin = userService.assignRole(userId, RoleName.ADMIN);
        assertThat(withAdmin.roles()).containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);

        UserResponse afterRemove = userService.removeRole(userId, RoleName.ADMIN);
        assertThat(afterRemove.roles()).containsExactly(RoleName.USER);

        assertThatThrownBy(() -> userService.removeRole(userId, RoleName.USER))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldThrowForbidden_whenUpdatingProfileOfLockedUser() {
        UUID userId = UUID.randomUUID();
        User locked = new User("locked@cookly.vn", null, "$2a$10$hash", "Locked User");
        locked.setStatus(UserStatus.LOCKED);

        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(locked));

        assertThatThrownBy(() -> userService.updateProfile(
                userId, new UpdateUserProfileRequest("new_handle", "Locked User", null, null)
        )).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void shouldAssertUserActiveStatusCorrectly() {
        UUID activeId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        User active = new User("ok@cookly.vn", null, "$2a$10$hash", "Ok");

        when(userRepository.existsByIdAndStatusAndDeletedAtIsNull(activeId, UserStatus.ACTIVE)).thenReturn(true);
        when(userRepository.findByIdAndDeletedAtIsNull(activeId)).thenReturn(Optional.of(active));
        when(userRepository.findByIdAndDeletedAtIsNull(missingId)).thenReturn(Optional.empty());

        assertThat(userService.isUserActive(activeId)).isTrue();
        userService.assertUserActive(activeId);

        assertThatThrownBy(() -> userService.assertUserActive(missingId))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void shouldValidateHtmlUrlAndUsernameConflictInUpdateProfile() {
        UUID userId = UUID.randomUUID();
        User active = new User("active@cookly.vn", "old_chef", "$2a$10$hash", "Old Chef");
        active.assignRole(new Role(RoleName.USER, "Standard member"));

        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(active));

        // HTML markup in fullName or bio -> 400 INVALID_TEXT_INPUT
        assertThatThrownBy(() -> userService.updateProfile(
                userId, new UpdateUserProfileRequest("valid_chef", "<script>alert(1)</script>", null, null)
        )).isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_TEXT_INPUT");

        assertThatThrownBy(() -> userService.updateProfile(
                userId, new UpdateUserProfileRequest("valid_chef", "Valid Chef", "<b>Bio</b>", null)
        )).isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_TEXT_INPUT");

        // Unsafe avatarUrl -> 400 BadRequestException
        assertThatThrownBy(() -> userService.updateProfile(
                userId, new UpdateUserProfileRequest("valid_chef", "Valid Chef", "Clean bio", "javascript:alert(1)")
        )).isInstanceOf(BadRequestException.class);

        // Pre-check username collision -> 409 USERNAME_ALREADY_EXISTS
        when(userRepository.existsByUsernameIgnoreCaseAndIdNot("taken_chef", userId)).thenReturn(true);
        assertThatThrownBy(() -> userService.updateProfile(
                userId, new UpdateUserProfileRequest("taken_chef", "Valid Chef", "Bio", null)
        )).isInstanceOf(DuplicateResourceException.class)
                .hasFieldOrPropertyWithValue("errorCode", "USERNAME_ALREADY_EXISTS");

        // Concurrent DB constraint uq_users_username_lower -> 409 USERNAME_ALREADY_EXISTS
        when(userRepository.existsByUsernameIgnoreCaseAndIdNot("race_chef", userId)).thenReturn(false);
        SQLException sqlEx = new SQLException("ERROR: duplicate key value violates unique constraint \"uq_users_username_lower\"", "23505");
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate", sqlEx));
        assertThatThrownBy(() -> userService.updateProfile(
                userId, new UpdateUserProfileRequest("race_chef", "Valid Chef", "Bio", null)
        )).isInstanceOf(DuplicateResourceException.class)
                .hasFieldOrPropertyWithValue("errorCode", "USERNAME_ALREADY_EXISTS");

        // Clean profile update
        when(userRepository.existsByUsernameIgnoreCaseAndIdNot("fresh_chef", userId)).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        UserResponse updated = userService.updateProfile(
                userId, new UpdateUserProfileRequest(" fresh_chef ", "  Đầu Bếp   Mới ", "  Đam mê nấu ăn ", "https://res.cloudinary.com/demo/avatar.jpg")
        );
        assertThat(updated.username()).isEqualTo("fresh_chef");
        assertThat(updated.fullName()).isEqualTo("Đầu Bếp Mới");
        assertThat(updated.bio()).isEqualTo("Đam mê nấu ăn");
        assertThat(updated.avatarUrl()).isEqualTo("https://res.cloudinary.com/demo/avatar.jpg");
    }
}
