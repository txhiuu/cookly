package com.cookly.auth.security;

import com.cookly.common.exception.UnauthorizedException;
import com.cookly.config.JwtConfig;
import com.cookly.user.entity.RoleName;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.mock.env.MockEnvironment;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-22T02:00:00Z");

    @Test
    void shouldGenerateAndValidateAccessTokenWithExpectedClaimsAndNoSensitivePayload() {
        JwtProperties properties = createValidProperties(32);
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(properties, fixedClock);
        UUID userId = UUID.randomUUID();

        String token = jwtService.generateAccessToken(userId, List.of(RoleName.ADMIN, RoleName.USER, RoleName.USER));

        assertThat(token).isNotBlank();
        String[] parts = token.split("\\.");
        assertThat(parts).hasSize(3);

        String headerJson = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        String payloadJson = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        assertThat(headerJson).contains("\"alg\":\"HS256\"");
        assertThat(payloadJson)
                .doesNotContain("password")
                .doesNotContain("passwordHash")
                .doesNotContain("refreshToken")
                .doesNotContain("bio");

        assertThat(jwtService.validateAccessToken(token)).isTrue();
        assertThat(jwtService.isTokenExpired(token)).isFalse();

        AccessTokenClaims claims = jwtService.parseAndValidateAccessToken(token);
        assertThat(claims.userId()).isEqualTo(userId);
        assertThat(jwtService.extractSubject(token)).isEqualTo(userId.toString());
        assertThat(jwtService.extractUserId(token)).isEqualTo(userId);
        assertThat(jwtService.extractTokenId(token)).isNotBlank();
        assertThat(UUID.fromString(jwtService.extractTokenId(token))).isNotNull();
        assertThat(jwtService.extractIssuer(token)).isEqualTo("cookly-api");
        assertThat(jwtService.extractAudience(token)).containsExactly("cookly-clients");
        assertThat(jwtService.extractIssuedAt(token)).isEqualTo(FIXED_NOW);
        assertThat(jwtService.extractExpiration(token)).isEqualTo(FIXED_NOW.plusSeconds(900));
        assertThat(jwtService.extractRoles(token)).containsExactly("ADMIN", "USER");
        assertThat(claims.authVersion()).isZero();
        assertThat(jwtService.extractAuthVersion(token)).isZero();

        String versionedToken = jwtService.generateAccessToken(userId, List.of(RoleName.USER), 5L);
        assertThat(jwtService.extractAuthVersion(versionedToken)).isEqualTo(5L);

        String secondToken = jwtService.generateAccessToken(userId, List.of(RoleName.USER));
        assertThat(jwtService.extractTokenId(secondToken)).isNotEqualTo(jwtService.extractTokenId(token));
    }

    @Test
    void shouldRejectTokensMissingNegativeOrNonIntegerAuthVersion() {
        JwtProperties properties = createValidProperties(32);
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(properties, fixedClock);
        byte[] rawKey = Base64.getDecoder().decode(properties.getSecret());
        SecretKey key = new SecretKeySpec(rawKey, "HmacSHA256");

        String missingVersionToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer("cookly-api")
                .audience().add("cookly-clients").and()
                .subject(UUID.randomUUID().toString())
                .issuedAt(Date.from(FIXED_NOW))
                .expiration(Date.from(FIXED_NOW.plusSeconds(300)))
                .claim(JwtService.CLAIM_ROLES, List.of("USER"))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThat(jwtService.validateAccessToken(missingVersionToken)).isFalse();

        String negativeVersionToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer("cookly-api")
                .audience().add("cookly-clients").and()
                .subject(UUID.randomUUID().toString())
                .issuedAt(Date.from(FIXED_NOW))
                .expiration(Date.from(FIXED_NOW.plusSeconds(300)))
                .claim(JwtService.CLAIM_AUTH_VERSION, -1L)
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThat(jwtService.validateAccessToken(negativeVersionToken)).isFalse();

        String stringVersionToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer("cookly-api")
                .audience().add("cookly-clients").and()
                .subject(UUID.randomUUID().toString())
                .issuedAt(Date.from(FIXED_NOW))
                .expiration(Date.from(FIXED_NOW.plusSeconds(300)))
                .claim(JwtService.CLAIM_AUTH_VERSION, "1")
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThat(jwtService.validateAccessToken(stringVersionToken)).isFalse();
    }

    @Test
    void shouldRejectExpiredToken() {
        JwtProperties properties = createValidProperties(32);
        Clock issueClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService issuerService = new JwtService(properties, issueClock);
        UUID userId = UUID.randomUUID();
        String token = issuerService.generateAccessToken(userId, List.of(RoleName.USER));

        Clock expiredClock = Clock.fixed(FIXED_NOW.plusSeconds(901), ZoneOffset.UTC);
        JwtService expiredValidator = new JwtService(properties, expiredClock);

        assertThat(expiredValidator.validateAccessToken(token)).isFalse();
        assertThat(expiredValidator.isTokenExpired(token)).isTrue();
        assertThatThrownBy(() -> expiredValidator.parseAndValidateAccessToken(token))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> expiredValidator.extractSubject(token))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void shouldRejectTokenSignedWithDifferentSecretOrTamperedPayload() {
        JwtProperties propertiesA = createValidProperties(32);
        JwtProperties propertiesB = createValidProperties(32);
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService serviceA = new JwtService(propertiesA, fixedClock);
        JwtService serviceB = new JwtService(propertiesB, fixedClock);

        String validToken = serviceA.generateAccessToken(UUID.randomUUID(), List.of(RoleName.USER));

        assertThat(serviceB.validateAccessToken(validToken)).isFalse();
        assertThatThrownBy(() -> serviceB.parseAndValidateAccessToken(validToken))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> serviceB.isTokenExpired(validToken))
                .isInstanceOf(UnauthorizedException.class);

        String[] parts = validToken.split("\\.");
        String tamperedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("{\"sub\":\"" + UUID.randomUUID() + "\"}").getBytes(StandardCharsets.UTF_8));
        String tamperedToken = parts[0] + "." + tamperedPayload + "." + parts[2];

        assertThat(serviceA.validateAccessToken(tamperedToken)).isFalse();
        assertThatThrownBy(() -> serviceA.parseAndValidateAccessToken(tamperedToken))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void shouldRejectUnsupportedOrNonPinnedAlgorithms() {
        JwtProperties properties = createValidProperties(64); // 512-bit key allows signing HS512 with same bytes
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(properties, fixedClock);
        byte[] rawKey = Base64.getDecoder().decode(properties.getSecret());

        SecretKey hs512Key = new SecretKeySpec(rawKey, "HmacSHA512");
        String hs512Token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer("cookly-api")
                .audience().add("cookly-clients").and()
                .subject(UUID.randomUUID().toString())
                .issuedAt(Date.from(FIXED_NOW))
                .expiration(Date.from(FIXED_NOW.plusSeconds(300)))
                .signWith(hs512Key, Jwts.SIG.HS512)
                .compact();

        assertThat(jwtService.validateAccessToken(hs512Token)).isFalse();
        assertThatThrownBy(() -> jwtService.parseAndValidateAccessToken(hs512Token))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> jwtService.isTokenExpired(hs512Token))
                .isInstanceOf(UnauthorizedException.class);

        String unsignedHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String unsignedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("{\"iss\":\"cookly-api\",\"aud\":\"cookly-clients\",\"sub\":\""
                        + UUID.randomUUID() + "\"}").getBytes(StandardCharsets.UTF_8));
        String algNoneToken = unsignedHeader + "." + unsignedPayload + ".";

        assertThat(jwtService.validateAccessToken(algNoneToken)).isFalse();
        assertThatThrownBy(() -> jwtService.parseAndValidateAccessToken(algNoneToken))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void shouldRejectTokenWithWrongIssuerOrWrongAudience() {
        JwtProperties baseProps = createValidProperties(32);
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService validatorService = new JwtService(baseProps, fixedClock);

        JwtProperties wrongIssuerProps = cloneWithSecret(baseProps.getSecret(), "other-issuer", "cookly-clients");
        String wrongIssuerToken = new JwtService(wrongIssuerProps, fixedClock)
                .generateAccessToken(UUID.randomUUID(), List.of(RoleName.USER));

        assertThat(validatorService.validateAccessToken(wrongIssuerToken)).isFalse();
        assertThatThrownBy(() -> validatorService.parseAndValidateAccessToken(wrongIssuerToken))
                .isInstanceOf(UnauthorizedException.class);

        JwtProperties wrongAudienceProps = cloneWithSecret(baseProps.getSecret(), "cookly-api", "other-client");
        String wrongAudienceToken = new JwtService(wrongAudienceProps, fixedClock)
                .generateAccessToken(UUID.randomUUID(), List.of(RoleName.USER));

        assertThat(validatorService.validateAccessToken(wrongAudienceToken)).isFalse();
        assertThatThrownBy(() -> validatorService.parseAndValidateAccessToken(wrongAudienceToken))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void shouldSafelyRejectMalformedTokensAndInvalidTimestamps() {
        JwtProperties properties = createValidProperties(32);
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        JwtService jwtService = new JwtService(properties, fixedClock);
        byte[] rawKey = Base64.getDecoder().decode(properties.getSecret());
        SecretKey key = new SecretKeySpec(rawKey, "HmacSHA256");

        List<String> malformedInputs = List.of("", "   ", "not-a-jwt", "header.payload", "a.b.c");
        for (String invalid : malformedInputs) {
            assertThat(jwtService.validateAccessToken(invalid)).isFalse();
            assertThatThrownBy(() -> jwtService.parseAndValidateAccessToken(invalid))
                    .isInstanceOf(UnauthorizedException.class);
        }
        assertThat(jwtService.validateAccessToken(null)).isFalse();

        // Future iat beyond clock skew
        String futureIssuedToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer("cookly-api")
                .audience().add("cookly-clients").and()
                .subject(UUID.randomUUID().toString())
                .issuedAt(Date.from(FIXED_NOW.plusSeconds(120)))
                .expiration(Date.from(FIXED_NOW.plusSeconds(600)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThat(jwtService.validateAccessToken(futureIssuedToken)).isFalse();

        // Non-UUID subject
        String badSubjectToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer("cookly-api")
                .audience().add("cookly-clients").and()
                .subject("not-a-uuid")
                .issuedAt(Date.from(FIXED_NOW))
                .expiration(Date.from(FIXED_NOW.plusSeconds(300)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThat(jwtService.validateAccessToken(badSubjectToken)).isFalse();

        // Missing jti
        String missingJtiToken = Jwts.builder()
                .issuer("cookly-api")
                .audience().add("cookly-clients").and()
                .subject(UUID.randomUUID().toString())
                .issuedAt(Date.from(FIXED_NOW))
                .expiration(Date.from(FIXED_NOW.plusSeconds(300)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThat(jwtService.validateAccessToken(missingJtiToken)).isFalse();

        // exp <= iat
        String invertedTimesToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer("cookly-api")
                .audience().add("cookly-clients").and()
                .subject(UUID.randomUUID().toString())
                .issuedAt(Date.from(FIXED_NOW))
                .expiration(Date.from(FIXED_NOW))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThat(jwtService.validateAccessToken(invertedTimesToken)).isFalse();
    }

    @Test
    void shouldRejectWeakShortPlaceholderOrTestSecretsOutsideTestProfile() throws Exception {
        // Under 256 bits (31 bytes)
        JwtProperties shortSecretProps = createValidProperties(31);
        assertThatThrownBy(() -> shortSecretProps.validateAndDecodeSecret(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> new JwtService(shortSecretProps))
                .isInstanceOf(IllegalStateException.class);

        // Blank secret
        JwtProperties blankProps = new JwtProperties();
        blankProps.setSecret("   ");
        assertThatThrownBy(() -> blankProps.validateAndDecodeSecret(false))
                .isInstanceOf(IllegalStateException.class);

        // Invalid Base64
        JwtProperties nonBase64Props = new JwtProperties();
        nonBase64Props.setSecret("not!valid@base64#key$string%that^is&long*enough");
        assertThatThrownBy(() -> nonBase64Props.validateAndDecodeSecret(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Base64");

        // Low-entropy repeated bytes
        JwtProperties zeroBytesProps = new JwtProperties();
        zeroBytesProps.setSecret(Base64.getEncoder().encodeToString(new byte[32]));
        assertThatThrownBy(() -> zeroBytesProps.validateAndDecodeSecret(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("entropy");

        // Placeholder marker
        JwtProperties placeholderProps = new JwtProperties();
        placeholderProps.setSecret(Base64.getEncoder().encodeToString(
                "change_me_not_a_real_secret_key_for_cookly_2026".getBytes(StandardCharsets.UTF_8)));
        assertThatThrownBy(() -> placeholderProps.validateAndDecodeSecret(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("placeholder");

        // Test-only secret must fail when startup validator runs under prod profile
        JwtProperties testOnlyProps = new JwtProperties();
        testOnlyProps.setSecret(Base64.getEncoder().encodeToString(
                "cookly-test-only-jwt-signing-key-2026-32bytes".getBytes(StandardCharsets.UTF_8)));
        JwtConfig jwtConfig = new JwtConfig();

        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        prodEnv.setActiveProfiles("prod");
        InitializingBean prodValidator = jwtConfig.jwtPropertiesStartupValidator(testOnlyProps, prodEnv);
        assertThatThrownBy(prodValidator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("test");

        MockEnvironment testEnv = new MockEnvironment();
        testEnv.setActiveProfiles("test");
        InitializingBean testValidator = jwtConfig.jwtPropertiesStartupValidator(testOnlyProps, testEnv);
        testValidator.afterPropertiesSet();
    }

    private static JwtProperties createValidProperties(int secretByteLength) {
        byte[] keyBytes = new byte[secretByteLength];
        new SecureRandom().nextBytes(keyBytes);
        JwtProperties properties = new JwtProperties();
        properties.setSecret(Base64.getEncoder().encodeToString(keyBytes));
        properties.setIssuer("cookly-api");
        properties.setAudience("cookly-clients");
        properties.setAccessExpirationSeconds(900L);
        properties.setRefreshExpirationSeconds(604800L);
        properties.setClockSkewSeconds(0L);
        return properties;
    }

    private static JwtProperties cloneWithSecret(String base64Secret, String issuer, String audience) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(base64Secret);
        properties.setIssuer(issuer);
        properties.setAudience(audience);
        properties.setAccessExpirationSeconds(900L);
        properties.setRefreshExpirationSeconds(604800L);
        properties.setClockSkewSeconds(0L);
        return properties;
    }
}
