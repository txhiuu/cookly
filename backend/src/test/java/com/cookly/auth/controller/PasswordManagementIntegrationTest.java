package com.cookly.auth.controller;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.AuthVerificationToken;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.entity.VerificationTokenType;
import com.cookly.auth.repository.AuthVerificationTokenRepository;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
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
@TestPropertySource(properties = {
        "spring.mail.host=smtp.cookly.test",
        "app.mail.enabled=true",
        "app.mail.from=no-reply@cookly.vn",
        "app.mail.frontend-url=https://cookly.vn",
        "app.security.verification.email-expiration-seconds=86400",
        "app.security.verification.password-reset-expiration-seconds=900",
        "app.security.verification.resend-cooldown-seconds=60"
})
class PasswordManagementIntegrationTest {

    private static final Pattern VERIFY_TOKEN_PATTERN = Pattern.compile("verify-email\\?token=([^\"&\\s]+)");
    private static final Pattern RESET_TOKEN_PATTERN = Pattern.compile("reset-password\\?token=([^\"&\\s]+)");
    private static final String NEUTRAL_FORGOT_MESSAGE =
            "If an account matches this email, a password reset link has been sent.";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CsrfTokenService csrfTokenService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private AuthVerificationTokenRepository verificationTokenRepository;

    @Autowired
    private UserAuthIdentityRepository userAuthIdentityRepository;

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
    void cleanUpUsers() {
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
    void shouldPreventUserEnumerationOnForgotPasswordAcrossMissingSoftDeletedLockedDisabledAndCooldown() throws Exception {
        String missingEmail = "missing." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn";
        String lockedEmail = uniqueEmail("pw.locked");
        String disabledEmail = uniqueEmail("pw.disabled");
        String deletedEmail = uniqueEmail("pw.deleted");
        String activeEmail = uniqueEmail("pw.active");

        createDirectUser(lockedEmail, "StrongPass!99", UserStatus.LOCKED, false);
        createDirectUser(disabledEmail, "StrongPass!99", UserStatus.DISABLED, false);
        createDirectUser(deletedEmail, "StrongPass!99", UserStatus.ACTIVE, true);
        createDirectUser(activeEmail, "StrongPass!99", UserStatus.ACTIVE, false);

        for (String targetEmail : List.of(missingEmail, lockedEmail, disabledEmail, deletedEmail)) {
            mockMvc.perform(post("/api/v1/auth/password/forgot")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"%s\"}".formatted(targetEmail)))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.message").value(NEUTRAL_FORGOT_MESSAGE))
                    .andExpect(jsonPath("$.data").doesNotExist());
        }
        verify(javaMailSender, never()).send(any(MimeMessage.class));

        // Active user triggers 1st password reset email; repeat within 60s returns exact same neutral 200 without resending
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\"}".formatted(activeEmail.toUpperCase())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(NEUTRAL_FORGOT_MESSAGE));
        verify(javaMailSender, times(1)).send(any(MimeMessage.class));

        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\"}".formatted(activeEmail)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(NEUTRAL_FORGOT_MESSAGE));
        verify(javaMailSender, times(1)).send(any(MimeMessage.class));
    }

    @Test
    void shouldCompleteForgotResetConcurrencySingleUseAndImmediatelyInvalidateAllTokens() throws Exception {
        String email = uniqueEmail("pw.reset.e2e");

        // Register mobile session (AT_mob, RT_mob, sends EMAIL_VERIFICATION email #1)
        MvcResult mobileRegister = mockMvc.perform(post("/api/v1/auth/register")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "StrongPass!99",
                                  "fullName": "Reset Flow User"
                                }
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode mobileRegData = objectMapper.readTree(mobileRegister.getResponse().getContentAsString()).get("data");
        String atMobile = mobileRegData.get("accessToken").asString();
        String rtMobile = mobileRegData.get("refreshToken").asString();
        UUID userId = UUID.fromString(mobileRegData.get("user").get("id").asString());
        createdUserIds.add(userId);

        // Login second device via Web Cookie + PRE_AUTH CSRF (AT_web, RT_web, sends EMAIL_VERIFICATION email #2)
        CsrfBundle preAuth = bootstrapPreAuth("http://localhost:3000");
        MvcResult webLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", preAuth.token())
                        .cookie(preAuth.sessionCookie(), preAuth.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!99\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        String atWeb = objectMapper.readTree(webLogin.getResponse().getContentAsString())
                .get("data").get("accessToken").asString();

        // Both Access Tokens initially succeed on /me
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + atMobile))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + atWeb))
                .andExpect(status().isOk());

        // Trigger /forgot (sends email #3 with PASSWORD_RESET link even while email_verified=false)
        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\"}".formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(NEUTRAL_FORGOT_MESSAGE));

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender, times(3)).send(captor.capture());
        List<MimeMessage> sentMails = captor.getAllValues();
        String rawVerifyToken = extractToken(sentMails.get(1), VERIFY_TOKEN_PATTERN);
        String rawResetToken = extractToken(sentMails.get(2), RESET_TOKEN_PATTERN);

        // Verify SHA-256 digest & type in PostgreSQL (raw token never stored)
        AuthVerificationToken dbResetToken = verificationTokenRepository
                .findByTokenHash(TokenHashUtils.sha256(rawResetToken))
                .orElseThrow();
        assertThat(dbResetToken.getTokenType()).isEqualTo(VerificationTokenType.PASSWORD_RESET);
        assertThat(dbResetToken.getTokenHash()).isNotEqualTo(rawResetToken);
        assertThat(dbResetToken.getExpiresAt())
                .isAfter(Instant.now().plusSeconds(840))
                .isBefore(Instant.now().plusSeconds(920));

        // Token type isolation: /email/verify rejects PASSWORD_RESET token; /password/reset rejects EMAIL_VERIFICATION token
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\"}".formatted(rawResetToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_OR_EXPIRED_TOKEN"));

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"newPassword\":\"BrandNew!99\"}".formatted(rawVerifyToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_OR_EXPIRED_TOKEN"));

        // Weak password is rejected WITHOUT consuming valid reset token
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"newPassword\":\"weak\"}".formatted(rawResetToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("WEAK_PASSWORD"));
        assertThat(verificationTokenRepository.findById(dbResetToken.getId()).orElseThrow().isUsed()).isFalse();

        // Concurrent single-use PESSIMISTIC_WRITE test: two simultaneous reset requests with the SAME valid token
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> resetTask = () -> {
            ready.countDown();
            start.await();
            MvcResult res = mockMvc.perform(post("/api/v1/auth/password/reset")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"%s\",\"newPassword\":\"ResetStrong!99\",\"confirmPassword\":\"ResetStrong!99\"}"
                                    .formatted(rawResetToken)))
                    .andReturn();
            return res.getResponse().getStatus();
        };
        try {
            Future<Integer> f1 = executor.submit(resetTask);
            Future<Integer> f2 = executor.submit(resetTask);
            ready.await();
            start.countDown();
            List<Integer> statuses = List.of(f1.get(), f2.get());
            assertThat(statuses).containsExactlyInAnyOrder(200, 400);
        } finally {
            executor.shutdownNow();
        }

        // Verify password updated, auth_version incremented, email_verified NOT bypassed, and all refresh tokens revoked
        User afterReset = userRepository.findById(userId).orElseThrow();
        assertThat(afterReset.getAuthVersion()).isEqualTo(1L);
        assertThat(afterReset.isEmailVerified()).isFalse();
        assertThat(passwordEncoder.matches("ResetStrong!99", afterReset.getPasswordHash())).isTrue();

        List<RefreshToken> allTokens = refreshTokenRepository.findAllByUserIdOrderByCreatedAtAsc(userId);
        assertThat(allTokens).hasSize(2);
        assertThat(allTokens).allSatisfy(rt -> {
            assertThat(rt.isRevoked()).isTrue();
            assertThat(rt.getRevokedReason()).isEqualTo(RefreshToken.REASON_PASSWORD_RESET);
        });

        // Old Access Tokens & old Refresh Token MUST be rejected immediately (within same second)
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + atMobile))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + atWeb))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(rtMobile)))
                .andExpect(status().isUnauthorized());

        // Immediate login with new password mints JWT carrying auth_version=1 that works right away
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"StrongPass!99\"}".formatted(email)))
                .andExpect(status().isUnauthorized());

        MvcResult reLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"ResetStrong!99\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        String newAccessToken = objectMapper.readTree(reLogin.getResponse().getContentAsString())
                .get("data").get("accessToken").asString();
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + newAccessToken))
                .andExpect(status().isOk());

        // Expired token rejected cleanly without changing password or auth_version
        String expiredRaw = TokenHashUtils.generateOpaqueToken();
        transactionTemplate.executeWithoutResult(status -> verificationTokenRepository.save(
                new AuthVerificationToken(
                        afterReset,
                        TokenHashUtils.sha256(expiredRaw),
                        VerificationTokenType.PASSWORD_RESET,
                        Instant.now().minusSeconds(10)
                )
        ));
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"newPassword\":\"AnotherPass!99\"}".formatted(expiredRaw)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_OR_EXPIRED_TOKEN"));
        assertThat(userRepository.findById(userId).orElseThrow().getAuthVersion()).isEqualTo(1L);
    }

    @Test
    void shouldEnforceChangePasswordSecurityAndInvalidateAllSessionsImmediately() throws Exception {
        User victim = createDirectUser(uniqueEmail("pw.victim"), "VictimPass!99", UserStatus.ACTIVE, false);
        String callerEmail = uniqueEmail("pw.caller");

        // Mobile + Web login for caller
        MvcResult mobReg = mockMvc.perform(post("/api/v1/auth/register")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "CallerPass!99",
                                  "fullName": "Caller User"
                                }
                                """.formatted(callerEmail)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode mobData = objectMapper.readTree(mobReg.getResponse().getContentAsString()).get("data");
        String callerId = mobData.get("user").get("id").asString();
        createdUserIds.add(UUID.fromString(callerId));
        String atMob = mobData.get("accessToken").asString();
        String rtMob = mobData.get("refreshToken").asString();

        CsrfBundle preAuth = bootstrapPreAuth("http://localhost:3000");
        MvcResult webLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", preAuth.token())
                        .cookie(preAuth.sessionCookie(), preAuth.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"CallerPass!99\"}".formatted(callerEmail)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode webData = objectMapper.readTree(webLogin.getResponse().getContentAsString()).get("data");
        String atWeb = webData.get("accessToken").asString();
        String webAuthCsrf = webData.get("csrfToken").asString();
        Cookie webRefreshCookie = extractNamedCookie(webLogin, csrfTokenService.getRefreshCookieName());
        Cookie webSidCookie = extractNamedCookie(webLogin, csrfTokenService.getSessionCookieName());
        Cookie webCsrfCookie = extractNamedCookie(webLogin, csrfTokenService.getCsrfCookieName());

        // Validation / Security error matrix
        mockMvc.perform(post("/api/v1/auth/password/change")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"CallerPass!99\",\"newPassword\":\"Changed!99\",\"confirmPassword\":\"Changed!99\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + atWeb)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .cookie(webRefreshCookie, webSidCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"CallerPass!99\",\"newPassword\":\"Changed!99\",\"confirmPassword\":\"Changed!99\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        mockMvc.perform(post("/api/v1/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + atMob)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"WrongPass!99\",\"newPassword\":\"Changed!99\",\"confirmPassword\":\"Changed!99\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CURRENT_PASSWORD"));

        mockMvc.perform(post("/api/v1/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + atMob)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"CallerPass!99\",\"newPassword\":\"CallerPass!99\",\"confirmPassword\":\"CallerPass!99\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("PASSWORD_SAME_AS_OLD"));

        mockMvc.perform(post("/api/v1/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + atMob)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"CallerPass!99\",\"newPassword\":\"Changed!99\",\"confirmPassword\":\"Mismatch!99\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("PASSWORD_CONFIRMATION_MISMATCH"));

        // Attempt userId tampering in JSON payload: victim stays untouched, authenticated caller changes own password & clears Web cookies
        MvcResult changed = mockMvc.perform(post("/api/v1/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + atWeb)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", webAuthCsrf)
                        .cookie(webRefreshCookie, webSidCookie, webCsrfCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "userId": "%s",
                                  "currentPassword": "CallerPass!99",
                                  "newPassword": "ChangedStrong!99",
                                  "confirmPassword": "ChangedStrong!99"
                                }
                                """.formatted(victim.getId())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        assertThat(changed.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .anyMatch(header -> header.startsWith(csrfTokenService.getRefreshCookieName() + "=;") && header.contains("Max-Age=0"));

        User victimReloaded = userRepository.findById(victim.getId()).orElseThrow();
        assertThat(victimReloaded.getAuthVersion()).isZero();
        assertThat(passwordEncoder.matches("VictimPass!99", victimReloaded.getPasswordHash())).isTrue();

        UUID callerUuid = UUID.fromString(callerId);
        User callerReloaded = userRepository.findById(callerUuid).orElseThrow();
        assertThat(callerReloaded.getAuthVersion()).isEqualTo(1L);
        assertThat(passwordEncoder.matches("ChangedStrong!99", callerReloaded.getPasswordHash())).isTrue();

        assertThat(refreshTokenRepository.findAllByUserIdOrderByCreatedAtAsc(callerUuid))
                .hasSize(2)
                .allSatisfy(rt -> {
                    assertThat(rt.isRevoked()).isTrue();
                    assertThat(rt.getRevokedReason()).isEqualTo(RefreshToken.REASON_PASSWORD_CHANGED);
                });

        // Both old Web & Mobile Access Tokens + Mobile Refresh Token immediately fail
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + atMob))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + atWeb))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));
        mockMvc.perform(post("/api/v1/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + atMob)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"ChangedStrong!99\",\"newPassword\":\"SecondChange!99\",\"confirmPassword\":\"SecondChange!99\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"%s\"}".formatted(rtMob)))
                .andExpect(status().isUnauthorized());

        // Re-login immediately with new password -> valid Access Token with auth_version=1 works immediately
        MvcResult relogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"ChangedStrong!99\"}".formatted(callerEmail)))
                .andExpect(status().isOk())
                .andReturn();
        String newAt = objectMapper.readTree(relogin.getResponse().getContentAsString())
                .get("data").get("accessToken").asString();
        mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + newAt))
                .andExpect(status().isOk());
    }

    @Test
    void shouldAllowOAuthOnlyUserWithNullPasswordToSetLocalPasswordViaForgotAndReset() throws Exception {
        String oauthEmail = uniqueEmail("pw.oauth.only");
        User oauthUser = createDirectUser(oauthEmail, null, UserStatus.ACTIVE, false);
        assertThat(userAuthIdentityRepository.existsByUserIdAndProvider(oauthUser.getId(), AuthProvider.LOCAL)).isFalse();

        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\"}".formatted(oauthEmail)))
                .andExpect(status().isOk());

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender, atLeastOnce()).send(captor.capture());
        String resetToken = extractToken(captor.getValue(), RESET_TOKEN_PATTERN);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"newPassword\":\"SetLocalPass!99\"}".formatted(resetToken)))
                .andExpect(status().isOk());

        User updated = userRepository.findById(oauthUser.getId()).orElseThrow();
        assertThat(updated.getAuthVersion()).isEqualTo(1L);
        assertThat(passwordEncoder.matches("SetLocalPass!99", updated.getPasswordHash())).isTrue();
        assertThat(userAuthIdentityRepository.existsByUserIdAndProvider(oauthUser.getId(), AuthProvider.LOCAL)).isTrue();

        mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"SetLocalPass!99\"}".formatted(oauthEmail)))
                .andExpect(status().isOk());
    }

    private User createDirectUser(String email, String rawPassword, UserStatus status, boolean softDeleted) {
        return transactionTemplate.execute(tx -> {
            Role userRole = roleRepository.findByName(RoleName.USER).orElseThrow();
            String encoded = rawPassword == null ? null : passwordEncoder.encode(rawPassword);
            User user = new User(email, null, encoded, "Test User");
            user.setStatus(status);
            if (softDeleted) {
                user.softDelete();
            }
            user.assignRole(userRole);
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

    private String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn";
    }

    private record CsrfBundle(String token, Cookie sessionCookie, Cookie csrfCookie) {
    }
}
