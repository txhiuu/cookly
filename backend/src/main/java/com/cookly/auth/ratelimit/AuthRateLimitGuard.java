package com.cookly.auth.ratelimit;

import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.auth.security.RateLimitProperties.Policies;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.common.exception.ServiceUnavailableException;
import com.cookly.common.exception.TooManyRequestsException;
import com.cookly.common.util.NormalizationUtils;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Centralized authentication endpoint policy orchestrator (WP04-E2.3 / WP04-E2.4).
 * Enforces IP, pairwise (IP + normalized email), authenticated User ID, and Token Family limits
 * using deadlock-free atomic multi-bucket transactions and distributed alert-suppressed abuse signals
 * that prevent remote attackers from locking out victim accounts or flooding logs.
 */
@Component
public class AuthRateLimitGuard {

    private static final Logger log = LoggerFactory.getLogger(AuthRateLimitGuard.class);

    private final RateLimitService rateLimitService;
    private final RateLimitProperties properties;
    private final RefreshTokenRepository refreshTokenRepository;
    private final MeterRegistry meterRegistry;

    public AuthRateLimitGuard(
            RateLimitService rateLimitService,
            RateLimitProperties properties,
            RefreshTokenRepository refreshTokenRepository
    ) {
        this(rateLimitService, properties, refreshTokenRepository, null);
    }

    @Autowired
    public AuthRateLimitGuard(
            RateLimitService rateLimitService,
            RateLimitProperties properties,
            RefreshTokenRepository refreshTokenRepository,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.rateLimitService = Objects.requireNonNull(rateLimitService, "rateLimitService must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.refreshTokenRepository = Objects.requireNonNull(refreshTokenRepository, "refreshTokenRepository must not be null");
        this.meterRegistry = meterRegistryProvider != null ? meterRegistryProvider.getIfAvailable() : null;
    }

    public void guardRegister(String clientIp, String rawEmail) {
        Policies p = properties.getPolicies();
        enforceIpAndPairwiseEmail(
                RateLimitOperation.REGISTER,
                clientIp,
                rawEmail,
                p.toRegisterIpPolicy(),
                p.toRegisterIpEmailPolicy(),
                null
        );
    }

    public void guardLogin(String clientIp, String rawEmail) {
        Policies p = properties.getPolicies();
        enforceIpAndPairwiseEmail(
                RateLimitOperation.LOGIN,
                clientIp,
                rawEmail,
                p.toLoginIpPolicy(),
                p.toLoginIpEmailPolicy(),
                p.toLoginEmailSignalPolicy()
        );
    }

    public void guardGoogleOAuth(String clientIp) {
        Policies p = properties.getPolicies();
        enforceSingle(p.toGoogleOauthIpPolicy(), RateLimitScope.IP, requireClientIp(clientIp));
    }

    public void guardRefresh(String clientIp, UUID knownTokenFamilyId, String rawRefreshToken) {
        if (!rateLimitService.isEnabled()) {
            return;
        }
        String ip = requireClientIp(clientIp);
        Policies p = properties.getPolicies();
        List<RateLimitCheckTarget> targets = new ArrayList<>(2);
        targets.add(new RateLimitCheckTarget(p.toRefreshIpPolicy(), RateLimitScope.IP, ip));

        UUID familyId = knownTokenFamilyId != null ? knownTokenFamilyId : lookupFamilyIdForRefresh(rawRefreshToken);
        if (familyId != null) {
            targets.add(new RateLimitCheckTarget(p.toRefreshTokenFamilyPolicy(), RateLimitScope.TOKEN_FAMILY, familyId.toString()));
        }

        enforceAll(RateLimitOperation.REFRESH, targets);
    }

    public void guardEmailVerify(String clientIp) {
        Policies p = properties.getPolicies();
        enforceSingle(p.toEmailVerifyIpPolicy(), RateLimitScope.IP, requireClientIp(clientIp));
    }

    public void guardEmailResend(String clientIp, String rawEmail) {
        Policies p = properties.getPolicies();
        enforceIpAndPairwiseEmail(
                RateLimitOperation.EMAIL_RESEND,
                clientIp,
                rawEmail,
                p.toEmailResendIpPolicy(),
                p.toEmailResendIpEmailPolicy(),
                p.toEmailResendEmailSignalPolicy()
        );
    }

    public void guardPasswordForgot(String clientIp, String rawEmail) {
        Policies p = properties.getPolicies();
        enforceIpAndPairwiseEmail(
                RateLimitOperation.PASSWORD_FORGOT,
                clientIp,
                rawEmail,
                p.toPasswordForgotIpPolicy(),
                p.toPasswordForgotIpEmailPolicy(),
                p.toPasswordForgotEmailSignalPolicy()
        );
    }

    public void guardPasswordReset(String clientIp) {
        Policies p = properties.getPolicies();
        enforceSingle(p.toPasswordResetIpPolicy(), RateLimitScope.IP, requireClientIp(clientIp));
    }

    public void guardPasswordChange(UUID userId, String clientIp) {
        Policies p = properties.getPolicies();
        enforceUserAndIp(
                RateLimitOperation.PASSWORD_CHANGE,
                userId,
                clientIp,
                p.toPasswordChangeUserPolicy(),
                p.toPasswordChangeIpPolicy()
        );
    }

    public void guardLogout(UUID userId, String clientIp) {
        Policies p = properties.getPolicies();
        enforceUserAndIp(
                RateLimitOperation.LOGOUT,
                userId,
                clientIp,
                p.toLogoutUserPolicy(),
                p.toLogoutIpPolicy()
        );
    }

    public void guardLogoutAll(UUID userId, String clientIp) {
        Policies p = properties.getPolicies();
        enforceUserAndIp(
                RateLimitOperation.LOGOUT_ALL,
                userId,
                clientIp,
                p.toLogoutAllUserPolicy(),
                p.toLogoutAllIpPolicy()
        );
    }

    private void enforceIpAndPairwiseEmail(
            RateLimitOperation operation,
            String clientIp,
            String rawEmail,
            RateLimitPolicy ipPolicy,
            RateLimitPolicy ipEmailPolicy,
            RateLimitPolicy nonBlockingEmailSignalPolicy
    ) {
        if (!rateLimitService.isEnabled()) {
            return;
        }
        String ip = requireClientIp(clientIp);
        String normalizedEmail = NormalizationUtils.normalizeEmail(rawEmail);

        List<RateLimitCheckTarget> hardTargets = new ArrayList<>(2);
        hardTargets.add(new RateLimitCheckTarget(ipPolicy, RateLimitScope.IP, ip));
        if (normalizedEmail != null) {
            String pairwiseIdentifier = formatPairwiseIpEmail(ip, normalizedEmail);
            hardTargets.add(new RateLimitCheckTarget(ipEmailPolicy, RateLimitScope.IP_EMAIL, pairwiseIdentifier));
        }

        enforceAll(operation, hardTargets);

        if (nonBlockingEmailSignalPolicy != null && normalizedEmail != null) {
            recordNonBlockingAbuseSignal(nonBlockingEmailSignalPolicy, normalizedEmail);
        }
    }

    private void enforceUserAndIp(
            RateLimitOperation operation,
            UUID userId,
            String clientIp,
            RateLimitPolicy userPolicy,
            RateLimitPolicy ipPolicy
    ) {
        if (!rateLimitService.isEnabled()) {
            return;
        }
        Objects.requireNonNull(userId, "userId must not be null");
        String ip = requireClientIp(clientIp);

        enforceAll(operation, List.of(
                new RateLimitCheckTarget(userPolicy, RateLimitScope.USER, userId.toString()),
                new RateLimitCheckTarget(ipPolicy, RateLimitScope.IP, ip)
        ));
    }

    private void enforceSingle(RateLimitPolicy policy, RateLimitScope scope, String identifier) {
        if (!rateLimitService.isEnabled()) {
            return;
        }
        final RateLimitDecision decision;
        try {
            decision = rateLimitService.checkAndConsume(policy, scope, identifier);
        } catch (ServiceUnavailableException ex) {
            recordFailClosedErrorMetric(policy.operation());
            throw ex;
        }
        recordDecisionMetric(policy.operation(), decision);
        if (!decision.allowed()) {
            throw new TooManyRequestsException(decision.retryAfterSecondsCeil());
        }
    }

    private void enforceAll(RateLimitOperation operation, List<RateLimitCheckTarget> targets) {
        final RateLimitDecision decision;
        try {
            decision = rateLimitService.checkAndConsumeAll(operation, targets);
        } catch (ServiceUnavailableException ex) {
            recordFailClosedErrorMetric(operation);
            throw ex;
        }
        recordDecisionMetric(operation, decision);
        if (!decision.allowed()) {
            throw new TooManyRequestsException(decision.retryAfterSecondsCeil());
        }
    }

    private void recordNonBlockingAbuseSignal(RateLimitPolicy signalPolicy, String normalizedEmail) {
        final RateLimitDecision signalDecision;
        try {
            signalDecision = rateLimitService.checkAndConsume(
                    signalPolicy,
                    RateLimitScope.EMAIL,
                    normalizedEmail
            );
        } catch (ServiceUnavailableException | RateLimitStoreException ex) {
            // Non-blocking abuse signal telemetry must never change authentication outcome.
            recordAbuseSignalMetric(signalPolicy, "error");
            log.debug(
                    "Non-blocking abuse signal check degraded cleanly (operation={}, policy={})",
                    signalPolicy.operation(),
                    signalPolicy.policyName()
            );
            return;
        }

        if (signalDecision.allowed()) {
            return;
        }

        Duration suppressionWindow = Duration.ofSeconds(
                properties.getAbuseSignal().getAlertSuppressionSeconds()
        );
        boolean shouldEmitAlert;
        try {
            shouldEmitAlert = rateLimitService.tryAcquireAbuseAlertWindow(
                    signalPolicy,
                    RateLimitScope.EMAIL,
                    normalizedEmail,
                    suppressionWindow
            );
        } catch (ServiceUnavailableException | RateLimitStoreException ex) {
            recordAbuseSignalMetric(signalPolicy, "error");
            log.debug(
                    "Abuse signal alert suppression check degraded cleanly (operation={}, policy={})",
                    signalPolicy.operation(),
                    signalPolicy.policyName()
            );
            return;
        }

        if (shouldEmitAlert) {
            recordAbuseSignalMetric(signalPolicy, "triggered");
            // Never log raw email, IP, secret, or bucket key, and never block legitimate users across IPs.
            log.warn(
                    "Distributed abuse signal threshold exceeded (operation={}, policy={}, suppressionWindowSeconds={}, retryAfterSeconds={})",
                    signalPolicy.operation(),
                    signalPolicy.policyName(),
                    suppressionWindow.toSeconds(),
                    signalDecision.retryAfterSecondsCeil()
            );
        } else {
            recordAbuseSignalMetric(signalPolicy, "suppressed");
        }
    }

    private void recordFailClosedErrorMetric(RateLimitOperation operation) {
        if (meterRegistry == null || operation == null) {
            return;
        }
        try {
            meterRegistry.counter(
                    "cookly.auth.rate_limit.decisions",
                    "operation", operation.name().toLowerCase(Locale.ROOT),
                    "outcome", "error_fail_closed"
            ).increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record fail-closed rate-limit metric: {}", ex.getMessage());
        }
    }

    private void recordDecisionMetric(RateLimitOperation operation, RateLimitDecision decision) {
        if (meterRegistry == null || decision == null) {
            return;
        }
        String outcome = decision.degradedFailOpen()
                ? "degraded_fail_open"
                : (decision.allowed() ? "allowed" : "denied");
        try {
            meterRegistry.counter(
                    "cookly.auth.rate_limit.decisions",
                    "operation", operation.name().toLowerCase(Locale.ROOT),
                    "outcome", outcome
            ).increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record rate-limit decision metric: {}", ex.getMessage());
        }
    }

    private void recordAbuseSignalMetric(RateLimitPolicy signalPolicy, String state) {
        if (meterRegistry == null) {
            return;
        }
        try {
            meterRegistry.counter(
                    "cookly.auth.rate_limit.abuse_signal",
                    "operation", signalPolicy.operation().name().toLowerCase(Locale.ROOT),
                    "policy", signalPolicy.policyName(),
                    "state", state
            ).increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record abuse signal metric: {}", ex.getMessage());
        }
    }

    private UUID lookupFamilyIdForRefresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return null;
        }
        try {
            String tokenHash = TokenHashUtils.sha256(rawRefreshToken.trim());
            return refreshTokenRepository.findTokenFamilyIdByTokenHash(tokenHash).orElse(null);
        } catch (DataAccessException ex) {
            // REFRESH is FAIL_CLOSED under ADR-024.
            log.error("Failed to resolve refresh token family during rate-limit enforcement", ex);
            throw new ServiceUnavailableException(
                    RateLimitServiceImpl.ERROR_CODE_RATE_LIMITER_UNAVAILABLE,
                    "Authentication protection service is temporarily unavailable"
            );
        }
    }

    private static String formatPairwiseIpEmail(String normalizedIp, String normalizedEmail) {
        return "ip:" + normalizedIp + "|email:" + normalizedEmail;
    }

    private static String requireClientIp(String clientIp) {
        String trimmed = NormalizationUtils.trimToNull(clientIp);
        if (trimmed == null) {
            throw new IllegalStateException("Resolved client IP address must not be blank");
        }
        return trimmed;
    }
}
