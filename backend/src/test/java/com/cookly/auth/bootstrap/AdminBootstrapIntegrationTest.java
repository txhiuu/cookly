package com.cookly.auth.bootstrap;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.AdminBootstrapProperties;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.repository.UserRoleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AdminBootstrapIntegrationTest.AdminProbeController.class)
class AdminBootstrapIntegrationTest {

    private static final String STRONG_ADMIN_PASSWORD = "Cookly!Int#Admin2026$Strong";
    private static final String VALID_BOOTSTRAP_SECRET = "M4k#pQ9x!vZ7pL4wR8tN3bY6cF1dH5jK0nP";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapProperties adminBootstrapProperties;

    @Autowired
    private AdminBootstrapService adminBootstrapService;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private UserAuthIdentityRepository userAuthIdentityRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdUserIds = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void verifyCleanAdminBaseline() {
        resetBootstrapProperties();
        assertThat(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).isZero();
    }

    @AfterEach
    void cleanUp() {
        resetBootstrapProperties();
        transactionTemplate.executeWithoutResult(status -> {
            for (UUID userId : new ArrayList<>(createdUserIds)) {
                userRepository.findById(userId).ifPresent(user -> {
                    userRepository.delete(user);
                    userRepository.flush();
                });
            }
        });
        createdUserIds.clear();
    }

    @Test
    void shouldBootstrapVerifiedAdminLoginIntoRbacEndpointAndPreventUserSelfElevation() throws Exception {
        String adminEmail = uniqueEmail("first.admin");
        String adminUsername = "adm_" + UUID.randomUUID().toString().substring(0, 8);

        adminBootstrapProperties.setEnabled(true);
        adminBootstrapProperties.setEmail("  " + adminEmail.toUpperCase() + " ");
        adminBootstrapProperties.setPassword(STRONG_ADMIN_PASSWORD);
        adminBootstrapProperties.setFullName("Cookly Founding Admin");
        adminBootstrapProperties.setUsername(adminUsername);
        adminBootstrapProperties.setExpectedSecret(VALID_BOOTSTRAP_SECRET);
        adminBootstrapProperties.setSecret(VALID_BOOTSTRAP_SECRET);

        adminBootstrapRunner.run(new DefaultApplicationArguments());

        User persistedAdmin = userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull(adminEmail)
                .orElseThrow();
        createdUserIds.add(persistedAdmin.getId());

        assertThat(persistedAdmin.getEmail()).isEqualTo(adminEmail);
        assertThat(persistedAdmin.getUsername()).isEqualTo(adminUsername);
        assertThat(persistedAdmin.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(persistedAdmin.isEmailVerified()).isTrue();
        assertThat(persistedAdmin.getEmailVerifiedAt()).isNotNull();
        assertThat(passwordEncoder.matches(STRONG_ADMIN_PASSWORD, persistedAdmin.getPasswordHash())).isTrue();
        assertThat(persistedAdmin.getUserRoles())
                .extracting(ur -> ur.getRole().getName())
                .containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);

        UserAuthIdentity localIdentity = userAuthIdentityRepository
                .findByUserIdAndProvider(persistedAdmin.getId(), AuthProvider.LOCAL)
                .orElseThrow();
        assertThat(localIdentity.getProviderUserId()).isEqualTo(persistedAdmin.getId().toString());
        assertThat(localIdentity.getProviderEmail()).isEqualTo(adminEmail);

        // Second execution must skip cleanly when an ADMIN already exists.
        AdminBootstrapResult secondRun = adminBootstrapService.bootstrapIfEnabled();
        assertThat(secondRun.outcome()).isEqualTo(AdminBootstrapOutcome.SKIPPED_ADMIN_ALREADY_EXISTS);
        assertThat(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).isEqualTo(1L);

        // Bootstrapped admin can log in via unified /auth/login and reach ADMIN-only endpoint.
        String loginPayload = objectMapper.writeValueAsString(Map.of(
                "email", adminEmail,
                "password", STRONG_ADMIN_PASSWORD,
                "devicePlatform", DevicePlatform.IOS.name()
        ));
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Client-Platform", "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isString())
                .andReturn();

        JsonNode loginJson = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String adminAccessToken = loginJson.path("data").path("accessToken").asText();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.emailVerified").value(true))
                .andExpect(jsonPath("$.data.roles", hasItems("USER", "ADMIN")));

        mockMvc.perform(get("/api/v1/admin/bootstrap-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adminAccess").value(true));

        // Regular registration cannot self-assign ADMIN role even with an injected "roles" JSON property.
        String normalEmail = uniqueEmail("normal.register");
        String maliciousRegisterBody = objectMapper.writeValueAsString(Map.of(
                "email", normalEmail,
                "password", "NormalChef!2026",
                "fullName", "Normal Chef",
                "roles", List.of("ADMIN"),
                "devicePlatform", "IOS"
        ));
        MvcResult registerResult = mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Client-Platform", "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(maliciousRegisterBody))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode registerJson = objectMapper.readTree(registerResult.getResponse().getContentAsString());
        String normalAccessToken = registerJson.path("data").path("accessToken").asText();
        UUID normalUserId = UUID.fromString(registerJson.path("data").path("user").path("id").asText());
        createdUserIds.add(normalUserId);

        assertThat(userRoleRepository.existsByIdUserIdAndRoleName(normalUserId, RoleName.ADMIN)).isFalse();
        mockMvc.perform(get("/api/v1/admin/bootstrap-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + normalAccessToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRefuseAutoPromotingExistingRegularUserWhenNoAdminExists() {
        String existingUserEmail = uniqueEmail("existing.regular");
        UUID existingUserId = transactionTemplate.execute(status -> {
            Role userRole = roleRepository.findByName(RoleName.USER).orElseThrow();
            User user = new User(existingUserEmail, null, passwordEncoder.encode("UserPass!2026"), "Regular User");
            user.assignRole(userRole);
            return userRepository.saveAndFlush(user).getId();
        });
        createdUserIds.add(existingUserId);

        adminBootstrapProperties.setEnabled(true);
        adminBootstrapProperties.setEmail(existingUserEmail.toUpperCase());
        adminBootstrapProperties.setPassword(STRONG_ADMIN_PASSWORD);
        adminBootstrapProperties.setFullName("Attempted Hijack Admin");

        assertThatThrownBy(() -> adminBootstrapService.bootstrapIfEnabled())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already exists")
                .hasMessageNotContaining(existingUserEmail)
                .hasMessageNotContaining(STRONG_ADMIN_PASSWORD);

        assertThat(userRoleRepository.existsByIdUserIdAndRoleName(existingUserId, RoleName.ADMIN)).isFalse();
        assertThat(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).isZero();
    }

    @Test
    void shouldSerializeConcurrentBootstrapInstancesViaPostgresAdvisoryLock() throws Exception {
        String adminEmail = uniqueEmail("concurrent.admin");
        adminBootstrapProperties.setEnabled(true);
        adminBootstrapProperties.setEmail(adminEmail);
        adminBootstrapProperties.setPassword(STRONG_ADMIN_PASSWORD);
        adminBootstrapProperties.setFullName("Concurrent Admin");
        adminBootstrapProperties.setExpectedSecret(VALID_BOOTSTRAP_SECRET);
        adminBootstrapProperties.setSecret(VALID_BOOTSTRAP_SECRET);

        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Callable<AdminBootstrapResult> task = () -> {
                readyLatch.countDown();
                startGate.await();
                return adminBootstrapService.bootstrapIfEnabled();
            };

            Future<AdminBootstrapResult> first = executor.submit(task);
            Future<AdminBootstrapResult> second = executor.submit(task);

            readyLatch.await();
            startGate.countDown();

            AdminBootstrapResult resultOne = first.get();
            AdminBootstrapResult resultTwo = second.get();

            List<AdminBootstrapOutcome> outcomes = List.of(resultOne.outcome(), resultTwo.outcome());
            assertThat(outcomes).containsExactlyInAnyOrder(
                    AdminBootstrapOutcome.CREATED,
                    AdminBootstrapOutcome.SKIPPED_ADMIN_ALREADY_EXISTS
            );

            UUID createdId = resultOne.adminUserId() != null ? resultOne.adminUserId() : resultTwo.adminUserId();
            assertThat(createdId).isNotNull();
            createdUserIds.add(createdId);

            assertThat(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).isEqualTo(1L);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldExcludeSoftDeletedAdminsFromActiveAdminCount() {
        UUID softDeletedAdminId = transactionTemplate.execute(status -> {
            Role userRole = roleRepository.findByName(RoleName.USER).orElseThrow();
            Role adminRole = roleRepository.findByName(RoleName.ADMIN).orElseThrow();
            User admin = new User(uniqueEmail("deleted.admin"), null, passwordEncoder.encode(STRONG_ADMIN_PASSWORD), "Old Admin");
            admin.assignRole(userRole);
            admin.assignRole(adminRole);
            admin.softDelete();
            return userRepository.saveAndFlush(admin).getId();
        });
        createdUserIds.add(softDeletedAdminId);

        assertThat(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).isZero();

        String freshAdminEmail = uniqueEmail("fresh.replacement");
        adminBootstrapProperties.setEnabled(true);
        adminBootstrapProperties.setEmail(freshAdminEmail);
        adminBootstrapProperties.setPassword(STRONG_ADMIN_PASSWORD);
        adminBootstrapProperties.setFullName("Replacement Admin");

        AdminBootstrapResult result = adminBootstrapService.bootstrapIfEnabled();
        createdUserIds.add(result.adminUserId());

        assertThat(result.outcome()).isEqualTo(AdminBootstrapOutcome.CREATED);
        assertThat(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).isEqualTo(1L);
    }

    private void resetBootstrapProperties() {
        adminBootstrapProperties.setEnabled(false);
        adminBootstrapProperties.setEmail(null);
        adminBootstrapProperties.setPassword(null);
        adminBootstrapProperties.setFullName(null);
        adminBootstrapProperties.setUsername(null);
        adminBootstrapProperties.setSecret(null);
        adminBootstrapProperties.setExpectedSecret(null);
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly-bootstrap.test";
    }

    @RestController
    static class AdminProbeController {

        @GetMapping("/api/v1/admin/bootstrap-probe")
        @PreAuthorize("hasRole('ADMIN')")
        public ResponseEntity<Map<String, Object>> adminProbe() {
            return ResponseEntity.ok(Map.of("adminAccess", true));
        }
    }
}
