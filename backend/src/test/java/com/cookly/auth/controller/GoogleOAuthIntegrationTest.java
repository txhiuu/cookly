package com.cookly.auth.controller;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.JwtService;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GooglePublicKeysManager;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.json.webtoken.JsonWebSignature;
import com.google.api.client.testing.http.MockHttpTransport;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.oauth.google.enabled=true",
        "app.oauth.google.client-ids="
                + "web-client.cookly-test-only.apps.googleusercontent.com,"
                + "ios-client.cookly-test-only.apps.googleusercontent.com,"
                + "android-client.cookly-test-only.apps.googleusercontent.com",
        "app.oauth.google.clock-skew-seconds=30",
        "spring.mail.host=smtp.cookly.test",
        "app.mail.enabled=true",
        "app.mail.from=no-reply@cookly.vn",
        "app.mail.frontend-url=https://cookly.vn"
})
class GoogleOAuthIntegrationTest {

    private static final String WEB_CLIENT_ID = "web-client.cookly-test-only.apps.googleusercontent.com";
    private static final String IOS_CLIENT_ID = "ios-client.cookly-test-only.apps.googleusercontent.com";
    private static final String ANDROID_CLIENT_ID = "android-client.cookly-test-only.apps.googleusercontent.com";
    private static final Pattern RESET_TOKEN_PATTERN = Pattern.compile("reset-password\\?token=([^\"&\\s]+)");

    private static final KeyPair TRUSTED_GOOGLE_KEYS = generateRsaKeyPair();
    private static final KeyPair UNTRUSTED_GOOGLE_KEYS = generateRsaKeyPair();

    @TestConfiguration
    static class TestGoogleKeysConfig {

        @Bean
        @Primary
        public GooglePublicKeysManager testGooglePublicKeysManager(Clock clock) {
            return new RuntimeRsaPublicKeysManager(List.of(TRUSTED_GOOGLE_KEYS.getPublic()), clock);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CsrfTokenService csrfTokenService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserAuthIdentityRepository userAuthIdentityRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private JavaMailSender javaMailSender;

    private final List<UUID> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUpMailSender() {
        reset(javaMailSender);
        when(javaMailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));
    }

    @AfterEach
    void cleanUp() {
        transactionTemplate.executeWithoutResult(status -> {
            for (UUID userId : createdUserIds) {
                userRepository.findById(userId).ifPresent(user -> {
                    userRepository.delete(user);
                    userRepository.flush();
                });
            }
        });
        createdUserIds.clear();
    }

    @Test
    void shouldLoginNewGoogleUserAcrossWebCookieAndMobileReuseExistingSubAndRespectAuthVersion() throws Exception {
        String email = uniqueEmail("google.unified");
        String sub = "google-sub-" + UUID.randomUUID();
        long nowSec = Instant.now().getEpochSecond();

        // 1. Web login with Signed PRE_AUTH CSRF + Origin -> issues HttpOnly cookie + AUTH_SESSION CSRF, null body refreshToken
        CsrfBundle preAuth = bootstrapPreAuth("http://localhost:3000");
        String webIdToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec - 10, nowSec + 3600, sub, email, Boolean.TRUE, "Google Chef", "https://lh3.googleusercontent.com/a/chef"
        );

        MvcResult webRes = mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", preAuth.token())
                        .cookie(preAuth.sessionCookie(), preAuth.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "%s",
                                  "devicePlatform": "WEB"
                                }
                                """.formatted(webIdToken)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.data.csrfToken").isNotEmpty())
                .andExpect(jsonPath("$.data.emailVerificationRequired").value(false))
                .andExpect(jsonPath("$.data.user.email").value(email))
                .andExpect(jsonPath("$.data.user.emailVerified").value(true))
                .andExpect(jsonPath("$.data.user.roles[0]").value("USER"))
                .andReturn();

        JsonNode webData = objectMapper.readTree(webRes.getResponse().getContentAsString()).get("data");
        UUID userId = UUID.fromString(webData.get("user").get("id").asString());
        createdUserIds.add(userId);
        String webAt = webData.get("accessToken").asString();
        String webAuthCsrf = webData.get("csrfToken").asString();
        assertThat(webAuthCsrf).startsWith("v1.auth.");
        assertThat(jwtService.extractAuthVersion(webAt)).isZero();

        User createdUser = userRepository.findWithRolesByIdAndDeletedAtIsNull(userId).orElseThrow();
        assertThat(createdUser.getPasswordHash()).isNull();
        assertThat(createdUser.isEmailVerified()).isTrue();
        UserAuthIdentity googleIdentity = userAuthIdentityRepository
                .findByProviderAndProviderUserId(AuthProvider.GOOGLE, sub)
                .orElseThrow();
        assertThat(googleIdentity.getUser().getId()).isEqualTo(userId);

        // Verify SHA-256 refresh token persisted cleanly in PostgreSQL and Web refresh rotation preserves AUTH_SESSION CSRF
        Cookie webRefreshCookie = extractNamedCookie(webRes, csrfTokenService.getRefreshCookieName());
        Cookie webSidCookie = extractNamedCookie(webRes, csrfTokenService.getSessionCookieName());
        Cookie webCsrfCookie = extractNamedCookie(webRes, csrfTokenService.getCsrfCookieName());
        List<RefreshToken> dbTokens = refreshTokenRepository.findAllByUserIdOrderByCreatedAtAsc(userId);
        assertThat(dbTokens).hasSize(1);
        assertThat(dbTokens.get(0).getTokenHash()).isEqualTo(TokenHashUtils.sha256(webRefreshCookie.getValue()));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", webAuthCsrf)
                        .cookie(webRefreshCookie, webSidCookie, webCsrfCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

        // 2. Mobile ANDROID login for SAME Google sub -> reuses same userId, returns JSON body refreshToken without Set-Cookie
        String androidIdToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "accounts.google.com", ANDROID_CLIENT_ID,
                nowSec - 10, nowSec + 3600, sub, email, Boolean.TRUE, "Google Chef", null
        );
        MvcResult mobileRes = mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "%s"
                                }
                                """.formatted(androidIdToken)))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.csrfToken").doesNotExist())
                .andExpect(jsonPath("$.data.user.id").value(userId.toString()))
                .andReturn();

        JsonNode mobileData = objectMapper.readTree(mobileRes.getResponse().getContentAsString()).get("data");
        String mobileAt = mobileData.get("accessToken").asString();
        String mobileRt = mobileData.get("refreshToken").asString();
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(mobileRt)))
                .andExpect(status().isOk());

        // 3. auth_version invalidation & immediate Google re-login: set local password via forgot/reset -> auth_version=1
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\"}".formatted(email)))
                .andExpect(status().isOk());
        ArgumentCaptor<MimeMessage> mailCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender, atLeastOnce()).send(mailCaptor.capture());
        String resetToken = extractToken(mailCaptor.getValue(), RESET_TOKEN_PATTERN);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"newPassword\":\"GoogleNowHasPass!99\"}".formatted(resetToken)))
                .andExpect(status().isOk());

        // Old Google Access Tokens immediately rejected (401 INVALID_ACCESS_TOKEN)
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + mobileAt))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));
        // Standard USER Google token must also be denied ADMIN route before auth_version change (using newly minted token below)

        // New Google login mints JWT with auth_version=1 which works immediately
        String freshIosToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", IOS_CLIENT_ID,
                nowSec, nowSec + 3600, sub, email, Boolean.TRUE, "Google Chef", null
        );
        MvcResult reLogin = mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(freshIosToken)))
                .andExpect(status().isOk())
                .andReturn();
        String newAt = objectMapper.readTree(reLogin.getResponse().getContentAsString())
                .get("data").get("accessToken").asString();
        assertThat(jwtService.extractAuthVersion(newAt)).isEqualTo(1L);
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + newAt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/rbac-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + newAt))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldLinkVerifiedLocalAdminAccountBlockPreAccountHijackingAndRejectLockedDisabledDeleted() throws Exception {
        long nowSec = Instant.now().getEpochSecond();

        // 1. Unverified LOCAL user -> blocked with 409 ACCOUNT_LINK_REQUIRES_VERIFICATION
        String unverifiedEmail = uniqueEmail("local.unverified");
        User unverifiedLocal = createDirectUser(unverifiedEmail, "LocalPass!99", UserStatus.ACTIVE, false, false, RoleName.USER);
        String hijackToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", IOS_CLIENT_ID,
                nowSec - 10, nowSec + 3600, "sub-hijack-" + UUID.randomUUID(), unverifiedEmail, Boolean.TRUE, "Hijack", null
        );
        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(hijackToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LINK_REQUIRES_VERIFICATION"));
        assertThat(userAuthIdentityRepository.existsByUserIdAndProvider(unverifiedLocal.getId(), AuthProvider.GOOGLE)).isFalse();
        assertThat(refreshTokenRepository.findAllByUserIdOrderByCreatedAtAsc(unverifiedLocal.getId())).isEmpty();

        // 2. Verified LOCAL user with ADMIN role -> auto-links GOOGLE identity to same user and preserves DB ADMIN role
        String verifiedAdminEmail = uniqueEmail("local.verified.admin");
        User verifiedAdmin = createDirectUser(verifiedAdminEmail, "AdminPass!99", UserStatus.ACTIVE, true, false, RoleName.USER, RoleName.ADMIN);
        String adminGoogleSub = "sub-admin-" + UUID.randomUUID();
        String adminToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec - 10, nowSec + 3600, adminGoogleSub, verifiedAdminEmail.toUpperCase(), Boolean.TRUE, "Chef Admin", null
        );
        MvcResult linkedRes = mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.id").value(verifiedAdmin.getId().toString()))
                .andReturn();
        String adminJwt = objectMapper.readTree(linkedRes.getResponse().getContentAsString())
                .get("data").get("accessToken").asString();
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles", org.hamcrest.Matchers.containsInAnyOrder("USER", "ADMIN")));
        mockMvc.perform(get("/api/v1/admin/rbac-check").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isNotFound());

        // Different Google subject attempting to claim the already-linked email -> 409 GOOGLE_ACCOUNT_MISMATCH
        String otherGoogleSubToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", IOS_CLIENT_ID,
                nowSec - 10, nowSec + 3600, "sub-other-" + UUID.randomUUID(), verifiedAdminEmail, Boolean.TRUE, "Other", null
        );
        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(otherGoogleSubToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("GOOGLE_ACCOUNT_MISMATCH"));

        // 3. LOCKED, DISABLED, soft-deleted linked user rejections
        User lockedGoogleUser = createDirectUser(uniqueEmail("google.locked"), null, UserStatus.LOCKED, true, false, RoleName.USER);
        String lockedSub = "sub-locked-" + UUID.randomUUID();
        transactionTemplate.executeWithoutResult(tx -> userAuthIdentityRepository.save(
                new UserAuthIdentity(lockedGoogleUser, AuthProvider.GOOGLE, lockedSub, lockedGoogleUser.getEmail(), Instant.now())
        ));
        String lockedToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", IOS_CLIENT_ID,
                nowSec - 10, nowSec + 3600, lockedSub, lockedGoogleUser.getEmail(), Boolean.TRUE, "Locked", null
        );
        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(lockedToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));

        User disabledUser = createDirectUser(uniqueEmail("google.disabled"), null, UserStatus.DISABLED, true, false, RoleName.USER);
        String disabledToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", IOS_CLIENT_ID,
                nowSec - 10, nowSec + 3600, "sub-dis-" + UUID.randomUUID(), disabledUser.getEmail(), Boolean.TRUE, "Disabled", null
        );
        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(disabledToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_DISABLED"));

        User deletedUser = createDirectUser(uniqueEmail("google.deleted"), null, UserStatus.ACTIVE, true, true, RoleName.USER);
        String deletedToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", IOS_CLIENT_ID,
                nowSec - 10, nowSec + 3600, "sub-del-" + UUID.randomUUID(), deletedUser.getEmail(), Boolean.TRUE, "Deleted", null
        );
        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(deletedToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_UNAVAILABLE"));
    }

    @Test
    void shouldHandleConcurrentFirstTimeGoogleLoginsWithoutDuplicateUsersOrIdentities() throws Exception {
        String raceEmail = uniqueEmail("google.race");
        String raceSub = "sub-race-" + UUID.randomUUID();
        long nowSec = Instant.now().getEpochSecond();
        String idToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", ANDROID_CLIENT_ID,
                nowSec - 10, nowSec + 3600, raceSub, raceEmail, Boolean.TRUE, "Concurrent Google", null
        );

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<MvcResult> loginTask = () -> {
            ready.countDown();
            start.await();
            return mockMvc.perform(post("/api/v1/auth/oauth/google")
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"idToken\":\"%s\"}".formatted(idToken)))
                    .andReturn();
        };

        List<UUID> returnedUserIds = new ArrayList<>();
        try {
            Future<MvcResult> f1 = executor.submit(loginTask);
            Future<MvcResult> f2 = executor.submit(loginTask);
            ready.await();
            start.countDown();

            MvcResult r1 = f1.get();
            MvcResult r2 = f2.get();
            assertThat(r1.getResponse().getStatus()).isEqualTo(200);
            assertThat(r2.getResponse().getStatus()).isEqualTo(200);

            returnedUserIds.add(UUID.fromString(objectMapper.readTree(r1.getResponse().getContentAsString())
                    .get("data").get("user").get("id").asString()));
            returnedUserIds.add(UUID.fromString(objectMapper.readTree(r2.getResponse().getContentAsString())
                    .get("data").get("user").get("id").asString()));
        } finally {
            executor.shutdownNow();
        }

        UUID resolvedUserId = returnedUserIds.get(0);
        createdUserIds.add(resolvedUserId);
        assertThat(returnedUserIds.get(1)).isEqualTo(resolvedUserId);
        assertThat(userRepository.findWithRolesByEmailIgnoreCase(raceEmail)).isPresent();
        assertThat(userAuthIdentityRepository.findByProviderAndProviderUserId(AuthProvider.GOOGLE, raceSub)).isPresent();
        assertThat(refreshTokenRepository.findAllByUserIdOrderByCreatedAtAsc(resolvedUserId)).hasSize(2);
    }

    @Test
    void shouldRejectInvalidCryptoClaimsMissingCsrfOrDisallowedOriginAtEndpoint() throws Exception {
        long nowSec = Instant.now().getEpochSecond();
        String wrongSigToken = signGoogleIdToken(
                UNTRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec - 10, nowSec + 3600, "sub-wrong", "wrong.sig@gmail.com", Boolean.TRUE, "Wrong", null
        );
        String expiredToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", IOS_CLIENT_ID,
                nowSec - 1200, nowSec - 120, "sub-exp", "expired@gmail.com", Boolean.TRUE, "Expired", null
        );
        String unverifiedGoogleEmailToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", IOS_CLIENT_ID,
                nowSec - 10, nowSec + 3600, "sub-unver", "unverified@gmail.com", Boolean.FALSE, "Unverified", null
        );

        for (String badToken : List.of(wrongSigToken, expiredToken, unverifiedGoogleEmailToken, "malformed.jwt.value")) {
            mockMvc.perform(post("/api/v1/auth/oauth/google")
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"idToken\":\"%s\"}".formatted(badToken)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_GOOGLE_TOKEN"));
        }

        // Web missing CSRF -> 403 CSRF_TOKEN_INVALID; Mobile cookie spoofing -> 400
        String validToken = signGoogleIdToken(
                TRUSTED_GOOGLE_KEYS.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec - 10, nowSec + 3600, "sub-csrf", uniqueEmail("google.csrf"), Boolean.TRUE, "Csrf", null
        );
        CsrfBundle preAuth = bootstrapPreAuth("http://localhost:3000");
        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .cookie(preAuth.sessionCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(validToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(HttpHeaders.ORIGIN, "https://evil.cookly.vn")
                        .header("X-CSRF-TOKEN", preAuth.token())
                        .cookie(preAuth.sessionCookie(), preAuth.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\"}".formatted(validToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ORIGIN_NOT_ALLOWED"));

        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"%s\",\"devicePlatform\":\"IOS\"}".formatted(validToken)))
                .andExpect(status().isBadRequest());
    }

    private User createDirectUser(
            String email,
            String rawPassword,
            UserStatus status,
            boolean emailVerified,
            boolean softDeleted,
            RoleName... roleNames
    ) {
        return transactionTemplate.execute(tx -> {
            String encoded = rawPassword == null ? null : passwordEncoder.encode(rawPassword);
            User user = new User(email, null, encoded, "Direct Test User");
            user.setStatus(status);
            if (emailVerified) {
                user.markEmailVerified(Instant.now());
            }
            if (softDeleted) {
                user.softDelete();
            }
            for (RoleName roleName : roleNames) {
                Role role = roleRepository.findByName(roleName).orElseThrow();
                user.assignRole(role);
            }
            User saved = userRepository.saveAndFlush(user);
            createdUserIds.add(saved.getId());
            return saved;
        });
    }

    private CsrfBundle bootstrapPreAuth(String origin) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, origin))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("token").asString();
        return new CsrfBundle(
                token,
                extractNamedCookie(result, csrfTokenService.getSessionCookieName()),
                extractNamedCookie(result, csrfTokenService.getCsrfCookieName())
        );
    }

    private static Cookie extractNamedCookie(MvcResult result, String cookieName) {
        for (String setCookie : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
            if (setCookie.startsWith(cookieName + "=")) {
                int eqIdx = setCookie.indexOf('=');
                int semiIdx = setCookie.indexOf(';', eqIdx + 1);
                String value = semiIdx > 0
                        ? setCookie.substring(eqIdx + 1, semiIdx)
                        : setCookie.substring(eqIdx + 1);
                return new Cookie(cookieName, value);
            }
        }
        throw new AssertionError("Missing Set-Cookie header for " + cookieName);
    }

    private static String extractToken(MimeMessage message, Pattern pattern) throws Exception {
        String html = String.valueOf(message.getContent());
        Matcher matcher = pattern.matcher(html);
        assertThat(matcher.find()).as("Expected token link matching " + pattern).isTrue();
        return URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
    }

    private static String signGoogleIdToken(
            PrivateKey privateKey,
            String issuer,
            String audience,
            Long issuedAtSeconds,
            Long expirationSeconds,
            String subject,
            String email,
            Boolean emailVerified,
            String name,
            String picture
    ) throws Exception {
        JsonWebSignature.Header header = new JsonWebSignature.Header()
                .setAlgorithm("RS256")
                .setType("JWT")
                .setKeyId("cookly-it-kid-1");

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload()
                .setIssuer(issuer)
                .setAudience(audience)
                .setSubject(subject)
                .setEmail(email)
                .setEmailVerified(emailVerified)
                .setIssuedAtTimeSeconds(issuedAtSeconds)
                .setExpirationTimeSeconds(expirationSeconds);
        if (name != null) {
            payload.set("name", name);
        }
        if (picture != null) {
            payload.set("picture", picture);
        }
        return JsonWebSignature.signUsingRsaSha256(privateKey, GsonFactory.getDefaultInstance(), header, payload);
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            return gen.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn";
    }

    private record CsrfBundle(String token, Cookie sessionCookie, Cookie csrfCookie) {
    }

    private static final class RuntimeRsaPublicKeysManager extends GooglePublicKeysManager {

        private final List<PublicKey> runtimeKeys;

        private RuntimeRsaPublicKeysManager(List<PublicKey> runtimeKeys, Clock clock) {
            super(new Builder(new MockHttpTransport(), GsonFactory.getDefaultInstance()).setClock(clock::millis));
            this.runtimeKeys = List.copyOf(runtimeKeys);
            ReflectionTestUtils.setField(this, "publicKeys", this.runtimeKeys);
            ReflectionTestUtils.setField(this, "expirationTimeMilliseconds", Long.MAX_VALUE);
        }

        @Override
        public GooglePublicKeysManager refresh() {
            ReflectionTestUtils.setField(this, "publicKeys", this.runtimeKeys);
            ReflectionTestUtils.setField(this, "expirationTimeMilliseconds", Long.MAX_VALUE);
            return this;
        }
    }
}
