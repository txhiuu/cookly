package com.cookly.user.repository;

import com.cookly.config.JpaAuditingConfig;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserRole;
import com.cookly.user.entity.UserStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(JpaAuditingConfig.class)
class UserRoleRepositoryIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldLoadSeededRolesFromPostgres() {
        Role userRole = roleRepository.findByName(RoleName.USER).orElseThrow();
        Role adminRole = roleRepository.findByName(RoleName.ADMIN).orElseThrow();

        assertThat(userRole.getId()).isNotNull();
        assertThat(adminRole.getId()).isNotNull();
        assertThat(userRole.getCreatedAt()).isNotNull();
        assertThat(userRole.getUpdatedAt()).isNotNull();
    }

    @Test
    void shouldPersistUserWithCompositeUserRole_auditing_andNullUsernames() {
        Role userRoleEntity = roleRepository.findByName(RoleName.USER).orElseThrow();

        User user1 = new User("chef.one@cookly.vn", null, "$2a$10$hashedPassword", "Chef One");
        UserRole assignedRole = user1.assignRole(userRoleEntity);
        User saved1 = userRepository.saveAndFlush(user1);

        User user2 = new User("chef.two@cookly.vn", null, "$2a$10$hashedPassword", "Chef Two");
        user2.assignRole(userRoleEntity);
        User saved2 = userRepository.saveAndFlush(user2);

        assertThat(saved1.getId()).isNotNull();
        assertThat(saved1.getCreatedAt()).isNotNull();
        assertThat(saved1.getUpdatedAt()).isNotNull();
        assertThat(saved1.getUsername()).isNull();
        assertThat(saved2.getUsername()).isNull();

        assertThat(assignedRole.getId().getUserId()).isEqualTo(saved1.getId());
        assertThat(assignedRole.getId().getRoleId()).isEqualTo(userRoleEntity.getId());
        assertThat(assignedRole.getCreatedAt()).isNotNull();

        List<UserRole> roles = userRoleRepository.findAllByUserIdWithRole(saved1.getId());
        assertThat(roles).hasSize(1);
        assertThat(roles.getFirst().getRole().getName()).isEqualTo(RoleName.USER);
    }

    @Test
    void shouldAdvanceUpdatedAt_whenUserIsModified() throws InterruptedException {
        User user = new User("audit@cookly.vn", "audit_chef", "$2a$10$hash", "Audit Chef");
        User saved = userRepository.saveAndFlush(user);
        Instant initialUpdatedAt = saved.getUpdatedAt();

        Thread.sleep(15);
        saved.setBio("Home cook from Hanoi");
        userRepository.saveAndFlush(saved);
        entityManager.clear();

        User reloaded = userRepository.findByIdAndDeletedAtIsNull(saved.getId()).orElseThrow();
        assertThat(reloaded.getBio()).isEqualTo("Home cook from Hanoi");
        assertThat(reloaded.getUpdatedAt()).isAfter(initialUpdatedAt);
    }

    @Test
    void shouldEnforceCaseInsensitiveEmailAndUsernameQueriesAndIndexes() {
        User user = new User("mixed.case@cookly.vn", "MixedChef", "$2a$10$hash", "Mixed Chef");
        userRepository.saveAndFlush(user);

        assertThat(userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull("MIXED.CASE@COOKLY.VN")).isPresent();
        assertThat(userRepository.existsByEmailIgnoreCase("MIXED.CASE@COOKLY.VN")).isTrue();
        assertThat(userRepository.findByUsernameIgnoreCaseAndDeletedAtIsNull("mixedchef")).isPresent();
        assertThat(userRepository.existsByUsernameIgnoreCase("MIXEDCHEF")).isTrue();

        User duplicateEmail = new User("MIXED.CASE@cookly.vn", "another_chef", "$2a$10$hash", "Dup");
        assertThatThrownBy(() -> userRepository.saveAndFlush(duplicateEmail))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldExcludeSoftDeletedAndInactiveUsersFromActiveQueries() {
        Role userRoleEntity = roleRepository.findByName(RoleName.USER).orElseThrow();

        User activeUser = new User("active@cookly.vn", "active_cook", "$2a$10$hash", "Active Cook");
        activeUser.assignRole(userRoleEntity);
        User saved = userRepository.saveAndFlush(activeUser);

        assertThat(userRepository.existsByIdAndStatusAndDeletedAtIsNull(saved.getId(), UserStatus.ACTIVE)).isTrue();
        assertThat(userRoleRepository.findRoleNamesByUserId(saved.getId())).containsExactly(RoleName.USER);

        saved.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(saved);
        assertThat(userRepository.existsByIdAndStatusAndDeletedAtIsNull(saved.getId(), UserStatus.ACTIVE)).isFalse();

        saved.softDelete();
        userRepository.saveAndFlush(saved);
        entityManager.clear();

        assertThat(userRepository.findByIdAndDeletedAtIsNull(saved.getId())).isEmpty();
        assertThat(userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull("active@cookly.vn")).isEmpty();
        assertThat(userRepository.findByUsernameIgnoreCaseAndDeletedAtIsNull("active_cook")).isEmpty();
        assertThat(userRoleRepository.findRoleNamesByUserId(saved.getId())).isEqualTo(Set.of());
    }
}
