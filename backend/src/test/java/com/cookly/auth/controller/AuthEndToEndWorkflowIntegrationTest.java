package com.cookly.auth.controller;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GooglePublicKeysManager;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.json.webtoken.JsonWebSignature;
import com.google.api.client.testing.http.MockHttpTransport;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.servlet.http.Cookie;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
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
@Import(AuthEndToEndWorkflowIntegrationTest.WorkflowAdminProbeController.class)
@TestPropertySource(properties = {
        "app.security.rate-limit.enabled=true",
        "app.security.rate-limit.hmac-secret=Y29va2x5LXRlc3Qtb25seS1yYXRlLWxpbWl0LWhtYWMta2V5LTIwMjYtMzJieXRlcyE=",
        "app.security.rate-limit.policies.login-ip.capacity=10",
        "app.security.rate-limit.policies.login-ip-email.capacity=2",
        "app.security.rate-limit.policies.login-ip-email.refill-rate-per-second=0.01",
        "app.mail.enabled=true",
        "spring.mail.host=smtp.cookly.test",
        "app.mail.from=no-reply@cookly.vn",
        "app.mail.frontend-url=https://cookly.vn",
        "app.security.verification.resend-cooldown-seconds=60",
        "app.oauth.google.enabled=true",
        "app.oauth.google.client-ids="
                + "web-client.cookly-test-only.apps.googleusercontent.com,"
                + "ios-client.cookly-test-only.apps.googleusercontent.com",
        "spring.datasource.hikari.maximum-pool-size=12"
})
class AuthEndToEndWorkflowIntegrationTest {

    private static final String TEST_ORIGIN = "http://localhost:3000";
    private static final String WEB_CLIENT_ID = "web-client.cookly-test-only.apps.googleusercontent.com";
    private static final String IOS_CLIENT_ID = "ios-client.cookly-test-only.apps.googleusercontent.com";
    private static final Pattern VERIFY_TOKEN_PATTERN = Pattern.compile("verify-email\\?token=([^\"&\\s]+)");
    private static final Pattern RESET_TOKEN_PATTERN = Pattern.compile("reset-password\\?token=([^\"&\\s]+)");
    private static final KeyPair TRUSTED_GOOGLE_KEYS = generateRsaKeyPair();
    private static final AtomicInteger IP_SEQ = new AtomicInteger(20);

    @TestConfiguration
    static class TestGoogleKeysConfig {
        @Bean
        @Primary
        public GooglePublicKeysManager workflowGooglePublicKeysManager(Clock clock) {
            return new RuntimeRsaPublicKeysManager(List.of(TRUSTED_GOOGLE_KEYS.getPublic()), clock);
        }
    }

    @RestController
    static class WorkflowAdminProbeController {
        @GetMapping("/api/v1/admin/workflow-probe")
        @PreAuthorize("hasRole('ADMIN')")
        public ResponseEntity<Map<String, String>> adminProbe() {
            return ResponseEntity.ok(Map.of("status", "ADMIN_OK"));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CsrfTokenService csrfTokenService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserService userService;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private UserAuthIdentityRepository userAuthIdentityRepository;

    @Autowired
    private NamedParameterJdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private JavaMailSender javaMailSender;

    private final List<String> createdEmails = new ArrayList<>();

    @BeforeEach
    void setUp() {
        reset(javaMailSender);
        when(javaMailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));
        jdbcTemplate.update("DELETE FROM rate_limit_buckets", new MapSqlParameterSource());
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM rate_limit_buckets", new MapSqlParameterSource());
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
    void workflow1And2And3And10_shouldCompleteWebAndMobileRegistrationVerifyLoginRefreshLogoutMultiDeviceAndRateLimit() throws Exception {
        String email = uniqueEmail("e2e.core");

        // Weak password rejected on /register consistently with password policy
        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"weakonly\",\"fullName\":\"Weak Chef\",\"devicePlatform\":\"IOS\"}".formatted(email)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("WEAK_PASSWORD"));

        // Workflow 1: Web Register -> Email Verify -> Web Login -> /me
        CsrfBundle pre1 = bootstrapPreAuth();
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), pre1.token())
                        .cookie(pre1.sessionCookie(), pre1.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!2026\",\"fullName\":\"Core Chef\",\"devicePlatform\":\"WEB\"}".formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.refreshToken").isEmpty())
                .andExpect(jsonPath("$.data.emailVerificationRequired").value(true))
                .andReturn();

        String regVerifyToken = captureLastEmailToken(VERIFY_TOKEN_PATTERN);
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\"}".formatted(regVerifyToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.emailVerified").value(true));

        // Workflow 2 (Web): Login -> Refresh -> Me -> Logout
        CsrfBundle preWebLogin = bootstrapPreAuth();
        MvcResult webLoginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), preWebLogin.token())
                        .cookie(preWebLogin.sessionCookie(), preWebLogin.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!2026\",\"devicePlatform\":\"WEB\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();

        Cookie webRt1 = extractNamedCookie(webLoginRes, csrfTokenService.getRefreshCookieName());
        Cookie webSid = extractNamedCookie(webLoginRes, csrfTokenService.getSessionCookieName());
        Cookie webCsrfCookie = extractNamedCookie(webLoginRes, csrfTokenService.getCsrfCookieName());
        String webAuthCsrf = objectMapper.readTree(webLoginRes.getResponse().getContentAsString())
                .path("data").path("csrfToken").asString();

        MvcResult webRefreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), webAuthCsrf)
                        .cookie(webRt1, webSid, webCsrfCookie)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.csrfToken").isEmpty())
                .andReturn();
        String webJwt = objectMapper.readTree(webRefreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
        Cookie webRt2 = extractNamedCookie(webRefreshRes, csrfTokenService.getRefreshCookieName());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + webJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.emailVerified").value(true))
                .andExpect(jsonPath("$.data.roles[0]").value("USER"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + webJwt)
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), webAuthCsrf)
                        .cookie(webRt2, webSid, webCsrfCookie))
                .andExpect(status().isOk())
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE,
                        Matchers.hasItem(Matchers.containsString("Max-Age=0"))));

        // Workflow 2 (Mobile) & Workflow 3 (Multi-device Web + IOS -> Logout-all)
        CsrfBundle preWebDev2 = bootstrapPreAuth();
        MvcResult webDev2 = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), preWebDev2.token())
                        .cookie(preWebDev2.sessionCookie(), preWebDev2.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!2026\",\"devicePlatform\":\"WEB\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        Cookie webDev2Rt = extractNamedCookie(webDev2, csrfTokenService.getRefreshCookieName());

        MvcResult mobileDev = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!2026\",\"devicePlatform\":\"IOS\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode mobileData = objectMapper.readTree(mobileDev.getResponse().getContentAsString()).path("data");
        String mobileJwt = mobileData.path("accessToken").asString();
        String mobileRt = mobileData.path("refreshToken").asString();

        mockMvc.perform(post("/api/v1/auth/logout-all")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + mobileJwt)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revokedSessions").value(Matchers.greaterThanOrEqualTo(2)));

        assertThat(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256(webDev2Rt.getValue())).orElseThrow().isRevoked()).isTrue();
        assertThat(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256(mobileRt)).orElseThrow().isRevoked()).isTrue();

        // Workflow 10: Exceed LOGIN_IP_EMAIL limit (capacity=2) -> HTTP 429 + Retry-After + uniform ErrorResponse
        String floodIp = nextIp();
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> { req.setRemoteAddr(floodIp); return req; })
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"%s\",\"password\":\"WrongPass!1\",\"devicePlatform\":\"IOS\"}".formatted(email)))
                    .andExpect(status().isUnauthorized());
        }
        MvcResult rateLimited = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr(floodIp); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!2026\",\"devicePlatform\":\"IOS\"}".formatted(email)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andReturn();
        assertThat(Long.parseLong(rateLimited.getResponse().getHeader(HttpHeaders.RETRY_AFTER))).isGreaterThanOrEqualTo(1L);
    }

    @Test
    void workflow4And5_shouldCompleteForgotResetAndChangePasswordWithInstantAuthVersionRevocation() throws Exception {
        String email = uniqueEmail("e2e.pw");
        registerMobileVerifiedUser(email, "InitialPass!2026");

        // Workflow 4: Forgot Password -> Reset Password -> Replay rejected -> Login with new password
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk());
        String resetToken = captureLastEmailToken(RESET_TOKEN_PATTERN);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","newPassword":"ResetPass!2026","confirmPassword":"ResetPass!2026"}
                                """.formatted(resetToken)))
                .andExpect(status().isOk());

        // Single-use reset replay rejected
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","newPassword":"ResetPass!9999","confirmPassword":"ResetPass!9999"}
                                """.formatted(resetToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_OR_EXPIRED_TOKEN"));

        // Workflow 5: Login with ResetPass -> ChangePassword -> old JWT rejected immediately (401 INVALID_ACCESS_TOKEN) -> login new
        MvcResult loginAfterReset = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"ResetPass!2026\",\"devicePlatform\":\"IOS\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        String jwtBeforeChange = objectMapper.readTree(loginAfterReset.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
        String rtBeforeChange = objectMapper.readTree(loginAfterReset.getResponse().getContentAsString())
                .path("data").path("refreshToken").asString();

        mockMvc.perform(post("/api/v1/auth/password/change")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtBeforeChange)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"ResetPass!2026","newPassword":"ChangedPass!2026","confirmPassword":"ChangedPass!2026"}
                                """))
                .andExpect(status().isOk());

        // Old unexpired JWT IMMEDIATELY invalidated by auth_version increment
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtBeforeChange))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));

        // Old refresh token revoked too
        assertThat(refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256(rtBeforeChange)).orElseThrow().isRevoked()).isTrue();

        // Login with new password succeeds
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"ChangedPass!2026\",\"devicePlatform\":\"IOS\"}".formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }

    @Test
    void workflow6And7_shouldCompleteGoogleOAuthWebMobileMeRefreshAndSafeLocalAccountLinking() throws Exception {
        long nowSec = Instant.now().getEpochSecond();

        // Workflow 6: Pure Google user -> Web Login -> /me -> Web Refresh -> Mobile Login
        String googleEmail = uniqueEmail("e2e.google");
        String googleSub = "google-sub-" + UUID.randomUUID();
        String webGoogleJwtId = signGoogleIdToken(WEB_CLIENT_ID, nowSec - 10, nowSec + 3600, googleSub, googleEmail, true);

        CsrfBundle pre = bootstrapPreAuth();
        MvcResult gWebRes = mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), pre.token())
                        .cookie(pre.sessionCookie(), pre.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + webGoogleJwtId + "\",\"devicePlatform\":\"WEB\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refreshToken").isEmpty())
                .andExpect(jsonPath("$.data.emailVerificationRequired").value(false))
                .andReturn();
        createdEmails.add(googleEmail);

        String gJwt = objectMapper.readTree(gWebRes.getResponse().getContentAsString()).path("data").path("accessToken").asString();
        String gCsrf = objectMapper.readTree(gWebRes.getResponse().getContentAsString()).path("data").path("csrfToken").asString();
        Cookie gRtCookie = extractNamedCookie(gWebRes, csrfTokenService.getRefreshCookieName());
        Cookie gSidCookie = extractNamedCookie(gWebRes, csrfTokenService.getSessionCookieName());
        Cookie gCsrfCookie = extractNamedCookie(gWebRes, csrfTokenService.getCsrfCookieName());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + gJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(googleEmail));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), gCsrf)
                        .cookie(gRtCookie, gSidCookie, gCsrfCookie)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        // Workflow 7: Unverified LOCAL account refuses auto-link (409 ACCOUNT_LINK_REQUIRES_VERIFICATION),
        // then after email/verify links cleanly into existing user!
        String linkEmail = uniqueEmail("e2e.link");
        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"LocalFirst!2026\",\"fullName\":\"Local Owner\",\"devicePlatform\":\"IOS\"}".formatted(linkEmail)))
                .andExpect(status().isCreated());
        createdEmails.add(linkEmail);
        String verifyToken = captureLastEmailToken(VERIFY_TOKEN_PATTERN);

        String linkSub = "google-link-" + UUID.randomUUID();
        String linkGoogleToken = signGoogleIdToken(IOS_CLIENT_ID, nowSec - 10, nowSec + 3600, linkSub, linkEmail, true);

        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + linkGoogleToken + "\",\"devicePlatform\":\"IOS\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LINK_REQUIRES_VERIFICATION"));

        // Verify local email, then link cleanly
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + verifyToken + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + linkGoogleToken + "\",\"devicePlatform\":\"IOS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty());

        User linkedUser = userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(linkEmail).orElseThrow();
        assertThat(userAuthIdentityRepository.existsByUserIdAndProvider(linkedUser.getId(), AuthProvider.LOCAL)).isTrue();
        assertThat(userAuthIdentityRepository.existsByUserIdAndProvider(linkedUser.getId(), AuthProvider.GOOGLE)).isTrue();
    }

    @Test
    void workflow8And9_shouldDenyUserAndAllowAdminOnRealActuatorAndAdminEndpoints() throws Exception {
        String normalEmail = uniqueEmail("e2e.user");
        String adminEmail = uniqueEmail("e2e.admin");

        registerMobileVerifiedUser(normalEmail, "StandardPass!2026");
        UUID adminId = registerMobileVerifiedUser(adminEmail, "AdminSecretPass!2026");
        transactionTemplate.executeWithoutResult(tx -> userService.assignRole(adminId, RoleName.ADMIN));

        MvcResult userLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StandardPass!2026\",\"devicePlatform\":\"IOS\"}".formatted(normalEmail)))
                .andExpect(status().isOk())
                .andReturn();
        String userJwt = objectMapper.readTree(userLogin.getResponse().getContentAsString()).path("data").path("accessToken").asString();

        MvcResult adminLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"AdminSecretPass!2026\",\"devicePlatform\":\"IOS\"}".formatted(adminEmail)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.roles", Matchers.hasItem("ADMIN")))
                .andReturn();
        String adminJwt = objectMapper.readTree(adminLogin.getResponse().getContentAsString()).path("data").path("accessToken").asString();

        // Workflow 8: Standard USER denied on real /actuator/info and /api/v1/admin/** with 403 FORBIDDEN
        mockMvc.perform(get("/actuator/info")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/admin/workflow-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));

        // Workflow 9: ADMIN authorized cleanly on real /actuator/info and /api/v1/admin/** (200 OK)
        mockMvc.perform(get("/actuator/info")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/workflow-probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ADMIN_OK"));
    }

    private UUID registerMobileVerifiedUser(String email, String password) throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","fullName":"Workflow User","devicePlatform":"IOS"}
                                """.formatted(email, password)))
                .andExpect(status().isCreated())
                .andReturn();
        String token = captureLastEmailToken(VERIFY_TOKEN_PATTERN);
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .with(req -> { req.setRemoteAddr(nextIp()); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk());
        return UUID.fromString(objectMapper.readTree(reg.getResponse().getContentAsString())
                .path("data").path("user").path("id").asString());
    }

    private String captureLastEmailToken(Pattern pattern) throws Exception {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender, atLeastOnce()).send(captor.capture());
        List<MimeMessage> messages = captor.getAllValues();
        String html = String.valueOf(messages.get(messages.size() - 1).getContent());
        Matcher matcher = pattern.matcher(html);
        assertThat(matcher.find()).isTrue();
        return URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
    }

    private CsrfBundle bootstrapPreAuth() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("token").asString();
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

    private static String signGoogleIdToken(
            String audience,
            long issuedAtSec,
            long expiresAtSec,
            String subject,
            String email,
            boolean emailVerified
    ) throws Exception {
        JsonWebSignature.Header header = new JsonWebSignature.Header()
                .setAlgorithm("RS256")
                .setType("JWT")
                .setKeyId("cookly-wp04f-kid");
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload()
                .setIssuer("https://accounts.google.com")
                .setAudience(audience)
                .setSubject(subject)
                .setEmail(email)
                .setEmailVerified(emailVerified)
                .setIssuedAtTimeSeconds(issuedAtSec)
                .setExpirationTimeSeconds(expiresAtSec)
                .set("name", "Google Workflow Chef");
        return JsonWebSignature.signUsingRsaSha256(TRUSTED_GOOGLE_KEYS.getPrivate(), GsonFactory.getDefaultInstance(), header, payload);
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

    private String uniqueEmail(String prefix) {
        String email = prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn";
        createdEmails.add(email);
        return email;
    }

    private static String nextIp() {
        int n = IP_SEQ.getAndIncrement();
        return "198.51." + ((n / 200) % 250) + "." + ((n % 200) + 1);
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
