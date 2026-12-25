package com.cookly.auth.ratelimit;

import com.cookly.auth.security.RateLimitProperties;
import com.cookly.common.util.NormalizationUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;

/**
 * Computes pseudonymous rate-limit keys via HMAC-SHA256 with {@code RATE_LIMIT_HMAC_SECRET}.
 * Never writes secrets, raw emails, or raw client IPs into returned keys or logs.
 */
@Component
public class HmacRateLimitKeyGenerator implements RateLimitKeyGenerator {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private final RateLimitProperties properties;
    private final boolean allowTestSecret;
    private volatile CachedKey cachedKey;

    @Autowired
    public HmacRateLimitKeyGenerator(RateLimitProperties properties, Environment environment) {
        this(
                properties,
                environment != null && environment.acceptsProfiles(Profiles.of("test"))
        );
    }

    public HmacRateLimitKeyGenerator(RateLimitProperties properties, boolean allowTestSecret) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.allowTestSecret = allowTestSecret;
        if (properties.isEnabled() || properties.isHmacSecretConfigured()) {
            this.cachedKey = buildKey(properties, allowTestSecret);
        }
    }

    @Override
    public String deriveScopedKey(RateLimitScope scope, String identifier) {
        Objects.requireNonNull(scope, "scope must not be null");
        String normalizedIdentifier = normalizeIdentifier(scope, identifier);
        SecretKeySpec signingKey = resolveSigningKey();

        String canonicalInput = scope.name() + ":" + normalizedIdentifier;
        byte[] digest = computeHmac(signingKey, canonicalInput);
        return scope.name() + ":" + HEX_FORMAT.formatHex(digest);
    }

    @Override
    public String deriveStorageBucketKey(RateLimitPolicy policy, RateLimitScope scope, String identifier) {
        Objects.requireNonNull(policy, "policy must not be null");
        String scopedKey = deriveScopedKey(scope, identifier);
        String storageKey = policy.policyName() + ":" + scopedKey;
        if (storageKey.length() > 192) {
            throw new IllegalArgumentException("Derived storage bucket key exceeds maximum length (192)");
        }
        return storageKey;
    }

    private SecretKeySpec resolveSigningKey() {
        String currentSecret = properties.getHmacSecret();
        CachedKey current = this.cachedKey;
        if (current != null && current.rawSecret().equals(currentSecret)) {
            return current.secretKey();
        }
        if (!properties.isHmacSecretConfigured()) {
            throw new IllegalStateException("RATE_LIMIT_HMAC_SECRET is not configured");
        }
        CachedKey rebuilt = buildKey(properties, allowTestSecret);
        this.cachedKey = rebuilt;
        return rebuilt.secretKey();
    }

    private static CachedKey buildKey(RateLimitProperties properties, boolean allowTestSecret) {
        byte[] decoded = properties.validateAndDecodeHmacSecret(allowTestSecret);
        SecretKeySpec keySpec = new SecretKeySpec(decoded, HMAC_ALGORITHM);
        return new CachedKey(properties.getHmacSecret(), keySpec);
    }

    private static String normalizeIdentifier(RateLimitScope scope, String identifier) {
        if (scope == RateLimitScope.EMAIL) {
            String normalizedEmail = NormalizationUtils.normalizeEmail(identifier);
            if (normalizedEmail == null) {
                throw new IllegalArgumentException("EMAIL rate-limit identifier must not be blank");
            }
            return normalizedEmail;
        }
        String trimmed = NormalizationUtils.trimToNull(identifier);
        if (trimmed == null) {
            throw new IllegalArgumentException(scope.name() + " rate-limit identifier must not be blank");
        }
        if (scope == RateLimitScope.IP_EMAIL) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        return trimmed;
    }

    private static byte[] computeHmac(SecretKeySpec keySpec, String input) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(keySpec);
            return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("Failed to initialize HmacSHA256 key", ex);
        }
    }

    private record CachedKey(String rawSecret, SecretKeySpec secretKey) {
    }
}
