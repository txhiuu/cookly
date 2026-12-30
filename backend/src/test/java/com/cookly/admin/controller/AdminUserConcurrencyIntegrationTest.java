package com.cookly.admin.controller;

import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UpdateUserProfileRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.repository.UserRoleRepository;
import com.cookly.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PostgreSQL 18 database-backed integration & concurrency suite for WP04-E2A
 * (`users.admin_version` / `409 USER_VERSION_CONFLICT`).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminUserConcurrencyIntegrationTest {

    private static final String TEST_PASSWORD = "StrongPass!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID userId : createdUserIds) {
            jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
        createdUserIds.clear();
    }

    @Test
    void shouldVerifyFlywayV11MigrationColumnDefaultNonNullAndNoOpOrNonAdminLoginExclusions() throws Exception {
        // 1. Verify PostgreSQL V11 column schema, NOT NULL, BIGINT, default 0, and non-negative check
        Map<String, Object> colMeta = jdbcTemplate.queryForMap("""
                SELECT data_type, is_nullable, column_default
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'users' AND column_name = 'admin_version'
                """);
        assertThat(colMeta.get("data_type").toString()).isEqualToIgnoringCase("bigint");
        assertThat(colMeta.get("is_nullable").toString()).isEqualToIgnoringCase("NO");
        assertThat(colMeta.get("column_default").toString()).contains("0");

        Integer checkConstraintCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.table_constraints
                WHERE table_schema = 'public' AND table_name = 'users' AND constraint_name = 'ck_users_admin_version_non_negative'
                """, Integer.class);
        assertThat(checkConstraintCount).isEqualTo(1);

        // Insert user row via plain SQL omitting admin_version -> DB default 0 applies automatically
        UUID rawSqlUserId = UUID.randomUUID();
        createdUserIds.add(rawSqlUserId);
        jdbcTemplate.update("""
                INSERT INTO users (id, email, full_name, status, email_verified, auth_version, created_at, updated_at)
                VALUES (?, ?, 'SQL Default User', 'ACTIVE', FALSE, 0, NOW(), NOW())
                """, rawSqlUserId, "raw.v11." + rawSqlUserId + "@cookly.vn");
        Long sqlDefaultVersion = jdbcTemplate.queryForObject(
                "SELECT admin_version FROM users WHERE id = ?",
                Long.class,
                rawSqlUserId
        );
        assertThat(sqlDefaultVersion).isZero();

        // 2. Setup Admin and target member
        UserResponse admin = createAdmin("e2a.admin@cookly.vn", "e2a_admin", "E2A Admin");
        UserResponse member = createUser("e2a.member@cookly.vn", "e2a_member", "E2A Member");
        AuthTokens adminTokens = loginIos(admin.email());

        // Login, lastLoginAt updates, refresh rotation, /auth/me, profile updates, and detail GET do NOT bump admin_version
        AuthTokens memberTokens = loginIos(member.email());
        AuthTokens rotatedMemberTokens = refreshIos(memberTokens.refreshToken());
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + rotatedMemberTokens.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lastLoginAt").isNotEmpty())
                .andExpect(jsonPath("$.data.adminVersion").value(0));

        userService.updateProfile(
                member.id(),
                new UpdateUserProfileRequest("e2a_member_upd", "E2A Member Updated", "Đam mê ẩm thực", null)
        );
        mockMvc.perform(get("/api/v1/admin/users/{id}", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminVersion").value(0))
                .andExpect(jsonPath("$.data.authVersion").doesNotExist())
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());

        // 3. No-op status update (ACTIVE -> ACTIVE) and no-op role update (USER -> USER) do NOT bump admin_version/auth_version or revoke tokens
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\",\"expectedAdminVersion\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminVersion").value(0));

        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminVersion").value(0));

        User afterNoOps = userRepository.findByIdAndDeletedAtIsNull(member.id()).orElseThrow();
        assertThat(afterNoOps.getAdminVersion()).isZero();
        assertThat(afterNoOps.getAuthVersion()).isZero();
        // Existing refresh token still valid because no-op did NOT revoke sessions
        AuthTokens stillValidTokens = refreshIos(rotatedMemberTokens.refreshToken());
        assertThat(stillValidTokens.accessToken()).isNotBlank();
    }

    @Test
    void shouldRejectStaleStatusAndRoleUpdatesWith409UserVersionConflictAndZeroSideEffects() throws Exception {
        UserResponse admin = createAdmin("e2a.stale.admin@cookly.vn", "e2a_stale_adm", "Stale Test Admin");
        UserResponse target = createUser("e2a.stale.target@cookly.vn", "e2a_stale_tgt", "Stale Test Target");

        AuthTokens adminTokens = loginIos(admin.email());
        AuthTokens targetTokens = loginIos(target.email());

        // Missing and negative expectedAdminVersion -> 400 VALIDATION_ERROR (never silent unconditional)
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", target.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("expectedAdminVersion"));

        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", target.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\",\"ADMIN\"],\"expectedAdminVersion\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("expectedAdminVersion"));

        // Moderator 1 promotes target at expectedAdminVersion=0 -> succeeds -> adminVersion=1, authVersion=1
        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", target.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\",\"ADMIN\"],\"expectedAdminVersion\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminVersion").value(1))
                .andExpect(jsonPath("$.data.roles").value(org.hamcrest.Matchers.containsInAnyOrder("USER", "ADMIN")));

        // Target logs in cleanly with promoted session
        AuthTokens freshTargetTokens = loginIos(target.email());
        User snapshotBeforeStaleAttempts = userRepository.findByIdAndDeletedAtIsNull(target.id()).orElseThrow();
        assertThat(snapshotBeforeStaleAttempts.getAdminVersion()).isEqualTo(1L);
        assertThat(snapshotBeforeStaleAttempts.getAuthVersion()).isEqualTo(1L);

        // Stale role mutation with expectedAdminVersion=0 -> 409 USER_VERSION_CONFLICT, ZERO DB mutation / ZERO token revocation
        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", target.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("USER_VERSION_CONFLICT"));

        // Stale status mutation with expectedAdminVersion=0 -> 409 USER_VERSION_CONFLICT, ZERO DB mutation / ZERO token revocation
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", target.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("USER_VERSION_CONFLICT"));

        // Assert zero side effects on PostgreSQL users, user_roles, and refresh_tokens
        User afterStaleAttempts = userRepository.findByIdAndDeletedAtIsNull(target.id()).orElseThrow();
        assertThat(afterStaleAttempts.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(afterStaleAttempts.getAdminVersion()).isEqualTo(1L);
        assertThat(afterStaleAttempts.getAuthVersion()).isEqualTo(1L);
        assertThat(userRoleRepository.findRoleNamesByUserId(target.id()))
                .containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);

        // Fresh login session was NOT revoked by stale conflicts
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + freshTargetTokens.accessToken()))
                .andExpect(status().isOk());
        AuthTokens refreshedStillOk = refreshIos(freshTargetTokens.refreshToken());
        assertThat(refreshedStillOk.accessToken()).isNotBlank();
    }

    @Test
    void shouldResolveCompetingRoleChangesAtomicallyAgainstPostgresWithExactlyOneWinnerAndOne409() throws Exception {
        UserResponse adminOne = createAdmin("conc.role.adm1@cookly.vn", "conc_role_a1", "Conc Role Admin 1");
        UserResponse adminTwo = createAdmin("conc.role.adm2@cookly.vn", "conc_role_a2", "Conc Role Admin 2");
        UserResponse target = createUser("conc.role.tgt@cookly.vn", "conc_role_tgt", "Conc Role Target");

        String jwtOne = loginIos(adminOne.email()).accessToken();
        String jwtTwo = loginIos(adminTwo.email()).accessToken();
        AuthTokens targetInitialTokens = loginIos(target.email());
        assertThat(targetInitialTokens.accessToken()).isNotBlank();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<HttpResult> callOne = () -> {
                ready.countDown();
                assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
                MvcResult res = mockMvc.perform(put("/api/v1/admin/users/{id}/roles", target.id())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtOne)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roles\":[\"USER\",\"ADMIN\"],\"expectedAdminVersion\":0}"))
                        .andReturn();
                return toHttpResult(res);
            };
            Callable<HttpResult> callTwo = () -> {
                ready.countDown();
                assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
                MvcResult res = mockMvc.perform(put("/api/v1/admin/users/{id}/roles", target.id())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtTwo)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roles\":[\"ADMIN\"],\"expectedAdminVersion\":0}"))
                        .andReturn();
                return toHttpResult(res);
            };

            Future<HttpResult> f1 = pool.submit(callOne);
            Future<HttpResult> f2 = pool.submit(callTwo);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            HttpResult r1 = f1.get(15, TimeUnit.SECONDS);
            HttpResult r2 = f2.get(15, TimeUnit.SECONDS);

            assertThat(List.of(r1.status(), r2.status())).containsExactlyInAnyOrder(200, 409);
            HttpResult conflict = r1.status() == 409 ? r1 : r2;
            HttpResult winner = r1.status() == 200 ? r1 : r2;

            assertThat(conflict.errorCode()).isEqualTo("USER_VERSION_CONFLICT");
            assertThat(winner.adminVersion()).isEqualTo(1L);

            User persisted = userRepository.findByIdAndDeletedAtIsNull(target.id()).orElseThrow();
            assertThat(persisted.getAdminVersion()).isEqualTo(1L);
            assertThat(persisted.getAuthVersion()).isEqualTo(1L);

            Set<RoleName> persistedRoles = userRoleRepository.findRoleNamesByUserId(target.id());
            if (winner == r1) {
                assertThat(persistedRoles).containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);
            } else {
                assertThat(persistedRoles).containsExactly(RoleName.ADMIN);
            }

            // Old tokens revoked exactly once for winner's role change
            Integer activeTokens = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                    Integer.class,
                    target.id()
            );
            assertThat(activeTokens).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldResolveCompetingRoleVsStatusChangeAtomicallyAgainstPostgresWithNoLostUpdate() throws Exception {
        UserResponse adminRole = createAdmin("conc.mix.adm1@cookly.vn", "conc_mix_a1", "Conc Mix Admin 1");
        UserResponse adminStatus = createAdmin("conc.mix.adm2@cookly.vn", "conc_mix_a2", "Conc Mix Admin 2");
        UserResponse target = createUser("conc.mix.tgt@cookly.vn", "conc_mix_tgt", "Conc Mix Target");

        String jwtRole = loginIos(adminRole.email()).accessToken();
        String jwtStatus = loginIos(adminStatus.email()).accessToken();
        AuthTokens targetInitialTokens = loginIos(target.email());
        assertThat(targetInitialTokens.accessToken()).isNotBlank();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<HttpResult> roleTask = () -> {
                ready.countDown();
                assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
                MvcResult res = mockMvc.perform(put("/api/v1/admin/users/{id}/roles", target.id())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtRole)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roles\":[\"USER\",\"ADMIN\"],\"expectedAdminVersion\":0}"))
                        .andReturn();
                return toHttpResult(res);
            };
            Callable<HttpResult> statusTask = () -> {
                ready.countDown();
                assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
                MvcResult res = mockMvc.perform(patch("/api/v1/admin/users/{id}/status", target.id())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtStatus)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"DISABLED\",\"expectedAdminVersion\":0}"))
                        .andReturn();
                return toHttpResult(res);
            };

            Future<HttpResult> roleFuture = pool.submit(roleTask);
            Future<HttpResult> statusFuture = pool.submit(statusTask);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            HttpResult roleResult = roleFuture.get(15, TimeUnit.SECONDS);
            HttpResult statusResult = statusFuture.get(15, TimeUnit.SECONDS);

            assertThat(List.of(roleResult.status(), statusResult.status())).containsExactlyInAnyOrder(200, 409);

            User persisted = userRepository.findByIdAndDeletedAtIsNull(target.id()).orElseThrow();
            assertThat(persisted.getAdminVersion()).isEqualTo(1L);
            assertThat(persisted.getAuthVersion()).isEqualTo(1L);

            Set<RoleName> persistedRoles = userRoleRepository.findRoleNamesByUserId(target.id());
            List<Map<String, Object>> tokens = jdbcTemplate.queryForList(
                    "SELECT revoked_reason FROM refresh_tokens WHERE user_id = ?",
                    target.id()
            );

            if (roleResult.status() == 200) {
                assertThat(statusResult.errorCode()).isEqualTo("USER_VERSION_CONFLICT");
                assertThat(persisted.getStatus()).isEqualTo(UserStatus.ACTIVE);
                assertThat(persistedRoles).containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);
                assertThat(tokens).extracting(t -> t.get("revoked_reason")).containsOnly("ADMIN_ROLE_CHANGE");
            } else {
                assertThat(roleResult.errorCode()).isEqualTo("USER_VERSION_CONFLICT");
                assertThat(persisted.getStatus()).isEqualTo(UserStatus.DISABLED);
                assertThat(persistedRoles).containsExactly(RoleName.USER);
                assertThat(tokens).extracting(t -> t.get("revoked_reason")).containsOnly("ADMIN_STATUS_CHANGE");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldPreserveCsrfEnforcementAlongsideStatelessAdminUserBearerProtection() throws Exception {
        UserResponse admin = createAdmin("e2a.csrf.adm@cookly.vn", "e2a_csrf_adm", "E2A CSRF Admin");
        UserResponse member = createUser("e2a.csrf.mem@cookly.vn", "e2a_csrf_mem", "E2A CSRF Member");

        // Web cookie-flow login without CSRF token MUST fail 403 CSRF_TOKEN_INVALID
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.email() + "\",\"password\":\"" + TEST_PASSWORD + "\",\"devicePlatform\":\"WEB\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        AuthTokens adminTokens = loginIos(admin.email());
        AuthTokens memberTokens = loginIos(member.email());

        // Non-admin Bearer -> 403 FORBIDDEN on status/roles mutation
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", admin.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().isForbidden());

        // Admin Bearer -> 200 OK
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminVersion").value(1));
    }

    private HttpResult toHttpResult(MvcResult res) throws Exception {
        int status = res.getResponse().getStatus();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        if (status == 200) {
            return new HttpResult(status, null, root.path("data").path("adminVersion").asLong(-1L));
        }
        return new HttpResult(status, root.path("errorCode").asString(null), -1L);
    }

    private AuthTokens loginIos(String email) throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Client-Platform", "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + TEST_PASSWORD + "\",\"devicePlatform\":\"IOS\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(loginResult.getResponse().getContentAsString()).path("data");
        return new AuthTokens(data.path("accessToken").asString(), data.path("refreshToken").asString());
    }

    private AuthTokens refreshIos(String refreshToken) throws Exception {
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Client-Platform", "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(refreshResult.getResponse().getContentAsString()).path("data");
        return new AuthTokens(data.path("accessToken").asString(), data.path("refreshToken").asString());
    }

    private UserResponse createUser(String email, String username, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, username, TEST_PASSWORD, fullName));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String username, String fullName) {
        UserResponse created = createUser(email, username, fullName);
        userService.assignRole(created.id(), RoleName.ADMIN);
        return created;
    }

    private record AuthTokens(String accessToken, String refreshToken) {
    }

    private record HttpResult(int status, String errorCode, long adminVersion) {
    }
}
