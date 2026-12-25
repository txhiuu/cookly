package com.cookly.user.service;

import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UpdateUserProfileRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class UserServiceIntegrationTest {

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldCreateLookupUpdateAndManageRolesInPostgres_withoutExposingPasswordHash() {
        UserResponse created = userService.createUser(
                new CreateUserRequest("Integration.Chef@Cookly.vn", null, "StrongPass!99", "Integration Chef")
        );

        assertThat(created.id()).isNotNull();
        assertThat(created.email()).isEqualTo("integration.chef@cookly.vn");
        assertThat(created.username()).isNull();
        assertThat(created.roles()).containsExactly(RoleName.USER);

        UserResponse fetchedByEmail = userService.getByEmail("INTEGRATION.CHEF@cookly.vn");
        assertThat(fetchedByEmail.id()).isEqualTo(created.id());

        UserResponse updated = userService.updateProfile(
                created.id(),
                new UpdateUserProfileRequest("integ_chef", "Integration Chef Updated", "Yêu món Việt", "https://res.cloudinary.com/demo/avatar.jpg")
        );
        assertThat(updated.username()).isEqualTo("integ_chef");
        assertThat(updated.fullName()).isEqualTo("Integration Chef Updated");

        UserResponse promoted = userService.assignRole(created.id(), RoleName.ADMIN);
        assertThat(promoted.roles()).containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);

        User entity = userRepository.findByIdAndDeletedAtIsNull(created.id()).orElseThrow();
        assertThat(entity.getPasswordHash()).isNotBlank().isNotEqualTo("StrongPass!99");

        String jsonResponse = objectMapper.writeValueAsString(promoted);
        String jsonSummary = objectMapper.writeValueAsString(userMapper.toSummaryResponse(entity));

        assertThat(jsonResponse).doesNotContain("passwordHash").doesNotContain("StrongPass!99");
        assertThat(jsonSummary).doesNotContain("passwordHash").doesNotContain("email");
    }
}
