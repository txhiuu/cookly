package com.cookly.auth.service;

import com.cookly.auth.security.GoogleOAuthProperties;
import com.cookly.common.exception.ServiceUnavailableException;
import com.cookly.common.exception.UnauthorizedException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.googleapis.auth.oauth2.GooglePublicKeysManager;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.json.webtoken.JsonWebSignature;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import org.springframework.test.util.ReflectionTestUtils;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleTokenVerifierServiceUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-25T05:00:00Z");
    private static final String WEB_CLIENT_ID = "web-client.cookly-test-only.apps.googleusercontent.com";
    private static final String IOS_CLIENT_ID = "ios-client.cookly-test-only.apps.googleusercontent.com";
    private static final String ANDROID_CLIENT_ID = "android-client.cookly-test-only.apps.googleusercontent.com";

    private static KeyPair trustedRsaKeyPair;
    private static KeyPair wrongRsaKeyPair;
    private static GsonFactory gsonFactory;

    @BeforeAll
    static void initKeys() throws Exception {
        KeyPairGenerator keyGen = KeyPairGenerator.getInstance("RSA");
        keyGen.initialize(2048);
        trustedRsaKeyPair = keyGen.generateKeyPair();
        wrongRsaKeyPair = keyGen.generateKeyPair();
        gsonFactory = GsonFactory.getDefaultInstance();
    }

    @Test
    void shouldVerifyValidRs256TokensAcrossWebIosAndroidAndBothGoogleIssuers() throws Exception {
        GoogleOAuthProperties props = enabledProperties();
        GoogleIdTokenVerifier verifier = buildVerifier(List.of(trustedRsaKeyPair.getPublic()), props);
        GoogleIdTokenVerifierServiceImpl service = new GoogleIdTokenVerifierServiceImpl(verifier, props, gsonFactory);

        long nowSec = FIXED_NOW.getEpochSecond();
        String webToken = signRs256Token(
                trustedRsaKeyPair.getPrivate(),
                "https://accounts.google.com",
                WEB_CLIENT_ID,
                nowSec,
                nowSec + 3600,
                "google-sub-web-1",
                "  Chef.Google@Cookly.vn ",
                Boolean.TRUE,
                "  Chef Google  ",
                "https://lh3.googleusercontent.com/a/avatar-photo"
        );
        VerifiedGoogleUser webUser = service.verify(webToken);
        assertThat(webUser.sub()).isEqualTo("google-sub-web-1");
        assertThat(webUser.email()).isEqualTo("chef.google@cookly.vn");
        assertThat(webUser.emailVerified()).isTrue();
        assertThat(webUser.fullName()).isEqualTo("Chef Google");
        assertThat(webUser.avatarUrl()).isEqualTo("https://lh3.googleusercontent.com/a/avatar-photo");

        String iosToken = signRs256Token(
                trustedRsaKeyPair.getPrivate(),
                "accounts.google.com",
                IOS_CLIENT_ID,
                nowSec,
                nowSec + 3600,
                "google-sub-ios-1",
                "ios.user@gmail.com",
                Boolean.TRUE,
                "   ",
                "javascript:alert(1)"
        );
        VerifiedGoogleUser iosUser = service.verify(iosToken);
        assertThat(iosUser.sub()).isEqualTo("google-sub-ios-1");
        assertThat(iosUser.fullName()).isEqualTo("ios.user");
        assertThat(iosUser.avatarUrl()).isNull();

        String androidToken = signRs256Token(
                trustedRsaKeyPair.getPrivate(),
                "https://accounts.google.com",
                ANDROID_CLIENT_ID,
                nowSec,
                nowSec + 3600,
                "google-sub-android-1",
                "android.user@gmail.com",
                Boolean.TRUE,
                "Android Cook",
                "http://insecure.example.com/pic.png"
        );
        VerifiedGoogleUser androidUser = service.verify(androidToken);
        assertThat(androidUser.sub()).isEqualTo("google-sub-android-1");
        assertThat(androidUser.avatarUrl()).isNull();
    }

    @Test
    void shouldRejectInvalidSignatureTamperedPayloadAlgNoneHs256WrongIssuerWrongAudienceExpiredAndUnverifiedTokens() throws Exception {
        GoogleOAuthProperties props = enabledProperties();
        GoogleIdTokenVerifier verifier = buildVerifier(List.of(trustedRsaKeyPair.getPublic()), props);
        GoogleIdTokenVerifierServiceImpl service = new GoogleIdTokenVerifierServiceImpl(verifier, props, gsonFactory);
        long nowSec = FIXED_NOW.getEpochSecond();

        // 1. Wrong RSA signing key
        String wrongSigToken = signRs256Token(
                wrongRsaKeyPair.getPrivate(),
                "https://accounts.google.com",
                WEB_CLIENT_ID,
                nowSec,
                nowSec + 3600,
                "sub-1",
                "user@gmail.com",
                Boolean.TRUE,
                "User",
                null
        );
        assertInvalidToken(service, wrongSigToken);

        // 2. Tampered payload
        String valid = signRs256Token(
                trustedRsaKeyPair.getPrivate(),
                "https://accounts.google.com",
                WEB_CLIENT_ID,
                nowSec,
                nowSec + 3600,
                "sub-1",
                "legit@gmail.com",
                Boolean.TRUE,
                "User",
                null
        );
        String[] parts = valid.split("\\.");
        String tamperedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                parts[1].replace("bGVnaXQ", "YXR0YWN").getBytes(StandardCharsets.UTF_8)
        );
        assertInvalidToken(service, parts[0] + "." + tamperedPayload + "." + parts[2]);

        // 3. Unsigned alg=none and symmetric HS256 token rejected
        String algNoneHeader = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        assertInvalidToken(service, algNoneHeader + "." + parts[1] + ".");
        byte[] hmacBytes = new byte[32];
        new SecureRandom().nextBytes(hmacBytes);
        SecretKey hmacKey = Keys.hmacShaKeyFor(hmacBytes);
        String hs256Token = Jwts.builder()
                .issuer("https://accounts.google.com")
                .audience().add(WEB_CLIENT_ID).and()
                .subject("sub-1")
                .claim("email", "user@gmail.com")
                .claim("email_verified", true)
                .issuedAt(Date.from(FIXED_NOW))
                .expiration(Date.from(FIXED_NOW.plusSeconds(3600)))
                .signWith(hmacKey, Jwts.SIG.HS256)
                .compact();
        assertInvalidToken(service, hs256Token);

        // 4. Wrong issuer
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://evil.example.com", WEB_CLIENT_ID,
                nowSec, nowSec + 3600, "sub-1", "user@gmail.com", Boolean.TRUE, "User", null
        ));

        // 5. Wrong audience
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", "foreign-client.apps.googleusercontent.com",
                nowSec, nowSec + 3600, "sub-1", "user@gmail.com", Boolean.TRUE, "User", null
        ));

        // 6. Expired past skew, future iat beyond skew, and missing exp/iat
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec - 1200, nowSec - 60, "sub-1", "user@gmail.com", Boolean.TRUE, "User", null
        ));
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec + 60, nowSec + 3600, "sub-1", "user@gmail.com", Boolean.TRUE, "User", null
        ));
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                null, nowSec + 3600, "sub-1", "user@gmail.com", Boolean.TRUE, "User", null
        ));
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec, null, "sub-1", "user@gmail.com", Boolean.TRUE, "User", null
        ));

        // 7. Missing subject, unverified email, invalid email, malformed formats
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec, nowSec + 3600, "  ", "user@gmail.com", Boolean.TRUE, "User", null
        ));
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec, nowSec + 3600, "sub-1", "user@gmail.com", Boolean.FALSE, "User", null
        ));
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec, nowSec + 3600, "sub-1", "user@gmail.com", null, "User", null
        ));
        assertInvalidToken(service, signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec, nowSec + 3600, "sub-1", "not-an-email", Boolean.TRUE, "User", null
        ));
        for (String malformed : List.of("", "   ", "header.payload", "a.b.c", "a.b.c.d", "not-a-jwt")) {
            assertInvalidToken(service, malformed);
        }
        assertInvalidToken(service, null);
    }

    @Test
    void shouldFailClosedOnDisabledConfigWeakStartupClientIdsAndCertFetchIoFailure() throws Exception {
        GoogleOAuthProperties disabledProps = new GoogleOAuthProperties();
        disabledProps.setEnabled(false);
        GoogleIdTokenVerifierServiceImpl disabledService = new GoogleIdTokenVerifierServiceImpl(
                buildVerifier(List.of(trustedRsaKeyPair.getPublic()), disabledProps),
                disabledProps,
                gsonFactory
        );
        assertThatThrownBy(() -> disabledService.verify("any.token.here"))
                .isInstanceOf(ServiceUnavailableException.class)
                .hasFieldOrPropertyWithValue("errorCode", "GOOGLE_OAUTH_NOT_CONFIGURED");

        GoogleOAuthProperties enabledNoClients = new GoogleOAuthProperties();
        enabledNoClients.setEnabled(true);
        assertThatThrownBy(() -> enabledNoClients.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class);

        GoogleOAuthProperties placeholderProps = new GoogleOAuthProperties();
        placeholderProps.setEnabled(true);
        placeholderProps.setClientIds(List.of("change_me_client_id"));
        assertThatThrownBy(() -> placeholderProps.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class);

        GoogleOAuthProperties prodWithTestClient = enabledProperties();
        assertThatThrownBy(() -> prodWithTestClient.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Test-only");
        prodWithTestClient.validateConfiguration(true);

        // Simulated network failure while fetching Google public certificates fails closed with 503
        MockHttpTransport failingTransport = new MockHttpTransport() {
            @Override
            public MockLowLevelHttpRequest buildRequest(String method, String url) {
                return new MockLowLevelHttpRequest(url) {
                    @Override
                    public LowLevelHttpResponse execute() throws IOException {
                        MockLowLevelHttpResponse res = new MockLowLevelHttpResponse();
                        res.setStatusCode(500);
                        res.setContentType("application/json");
                        res.setContent("{\"error\":\"upstream failure\"}");
                        return res;
                    }
                };
            }
        };
        GooglePublicKeysManager failingKeysManager = new GooglePublicKeysManager.Builder(failingTransport, gsonFactory)
                .setClock(FIXED_NOW::toEpochMilli)
                .build();
        GoogleIdTokenVerifier failingVerifier = new GoogleIdTokenVerifier.Builder(failingKeysManager)
                .setIssuers(prodWithTestClient.getNormalizedAllowedIssuers())
                .setAudience(prodWithTestClient.getNormalizedClientIds())
                .setAcceptableTimeSkewSeconds(30L)
                .setClock(FIXED_NOW::toEpochMilli)
                .build();
        GoogleIdTokenVerifierServiceImpl ioService = new GoogleIdTokenVerifierServiceImpl(
                failingVerifier, prodWithTestClient, gsonFactory
        );

        long nowSec = FIXED_NOW.getEpochSecond();
        String validToken = signRs256Token(
                trustedRsaKeyPair.getPrivate(), "https://accounts.google.com", WEB_CLIENT_ID,
                nowSec, nowSec + 3600, "sub-1", "user@gmail.com", Boolean.TRUE, "User", null
        );
        assertThatThrownBy(() -> ioService.verify(validToken))
                .isInstanceOf(ServiceUnavailableException.class)
                .hasFieldOrPropertyWithValue("errorCode", "GOOGLE_AUTH_UNAVAILABLE");
    }

    private static void assertInvalidToken(GoogleIdTokenVerifierServiceImpl service, String rawToken) {
        assertThatThrownBy(() -> service.verify(rawToken))
                .isInstanceOf(UnauthorizedException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_GOOGLE_TOKEN");
    }

    private static GoogleOAuthProperties enabledProperties() {
        GoogleOAuthProperties props = new GoogleOAuthProperties();
        props.setEnabled(true);
        props.setClientIds(List.of(WEB_CLIENT_ID, IOS_CLIENT_ID, ANDROID_CLIENT_ID));
        props.setClockSkewSeconds(30L);
        return props;
    }

    private static GoogleIdTokenVerifier buildVerifier(List<PublicKey> publicKeys, GoogleOAuthProperties props) {
        GooglePublicKeysManager customManager = new InMemoryGooglePublicKeysManager(publicKeys, FIXED_NOW);

        return new GoogleIdTokenVerifier.Builder(customManager)
                .setIssuers(props.getNormalizedAllowedIssuers())
                .setAudience(props.getNormalizedClientIds())
                .setAcceptableTimeSkewSeconds(props.getClockSkewSeconds())
                .setClock(FIXED_NOW::toEpochMilli)
                .build();
    }

    private static String signRs256Token(
            PrivateKey privateKey,
            String issuer,
            String audience,
            Long issuedAtSeconds,
            Long expirationSeconds,
            String subject,
            String email,
            Boolean emailVerified,
            String name,
            String picture
    ) throws Exception {
        JsonWebSignature.Header header = new JsonWebSignature.Header()
                .setAlgorithm("RS256")
                .setType("JWT")
                .setKeyId("cookly-test-kid-1");

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload()
                .setIssuer(issuer)
                .setAudience(audience)
                .setSubject(subject)
                .setEmail(email)
                .setEmailVerified(emailVerified)
                .setIssuedAtTimeSeconds(issuedAtSeconds)
                .setExpirationTimeSeconds(expirationSeconds);
        if (name != null) {
            payload.set("name", name);
        }
        if (picture != null) {
            payload.set("picture", picture);
        }

        return JsonWebSignature.signUsingRsaSha256(privateKey, gsonFactory, header, payload);
    }

    private static final class InMemoryGooglePublicKeysManager extends GooglePublicKeysManager {

        private final List<PublicKey> runtimeKeys;

        private InMemoryGooglePublicKeysManager(List<PublicKey> keys, Instant now) {
            super(new GooglePublicKeysManager.Builder(new MockHttpTransport(), gsonFactory).setClock(now::toEpochMilli));
            this.runtimeKeys = List.copyOf(keys);
            ReflectionTestUtils.setField(this, "publicKeys", this.runtimeKeys);
            ReflectionTestUtils.setField(this, "expirationTimeMilliseconds", Long.MAX_VALUE);
        }

        @Override
        public GooglePublicKeysManager refresh() {
            ReflectionTestUtils.setField(this, "publicKeys", this.runtimeKeys);
            ReflectionTestUtils.setField(this, "expirationTimeMilliseconds", Long.MAX_VALUE);
            return this;
        }
    }
}
