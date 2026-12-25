package com.cookly.auth.ratelimit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.security.rate-limit.enabled=true",
        "app.security.rate-limit.hmac-secret=Y29va2x5LXRlc3Qtb25seS1yYXRlLWxpbWl0LWhtYWMta2V5LTIwMjYtMzJieXRlcyE=",
        "app.security.rate-limit.cleanup.enabled=true",
        "app.security.rate-limit.cleanup.interval-ms=600000",
        "app.security.rate-limit.cleanup.initial-delay-ms=600000",
        "app.security.rate-limit.cleanup.batch-size=3",
        "app.security.rate-limit.cleanup.max-batches-per-run=1",
        "app.security.rate-limit.cleanup.lock-timeout-ms=500",
        "app.security.rate-limit.cleanup.failure-log-cooldown-seconds=60",
        "app.security.rate-limit.abuse-signal.alert-suppression-seconds=2",
        "app.security.rate-limit.policies.login-ip.capacity=4",
        "app.security.rate-limit.policies.login-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.login-ip-email.capacity=2",
        "app.security.rate-limit.policies.login-ip-email.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.login-ip-email.cooldown-seconds=3",
        "app.security.rate-limit.policies.login-email-signal.capacity=3",
        "app.security.rate-limit.policies.login-email-signal.refill-rate-per-second=0.01",
        "app.mail.enabled=false",
        "spring.datasource.hikari.maximum-pool-size=16"
})
class RateLimitCleanupAndAuditIntegrationTest {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NamedParameterJdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private RateLimitCleanupService cleanupService;

    @Autowired
    private RateLimitCleanupScheduler cleanupScheduler;

    @Autowired
    private RateLimitProperties rateLimitProperties;

    @Autowired
    private RateLimitKeyGenerator keyGenerator;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoSpyBean
    private PostgresRateLimitStore postgresRateLimitStore;

    private final List<UUID> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        reset(postgresRateLimitStore);
        jdbcTemplate.update("DELETE FROM rate_limit_buckets", new MapSqlParameterSource());
    }

    @AfterEach
    void tearDown() {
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
    void shouldCleanOnlyExpiredUnblockedBucketsInBoundedBatchesAndContinueOnSubsequentRuns() {
        for (int i = 0; i < 8; i++) {
            insertBucket("exp_" + i, -600L - (i * 10L), null);
        }
        insertBucket("active_valid_1", 1800L, null);
        insertBucket("active_cooldown_1", 1800L, 120L);
        insertBucket("expired_but_active_cooldown", -60L, 120L);

        // Batch size = 3, maxBatchesPerRun = 1 -> deletes oldest 3 expired rows per tick
        RateLimitCleanupResult r1 = cleanupService.cleanExpiredBuckets();
        assertThat(r1.outcome()).isEqualTo(RateLimitCleanupOutcome.CLEANED);
        assertThat(r1.deletedCount()).isEqualTo(3L);
        assertThat(r1.lockAcquired()).isTrue();

        RateLimitCleanupResult r2 = cleanupService.cleanExpiredBuckets();
        assertThat(r2.outcome()).isEqualTo(RateLimitCleanupOutcome.CLEANED);
        assertThat(r2.deletedCount()).isEqualTo(3L);

        RateLimitCleanupResult r3 = cleanupService.cleanExpiredBuckets();
        assertThat(r3.outcome()).isEqualTo(RateLimitCleanupOutcome.CLEANED);
        assertThat(r3.deletedCount()).isEqualTo(2L);

        RateLimitCleanupResult r4 = cleanupService.cleanExpiredBuckets();
        assertThat(r4.outcome()).isEqualTo(RateLimitCleanupOutcome.NO_EXPIRED_BUCKETS);
        assertThat(r4.deletedCount()).isZero();

        List<String> remainingKeys = jdbcTemplate.queryForList(
                "SELECT bucket_key FROM rate_limit_buckets ORDER BY bucket_key",
                new MapSqlParameterSource(),
                String.class
        );
        assertThat(remainingKeys).containsExactly(
                "active_cooldown_1",
                "active_valid_1",
                "expired_but_active_cooldown"
        );
    }

    @Test
    void shouldCoordinateAcrossInstancesWithAdvisoryLockAndSkipLockedLiveRowsSafely() throws Exception {
        for (int i = 0; i < 5; i++) {
            insertBucket("lock_test_" + i, -300L, null);
        }

        // 1. Simulate Instance B holding the PostgreSQL transaction advisory lock -> Instance A skips cleanly.
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement lockStmt = conn.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                lockStmt.setLong(1, rateLimitProperties.getCleanup().getLockKey());
                lockStmt.execute();

                RateLimitCleanupResult skipped = cleanupService.cleanExpiredBuckets();
                assertThat(skipped.outcome()).isEqualTo(RateLimitCleanupOutcome.SKIPPED_LOCK_CONTENTION);
                assertThat(skipped.lockAcquired()).isFalse();
                assertThat(skipped.deletedCount()).isZero();
            } finally {
                conn.rollback();
            }
        }

        // 2. Simulate an auth request holding a row-level FOR UPDATE lock on one expiring bucket ->
        // FOR UPDATE SKIP LOCKED cleans all 4 unlocked expired rows without blocking or erroring.
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement rowLockStmt = conn.prepareStatement(
                    "SELECT bucket_key FROM rate_limit_buckets WHERE bucket_key = 'lock_test_0' FOR UPDATE")) {
                rowLockStmt.execute();

                RateLimitCleanupResult partial = cleanupService.cleanExpiredBuckets();
                assertThat(partial.outcome()).isEqualTo(RateLimitCleanupOutcome.CLEANED);
                assertThat(partial.deletedCount()).isEqualTo(3L);

                RateLimitCleanupResult second = cleanupService.cleanExpiredBuckets();
                assertThat(second.outcome()).isEqualTo(RateLimitCleanupOutcome.CLEANED);
                assertThat(second.deletedCount()).isEqualTo(1L);
            } finally {
                conn.rollback();
            }
        }

        // Once unlocked, remaining row cleans cleanly.
        RateLimitCleanupResult finalSweep = cleanupService.cleanExpiredBuckets();
        assertThat(finalSweep.deletedCount()).isEqualTo(1L);
        assertThat(countBuckets()).isZero();

        // 3. Simulate 4 concurrent backend instances triggering cleanup at the exact same instant over 15 expired rows.
        for (int i = 0; i < 15; i++) {
            insertBucket("multi_inst_" + i, -300L, null);
        }
        int instances = 4;
        ExecutorService pool = Executors.newFixedThreadPool(instances);
        CountDownLatch ready = new CountDownLatch(instances);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<RateLimitCleanupResult>> futures = new ArrayList<>();
            for (int i = 0; i < instances; i++) {
                Callable<RateLimitCleanupResult> runner = () -> {
                    ready.countDown();
                    assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                    return cleanupService.cleanExpiredBuckets();
                };
                futures.add(pool.submit(runner));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            long totalDeleted = 0L;
            int acquired = 0;
            for (Future<RateLimitCleanupResult> f : futures) {
                RateLimitCleanupResult r = f.get(15, TimeUnit.SECONDS);
                totalDeleted += r.deletedCount();
                if (r.lockAcquired()) {
                    acquired++;
                }
            }
            assertThat(acquired).isBetween(1, instances);
            assertThat(totalDeleted).isGreaterThanOrEqualTo(3L);

            // Drain remaining batches cleanly
            while (countBuckets() > 0L) {
                cleanupService.cleanExpiredBuckets();
            }
            assertThat(countBuckets()).isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldSurviveDatabaseOutageInSchedulerWithoutHaltingApplicationOrBlockingAuth() throws Exception {
        doThrow(new RateLimitStoreException("Simulated DB cleanup failure", null))
                .when(postgresRateLimitStore).cleanupExpiredBatch(anyInt(), anyLong(), anyLong());

        // Multiple outage ticks must never throw out of scheduler or impact /api/v1/health
        cleanupScheduler.executeScheduledCleanup();
        cleanupScheduler.executeScheduledCleanup();

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void shouldSuppressDistributedEmailSignalAlertFloodInPostgresAcrossIpsAndRecoverAfterTtl() throws Exception {
        String victimEmail = "signal.victim." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn";
        createActiveUser(victimEmail, "VictimPass!2026");

        double initialTriggered = counterCount("triggered");
        double initialSuppressed = counterCount("suppressed");

        Logger guardLogger = (Logger) LoggerFactory.getLogger(AuthRateLimitGuard.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        guardLogger.addAppender(logs);

        try {
            // 5 attacker IPs consume below pairwise limit (2 each = 10 attempts).
            // Attempts #1..#3 exhaust LOGIN_EMAIL_SIGNAL (capacity=3); #4 triggers 1 alert; #5..#10 are suppressed in PostgreSQL.
            for (int bot = 1; bot <= 5; bot++) {
                String botIp = nextIp();
                for (int attempt = 0; attempt < 2; attempt++) {
                    mockMvc.perform(post("/api/v1/auth/login")
                                    .with(req -> {
                                        req.setRemoteAddr(botIp);
                                        return req;
                                    })
                                    .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"email\":\"" + victimEmail + "\",\"password\":\"WrongPass!1\",\"devicePlatform\":\"IOS\"}"))
                            .andExpect(status().isUnauthorized());
                }
            }

            List<String> firstWaveAlerts = logs.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .filter(msg -> msg.contains("LOGIN_EMAIL_SIGNAL"))
                    .toList();
            assertThat(firstWaveAlerts).hasSize(1);
            assertThat(firstWaveAlerts.get(0)).doesNotContain(victimEmail).doesNotContain("198.51.");
            assertThat(counterCount("triggered") - initialTriggered).isEqualTo(1.0);
            assertThat(counterCount("suppressed") - initialSuppressed).isEqualTo(6.0);

            // Victim's account remains ACTIVE and real login from a clean IP succeeds 200 OK
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(nextIp());
                                return req;
                            })
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + victimEmail + "\",\"password\":\"VictimPass!2026\",\"devicePlatform\":\"IOS\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

            User victim = userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(victimEmail).orElseThrow();
            assertThat(victim.getStatus()).isEqualTo(UserStatus.ACTIVE);

            // Wait for alertSuppressionSeconds (2s) TTL to expire in PostgreSQL, then verify next wave emits 1 fresh alert
            Thread.sleep(2150L);
            String postTtlBotIp = nextIp();
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(postTtlBotIp);
                                return req;
                            })
                            .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + victimEmail + "\",\"password\":\"WrongPass!2\",\"devicePlatform\":\"IOS\"}"))
                    .andExpect(status().isUnauthorized());

            List<String> totalAlerts = logs.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .filter(msg -> msg.contains("LOGIN_EMAIL_SIGNAL"))
                    .toList();
            assertThat(totalAlerts).hasSize(2);
            assertThat(counterCount("triggered") - initialTriggered).isEqualTo(2.0);
        } finally {
            guardLogger.detachAppender(logs);
        }
    }

    @Test
    void shouldPersistCooldownWithoutPartialTokenDeductionOnRollbackAndPreventDeadlocksUnderConcurrency() throws Exception {
        // Part 1: Audited micro-refill race fix — Bucket A has tokens left, Bucket B is pre-exhausted (0.999900 < 1)
        // with slow refill so cooldown persists strictly via UPDATE without deducting any tokens!
        RateLimitPolicy policyA = RateLimitPolicy.of(
                "E2_4_AUDIT_A", 1, RateLimitOperation.LOGIN, 4, 0.01, 1, Duration.ofMinutes(15), Duration.ZERO
        );
        RateLimitPolicy policyB = RateLimitPolicy.of(
                "E2_4_AUDIT_B", 1, RateLimitOperation.LOGIN, 2, 0.5, 1, Duration.ofMinutes(15), Duration.ofSeconds(5)
        );
        String keyA = keyGenerator.deriveStorageBucketKey(policyA, RateLimitScope.IP, "198.51.100.200");
        String keyB = keyGenerator.deriveStorageBucketKey(policyB, RateLimitScope.IP_EMAIL, "ip:198.51.100.200|email:audit@cookly.vn");

        // Consume once on A (4 -> 3) and twice on B (2 -> 1 -> 0, blocked_until still NULL!)
        assertThat(postgresRateLimitStore.consume(keyA, policyA).allowed()).isTrue();
        assertThat(postgresRateLimitStore.consume(keyB, policyB).allowed()).isTrue();
        assertThat(postgresRateLimitStore.consume(keyB, policyB).allowed()).isTrue();

        // Now batch consume [A, B]: A allows tentatively (3 -> 2), B denies (0 < 1, needs 5s cooldown).
        // Batch rolls back A back to 3, and persists blocked_until ONLY on B without modifying B.tokens.
        RateLimitDecision denied = postgresRateLimitStore.consumeAll(List.of(
                new RateLimitBucketRequest(keyA, policyA),
                new RateLimitBucketRequest(keyB, policyB)
        ));
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSecondsCeil()).isBetween(4L, 6L);

        Map<String, Object> rowA = jdbcTemplate.queryForMap(
                "SELECT tokens, blocked_until FROM rate_limit_buckets WHERE bucket_key = :k",
                new MapSqlParameterSource("k", keyA)
        );
        Map<String, Object> rowB = jdbcTemplate.queryForMap(
                "SELECT tokens, blocked_until, expires_at FROM rate_limit_buckets WHERE bucket_key = :k",
                new MapSqlParameterSource("k", keyB)
        );

        // Bucket A retained ALL 3 remaining tokens!
        assertThat((BigDecimal) rowA.get("tokens")).isEqualByComparingTo("3.000000");
        assertThat(rowA.get("blocked_until")).isNull();

        // Bucket B persisted finite blocked_until WITHOUT over-decrementing tokens!
        assertThat(rowB.get("blocked_until")).isNotNull();
        assertThat((BigDecimal) rowB.get("tokens")).isGreaterThanOrEqualTo(BigDecimal.ZERO);

        // Confirm Bucket A truly honors all 3 remaining requests, then denies the 4th!
        assertThat(postgresRateLimitStore.consume(keyA, policyA).allowed()).isTrue();
        assertThat(postgresRateLimitStore.consume(keyA, policyA).allowed()).isTrue();
        assertThat(postgresRateLimitStore.consume(keyA, policyA).allowed()).isTrue();
        assertThat(postgresRateLimitStore.consume(keyA, policyA).allowed()).isFalse();

        // Part 2: 8-thread concurrent intersecting reversed bucket ordering -> 0 deadlocks, exact capacity
        RateLimitPolicy concTight = RateLimitPolicy.of(
                "E2_4_CONC_TIGHT", 1, RateLimitOperation.LOGIN, 5, 0.01, 1, Duration.ofMinutes(10), Duration.ofSeconds(3)
        );
        RateLimitPolicy concWide = RateLimitPolicy.of(
                "E2_4_CONC_WIDE", 1, RateLimitOperation.LOGIN, 25, 0.01, 1, Duration.ofMinutes(10), Duration.ZERO
        );
        String ck1 = keyGenerator.deriveStorageBucketKey(concTight, RateLimitScope.IP_EMAIL, "conc-tight");
        String ck2 = keyGenerator.deriveStorageBucketKey(concWide, RateLimitScope.IP, "conc-wide");

        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<RateLimitDecision>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final boolean reverse = (i % 2 == 1);
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                    return postgresRateLimitStore.consumeAll(reverse
                            ? List.of(new RateLimitBucketRequest(ck2, concWide), new RateLimitBucketRequest(ck1, concTight))
                            : List.of(new RateLimitBucketRequest(ck1, concTight), new RateLimitBucketRequest(ck2, concWide)));
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            int allowedCount = 0;
            int deniedCount = 0;
            for (Future<RateLimitDecision> f : futures) {
                if (f.get(15, TimeUnit.SECONDS).allowed()) {
                    allowedCount++;
                } else {
                    deniedCount++;
                }
            }
            assertThat(allowedCount).isEqualTo(5);
            assertThat(deniedCount).isEqualTo(3);

            Map<String, Object> wideRow = jdbcTemplate.queryForMap(
                    "SELECT tokens FROM rate_limit_buckets WHERE bucket_key = :k",
                    new MapSqlParameterSource("k", ck2)
            );
            assertThat((BigDecimal) wideRow.get("tokens"))
                    .isBetween(new BigDecimal("19.990000"), new BigDecimal("20.050000"));
        } finally {
            executor.shutdownNow();
        }
    }

    private void insertBucket(String bucketKey, long expiresOffsetSeconds, Long blockedOffsetSeconds) {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime expiresAt = now.plusSeconds(expiresOffsetSeconds);
        OffsetDateTime createdAt = expiresAt.minusSeconds(60);
        OffsetDateTime blockedUntil = blockedOffsetSeconds == null ? null : now.plusSeconds(blockedOffsetSeconds);

        jdbcTemplate.update("""
                INSERT INTO rate_limit_buckets (
                    bucket_key, policy_name, policy_version, capacity, refill_rate_per_second,
                    tokens, last_refilled_at, blocked_until, expires_at, created_at, updated_at
                ) VALUES (
                    :bucketKey, 'E2_4_CLEANUP_TEST', 1, 10.000000, 1.000000,
                    5.000000, :createdAt, :blockedUntil, :expiresAt, :createdAt, :createdAt
                )
                """, new MapSqlParameterSource()
                .addValue("bucketKey", bucketKey)
                .addValue("blockedUntil", blockedUntil)
                .addValue("expiresAt", expiresAt)
                .addValue("createdAt", createdAt));
    }

    private long countBuckets() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rate_limit_buckets",
                new MapSqlParameterSource(),
                Long.class
        );
        return count == null ? 0L : count;
    }

    private double counterCount(String state) {
        var counter = meterRegistry.find("cookly.auth.rate_limit.abuse_signal")
                .tag("operation", "login")
                .tag("policy", "LOGIN_EMAIL_SIGNAL")
                .tag("state", state)
                .counter();
        return counter == null ? 0.0 : counter.count();
    }

    private User createActiveUser(String email, String rawPassword) {
        return transactionTemplate.execute(tx -> {
            Role userRole = roleRepository.findByName(RoleName.USER)
                    .orElseThrow(() -> new IllegalStateException("USER role missing"));
            User user = new User(email, null, passwordEncoder.encode(rawPassword), "Signal Test User");
            user.assignRole(userRole);
            user.setStatus(UserStatus.ACTIVE);
            user.markEmailVerified(java.time.Instant.now());
            User saved = userRepository.saveAndFlush(user);
            createdUserIds.add(saved.getId());
            return saved;
        });
    }

    private static String nextIp() {
        int n = IP_SEQ.getAndIncrement();
        int octet3 = (n / 200) % 250;
        int octet4 = (n % 200) + 1;
        return "198.51." + octet3 + "." + octet4;
    }
}
