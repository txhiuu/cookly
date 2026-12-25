package com.cookly.auth.ratelimit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.auth.service.AuthService;
import com.cookly.auth.service.AuthSessionResult;
import com.cookly.auth.service.ClientRequestMetadata;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.security.rate-limit.enabled=true",
        "app.security.rate-limit.hmac-secret=Y29va2x5LXRlc3Qtb25seS1yYXRlLWxpbWl0LWhtYWMta2V5LTIwMjYtMzJieXRlcyE=",
        "app.security.trusted-proxy.cidrs=10.0.0.0/8,172.16.0.0/12",
        "app.security.trusted-proxy.max-header-length=1024",
        "app.security.trusted-proxy.max-hops=8",
        "app.oauth.google.enabled=true",
        "app.oauth.google.client-ids=ios-client.cookly-test-only.apps.googleusercontent.com",
        "app.mail.enabled=false",
        "spring.datasource.hikari.maximum-pool-size=12",
        // Tighten externalized endpoint policies in test profile so every endpoint & multi-bucket path runs fast and deterministically.
        "app.security.rate-limit.policies.login-ip.capacity=4",
        "app.security.rate-limit.policies.login-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.login-ip.cooldown-seconds=0",
        "app.security.rate-limit.policies.login-ip-email.capacity=2",
        "app.security.rate-limit.policies.login-ip-email.refill-rate-per-second=0.05",
        "app.security.rate-limit.policies.login-ip-email.cooldown-seconds=2",
        "app.security.rate-limit.policies.login-email-signal.capacity=3",
        "app.security.rate-limit.policies.login-email-signal.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.login-email-signal.cooldown-seconds=0",
        "app.security.rate-limit.policies.register-ip.capacity=3",
        "app.security.rate-limit.policies.register-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.register-ip-email.capacity=2",
        "app.security.rate-limit.policies.register-ip-email.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.register-ip-email.cooldown-seconds=0",
        "app.security.rate-limit.policies.refresh-ip.capacity=6",
        "app.security.rate-limit.policies.refresh-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.refresh-token-family.capacity=3",
        "app.security.rate-limit.policies.refresh-token-family.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.google-oauth-ip.capacity=2",
        "app.security.rate-limit.policies.google-oauth-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.email-verify-ip.capacity=2",
        "app.security.rate-limit.policies.email-verify-ip.refill-rate-per-second=2.0",
        "app.security.rate-limit.policies.email-resend-ip.capacity=4",
        "app.security.rate-limit.policies.email-resend-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.email-resend-ip-email.capacity=2",
        "app.security.rate-limit.policies.email-resend-ip-email.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.email-resend-ip-email.cooldown-seconds=2",
        "app.security.rate-limit.policies.email-resend-email-signal.capacity=3",
        "app.security.rate-limit.policies.email-resend-email-signal.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.password-forgot-ip.capacity=4",
        "app.security.rate-limit.policies.password-forgot-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.password-forgot-ip-email.capacity=2",
        "app.security.rate-limit.policies.password-forgot-ip-email.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.password-forgot-ip-email.cooldown-seconds=2",
        "app.security.rate-limit.policies.password-forgot-email-signal.capacity=3",
        "app.security.rate-limit.policies.password-forgot-email-signal.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.password-reset-ip.capacity=2",
        "app.security.rate-limit.policies.password-reset-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.password-reset-ip.cooldown-seconds=0",
        "app.security.rate-limit.policies.password-change-user.capacity=2",
        "app.security.rate-limit.policies.password-change-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.password-change-user.cooldown-seconds=2",
        "app.security.rate-limit.policies.password-change-ip.capacity=4",
        "app.security.rate-limit.policies.password-change-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.logout-user.capacity=2",
        "app.security.rate-limit.policies.logout-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.logout-ip.capacity=4",
        "app.security.rate-limit.policies.logout-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.logout-all-user.capacity=2",
        "app.security.rate-limit.policies.logout-all-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.logout-all-ip.capacity=4",
        "app.security.rate-limit.policies.logout-all-ip.refill-rate-per-second=0.01"
})
class AuthRateLimitPostgresIntegrationTest {

    private static final String TEST_ORIGIN = "http://localhost:3000";
    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private NamedParameterJdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuthService authService;

    @Autowired
    private CsrfTokenService csrfTokenService;

    @Autowired
    private RateLimitProperties rateLimitProperties;

    @Autowired
    private RateLimitKeyGenerator keyGenerator;

    @MockitoSpyBean
    private PostgresRateLimitStore postgresRateLimitStore;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        reset(postgresRateLimitStore);
    }

    @AfterEach
    void cleanUp() {
        reset(postgresRateLimitStore);
        jdbcTemplate.update("DELETE FROM rate_limit_buckets", new MapSqlParameterSource());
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
    void shouldBindExternalizedYamlPoliciesIgnoreSpoofedForwardedForAndReturnCorsExposedRetryAfter429() throws Exception {
        assertThat(rateLimitProperties.getPolicies().toLoginIpPolicy().capacity()).isEqualByComparingTo("4.000000");

        String untrustedPeerIp = nextIp();
        String email = uniqueEmail("spoof.login");
        createActiveUser(email, "CorrectPass!2026");

        // Acquire genuine Web PRE_AUTH CSRF session so CorsFilter + CookieCsrfValidationFilter both pass before rate limiter runs.
        PreAuthCsrf pre = fetchPreAuthCsrf();
        String webWrongPassBody = """
                {"email":"%s","password":"WrongPass!1","devicePlatform":"WEB"}
                """.formatted(email);
        String webGoodPassBody = """
                {"email":"%s","password":"CorrectPass!2026","devicePlatform":"WEB"}
                """.formatted(email);

        // Attacker rotates spoofed X-Forwarded-For from an untrusted peer; backend must still throttle on true remoteAddr.
        for (int i = 1; i <= 2; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(untrustedPeerIp);
                                return req;
                            })
                            .header("X-Forwarded-For", "1.1.1." + i)
                            .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                            .header(csrfTokenService.getHeaderName(), pre.token())
                            .cookie(pre.sessionCookie(), pre.csrfCookie())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(webWrongPassBody))
                    .andExpect(status().isUnauthorized());
        }

        // 3rd attempt (even with different spoofed X-Forwarded-For) exceeds (untrustedPeerIp|email) capacity=2 -> 429 + Retry-After + CORS expose
        MvcResult denied = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(untrustedPeerIp);
                            return req;
                        })
                        .header("X-Forwarded-For", "8.8.8.8")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), pre.token())
                        .cookie(pre.sessionCookie(), pre.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webGoodPassBody))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, Matchers.containsString("no-store")))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, Matchers.containsString("Retry-After")))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.message").value("Too many requests. Please try again later."))
                .andExpect(jsonPath("$.path").value("/api/v1/auth/login"))
                .andReturn();

        long retryAfter = Long.parseLong(denied.getResponse().getHeader(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isGreaterThanOrEqualTo(1L);
        assertThat(denied.getResponse().getContentAsString()).doesNotContain(email).doesNotContain(untrustedPeerIp);

        // Trusted proxy peels right-most untrusted XFF hop cleanly -> real client IP is independent and allowed
        String realClientBehindProxy = nextIp();
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.1.2.3");
                            return req;
                        })
                        .header("X-Forwarded-For", realClientBehindProxy)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(email, "CorrectPass!2026")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }

    @Test
    void shouldPreventVictimLockoutAcrossBotnetIpsTriggerNonBlockingSignalAndKeepIpQuotaIntactOnPartialDenial() throws Exception {
        String victimEmail = uniqueEmail("victim.antidos");
        createActiveUser(victimEmail, "VictimSecret!2026");

        Logger guardLogger = (Logger) LoggerFactory.getLogger(AuthRateLimitGuard.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        guardLogger.addAppender(logs);

        try {
            // Distributed credential-stuffing bots from 4 different IPs hammer victimEmail (> LOGIN_EMAIL_SIGNAL capacity 3).
            for (int bot = 1; bot <= 4; bot++) {
                String botIp = nextIp();
                mockMvc.perform(post("/api/v1/auth/login")
                                .with(req -> {
                                    req.setRemoteAddr(botIp);
                                    return req;
                                })
                                .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(loginBody(victimEmail, "WrongBotPass!1")))
                        .andExpect(status().isUnauthorized());

                mockMvc.perform(post("/api/v1/auth/login")
                                .with(req -> {
                                    req.setRemoteAddr(botIp);
                                    return req;
                                })
                                .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(loginBody(victimEmail, "WrongBotPass!2")))
                        .andExpect(status().isUnauthorized());

                // 3rd request from the SAME bot IP gets pairwise 429
                mockMvc.perform(post("/api/v1/auth/login")
                                .with(req -> {
                                    req.setRemoteAddr(botIp);
                                    return req;
                                })
                                .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(loginBody(victimEmail, "WrongBotPass!3")))
                        .andExpect(status().isTooManyRequests());
            }

            // Verify non-blocking signal WARN fired WITHOUT logging PII
            List<String> warnMessages = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(warnMessages).anySatisfy(msg -> assertThat(msg).contains("LOGIN_EMAIL_SIGNAL"));
            assertThat(warnMessages).noneMatch(msg -> msg.contains(victimEmail));

            // Legitimate victim from a clean home IP MUST STILL log in 200 OK, and user status MUST remain ACTIVE!
            String cleanVictimIp = nextIp();
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(cleanVictimIp);
                                return req;
                            })
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody(victimEmail.toUpperCase(), "VictimSecret!2026")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

            User persistedVictim = userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(victimEmail).orElseThrow();
            assertThat(persistedVictim.getStatus()).isEqualTo(UserStatus.ACTIVE);
        } finally {
            guardLogger.detachAppender(logs);
        }

        // Now verify atomic rollback on partial multi-bucket denial:
        // Shared IP_X capacity=4, (IP_X|emailA) capacity=2.
        String sharedIp = nextIp();
        String emailA = uniqueEmail("partial.a");
        String emailB = uniqueEmail("partial.b");
        String emailC = uniqueEmail("partial.c");

        // Consume 2 tokens on sharedIp (2 remaining on IP_X; 0 remaining on sharedIp|emailA).
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(sharedIp);
                                return req;
                            })
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody(emailA, "NoUser!123")))
                    .andExpect(status().isUnauthorized());
        }

        // Hit sharedIp|emailA 3 times while already exhausted -> all return 429, and MUST NOT drain sharedIp's remaining 2 tokens!
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(sharedIp);
                                return req;
                            })
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody(emailA, "NoUser!123")))
                    .andExpect(status().isTooManyRequests());
        }

        // Different emails from sharedIp MUST still consume both remaining IP tokens before sharedIp itself hits 429 on #5!
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(sharedIp);
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(emailB, "NoUser!123")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(sharedIp);
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(emailC, "NoUser!123")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(sharedIp);
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(uniqueEmail("partial.d"), "NoUser!123")))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void shouldEnforceUniformAntiEnumeration429AndRecoveryAcrossPublicAuthEndpoints() throws Exception {
        // 1. POST /register (IP=3, IP|Email=2)
        String regIp1 = nextIp();
        String dupEmail = uniqueEmail("dup.reg");
        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> {
                            req.setRemoteAddr(regIp1);
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"StrongPass!2026","fullName":"Reg One","devicePlatform":"IOS"}
                                """.formatted(dupEmail)))
                .andExpect(status().isCreated())
                .andExpect(result -> trackCreatedUser(result));

        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> {
                            req.setRemoteAddr(regIp1);
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"StrongPass!2026","fullName":"Reg Two","devicePlatform":"IOS"}
                                """.formatted(dupEmail.toUpperCase())))
                .andExpect(status().isConflict());

        // 3rd attempt hits IP|Email capacity=2 -> 429
        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> {
                            req.setRemoteAddr(regIp1);
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"StrongPass!2026","fullName":"Reg Three","devicePlatform":"IOS"}
                                """.formatted(dupEmail)))
                .andExpect(status().isTooManyRequests());

        // 2. POST /email/verify (IP=2, refill=2.0/s) + deterministic recovery proof after wait
        String verifyIp = nextIp();
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/email/verify")
                            .with(req -> {
                                req.setRemoteAddr(verifyIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"invalid-token-value\"}"))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .with(req -> {
                            req.setRemoteAddr(verifyIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"invalid-token-value\"}"))
                .andExpect(status().isTooManyRequests());

        Thread.sleep(650L);
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .with(req -> {
                            req.setRemoteAddr(verifyIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"invalid-token-value\"}"))
                .andExpect(status().isBadRequest());

        // 3. POST /email/resend and POST /password/forgot: identical 429 + Retry-After for active vs missing vs locked account
        String lockedEmail = uniqueEmail("locked.enum");
        createUserWithStatus(lockedEmail, "StrongPass!2026", UserStatus.LOCKED);

        for (String endpoint : List.of("/api/v1/auth/email/resend", "/api/v1/auth/password/forgot")) {
            for (String candidateEmail : List.of(dupEmail, lockedEmail, uniqueEmail("missing.enum"))) {
                String probeIp = nextIp();
                mockMvc.perform(post(endpoint)
                                .with(req -> {
                                    req.setRemoteAddr(probeIp);
                                    return req;
                                })
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + candidateEmail + "\"}"))
                        .andExpect(status().isOk());
                mockMvc.perform(post(endpoint)
                                .with(req -> {
                                    req.setRemoteAddr(probeIp);
                                    return req;
                                })
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + candidateEmail + "\"}"))
                        .andExpect(status().isOk());
                MvcResult limited = mockMvc.perform(post(endpoint)
                                .with(req -> {
                                    req.setRemoteAddr(probeIp);
                                    return req;
                                })
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + candidateEmail + "\"}"))
                        .andExpect(status().isTooManyRequests())
                        .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                        .andReturn();
                assertThat(Long.parseLong(limited.getResponse().getHeader(HttpHeaders.RETRY_AFTER)))
                        .isBetween(1L, 100L);
            }
        }

        // 4. POST /password/reset (IP=2)
        String resetIp = nextIp();
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/password/reset")
                            .with(req -> {
                                req.setRemoteAddr(resetIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"bad-reset-token\",\"newPassword\":\"StrongPass!2026\",\"confirmPassword\":\"StrongPass!2026\"}"))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .with(req -> {
                            req.setRemoteAddr(resetIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"bad-reset-token\",\"newPassword\":\"StrongPass!2026\",\"confirmPassword\":\"StrongPass!2026\"}"))
                .andExpect(status().isTooManyRequests());

        // 5. POST /oauth/google (IP=2) - stops abusive invalid ID tokens before service logic
        String googleIp = nextIp();
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/oauth/google")
                            .with(req -> {
                                req.setRemoteAddr(googleIp);
                                return req;
                            })
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"idToken\":\"malformed.google.jwt\",\"devicePlatform\":\"IOS\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .with(req -> {
                            req.setRemoteAddr(googleIp);
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"malformed.google.jwt\",\"devicePlatform\":\"IOS\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void shouldThrottleRefreshFamilyWithoutBreakingMultiTabGraceOrRevokingValidSession() throws Exception {
        String email = uniqueEmail("refresh.rl");
        User user = createActiveUser(email, "StrongPass!2026");

        String initialIp = nextIp();
        AuthSessionResult session = authService.login(
                new com.cookly.auth.dto.LoginRequest(email, "StrongPass!2026", DevicePlatform.WEB),
                DevicePlatform.WEB,
                new ClientRequestMetadata(initialIp, "TestAgent")
        );

        UUID familyId = session.tokenFamilyId();
        String rt1 = session.rawRefreshToken();
        String authSid = csrfTokenService.formatAuthSessionId(familyId);
        String authCsrfToken = csrfTokenService.generateSignedToken(CsrfTokenService.CsrfContextType.AUTH_SESSION, authSid);

        Cookie sessionCookie = new Cookie(csrfTokenService.getSessionCookieName(), authSid);
        Cookie csrfCookie = new Cookie(csrfTokenService.getCsrfCookieName(), authCsrfToken);

        // 1. Valid Web refresh rotates RT_1 -> RT_2 (TokenFamily count 1/3)
        MvcResult rot1 = mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rt1), sessionCookie, csrfCookie)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn();
        String rt2 = extractCookieValue(rot1.getResponse().getHeaders(HttpHeaders.SET_COOKIE), csrfTokenService.getRefreshCookieName());

        // 2. Multi-tab grace retry using RT_1 within 5s grace window still returns 409 REFRESH_CONCURRENT_CONFLICT (TokenFamily count 2/3, NO 429, NO family revocation!)
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rt1), sessionCookie, csrfCookie)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("REFRESH_CONCURRENT_CONFLICT"));

        // 3. RT_2 rotates to RT_3 cleanly (TokenFamily count 3/3)
        MvcResult rot2 = mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rt2), sessionCookie, csrfCookie)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn();
        String rt3 = extractCookieValue(rot2.getResponse().getHeaders(HttpHeaders.SET_COOKIE), csrfTokenService.getRefreshCookieName());

        // 4. 4th refresh even from a DIFFERENT IP AND even presenting stale RT_1 hits TokenFamily=3 -> 429 BEFORE reuse detection runs!
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN)
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), rt1), sessionCookie, csrfCookie)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        // Prove RT_3 in PostgreSQL was NOT revoked!
        RefreshToken rt3Row = refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256(rt3)).orElseThrow();
        assertThat(rt3Row.getRevokedAt()).isNull();
        assertThat(rt3Row.getUser().getId()).isEqualTo(user.getId());
    }

    @Test
    void shouldEnforceAuthenticatedUserAndIpLimitsOnPasswordChangeLogoutAndLogoutAllAcrossIps() throws Exception {
        // 1. /password/change (USER=2) across multiple IPs
        String changeEmail = uniqueEmail("pwchange.rl");
        createActiveUser(changeEmail, "StrongPass!2026");
        AuthSessionResult changeSession = authService.login(
                new com.cookly.auth.dto.LoginRequest(changeEmail, "StrongPass!2026", DevicePlatform.IOS),
                DevicePlatform.IOS,
                new ClientRequestMetadata(nextIp(), "TestAgent")
        );
        String changeJwt = changeSession.accessToken();

        for (int i = 0; i < 2; i++) {
            String ip = nextIp();
            mockMvc.perform(post("/api/v1/auth/password/change")
                            .with(req -> {
                                req.setRemoteAddr(ip);
                                return req;
                            })
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + changeJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"currentPassword\":\"WrongCurrent!1\",\"newPassword\":\"NewStrong!2026\",\"confirmPassword\":\"NewStrong!2026\"}"))
                    .andExpect(status().is4xxClientError())
                    .andExpect(res -> assertThat(res.getResponse().getStatus()).isNotEqualTo(429));
        }
        mockMvc.perform(post("/api/v1/auth/password/change")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + changeJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"WrongCurrent!1\",\"newPassword\":\"NewStrong!2026\",\"confirmPassword\":\"NewStrong!2026\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        // 2. /logout (USER=2) and /logout-all (USER=2) across multiple IPs
        String sessionEmail = uniqueEmail("logout.rl");
        createActiveUser(sessionEmail, "StrongPass!2026");
        AuthSessionResult logoutSession = authService.login(
                new com.cookly.auth.dto.LoginRequest(sessionEmail, "StrongPass!2026", DevicePlatform.IOS),
                DevicePlatform.IOS,
                new ClientRequestMetadata(nextIp(), "TestAgent")
        );
        String logoutJwt = logoutSession.accessToken();
        String rt = logoutSession.rawRefreshToken();

        for (int i = 0; i < 2; i++) {
            String ip = nextIp();
            mockMvc.perform(post("/api/v1/auth/logout")
                            .with(req -> {
                                req.setRemoteAddr(ip);
                                return req;
                            })
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + logoutJwt)
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + rt + "\"}"))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/v1/auth/logout")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + logoutJwt)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + rt + "\"}"))
                .andExpect(status().isTooManyRequests());

        for (int i = 0; i < 2; i++) {
            String ip = nextIp();
            mockMvc.perform(post("/api/v1/auth/logout-all")
                            .with(req -> {
                                req.setRemoteAddr(ip);
                                return req;
                            })
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + logoutJwt)
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/v1/auth/logout-all")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + logoutJwt)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void shouldFailOpenForLogoutVerifyAndFailClosedForCriticalEndpointsWhenRateLimitStoreIsUnavailable() throws Exception {
        String email = uniqueEmail("outage.rl");
        createActiveUser(email, "StrongPass!2026");
        AuthSessionResult session = authService.login(
                new com.cookly.auth.dto.LoginRequest(email, "StrongPass!2026", DevicePlatform.IOS),
                DevicePlatform.IOS,
                new ClientRequestMetadata(nextIp(), "TestAgent")
        );

        doThrow(new RateLimitStoreException("Simulated PostgreSQL timeout", null))
                .when(postgresRateLimitStore).consume(any(), any());
        doThrow(new RateLimitStoreException("Simulated PostgreSQL batch timeout", null))
                .when(postgresRateLimitStore).consumeAll(anyList());

        // Fail-Open endpoints continue operating smoothly during outage
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"bad-token-value\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/auth/logout")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session.accessToken())
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + session.rawRefreshToken() + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/logout-all")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session.accessToken())
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        // Fail-Closed critical endpoints reject cleanly with 503 RATE_LIMITER_UNAVAILABLE
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(email, "StrongPass!2026")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMITER_UNAVAILABLE"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + session.rawRefreshToken() + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMITER_UNAVAILABLE"));

        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .with(req -> {
                            req.setRemoteAddr(nextIp());
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMITER_UNAVAILABLE"));
    }

    @Test
    void shouldHandleConcurrentReversedMultiBucketConsumptionsWithoutDeadlocksOrExtraDeductions() throws Exception {
        RateLimitPolicy tightSharedPolicy = RateLimitPolicy.of(
                "E2_3_CONC_SHARED", 1, RateLimitOperation.LOGIN, 5, 0.01, 1, Duration.ofMinutes(10), Duration.ZERO
        );
        RateLimitPolicy secondaryPolicy = RateLimitPolicy.of(
                "E2_3_CONC_SECOND", 1, RateLimitOperation.LOGIN, 20, 0.01, 1, Duration.ofMinutes(10), Duration.ZERO
        );
        String k1 = keyGenerator.deriveStorageBucketKey(tightSharedPolicy, RateLimitScope.IP_EMAIL, "shared-key-a");
        String k2 = keyGenerator.deriveStorageBucketKey(secondaryPolicy, RateLimitScope.IP, "shared-key-b");

        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Future<RateLimitDecision>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final boolean reverseOrder = (i % 2 == 1);
                Callable<RateLimitDecision> task = () -> {
                    ready.countDown();
                    assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                    List<RateLimitBucketRequest> pair = reverseOrder
                            ? List.of(new RateLimitBucketRequest(k2, secondaryPolicy), new RateLimitBucketRequest(k1, tightSharedPolicy))
                            : List.of(new RateLimitBucketRequest(k1, tightSharedPolicy), new RateLimitBucketRequest(k2, secondaryPolicy));
                    return postgresRateLimitStore.consumeAll(pair);
                };
                futures.add(executor.submit(task));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int allowed = 0;
            int denied = 0;
            for (Future<RateLimitDecision> f : futures) {
                RateLimitDecision d = f.get(15, TimeUnit.SECONDS);
                if (d.allowed()) {
                    allowed++;
                } else {
                    denied++;
                }
            }
            assertThat(allowed).isEqualTo(5);
            assertThat(denied).isEqualTo(3);

            Map<String, Object> secondaryRow = jdbcTemplate.queryForMap(
                    "SELECT tokens FROM rate_limit_buckets WHERE bucket_key = :bucketKey",
                    new MapSqlParameterSource("bucketKey", k2)
            );
            BigDecimal remainingSecondary = (BigDecimal) secondaryRow.get("tokens");
            // 20 capacity - 5 allowed calls; all 3 denied calls rolled back completely without wasting tokens!
            assertThat(remainingSecondary).isBetween(new BigDecimal("14.990000"), new BigDecimal("15.050000"));
        } finally {
            executor.shutdownNow();
        }
    }

    private User createActiveUser(String email, String rawPassword) {
        return createUserWithStatus(email, rawPassword, UserStatus.ACTIVE);
    }

    private User createUserWithStatus(String email, String rawPassword, UserStatus status) {
        return transactionTemplate.execute(tx -> {
            Role userRole = roleRepository.findByName(RoleName.USER)
                    .orElseThrow(() -> new IllegalStateException("USER role missing"));
            User user = new User(email, null, passwordEncoder.encode(rawPassword), "Rate Limit Test User");
            user.assignRole(userRole);
            user.setStatus(status);
            user.markEmailVerified(Instant.now());
            User saved = userRepository.saveAndFlush(user);
            createdUserIds.add(saved.getId());
            return saved;
        });
    }

    private void trackCreatedUser(MvcResult result) {
        try {
            JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
            String id = json.path("data").path("user").path("id").asString("");
            if (!id.isBlank()) {
                createdUserIds.add(UUID.fromString(id));
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to track created user", ex);
        }
    }

    private PreAuthCsrf fetchPreAuthCsrf() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, TEST_ORIGIN))
                .andExpect(status().isOk())
                .andReturn();
        List<String> cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        String sid = extractCookieValue(cookies, csrfTokenService.getSessionCookieName());
        String token = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("token").asString();
        return new PreAuthCsrf(
                token,
                new Cookie(csrfTokenService.getSessionCookieName(), sid),
                new Cookie(csrfTokenService.getCsrfCookieName(), token)
        );
    }

    private record PreAuthCsrf(String token, Cookie sessionCookie, Cookie csrfCookie) {
    }

    private static String extractCookieValue(List<String> setCookieHeaders, String cookieName) {
        for (String header : setCookieHeaders) {
            if (header.startsWith(cookieName + "=")) {
                int end = header.indexOf(';');
                return end > 0 ? header.substring(cookieName.length() + 1, end) : header.substring(cookieName.length() + 1);
            }
        }
        throw new IllegalStateException("Missing Set-Cookie for " + cookieName);
    }

    private static String nextIp() {
        int n = IP_SEQ.getAndIncrement();
        int octet3 = (n / 200) % 250;
        int octet4 = (n % 200) + 1;
        return "198.51." + octet3 + "." + octet4;
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn";
    }

    private static String loginBody(String email, String password) {
        return """
                {"email":"%s","password":"%s","devicePlatform":"IOS"}
                """.formatted(email, password);
    }
}
