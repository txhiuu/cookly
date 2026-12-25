package com.cookly.auth.controller;

import com.cookly.auth.dto.RegisterRequest;
import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.JwtService;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.auth.service.AuthService;
import com.cookly.auth.service.AuthSessionResult;
import com.cookly.auth.service.ClientRequestMetadata;
import com.cookly.common.exception.ConflictException;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthSessionAndRotationIntegrationTest {

    private static final String TEST_ORIGIN = "http://localhost:3000";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CsrfTokenService csrfTokenService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AuthService authService;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserAuthIdentityRepository userAuthIdentityRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<String> createdEmails = new ArrayList<>();

    @AfterEach
    void cleanUpCreatedUsers() {
        transactionTemplate.executeWithoutResult(status -> {
            for (String email : createdEmails) {
                userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(email)
                        .ifPresent(user -> {
                            userRepository.delete(user);
                            userRepository.flush();
                        });
            }
        });
        createdEmails.clear();
    }

    @Test
    void shouldCompleteWebRegisterRefreshRotationReuseDetectionAndSingleLogoutWithCsrfSessionBinding() throws Exception {
        String email = uniqueEmail("web.flow");
        PreAuthCsrf pre = fetchPreAuthCsrf();

        // 1. Register on Web with PRE_AUTH CSRF + Origin -> 201 Created, upgrades cookies to AUTH_SESSION
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), pre.token())
                        .cookie(pre.sessionCookie(), pre.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "username": "chef_%s",
                                  "password": "StrongPass!99",
                                  "fullName": "Web Chef"
                                }
                                """.formatted(email, email.substring(0, 8))))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isEmpty())
                .andExpect(jsonPath("$.data.csrfToken").isNotEmpty())
                .andExpect(jsonPath("$.data.emailVerificationRequired").value(true))
                .andExpect(jsonPath("$.data.user.roles[0]").value("USER"))
                .andReturn();

        JsonNode regData = objectMapper.readTree(regRes.getResponse().getContentAsString()).get("data");
        UUID userId = UUID.fromString(regData.get("user").get("id").asString());
        String accessToken1 = regData.get("accessToken").asString();
        String authCsrfToken = regData.get("csrfToken").asString();
        assertThat(authCsrfToken).startsWith("v1.auth.");

        List<String> regSetCookies = regRes.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        String rawRt1 = extractCookieValue(findSetCookie(regSetCookies, csrfTokenService.getRefreshCookieName() + "="),
                csrfTokenService.getRefreshCookieName());
        String authSid = extractCookieValue(findSetCookie(regSetCookies, csrfTokenService.getSessionCookieName() + "="),
                csrfTokenService.getSessionCookieName());
        String csrfCookieVal = extractCookieValue(findSetCookie(regSetCookies, csrfTokenService.getCsrfCookieName() + "="),
                csrfTokenService.getCsrfCookieName());
        assertThat(csrfTokenService.isAuthSessionId(authSid)).isTrue();
        assertThat(csrfCookieVal).isEqualTo(authCsrfToken);

        // Verify PostgreSQL stores ONLY SHA-256 hash (never rawRt1) and LOCAL auth identity
        RefreshToken rt1Row = refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256(rawRt1)).orElseThrow();
        assertThat(rt1Row.getTokenHash()).doesNotContain(rawRt1);
        assertThat(userAuthIdentityRepository.existsByUserIdAndProvider(userId, AuthProvider.LOCAL)).isTrue();

        Cookie sessionCookie = new Cookie(csrfTokenService.getSessionCookieName(), authSid);
        Cookie csrfCookie = new Cookie(csrfTokenService.getCsrfCookieName(), authCsrfToken);

        // 2. Call GET /api/v1/auth/me with Bearer token
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userId.toString()))
                .andExpect(jsonPath("$.data.email").value(email));

        // 3. Guard against cookie-to-mobile exfiltration: request with refresh cookie cannot declare IOS
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rawRt1), sessionCookie, csrfCookie))
                .andExpect(status().isBadRequest());

        // 4. First Web refresh rotates RT_1 -> RT_2 while keeping SAME AUTH_SESSION CSRF token valid
        MvcResult rot1Res = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rawRt1), sessionCookie, csrfCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isEmpty())
                .andReturn();
        String rawRt2 = extractCookieValue(findSetCookie(
                rot1Res.getResponse().getHeaders(HttpHeaders.SET_COOKIE),
                csrfTokenService.getRefreshCookieName() + "="
        ), csrfTokenService.getRefreshCookieName());
        assertThat(rawRt2).isNotEqualTo(rawRt1);

        // 5. Second Web refresh using RT_2 -> RT_3 with SAME CSRF token succeeds (proves CSRF survives rotation)
        MvcResult rot2Res = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rawRt2), sessionCookie, csrfCookie))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken3 = objectMapper.readTree(rot2Res.getResponse().getContentAsString())
                .get("data").get("accessToken").asString();
        String rawRt3 = extractCookieValue(findSetCookie(
                rot2Res.getResponse().getHeaders(HttpHeaders.SET_COOKIE),
                csrfTokenService.getRefreshCookieName() + "="
        ), csrfTokenService.getRefreshCookieName());

        // 6. Replay old RT_1 after chain already moved RT_1 -> RT_2 -> RT_3 -> 401 REFRESH_TOKEN_REUSED + revokes family
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rawRt1), sessionCookie, csrfCookie))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("REFRESH_TOKEN_REUSED"));

        // RT_3 must now be committed as revoked with REASON_REUSE_DETECTED in PostgreSQL!
        RefreshToken reloadedRt3 = refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256(rawRt3)).orElseThrow();
        assertThat(reloadedRt3.isRevoked()).isTrue();
        assertThat(reloadedRt3.getRevokedReason()).isEqualTo(RefreshToken.REASON_REUSE_DETECTED);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rawRt3), sessionCookie, csrfCookie))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("REFRESH_TOKEN_REUSED"));

        // 7. Re-login on Web, then test single-device logout clearing cookies
        PreAuthCsrf loginPre = fetchPreAuthCsrf();
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), loginPre.token())
                        .cookie(loginPre.sessionCookie(), loginPre.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!99\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode loginData = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("data");
        String loginAccess = loginData.get("accessToken").asString();
        String loginCsrf = loginData.get("csrfToken").asString();
        List<String> loginCookies = loginRes.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        String loginRt = extractCookieValue(findSetCookie(loginCookies, csrfTokenService.getRefreshCookieName() + "="),
                csrfTokenService.getRefreshCookieName());
        String loginSid = extractCookieValue(findSetCookie(loginCookies, csrfTokenService.getSessionCookieName() + "="),
                csrfTokenService.getSessionCookieName());

        MvcResult logoutRes = mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + loginAccess)
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), loginCsrf)
                        .cookie(
                                new Cookie(csrfTokenService.getRefreshCookieName(), loginRt),
                                new Cookie(csrfTokenService.getSessionCookieName(), loginSid),
                                new Cookie(csrfTokenService.getCsrfCookieName(), loginCsrf)
                        ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        List<String> clearedCookies = logoutRes.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(clearedCookies).hasSize(3);
        assertThat(clearedCookies).allMatch(h -> h.contains("Max-Age=0"));
        assertThat(accessToken3).isNotBlank();
    }

    @Test
    void shouldSupportMobileBodyFlowLogoutAllAndRejectCrossFamilyReplayAndInactiveUsers() throws Exception {
        String email = uniqueEmail("mobile.multi");
        authService.register(
                new RegisterRequest(email, null, "StrongPass!99", "Mobile Multi", DevicePlatform.IOS),
                DevicePlatform.IOS,
                new ClientRequestMetadata("Expo", "127.0.0.1")
        );

        // Login on iOS -> returns refreshToken in body, zero auth cookies
        MvcResult iosLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!99\"}".formatted(email)))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.csrfToken").isEmpty())
                .andReturn();
        JsonNode iosData = objectMapper.readTree(iosLogin.getResponse().getContentAsString()).get("data");
        String iosAccess = iosData.get("accessToken").asString();
        String iosRt = iosData.get("refreshToken").asString();

        // Login on Android -> independent second token family
        MvcResult androidLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!99\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        String androidRt = objectMapper.readTree(androidLogin.getResponse().getContentAsString())
                .get("data").get("refreshToken").asString();

        // Login on Web (third family) -> test cross-family binding rejection against iOS/another Web family
        PreAuthCsrf webPre = fetchPreAuthCsrf();
        MvcResult webLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), webPre.token())
                        .cookie(webPre.sessionCookie(), webPre.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!99\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        String webRt = extractCookieValue(findSetCookie(
                webLogin.getResponse().getHeaders(HttpHeaders.SET_COOKIE),
                csrfTokenService.getRefreshCookieName() + "="
        ), csrfTokenService.getRefreshCookieName());

        // Create a different Web session family B and attempt to refresh webRt (family A) using family B's valid CSRF!
        UUID otherFamily = UUID.randomUUID();
        String otherSid = csrfTokenService.formatAuthSessionId(otherFamily);
        String otherCsrf = csrfTokenService.generateSignedToken(CsrfTokenService.CsrfContextType.AUTH_SESSION, otherSid);
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), otherCsrf)
                        .cookie(
                                new Cookie(csrfTokenService.getRefreshCookieName(), webRt),
                                new Cookie(csrfTokenService.getSessionCookieName(), otherSid),
                                new Cookie(csrfTokenService.getCsrfCookieName(), otherCsrf)
                        ))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));
        // Original webRt MUST remain unrevoked after rejected mismatch attempt
        assertThat(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256(webRt)).orElseThrow().isRevoked()).isFalse();

        // Single-device logout on iOS does NOT revoke Android or Web
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + iosAccess)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(iosRt)))
                .andExpect(status().isOk());

        MvcResult androidRefreshed = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(androidRt)))
                .andExpect(status().isOk())
                .andReturn();
        String androidRt2 = objectMapper.readTree(androidRefreshed.getResponse().getContentAsString())
                .get("data").get("refreshToken").asString();

        // Dynamic DB role promotion reflected on next refresh Access Token & /me
        UUID userId = UUID.fromString(iosData.get("user").get("id").asString());
        userService.assignRole(userId, RoleName.ADMIN);
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + iosAccess))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles", org.hamcrest.Matchers.hasItem("ADMIN")));

        // logout-all revokes remaining active families (register, Android & Web) and reports exact count
        mockMvc.perform(post("/api/v1/auth/logout-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + iosAccess)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revokedSessions").value(3));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(androidRt2)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("REFRESH_TOKEN_REUSED"));

        // Wrong password returns generic 401 INVALID_CREDENTIALS even after locking account; valid password returns 403
        transactionTemplate.executeWithoutResult(status -> {
            User user = userRepository.findByIdAndDeletedAtIsNull(userId).orElseThrow();
            user.setStatus(UserStatus.LOCKED);
            userRepository.save(user);
        });

        mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"WrongPassword!\"}".formatted(email)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CREDENTIALS"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!99\"}".formatted(email)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));
    }

    @Test
    void shouldHandleTwoConcurrentRefreshRequestsWithPessimisticLockAndGraceWindowWithoutRevokingFamily() throws Exception {
        String email = uniqueEmail("concurrent.rt");
        AuthSessionResult session = authService.register(
                new RegisterRequest(email, null, "StrongPass!99", "Concurrent Tester", DevicePlatform.IOS),
                DevicePlatform.IOS,
                new ClientRequestMetadata("Expo", "127.0.0.1")
        );

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startLatch = new CountDownLatch(1);

        Callable<Object> refreshTask = () -> {
            readyLatch.countDown();
            startLatch.await(5, TimeUnit.SECONDS);
            try {
                return authService.refresh(
                        session.rawRefreshToken(),
                        DevicePlatform.IOS,
                        null,
                        new ClientRequestMetadata("Expo", "127.0.0.1")
                );
            } catch (ConflictException ex) {
                return ex;
            }
        };

        Future<Object> f1 = pool.submit(refreshTask);
        Future<Object> f2 = pool.submit(refreshTask);
        assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();

        Object r1 = f1.get(10, TimeUnit.SECONDS);
        Object r2 = f2.get(10, TimeUnit.SECONDS);
        pool.shutdownNow();

        AuthSessionResult winner = null;
        ConflictException conflict = null;
        for (Object r : List.of(r1, r2)) {
            if (r instanceof AuthSessionResult successResult) {
                winner = successResult;
            } else if (r instanceof ConflictException conflictEx) {
                conflict = conflictEx;
            }
        }

        assertThat(winner).isNotNull();
        assertThat(conflict).isNotNull();
        assertThat(conflict.getErrorCode()).isEqualTo("REFRESH_CONCURRENT_CONFLICT");

        // Winning rotated token MUST still be active and refresh cleanly (family was NOT killed!)
        AuthSessionResult next = authService.refresh(
                winner.rawRefreshToken(),
                DevicePlatform.IOS,
                null,
                new ClientRequestMetadata("Expo", "127.0.0.1")
        );
        assertThat(next.tokenFamilyId()).isEqualTo(session.tokenFamilyId());
        assertThat(jwtService.parseAndValidateAccessToken(next.accessToken()).userId())
                .isEqualTo(session.user().id());
    }

    private String uniqueEmail(String prefix) {
        String email = prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn";
        createdEmails.add(email);
        return email;
    }

    private PreAuthCsrf fetchPreAuthCsrf() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN))
                .andExpect(status().isOk())
                .andReturn();
        List<String> cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        String sid = extractCookieValue(findSetCookie(cookies, csrfTokenService.getSessionCookieName() + "="),
                csrfTokenService.getSessionCookieName());
        String token = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("token").asString();
        return new PreAuthCsrf(
                token,
                new Cookie(csrfTokenService.getSessionCookieName(), sid),
                new Cookie(csrfTokenService.getCsrfCookieName(), token)
        );
    }

    private static String findSetCookie(List<String> headers, String prefix) {
        return headers.stream()
                .filter(h -> h.startsWith(prefix))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing Set-Cookie starting with " + prefix));
    }

    private static String extractCookieValue(String setCookieHeader, String name) {
        int start = name.length() + 1;
        int end = setCookieHeader.indexOf(';', start);
        return end >= 0 ? setCookieHeader.substring(start, end) : setCookieHeader.substring(start);
    }

    private record PreAuthCsrf(String token, Cookie sessionCookie, Cookie csrfCookie) {
    }
}
