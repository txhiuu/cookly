package com.cookly.auth.ratelimit;

import com.cookly.auth.security.RateLimitProperties;
import com.cookly.common.exception.ServiceUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.security.rate-limit.enabled=true",
        "app.security.rate-limit.hmac-secret=Y29va2x5LXRlc3Qtb25seS1yYXRlLWxpbWl0LWhtYWMta2V5LTIwMjYtMzJieXRlcyE=",
        "spring.datasource.hikari.maximum-pool-size=12"
})
class PostgresRateLimitIntegrationTest {

    private static final String POLICY_PREFIX = "E2_2_TEST_";

    @Autowired
    private RateLimitService rateLimitService;

    @Autowired
    private RateLimitProperties rateLimitProperties;

    @Autowired
    private RateLimitKeyGenerator rateLimitKeyGenerator;

    @Autowired
    private NamedParameterJdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<String> createdPrefixes = new ArrayList<>();

    @BeforeEach
    void setUp() {
        assertThat(rateLimitService.isEnabled()).isTrue();
    }

    @AfterEach
    void cleanUpBuckets() {
        jdbcTemplate.update(
                "DELETE FROM rate_limit_buckets WHERE policy_name LIKE :prefix",
                new MapSqlParameterSource("prefix", POLICY_PREFIX + "%")
        );
        createdPrefixes.clear();
    }

    @Test
    void shouldCreateConsumeDenyRefillAndExpireWithoutPiiOrRefillSlowdown() throws Exception {
        String policyName = POLICY_PREFIX + "LIFECYCLE_" + uniqueSuffix();
        String rawIp = "203.0.113.77";
        String rawEmail = "Sensitive.Chef@Cookly.vn";

        RateLimitPolicy policy = RateLimitPolicy.of(
                policyName,
                1,
                RateLimitOperation.LOGIN,
                3,
                2.0, // 1 token per 500ms (wide timing margin over local Docker TCP calls)
                1,
                Duration.ofSeconds(10),
                Duration.ZERO
        );

        // 1..3 consume down to 0
        RateLimitDecision d1 = rateLimitService.checkAndConsume(policy, RateLimitScope.IP, rawIp);
        RateLimitDecision d2 = rateLimitService.checkAndConsume(policy, RateLimitScope.IP, rawIp);
        RateLimitDecision d3 = rateLimitService.checkAndConsume(policy, RateLimitScope.IP, rawIp);
        assertThat(d1.allowed()).isTrue();
        assertThat(d2.allowed()).isTrue();
        assertThat(d3.allowed()).isTrue();
        assertThat(d3.remainingWholeTokens()).isZero();

        // 4th hits over capacity -> denied with retryAfter >= 1s (RFC int ceil)
        RateLimitDecision d4 = rateLimitService.checkAndConsume(policy, RateLimitScope.IP, rawIp);
        assertThat(d4.allowed()).isFalse();
        assertThat(d4.retryAfter()).isPositive();
        assertThat(d4.retryAfterSecondsCeil()).isGreaterThanOrEqualTo(1L);

        // Rapid denied attempts must NOT shift last_refilled_at forward and stall refill
        for (int i = 0; i < 3; i++) {
            assertThat(rateLimitService.checkAndConsume(policy, RateLimitScope.IP, rawIp).allowed()).isFalse();
        }
        Thread.sleep(560L);
        RateLimitDecision afterRefill = rateLimitService.checkAndConsume(policy, RateLimitScope.IP, rawIp);
        assertThat(afterRefill.allowed()).isTrue();

        // Also store an EMAIL bucket and verify PostgreSQL contains ZERO raw IP or raw email
        assertThat(rateLimitService.checkAndConsume(policy, RateLimitScope.EMAIL, rawEmail).allowed()).isTrue();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT bucket_key, policy_name FROM rate_limit_buckets WHERE policy_name = :policyName",
                new MapSqlParameterSource("policyName", policyName)
        );
        assertThat(rows).hasSize(2);
        for (Map<String, Object> row : rows) {
            String bucketKey = (String) row.get("bucket_key");
            assertThat(bucketKey)
                    .doesNotContain(rawIp)
                    .doesNotContain("sensitive.chef")
                    .doesNotContain("cookly.vn");
        }

        // Separate short-TTL bucket expires cleanly after 1s and resets to full capacity (remaining=2)
        String expiryPolicyName = POLICY_PREFIX + "EXPIRY_" + uniqueSuffix();
        RateLimitPolicy shortTtlPolicy = RateLimitPolicy.of(
                expiryPolicyName,
                1,
                RateLimitOperation.LOGIN,
                3,
                0.001,
                1,
                Duration.ofSeconds(1),
                Duration.ZERO
        );
        assertThat(rateLimitService.checkAndConsume(shortTtlPolicy, RateLimitScope.IP, rawIp).allowed()).isTrue();
        assertThat(rateLimitService.checkAndConsume(shortTtlPolicy, RateLimitScope.IP, rawIp).allowed()).isTrue();
        assertThat(rateLimitService.checkAndConsume(shortTtlPolicy, RateLimitScope.IP, rawIp).allowed()).isTrue();
        assertThat(rateLimitService.checkAndConsume(shortTtlPolicy, RateLimitScope.IP, rawIp).allowed()).isFalse();

        Thread.sleep(1150L);
        RateLimitDecision afterExpiry = rateLimitService.checkAndConsume(shortTtlPolicy, RateLimitScope.IP, rawIp);
        assertThat(afterExpiry.allowed()).isTrue();
        assertThat(afterExpiry.remainingWholeTokens()).isEqualTo(2L);
    }

    @Test
    void shouldResetBucketSafelyOnPolicyVersionOrConfigurationChange() {
        String policyName = POLICY_PREFIX + "MISMATCH_" + uniqueSuffix();
        String userId = UUID.randomUUID().toString();

        RateLimitPolicy v1 = RateLimitPolicy.of(
                policyName, 1, RateLimitOperation.REGISTER, 5, 0.01, 1, Duration.ofMinutes(10), Duration.ZERO
        );
        RateLimitDecision d1 = rateLimitService.checkAndConsume(v1, RateLimitScope.USER, userId);
        assertThat(d1.allowed()).isTrue();
        assertThat(d1.remainingWholeTokens()).isEqualTo(4L);

        // Policy lowers capacity from 5 -> 2 and bumps version -> stale balance (4) must NOT leak under capacity 2!
        RateLimitPolicy v2 = RateLimitPolicy.of(
                policyName, 2, RateLimitOperation.REGISTER, 2, 0.01, 1, Duration.ofMinutes(10), Duration.ZERO
        );
        RateLimitDecision afterChange = rateLimitService.checkAndConsume(v2, RateLimitScope.USER, userId);
        assertThat(afterChange.allowed()).isTrue();
        assertThat(afterChange.remainingWholeTokens()).isEqualTo(1L);

        RateLimitDecision secondV2 = rateLimitService.checkAndConsume(v2, RateLimitScope.USER, userId);
        assertThat(secondV2.allowed()).isTrue();
        assertThat(secondV2.remainingWholeTokens()).isZero();

        RateLimitDecision thirdV2 = rateLimitService.checkAndConsume(v2, RateLimitScope.USER, userId);
        assertThat(thirdV2.allowed()).isFalse();
    }

    @Test
    void shouldSerializeTenConcurrentThreadsAcrossExactCapacityWithoutLostUpdatesOrDuplicates() throws Exception {
        String policyName = POLICY_PREFIX + "CONCURRENT_" + uniqueSuffix();
        String key = "concurrent-" + UUID.randomUUID() + "@cookly.vn";
        RateLimitPolicy policy = RateLimitPolicy.of(
                policyName,
                1,
                RateLimitOperation.LOGIN,
                4,
                0.001, // effectively zero refill during burst
                1,
                Duration.ofMinutes(5),
                Duration.ZERO
        );

        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);

        try {
            List<Future<RateLimitDecision>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<RateLimitDecision> task = () -> {
                    ready.countDown();
                    startGate.await();
                    return rateLimitService.checkAndConsume(policy, RateLimitScope.EMAIL, key);
                };
                futures.add(executor.submit(task));
            }

            ready.await();
            startGate.countDown();

            int allowedCount = 0;
            int deniedCount = 0;
            for (Future<RateLimitDecision> future : futures) {
                RateLimitDecision decision = future.get();
                if (decision.allowed()) {
                    allowedCount++;
                } else {
                    deniedCount++;
                }
            }

            assertThat(allowedCount).isEqualTo(4);
            assertThat(deniedCount).isEqualTo(6);

            Integer rowCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM rate_limit_buckets WHERE policy_name = :policyName",
                    new MapSqlParameterSource("policyName", policyName),
                    Integer.class
            );
            assertThat(rowCount).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldShareStateAcrossTwoIndependentServiceInstancesAndNotRefundTokensOnCallerRollback() {
        String policyName = POLICY_PREFIX + "MULTI_INST_" + uniqueSuffix();
        String sharedIp = "198.51.100.200";
        RateLimitPolicy policy = RateLimitPolicy.of(
                policyName, 1, RateLimitOperation.PASSWORD_FORGOT, 3, 0.001, 1, Duration.ofMinutes(5), Duration.ZERO
        );

        RateLimitService instanceA = new RateLimitServiceImpl(
                rateLimitProperties,
                new HmacRateLimitKeyGenerator(rateLimitProperties, true),
                new PostgresRateLimitStore(jdbcTemplate, transactionManager)
        );
        RateLimitService instanceB = new RateLimitServiceImpl(
                rateLimitProperties,
                new HmacRateLimitKeyGenerator(rateLimitProperties, true),
                new PostgresRateLimitStore(jdbcTemplate, transactionManager)
        );

        // Wrap Instance A consumption inside an outer transaction that rolls back -> REQUIRES_NEW keeps token consumed!
        TransactionTemplate outerTx = new TransactionTemplate(transactionManager);
        outerTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        outerTx.executeWithoutResult(status -> {
            assertThat(instanceA.checkAndConsume(policy, RateLimitScope.IP, sharedIp).allowed()).isTrue();
            status.setRollbackOnly();
        });

        // Instance B sees only 2 remaining tokens -> consumes remaining 2 -> 4th call on Instance A denied!
        assertThat(instanceB.checkAndConsume(policy, RateLimitScope.IP, sharedIp).allowed()).isTrue();
        RateLimitDecision third = instanceB.checkAndConsume(policy, RateLimitScope.IP, sharedIp);
        assertThat(third.allowed()).isTrue();
        assertThat(third.remainingWholeTokens()).isZero();

        RateLimitDecision fourthOnA = instanceA.checkAndConsume(policy, RateLimitScope.IP, sharedIp);
        assertThat(fourthOnA.allowed()).isFalse();
    }

    @Test
    void shouldApplyFiniteCooldownInPostgresWithoutExtendingOnSpamAndRecoverAfterCooldown() throws Exception {
        String policyName = POLICY_PREFIX + "COOLDOWN_" + uniqueSuffix();
        String ip = "198.51.100.77";
        RateLimitPolicy policy = RateLimitPolicy.of(
                policyName,
                1,
                RateLimitOperation.LOGIN,
                2,
                2.0, // 1 token per 500ms; cooldown=700ms outlasts first token refill
                1,
                Duration.ofMinutes(5),
                Duration.ofMillis(700)
        );

        assertThat(rateLimitService.checkAndConsume(policy, RateLimitScope.IP, ip).allowed()).isTrue();
        assertThat(rateLimitService.checkAndConsume(policy, RateLimitScope.IP, ip).allowed()).isTrue();

        // Third call finds bucket drained (< 500ms) -> activates cooldown blocked_until
        RateLimitDecision firstDenied = rateLimitService.checkAndConsume(policy, RateLimitScope.IP, ip);
        assertThat(firstDenied.allowed()).isFalse();

        Instant initialBlockedUntil = jdbcTemplate.queryForObject(
                "SELECT blocked_until FROM rate_limit_buckets WHERE policy_name = :policyName",
                new MapSqlParameterSource("policyName", policyName),
                OffsetDateTime.class
        ).toInstant();

        // Spam requests while blocked must NOT push blocked_until further into the future
        Thread.sleep(80L);
        assertThat(rateLimitService.checkAndConsume(policy, RateLimitScope.IP, ip).allowed()).isFalse();
        Instant blockedAfterSpam = jdbcTemplate.queryForObject(
                "SELECT blocked_until FROM rate_limit_buckets WHERE policy_name = :policyName",
                new MapSqlParameterSource("policyName", policyName),
                OffsetDateTime.class
        ).toInstant();
        assertThat(blockedAfterSpam).isEqualTo(initialBlockedUntil);

        // Once cooldown passes (and > 500ms refill elapsed), account recovers automatically
        Thread.sleep(720L);
        assertThat(rateLimitService.checkAndConsume(policy, RateLimitScope.IP, ip).allowed()).isTrue();
    }

    @Test
    void shouldApplyFailClosedAndFailOpenPoliciesOnRealPostgresStoreDataAccessException() {
        NamedParameterJdbcTemplate brokenJdbcTemplate = new NamedParameterJdbcTemplate(
                jdbcTemplate.getJdbcOperations()
        ) {
            @Override
            public <T> T queryForObject(
                    String sql,
                    org.springframework.jdbc.core.namedparam.SqlParameterSource paramSource,
                    org.springframework.jdbc.core.RowMapper<T> rowMapper
            ) {
                throw new DataAccessResourceFailureException("Simulated PostgreSQL outage");
            }
        };
        RateLimitStore failingPostgresStore = new PostgresRateLimitStore(brokenJdbcTemplate, transactionManager);
        RateLimitService outageService = new RateLimitServiceImpl(
                rateLimitProperties,
                rateLimitKeyGenerator,
                failingPostgresStore
        );

        RateLimitPolicy failClosedLogin = RateLimitPolicy.of(
                POLICY_PREFIX + "OUTAGE_LOGIN", 1, RateLimitOperation.LOGIN, 5, 1, 1, Duration.ofMinutes(5), Duration.ZERO
        );
        assertThatThrownBy(() -> outageService.checkAndConsume(failClosedLogin, RateLimitScope.IP, "203.0.113.9"))
                .isInstanceOf(ServiceUnavailableException.class)
                .satisfies(ex -> assertThat(((ServiceUnavailableException) ex).getErrorCode())
                        .isEqualTo(RateLimitServiceImpl.ERROR_CODE_RATE_LIMITER_UNAVAILABLE));

        RateLimitPolicy failOpenLogout = RateLimitPolicy.of(
                POLICY_PREFIX + "OUTAGE_LOGOUT", 1, RateLimitOperation.LOGOUT, 5, 1, 1, Duration.ofMinutes(5), Duration.ZERO
        );
        RateLimitDecision degraded = outageService.checkAndConsume(failOpenLogout, RateLimitScope.USER, "user-42");
        assertThat(degraded.allowed()).isTrue();
        assertThat(degraded.degradedFailOpen()).isTrue();
    }

    private static String uniqueSuffix() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
