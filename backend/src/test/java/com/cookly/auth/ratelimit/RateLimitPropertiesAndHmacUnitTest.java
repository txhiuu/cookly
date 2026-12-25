package com.cookly.auth.ratelimit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.auth.security.AdminBootstrapProperties;
import com.cookly.auth.security.CsrfProperties;
import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.config.RateLimitConfig;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimitPropertiesAndHmacUnitTest {

    private static final String VALID_RATE_LIMIT_SECRET = encodeSecret("cookly-rate-limit-hmac-prod-key-2026!!");
    private static final String VALID_OTHER_SECRET = encodeSecret("cookly-other-security-prod-key-2026-abc!");
    private static final String TEST_ONLY_RATE_LIMIT_SECRET = encodeSecret("cookly-test-only-rate-limit-hmac-key-2026!");

    @Test
    void shouldAllowDisabledStartupAndFailFastWhenEnabledWithMissingInvalidWeakOrPlaceholderSecret() {
        RateLimitProperties disabled = new RateLimitProperties();
        disabled.setEnabled(false);
        assertThatCode(() -> disabled.validateConfigurationAndDistinctness(null, null, null, false))
                .doesNotThrowAnyException();
        assertThat(disabled.toString()).doesNotContain("Secret=").contains("enabled=false");

        RateLimitProperties missing = enabledProps("   ");
        assertThatThrownBy(() -> missing.validateAndDecodeHmacSecret(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RATE_LIMIT_HMAC_SECRET");

        RateLimitProperties badBase64 = enabledProps("%%%not-base64%%%");
        assertThatThrownBy(() -> badBase64.validateAndDecodeHmacSecret(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Base64")
                .hasMessageNotContaining("%%%not-base64%%%");

        String shortKey = encodeSecret("short-key");
        RateLimitProperties shortProps = enabledProps(shortKey);
        assertThatThrownBy(() -> shortProps.validateAndDecodeHmacSecret(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes")
                .hasMessageNotContaining(shortKey);

        String lowEntropyKey = Base64.getEncoder().encodeToString("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".getBytes(StandardCharsets.UTF_8));
        RateLimitProperties lowEntropy = enabledProps(lowEntropyKey);
        assertThatThrownBy(() -> lowEntropy.validateAndDecodeHmacSecret(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("entropy")
                .hasMessageNotContaining(lowEntropyKey);

        String placeholderKey = encodeSecret("placeholder-rate-limit-secret-2026-32bytes");
        RateLimitProperties placeholder = enabledProps(placeholderKey);
        assertThatThrownBy(() -> placeholder.validateAndDecodeHmacSecret(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("placeholder")
                .hasMessageNotContaining(placeholderKey);

        RateLimitProperties testOnly = enabledProps(TEST_ONLY_RATE_LIMIT_SECRET);
        assertThatThrownBy(() -> testOnly.validateAndDecodeHmacSecret(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("test")
                .hasMessageNotContaining(TEST_ONLY_RATE_LIMIT_SECRET);

        assertThatCode(() -> testOnly.validateAndDecodeHmacSecret(true)).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectReusingJwtCsrfOrAdminBootstrapSecrets() {
        RateLimitProperties rateLimitProps = enabledProps(VALID_RATE_LIMIT_SECRET);

        JwtProperties sameJwt = new JwtProperties();
        sameJwt.setSecret(VALID_RATE_LIMIT_SECRET);
        assertThatThrownBy(() -> rateLimitProps.validateConfigurationAndDistinctness(sameJwt, null, null, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET")
                .hasMessageNotContaining(VALID_RATE_LIMIT_SECRET);

        JwtProperties distinctJwt = new JwtProperties();
        distinctJwt.setSecret(VALID_OTHER_SECRET);
        CsrfProperties sameCsrf = new CsrfProperties();
        sameCsrf.setSecret(VALID_RATE_LIMIT_SECRET);
        assertThatThrownBy(() -> rateLimitProps.validateConfigurationAndDistinctness(distinctJwt, sameCsrf, null, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CSRF_SECRET");

        AdminBootstrapProperties sameBootstrapSecret = new AdminBootstrapProperties();
        sameBootstrapSecret.setSecret(VALID_RATE_LIMIT_SECRET);
        assertThatThrownBy(() -> rateLimitProps.validateConfigurationAndDistinctness(
                distinctJwt, null, sameBootstrapSecret, false
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_BOOTSTRAP_ADMIN_SECRET");

        AdminBootstrapProperties sameExpectedSecret = new AdminBootstrapProperties();
        sameExpectedSecret.setExpectedSecret(VALID_RATE_LIMIT_SECRET);
        assertThatThrownBy(() -> rateLimitProps.validateConfigurationAndDistinctness(
                distinctJwt, null, sameExpectedSecret, false
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_BOOTSTRAP_ADMIN_EXPECTED_SECRET");
    }

    @Test
    void shouldDeriveDeterministicScopedHmacKeysWithoutPiiOrLoggingSecret() throws Exception {
        RateLimitProperties props = enabledProps(VALID_RATE_LIMIT_SECRET);
        JwtProperties jwtProps = new JwtProperties();
        jwtProps.setSecret(VALID_OTHER_SECRET);
        MockEnvironment prodEnv = new MockEnvironment();

        RateLimitConfig config = new RateLimitConfig();
        Logger configLogger = (Logger) LoggerFactory.getLogger(RateLimitConfig.class);
        ListAppender<ILoggingEvent> configLogs = new ListAppender<>();
        configLogs.start();
        configLogger.addAppender(configLogs);

        try {
            config.rateLimitPropertiesStartupValidator(props, jwtProps, null, null, prodEnv).afterPropertiesSet();

            HmacRateLimitKeyGenerator generator = new HmacRateLimitKeyGenerator(props, false);

            String emailKey1 = generator.deriveScopedKey(RateLimitScope.EMAIL, "Chef.User@Cookly.VN");
            String emailKey2 = generator.deriveScopedKey(RateLimitScope.EMAIL, "  chef.user@cookly.vn  ");
            String otherEmail = generator.deriveScopedKey(RateLimitScope.EMAIL, "other.user@cookly.vn");

            assertThat(emailKey1).isEqualTo(emailKey2);
            assertThat(emailKey1).isNotEqualTo(otherEmail);
            assertThat(emailKey1).startsWith("EMAIL:");
            assertThat(emailKey1).hasSize("EMAIL:".length() + 64);
            assertThat(emailKey1)
                    .doesNotContain("chef.user")
                    .doesNotContain("cookly.vn")
                    .doesNotContain(VALID_RATE_LIMIT_SECRET);

            // Different scopes sharing exact same string identifier must produce distinct digests
            String ipScopeSameInput = generator.deriveScopedKey(RateLimitScope.IP, "shared-identifier");
            String emailScopeSameInput = generator.deriveScopedKey(RateLimitScope.EMAIL, "shared-identifier");
            String userScopeSameInput = generator.deriveScopedKey(RateLimitScope.USER, "shared-identifier");
            String familyScopeSameInput = generator.deriveScopedKey(RateLimitScope.TOKEN_FAMILY, "shared-identifier");

            assertThat(List.of(
                    ipScopeSameInput.substring(3),
                    emailScopeSameInput.substring(6),
                    userScopeSameInput.substring(5),
                    familyScopeSameInput.substring(13)
            )).doesNotHaveDuplicates();

            RateLimitPolicy samplePolicy = RateLimitPolicy.of(
                    "SAMPLE_LOGIN_IP",
                    1,
                    RateLimitOperation.LOGIN,
                    5,
                    0.5,
                    1,
                    Duration.ofMinutes(15),
                    Duration.ZERO
            );
            String storageKey = generator.deriveStorageBucketKey(samplePolicy, RateLimitScope.IP, "203.0.113.10");
            assertThat(storageKey).startsWith("SAMPLE_LOGIN_IP:IP:");
            assertThat(storageKey).doesNotContain("203.0.113.10");

            assertThat(configLogs.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .noneMatch(msg -> msg.contains(VALID_RATE_LIMIT_SECRET));
        } finally {
            configLogger.detachAppender(configLogs);
        }
    }

    private static RateLimitProperties enabledProps(String secret) {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setEnabled(true);
        properties.setHmacSecret(secret);
        return properties;
    }

    private static String encodeSecret(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}
