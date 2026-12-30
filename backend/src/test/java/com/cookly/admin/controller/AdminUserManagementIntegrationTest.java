package com.cookly.admin.controller;

import com.cookly.auth.security.JwtAuthenticationFilter;
import com.cookly.auth.security.JwtProperties;
import com.cookly.common.exception.ConflictException;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.repository.UserRoleRepository;
import com.cookly.user.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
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
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Date;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminUserManagementIntegrationTest {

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
    private JwtProperties jwtProperties;

    @Autowired
    private TransactionTemplate transactionTemplate;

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
    void shouldEnforceRbacFilterSafelyInvalidateSessionsAndProtectSelfAndLastActiveAdmin() throws Exception {
        UserResponse admin = createAdmin("gov.admin@cookly.vn", "gov_admin", "Governance Admin");
        UserResponse secondAdmin = createAdmin("gov.admin2@cookly.vn", "gov_admin2", "Second Admin");
        UserResponse member = createUser("gov.member@cookly.vn", "gov_member", "Member One");
        UserResponse lockedOther = createAdmin("gov.locked@cookly.vn", "gov_locked", "Locked Admin");

        // Mark lockedOther email verified + locked before test assertions
        transactionTemplate.executeWithoutResult(status -> {
            User u = userRepository.findById(lockedOther.id()).orElseThrow();
            u.setStatus(UserStatus.LOCKED);
            u.markEmailVerified(Instant.now());
            userRepository.saveAndFlush(u);
        });

        AuthTokens adminTokens = loginIos(admin.email());
        AuthTokens memberTokens = loginIos(member.email());
        String forgedAdminJwt = buildForgedAdminJwt(member.id());

        // 1. RBAC protection: GUEST -> 401, USER -> 403, forged JWT -> 403
        mockMvc.perform(get("/api/v1/admin/users")).andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", member.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberTokens.accessToken()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + forgedAdminJwt))
                .andExpect(status().isForbidden());

        // 2. Filtering, detail lookup & secret exclusion
        MvcResult listRes = mockMvc.perform(get("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .param("q", "gov.locked")
                        .param("status", "LOCKED")
                        .param("role", "ADMIN")
                        .param("emailVerified", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].id").value(lockedOther.id().toString()))
                .andExpect(jsonPath("$.data[0].passwordHash").doesNotExist())
                .andReturn();
        assertThat(listRes.getResponse().getContentAsString()).doesNotContain("passwordHash");

        mockMvc.perform(get("/api/v1/admin/users/{id}", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(member.email()))
                .andExpect(jsonPath("$.data.adminVersion").value(0))
                .andExpect(jsonPath("$.data.authVersion").doesNotExist())
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());

        // 3. Self-lock / self-disable / self-demote -> 422 SELF_ADMIN_ACTION_NOT_ALLOWED
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", admin.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("SELF_ADMIN_ACTION_NOT_ALLOWED"));
        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", admin.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":0}"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("SELF_ADMIN_ACTION_NOT_ALLOWED"));

        // 4. Locking member IMMEDIATELY rejects existing JWT (403 ACCOUNT_LOCKED), bumps adminVersion & authVersion, revokes refresh tokens
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberTokens.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOCKED"))
                .andExpect(jsonPath("$.data.adminVersion").value(1));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberTokens.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));

        Integer unrevokedAfterLock = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                Integer.class,
                member.id()
        );
        assertThat(unrevokedAfterLock).isZero();
        List<Map<String, Object>> lockReasons = jdbcTemplate.queryForList(
                "SELECT revoked_reason FROM refresh_tokens WHERE user_id = ?", member.id()
        );
        assertThat(lockReasons).extracting(r -> r.get("revoked_reason")).containsOnly("ADMIN_STATUS_CHANGE");

        // Re-activating member leaves OLD accessToken & OLD refreshToken invalid because authVersion bumped
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\",\"expectedAdminVersion\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.adminVersion").value(2));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberTokens.accessToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value(JwtAuthenticationFilter.ERROR_CODE_INVALID_TOKEN));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("X-Client-Platform", "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + memberTokens.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized());

        // 5. Role replacement revokes active tokens with ADMIN_ROLE_CHANGE and immediately invalidates old JWT
        AuthTokens memberFresh = loginIos(member.email());
        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\",\"ADMIN\"],\"expectedAdminVersion\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminVersion").value(3))
                .andExpect(jsonPath("$.data.roles").value(org.hamcrest.Matchers.containsInAnyOrder("USER", "ADMIN")));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberFresh.accessToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value(JwtAuthenticationFilter.ERROR_CODE_INVALID_TOKEN));

        // Fresh login after promotion CAN access Admin endpoints; demotion invalidates new JWT too
        AuthTokens memberAsAdmin = loginIos(member.email());
        mockMvc.perform(get("/api/v1/admin/users/{id}", admin.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAsAdmin.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", member.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminVersion").value(4));
        mockMvc.perform(get("/api/v1/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberAsAdmin.accessToken()))
                .andExpect(status().isUnauthorized());

        // 6. Locked admin CANNOT count as active admin -> clean down to sole active admin, verify 409 LAST_ACTIVE_ADMIN_REQUIRED
        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", secondAdmin.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokens.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":0}"))
                .andExpect(status().isOk());

        long activeAdminsRemaining = userRoleRepository.countActiveNonDeletedUsersByRoleName(RoleName.ADMIN);
        assertThat(activeAdminsRemaining).isEqualTo(1L);

        UUID externalActor = UUID.randomUUID();
        assertThatThrownBy(() -> userService.updateUserStatusByAdmin(admin.id(), UserStatus.DISABLED, 0L, externalActor))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("LAST_ACTIVE_ADMIN_REQUIRED");
        assertThatThrownBy(() -> userService.replaceUserRolesByAdmin(admin.id(), Set.of(RoleName.USER), 0L, externalActor))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("LAST_ACTIVE_ADMIN_REQUIRED");
    }

    @Test
    void shouldSerializeConcurrentAdminDemotionsViaAdvisoryLockSoAtLeastOneActiveAdminAlwaysSurvives() throws Exception {
        UserResponse adminA = createAdmin("race.admin.a@cookly.vn", "race_a", "Race Admin A");
        UserResponse adminB = createAdmin("race.admin.b@cookly.vn", "race_b", "Race Admin B");

        String tokenA = loginIos(adminA.email()).accessToken();
        String tokenB = loginIos(adminB.email()).accessToken();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> callA = () -> {
                ready.countDown();
                assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
                return mockMvc.perform(put("/api/v1/admin/users/{id}/roles", adminB.id())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":0}"))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            };
            Callable<Integer> callB = () -> {
                ready.countDown();
                assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
                return mockMvc.perform(put("/api/v1/admin/users/{id}/roles", adminA.id())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":0}"))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            };

            Future<Integer> futureA = pool.submit(callA);
            Future<Integer> futureB = pool.submit(callB);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int statusA = futureA.get(10, TimeUnit.SECONDS);
            int statusB = futureB.get(10, TimeUnit.SECONDS);

            assertThat(List.of(statusA, statusB)).containsExactlyInAnyOrder(200, 409);
            assertThat(userRoleRepository.countActiveNonDeletedUsersByRoleName(RoleName.ADMIN)).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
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

    private String buildForgedAdminJwt(UUID userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(jwtProperties.getIssuer())
                .audience().add(jwtProperties.getAudience()).and()
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .claim("auth_version", 0L)
                .claim("roles", List.of("USER", "ADMIN"))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.getSecret())), Jwts.SIG.HS256)
                .compact();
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
}
