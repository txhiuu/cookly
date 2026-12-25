package com.cookly.auth.ratelimit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.common.exception.ServiceUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitTokenBucketAndFailurePolicyUnitTest {

    private static final String TEST_SECRET = Base64.getEncoder()
            .encodeToString("cookly-test-only-unit-hmac-secret-2026!!".getBytes(StandardCharsets.UTF_8));

    @Mock
    private RateLimitStore rateLimitStore;

    @Test
    void shouldRejectInvalidPolicyParametersIncludingNanInfinityAndCostExceedingCapacity() {
        assertThatThrownBy(() -> RateLimitPolicy.of(
                "bad name!", 1, RateLimitOperation.LOGIN, 5, 1, 1, Duration.ofMinutes(5), Duration.ZERO
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> RateLimitPolicy.of(
                "LOGIN_IP", 0, RateLimitOperation.LOGIN, 5, 1, 1, Duration.ofMinutes(5), Duration.ZERO
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> RateLimitPolicy.of(
                "LOGIN_IP", 1, RateLimitOperation.LOGIN, Double.NaN, 1, 1, Duration.ofMinutes(5), Duration.ZERO
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> RateLimitPolicy.of(
                "LOGIN_IP", 1, RateLimitOperation.LOGIN, 5, Double.POSITIVE_INFINITY, 1, Duration.ofMinutes(5), Duration.ZERO
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> RateLimitPolicy.of(
                "LOGIN_IP", 1, RateLimitOperation.LOGIN, 5, 1, 6, Duration.ofMinutes(5), Duration.ZERO
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> RateLimitPolicy.of(
                "LOGIN_IP", 1, RateLimitOperation.LOGIN, 5, 1, 1, Duration.ZERO, Duration.ZERO
        )).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> RateLimitPolicy.of(
                "LOGIN_IP", 1, RateLimitOperation.LOGIN, 5, 1, 1, Duration.ofMinutes(5), Duration.ofSeconds(-1)
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldSimulateTokenBucketConsumptionRefillCapCooldownAndPolicyChangeReset() {
        Instant t0 = Instant.parse("2026-12-25T06:00:00Z");
        RateLimitPolicy policy = RateLimitPolicy.of(
                "UNIT_TOKEN_BUCKET",
                1,
                RateLimitOperation.LOGIN,
                5,
                0.5, // 1 token per 2 seconds
                1,
                Duration.ofMinutes(10),
                Duration.ofSeconds(10)
        );

        // Fresh bucket initializes to capacity - cost = 4
        RateLimitBucket initialEmpty = new RateLimitBucket(
                "key", "OLD_OR_DIFFERENT", 1,
                BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN,
                t0.minusSeconds(30), null, t0.minusSeconds(1)
        );
        RateLimitBucket.ConsumptionOutcome step1 = initialEmpty.simulateConsume(policy, t0);
        assertThat(step1.decision().allowed()).isTrue();
        assertThat(step1.decision().remainingWholeTokens()).isEqualTo(4L);

        // Multi-unit cost (cost = 4) consumes remaining 4 tokens -> 0 left
        RateLimitPolicy costFourPolicy = RateLimitPolicy.of(
                "UNIT_TOKEN_BUCKET", 1, RateLimitOperation.LOGIN,
                5, 0.5, 4, Duration.ofMinutes(10), Duration.ofSeconds(10)
        );
        RateLimitBucket.ConsumptionOutcome step2 = step1.bucket().simulateConsume(costFourPolicy, t0);
        assertThat(step2.decision().allowed()).isTrue();
        assertThat(step2.decision().remainingWholeTokens()).isZero();

        // Denied immediately at t0+1s -> blockedUntil = t0+1s+10s, retryAfter = 10s, tokens & lastRefilledAt untouched!
        RateLimitBucket.ConsumptionOutcome denied1 = step2.bucket().simulateConsume(policy, t0.plusSeconds(1));
        assertThat(denied1.decision().allowed()).isFalse();
        assertThat(denied1.decision().retryAfterSecondsCeil()).isEqualTo(10L);
        assertThat(denied1.bucket().lastRefilledAt()).isEqualTo(t0);
        assertThat(denied1.bucket().blockedUntil()).isEqualTo(t0.plusSeconds(11));

        // Spamming at t0+5s cannot extend blockedUntil or stall refill
        RateLimitBucket.ConsumptionOutcome denied2 = denied1.bucket().simulateConsume(policy, t0.plusSeconds(5));
        assertThat(denied2.decision().allowed()).isFalse();
        assertThat(denied2.bucket().lastRefilledAt()).isEqualTo(t0);
        assertThat(denied2.bucket().blockedUntil()).isEqualTo(t0.plusSeconds(11));

        // At t0+3s? Still blocked; at t0+11s: cooldown ends AND elapsed = 11s * 0.5 = 5.5 -> capped at capacity 5.0!
        RateLimitBucket.ConsumptionOutcome recovered = denied2.bucket().simulateConsume(policy, t0.plusSeconds(11));
        assertThat(recovered.decision().allowed()).isTrue();
        assertThat(recovered.decision().remainingWholeTokens()).isEqualTo(4L);
        assertThat(recovered.bucket().blockedUntil()).isNull();

        // Policy version change cleanly resets stale balance
        RateLimitPolicy v2Policy = RateLimitPolicy.of(
                "UNIT_TOKEN_BUCKET", 2, RateLimitOperation.LOGIN,
                2, 0.5, 1, Duration.ofMinutes(10), Duration.ZERO
        );
        RateLimitBucket.ConsumptionOutcome versionReset = recovered.bucket().simulateConsume(v2Policy, t0.plusSeconds(12));
        assertThat(versionReset.decision().allowed()).isTrue();
        assertThat(versionReset.decision().remainingWholeTokens()).isEqualTo(1L);
    }

    @Test
    void shouldEnforceFailClosedAndFailOpenPoliciesWithoutLeakingIdentifiersOrSwallowingInputBugs() {
        RateLimitProperties props = new RateLimitProperties();
        props.setEnabled(true);
        props.setHmacSecret(TEST_SECRET);

        HmacRateLimitKeyGenerator keyGenerator = new HmacRateLimitKeyGenerator(props, true);
        RateLimitServiceImpl service = new RateLimitServiceImpl(props, keyGenerator, rateLimitStore);

        when(rateLimitStore.consume(anyString(), any(RateLimitPolicy.class)))
                .thenThrow(new RateLimitStoreException(
                        "DB down",
                        new DataAccessResourceFailureException("connection refused")
                ));

        Logger serviceLogger = (Logger) LoggerFactory.getLogger(RateLimitServiceImpl.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        serviceLogger.addAppender(logs);

        String victimEmail = "victim.secret@cookly.vn";
        try {
            EnumSet<RateLimitOperation> failClosedOps = EnumSet.of(
                    RateLimitOperation.LOGIN,
                    RateLimitOperation.REGISTER,
                    RateLimitOperation.PASSWORD_FORGOT,
                    RateLimitOperation.PASSWORD_RESET,
                    RateLimitOperation.PASSWORD_CHANGE,
                    RateLimitOperation.GOOGLE_OAUTH,
                    RateLimitOperation.EMAIL_RESEND
            );
            for (RateLimitOperation op : failClosedOps) {
                RateLimitPolicy policy = RateLimitPolicy.of(
                        "FAIL_TEST_" + op.name(), 1, op, 5, 1, 1, Duration.ofMinutes(5), Duration.ZERO
                );
                assertThatThrownBy(() -> service.checkAndConsume(policy, RateLimitScope.EMAIL, victimEmail))
                        .isInstanceOf(ServiceUnavailableException.class)
                        .satisfies(ex -> assertThat(((ServiceUnavailableException) ex).getErrorCode())
                                .isEqualTo(RateLimitServiceImpl.ERROR_CODE_RATE_LIMITER_UNAVAILABLE))
                        .hasMessageNotContaining(victimEmail)
                        .hasMessageNotContaining(TEST_SECRET);
            }

            EnumSet<RateLimitOperation> failOpenOps = EnumSet.of(
                    RateLimitOperation.LOGOUT,
                    RateLimitOperation.LOGOUT_ALL,
                    RateLimitOperation.EMAIL_VERIFY
            );
            for (RateLimitOperation op : failOpenOps) {
                RateLimitPolicy policy = RateLimitPolicy.of(
                        "FAIL_TEST_" + op.name(), 1, op, 5, 1, 1, Duration.ofMinutes(5), Duration.ZERO
                );
                RateLimitDecision decision = service.checkAndConsume(policy, RateLimitScope.USER, "user-123");
                assertThat(decision.allowed()).isTrue();
                assertThat(decision.degradedFailOpen()).isTrue();
            }

            // Input validation bugs must never be swallowed as fail-open!
            RateLimitPolicy logoutPolicy = RateLimitPolicy.of(
                    "FAIL_TEST_LOGOUT", 1, RateLimitOperation.LOGOUT, 5, 1, 1, Duration.ofMinutes(5), Duration.ZERO
            );
            assertThatThrownBy(() -> service.checkAndConsume(logoutPolicy, RateLimitScope.USER, "   "))
                    .isInstanceOf(IllegalArgumentException.class);

            List<String> loggedMessages = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(loggedMessages).noneMatch(msg ->
                    msg.contains(victimEmail)
                            || msg.contains("user-123")
                            || msg.contains(TEST_SECRET)
                            || msg.contains("EMAIL:")
            );
        } finally {
            serviceLogger.detachAppender(logs);
        }
    }
}
