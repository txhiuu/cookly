package com.cookly.auth.ratelimit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.auth.security.RateLimitProperties.PolicySpec;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.ServiceUnavailableException;
import com.cookly.common.exception.TooManyRequestsException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthRateLimitGuardUnitTest {

    private static final String TEST_SECRET = Base64.getEncoder()
            .encodeToString("cookly-test-only-guard-hmac-key-2026!!".getBytes(StandardCharsets.UTF_8));

    @Mock
    private RateLimitService rateLimitService;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    private RateLimitProperties properties;
    private AuthRateLimitGuard guard;

    @BeforeEach
    void setUp() {
        properties = new RateLimitProperties();
        properties.setEnabled(true);
        properties.setHmacSecret(TEST_SECRET);
        guard = new AuthRateLimitGuard(rateLimitService, properties, refreshTokenRepository);
        lenient().when(rateLimitService.isEnabled()).thenReturn(true);
    }

    @Test
    void shouldValidateDefaultPoliciesAndFailFastOnMalformedPolicySpecs() {
        properties.validatePolicies();

        assertThat(RateLimitOperation.REFRESH.getFailureMode()).isEqualTo(RateLimitFailureMode.FAIL_CLOSED);
        assertThat(RateLimitOperation.LOGOUT.getFailureMode()).isEqualTo(RateLimitFailureMode.FAIL_OPEN);
        assertThat(RateLimitOperation.LOGOUT_ALL.getFailureMode()).isEqualTo(RateLimitFailureMode.FAIL_OPEN);
        assertThat(RateLimitOperation.EMAIL_VERIFY.getFailureMode()).isEqualTo(RateLimitFailureMode.FAIL_OPEN);

        assertThat(properties.getPolicies().toLoginIpPolicy().capacity()).isEqualByComparingTo("10.000000");
        assertThat(properties.getPolicies().toLoginIpEmailPolicy().capacity()).isEqualByComparingTo("5.000000");
        assertThat(properties.getPolicies().toLoginIpEmailPolicy().cooldown()).isEqualTo(Duration.ofSeconds(60));
        assertThat(properties.getPolicies().toRefreshTokenFamilyPolicy().capacity()).isEqualByComparingTo("20.000000");

        RateLimitProperties brokenCost = new RateLimitProperties();
        brokenCost.getPolicies().setLoginIp(new PolicySpec(1, 2.0, 1.0, 3.0, 60, 0));
        assertThatThrownBy(brokenCost::validatePolicies)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cost");

        RateLimitProperties brokenNull = new RateLimitProperties();
        org.springframework.test.util.ReflectionTestUtils.setField(brokenNull, "policies", null);
        assertThatThrownBy(brokenNull::validatePolicies)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("policies");
    }

    @Test
    void shouldBypassAllGuardsWhenRateLimitingIsDisabled() {
        when(rateLimitService.isEnabled()).thenReturn(false);

        guard.guardRegister("198.51.100.1", "chef@cookly.vn");
        guard.guardLogin("198.51.100.1", "chef@cookly.vn");
        guard.guardGoogleOAuth("198.51.100.1");
        guard.guardRefresh("198.51.100.1", UUID.randomUUID(), "raw-refresh");
        guard.guardEmailVerify("198.51.100.1");
        guard.guardEmailResend("198.51.100.1", "chef@cookly.vn");
        guard.guardPasswordForgot("198.51.100.1", "chef@cookly.vn");
        guard.guardPasswordReset("198.51.100.1");
        guard.guardPasswordChange(UUID.randomUUID(), "198.51.100.1");
        guard.guardLogout(UUID.randomUUID(), "198.51.100.1");
        guard.guardLogoutAll(UUID.randomUUID(), "198.51.100.1");

        verify(rateLimitService, never()).checkAndConsume(any(), any(), anyString());
        verify(rateLimitService, never()).checkAndConsumeAll(any(), anyList());
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldBuildPairwiseIpEmailTargetsAndLogNonBlockingSignalSafelyWithoutBlockingVictim() {
        when(rateLimitService.checkAndConsumeAll(eq(RateLimitOperation.LOGIN), anyList()))
                .thenReturn(RateLimitDecision.allowed("LOGIN_IP_EMAIL", BigDecimal.ONE, Instant.now(), Instant.now().plusSeconds(60)));
        when(rateLimitService.checkAndConsume(any(), eq(RateLimitScope.EMAIL), anyString()))
                .thenReturn(RateLimitDecision.denied("LOGIN_EMAIL_SIGNAL", BigDecimal.ZERO, Duration.ofSeconds(12), Instant.now(), Instant.now().plusSeconds(60)));
        when(rateLimitService.tryAcquireAbuseAlertWindow(any(), eq(RateLimitScope.EMAIL), anyString(), any()))
                .thenReturn(true, false, false);

        Logger guardLogger = (Logger) LoggerFactory.getLogger(AuthRateLimitGuard.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        guardLogger.addAppender(logs);

        try {
            // Even when distributed email abuse signal denies 3 times in a row, login stays unblocked and only 1 WARN emits.
            guard.guardLogin("  203.0.113.10  ", "  Chef.An@Cookly.VN ");
            guard.guardLogin("203.0.113.11", "chef.an@cookly.vn");
            guard.guardLogin("203.0.113.12", "chef.an@cookly.vn");

            ArgumentCaptor<List<RateLimitCheckTarget>> targetsCaptor = ArgumentCaptor.forClass(List.class);
            verify(rateLimitService, org.mockito.Mockito.times(3)).checkAndConsumeAll(eq(RateLimitOperation.LOGIN), targetsCaptor.capture());

            List<RateLimitCheckTarget> targets = targetsCaptor.getAllValues().get(0);
            assertThat(targets).hasSize(2);
            assertThat(targets.get(0).policy().policyName()).isEqualTo("LOGIN_IP");
            assertThat(targets.get(0).scope()).isEqualTo(RateLimitScope.IP);
            assertThat(targets.get(0).identifier()).isEqualTo("203.0.113.10");

            assertThat(targets.get(1).policy().policyName()).isEqualTo("LOGIN_IP_EMAIL");
            assertThat(targets.get(1).scope()).isEqualTo(RateLimitScope.IP_EMAIL);
            assertThat(targets.get(1).identifier()).isEqualTo("ip:203.0.113.10|email:chef.an@cookly.vn");

            verify(rateLimitService, org.mockito.Mockito.times(3)).checkAndConsume(
                    eq(properties.getPolicies().toLoginEmailSignalPolicy()),
                    eq(RateLimitScope.EMAIL),
                    eq("chef.an@cookly.vn")
            );

            List<String> logMessages = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(logMessages).filteredOn(msg -> msg.contains("LOGIN_EMAIL_SIGNAL")).hasSize(1);
            assertThat(logMessages).noneMatch(msg ->
                    msg.contains("chef.an@cookly.vn")
                            || msg.contains("Chef.An@Cookly.VN")
                            || msg.contains("203.0.113.10")
                            || msg.contains(TEST_SECRET)
            );
        } finally {
            guardLogger.detachAppender(logs);
        }
    }

    @Test
    void shouldThrowTooManyRequestsWithoutRecordingSignalWhenHardTargetsDeny() {
        when(rateLimitService.checkAndConsumeAll(eq(RateLimitOperation.PASSWORD_FORGOT), anyList()))
                .thenReturn(RateLimitDecision.denied("PASSWORD_FORGOT_IP_EMAIL", BigDecimal.ZERO, Duration.ofMillis(1250), Instant.now(), Instant.now().plusSeconds(60)));

        assertThatThrownBy(() -> guard.guardPasswordForgot("198.51.100.7", "victim@cookly.vn"))
                .isInstanceOf(TooManyRequestsException.class)
                .satisfies(ex -> {
                    TooManyRequestsException tmr = (TooManyRequestsException) ex;
                    assertThat(tmr.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(tmr.getErrorCode()).isEqualTo(TooManyRequestsException.DEFAULT_ERROR_CODE);
                    assertThat(tmr.getRetryAfterSeconds()).isEqualTo(2L);
                    assertThat(tmr.getMessage()).doesNotContain("victim@cookly.vn").doesNotContain("198.51.100.7");
                });

        verify(rateLimitService, never()).checkAndConsume(any(), eq(RateLimitScope.EMAIL), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldResolveRefreshTokenFamilyBySha256HashAndFailClosedOnLookupFailure() {
        UUID familyId = UUID.randomUUID();
        String rawRefreshToken = "opaque-refresh-token-value-123";
        String expectedHash = TokenHashUtils.sha256(rawRefreshToken);

        when(refreshTokenRepository.findTokenFamilyIdByTokenHash(expectedHash)).thenReturn(Optional.of(familyId));
        when(rateLimitService.checkAndConsumeAll(eq(RateLimitOperation.REFRESH), anyList()))
                .thenReturn(RateLimitDecision.allowed("REFRESH_TOKEN_FAMILY", BigDecimal.ONE, Instant.now(), Instant.now().plusSeconds(60)));

        guard.guardRefresh("198.51.100.25", null, rawRefreshToken);

        ArgumentCaptor<List<RateLimitCheckTarget>> targetsCaptor = ArgumentCaptor.forClass(List.class);
        verify(rateLimitService).checkAndConsumeAll(eq(RateLimitOperation.REFRESH), targetsCaptor.capture());
        assertThat(targetsCaptor.getValue()).hasSize(2);
        assertThat(targetsCaptor.getValue().get(1).scope()).isEqualTo(RateLimitScope.TOKEN_FAMILY);
        assertThat(targetsCaptor.getValue().get(1).identifier()).isEqualTo(familyId.toString());

        when(refreshTokenRepository.findTokenFamilyIdByTokenHash(expectedHash))
                .thenThrow(new DataAccessResourceFailureException("DB down"));

        assertThatThrownBy(() -> guard.guardRefresh("198.51.100.25", null, rawRefreshToken))
                .isInstanceOf(ServiceUnavailableException.class)
                .satisfies(ex -> {
                    ServiceUnavailableException sue = (ServiceUnavailableException) ex;
                    assertThat(sue.getErrorCode()).isEqualTo(RateLimitServiceImpl.ERROR_CODE_RATE_LIMITER_UNAVAILABLE);
                    assertThat(sue.getMessage()).doesNotContain(rawRefreshToken).doesNotContain(expectedHash);
                });
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldEnforceUserAndIpScopesAndRejectBlankClientIp() {
        UUID userId = UUID.randomUUID();
        when(rateLimitService.checkAndConsumeAll(any(), anyList()))
                .thenReturn(RateLimitDecision.allowed("USER", BigDecimal.ONE, Instant.now(), Instant.now().plusSeconds(60)));

        guard.guardPasswordChange(userId, "198.51.100.30");
        guard.guardLogout(userId, "198.51.100.30");
        guard.guardLogoutAll(userId, "198.51.100.30");

        ArgumentCaptor<List<RateLimitCheckTarget>> targetsCaptor = ArgumentCaptor.forClass(List.class);
        verify(rateLimitService).checkAndConsumeAll(eq(RateLimitOperation.PASSWORD_CHANGE), targetsCaptor.capture());
        assertThat(targetsCaptor.getValue()).extracting(RateLimitCheckTarget::scope)
                .containsExactly(RateLimitScope.USER, RateLimitScope.IP);

        assertThatThrownBy(() -> guard.guardLogin("   ", "chef@cookly.vn"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("IP");
    }

    @Test
    void shouldFailOpenGracefullyForBatchFailOpenOperationsWhileFailingClosedForRefresh() {
        RateLimitStore failingStore = new RateLimitStore() {
            @Override
            public RateLimitDecision consume(String storageBucketKey, RateLimitPolicy policy) {
                throw new RateLimitStoreException("Simulated DB timeout", null);
            }

            @Override
            public RateLimitDecision consumeAll(List<RateLimitBucketRequest> requests) {
                throw new RateLimitStoreException("Simulated batch DB timeout", null);
            }
        };
        RateLimitServiceImpl service = new RateLimitServiceImpl(
                properties,
                new HmacRateLimitKeyGenerator(properties, true),
                failingStore
        );

        RateLimitDecision logoutDecision = service.checkAndConsumeAll(
                RateLimitOperation.LOGOUT,
                List.of(
                        new RateLimitCheckTarget(properties.getPolicies().toLogoutUserPolicy(), RateLimitScope.USER, "user-1"),
                        new RateLimitCheckTarget(properties.getPolicies().toLogoutIpPolicy(), RateLimitScope.IP, "198.51.100.1")
                )
        );
        assertThat(logoutDecision.allowed()).isTrue();
        assertThat(logoutDecision.degradedFailOpen()).isTrue();

        assertThatThrownBy(() -> service.checkAndConsumeAll(
                RateLimitOperation.REFRESH,
                List.of(
                        new RateLimitCheckTarget(properties.getPolicies().toRefreshIpPolicy(), RateLimitScope.IP, "198.51.100.1"),
                        new RateLimitCheckTarget(properties.getPolicies().toRefreshTokenFamilyPolicy(), RateLimitScope.TOKEN_FAMILY, "family-1")
                )
        ))
                .isInstanceOf(ServiceUnavailableException.class)
                .satisfies(ex -> assertThat(((ServiceUnavailableException) ex).getErrorCode())
                        .isEqualTo(RateLimitServiceImpl.ERROR_CODE_RATE_LIMITER_UNAVAILABLE));
    }

    @Test
    void shouldFormatUniform429ResponseWithRetryAfterAndNoStoreHeadersInGlobalExceptionHandler() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");

        ResponseEntity<ErrorResponse> response = handler.handleTooManyRequests(
                new TooManyRequestsException(0L),
                request
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        assertThat(response.getHeaders().getFirst(HttpHeaders.PRAGMA)).isEqualTo("no-cache");
        ErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.success()).isFalse();
        assertThat(body.status()).isEqualTo(429);
        assertThat(body.errorCode()).isEqualTo("RATE_LIMIT_EXCEEDED");
        assertThat(body.message()).isEqualTo("Too many requests. Please try again later.");
        assertThat(body.path()).isEqualTo("/api/v1/auth/login");
        assertThat(body.fieldErrors()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldIsolateSignalOrMetricsFailuresWithoutBreakingAuthenticationAndValidateCleanupBounds() {
        MeterRegistry brokenRegistry = org.mockito.Mockito.mock(SimpleMeterRegistry.class);
        when(brokenRegistry.counter(anyString(), any(String[].class)))
                .thenThrow(new RuntimeException("Metrics sink down"));
        ObjectProvider<MeterRegistry> registryProvider = org.mockito.Mockito.mock(ObjectProvider.class);
        when(registryProvider.getIfAvailable()).thenReturn(brokenRegistry);

        AuthRateLimitGuard guardWithBrokenMetrics = new AuthRateLimitGuard(
                rateLimitService, properties, refreshTokenRepository, registryProvider
        );

        when(rateLimitService.checkAndConsumeAll(eq(RateLimitOperation.LOGIN), anyList()))
                .thenReturn(RateLimitDecision.allowed("LOGIN_IP", BigDecimal.ONE, Instant.now(), Instant.now().plusSeconds(60)));
        when(rateLimitService.checkAndConsume(any(), eq(RateLimitScope.EMAIL), anyString()))
                .thenThrow(new ServiceUnavailableException("RATE_LIMITER_UNAVAILABLE", "Signal store unreachable"));

        // Neither metrics failure nor non-blocking signal outage may break login once hard buckets succeed
        guardWithBrokenMetrics.guardLogin("198.51.100.88", "user@cookly.vn");

        RateLimitProperties badCleanup = new RateLimitProperties();
        badCleanup.getCleanup().setBatchSize(0);
        assertThatThrownBy(badCleanup::validatePolicies).isInstanceOf(IllegalArgumentException.class);

        RateLimitProperties badSignal = new RateLimitProperties();
        badSignal.getAbuseSignal().setAlertSuppressionSeconds(-1L);
        assertThatThrownBy(badSignal::validatePolicies).isInstanceOf(IllegalArgumentException.class);
    }
}
