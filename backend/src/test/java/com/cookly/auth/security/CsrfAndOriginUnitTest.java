package com.cookly.auth.security;

import com.cookly.auth.security.CsrfTokenService.CsrfContextType;
import com.cookly.auth.security.CsrfTokenService.CsrfValidationResult;
import com.cookly.auth.security.CsrfTokenService.CsrfValidationStatus;
import com.cookly.auth.security.SecurityCookieUtils.CookieLookup;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsrfAndOriginUnitTest {

    private static final String UNIT_TEST_CSRF_SECRET = Base64.getEncoder().encodeToString(
            "cookly-unit-csrf-hmac-signing-key-2026-32!".getBytes(StandardCharsets.UTF_8)
    );

    private static final String UNIT_TEST_JWT_SECRET = Base64.getEncoder().encodeToString(
            "cookly-unit-jwt-signing-key-2026-different".getBytes(StandardCharsets.UTF_8)
    );

    @Test
    void shouldValidateAllowedOriginsAndRejectSiblingSubdomainsAndRefererTricks() {
        assertThatThrownBy(() -> OriginAllowlistValidator.parseAllowedOrigins("*"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> OriginAllowlistValidator.parseAllowedOrigins("https://*.cookly.vn"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> OriginAllowlistValidator.parseAllowedOrigins("http://localhost:3000/app"))
                .isInstanceOf(IllegalStateException.class);

        OriginAllowlistValidator validator = new OriginAllowlistValidator(
                "http://localhost:3000, https://cookly.vn, https://app.cookly.vn:8443"
        );

        assertThat(validator.isRequestOriginAllowed(requestWithOrigin("http://localhost:3000"))).isTrue();
        assertThat(validator.isRequestOriginAllowed(requestWithOrigin("https://cookly.vn"))).isTrue();
        assertThat(validator.isRequestOriginAllowed(requestWithOrigin("https://COOKLY.VN:443"))).isTrue();
        assertThat(validator.isRequestOriginAllowed(requestWithOrigin("https://app.cookly.vn:8443"))).isTrue();

        for (String badOrigin : List.of(
                "https://evil.com",
                "https://evil.cookly.vn",
                "https://attacker.app.cookly.vn:8443",
                "http://localhost:3000.evil.com",
                "https://cookly.vn.evil.com",
                "https://cookly.vn@evil.com",
                "https://localhost:3000",
                "http://localhost:3001",
                "http://localhost:3000/path",
                "null",
                "   "
        )) {
            assertThat(validator.isRequestOriginAllowed(requestWithOrigin(badOrigin)))
                    .as("Origin %s should be rejected", badOrigin)
                    .isFalse();
        }

        MockHttpServletRequest duplicateOriginReq = new MockHttpServletRequest();
        duplicateOriginReq.addHeader(HttpHeaders.ORIGIN, "http://localhost:3000");
        duplicateOriginReq.addHeader(HttpHeaders.ORIGIN, "https://evil.com");
        assertThat(validator.isRequestOriginAllowed(duplicateOriginReq)).isFalse();

        MockHttpServletRequest validRefererReq = new MockHttpServletRequest();
        validRefererReq.addHeader(HttpHeaders.REFERER, "https://cookly.vn/recipes/pho-bo?tab=steps");
        assertThat(validator.isRequestOriginAllowed(validRefererReq)).isTrue();

        MockHttpServletRequest nullOriginWithValidReferer = new MockHttpServletRequest();
        nullOriginWithValidReferer.addHeader(HttpHeaders.ORIGIN, "null");
        nullOriginWithValidReferer.addHeader(HttpHeaders.REFERER, "https://cookly.vn/login");
        assertThat(validator.isRequestOriginAllowed(nullOriginWithValidReferer)).isFalse();

        for (String badReferer : List.of(
                "https://evil.cookly.vn/login",
                "https://evil.com/https://cookly.vn",
                "https://cookly.vn@evil.com/login",
                "javascript:alert(1)",
                "not-a-valid-uri",
                "null"
        )) {
            MockHttpServletRequest badRefererReq = new MockHttpServletRequest();
            badRefererReq.addHeader(HttpHeaders.REFERER, badReferer);
            assertThat(validator.isRequestOriginAllowed(badRefererReq))
                    .as("Referer %s should be rejected", badReferer)
                    .isFalse();
        }

        assertThat(validator.isRequestOriginAllowed(new MockHttpServletRequest())).isFalse();
    }

    @Test
    void shouldVerifySignedDoubleSubmitTamperingContextMismatchExpiryAndEntropy() {
        Instant fixedNow = Instant.parse("2026-06-01T12:00:00Z");
        Clock fixedClock = Clock.fixed(fixedNow, ZoneOffset.UTC);
        AuthCookieProperties cookieProps = new AuthCookieProperties();
        cookieProps.validate(true);

        CsrfProperties csrfProps = new CsrfProperties();
        csrfProps.setSecret(UNIT_TEST_CSRF_SECRET);

        CsrfTokenService service = new CsrfTokenService(cookieProps, csrfProps, false, fixedClock);
        String preSid = service.generatePreAuthSessionId();
        String authSid = service.formatAuthSessionId(UUID.randomUUID());

        // High-entropy nonce uniqueness across repeated tokens
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 30; i++) {
            String token = service.generateSignedToken(CsrfContextType.PRE_AUTH, preSid);
            assertThat(token).startsWith("v1.pre.");
            tokens.add(token);
        }
        assertThat(tokens).hasSize(30);

        String validPreToken = service.generateSignedToken(CsrfContextType.PRE_AUTH, preSid);
        String validAuthToken = service.generateSignedToken(CsrfContextType.AUTH_SESSION, authSid);

        // 1. Valid signed token
        assertThat(service.validateSignedDoubleSubmit(validPreToken, validPreToken, CsrfContextType.PRE_AUTH, preSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.VALID);
        assertThat(service.validateSignedDoubleSubmit(validAuthToken, validAuthToken, CsrfContextType.AUTH_SESSION, authSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.VALID);

        // 2. Wrong HMAC signature
        String[] validParts = validPreToken.split("\\.");
        byte[] corruptedSig = Base64.getUrlDecoder().decode(validParts[5]);
        corruptedSig[0] ^= 0x5A;
        String wrongHmacToken = validParts[0] + "." + validParts[1] + "." + validParts[2]
                + "." + validParts[3] + "." + validParts[4] + "."
                + Base64.getUrlEncoder().withoutPadding().encodeToString(corruptedSig);
        assertThat(service.validateSignedDoubleSubmit(wrongHmacToken, wrongHmacToken, CsrfContextType.PRE_AUTH, preSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.INVALID_SIGNATURE);

        // 3. Modified random nonce component
        String tamperedNonceToken = validParts[0] + "." + validParts[1] + "." + validParts[2]
                + "." + validParts[3] + "." + TokenHashUtils.generateOpaqueToken() + "." + validParts[5];
        assertThat(service.validateSignedDoubleSubmit(tamperedNonceToken, tamperedNonceToken, CsrfContextType.PRE_AUTH, preSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.INVALID_SIGNATURE);

        // 4. Mismatched context (PRE_AUTH token verified against AUTH_SESSION and vice-versa)
        assertThat(service.validateSignedDoubleSubmit(validPreToken, validPreToken, CsrfContextType.AUTH_SESSION, authSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.CONTEXT_MISMATCH);
        assertThat(service.validateSignedDoubleSubmit(validAuthToken, validAuthToken, CsrfContextType.PRE_AUTH, preSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.CONTEXT_MISMATCH);

        // 5. Missing signature (legacy unsigned token or omitted signature segment)
        String unsignedOpaque = TokenHashUtils.generateOpaqueToken();
        assertThat(service.validateSignedDoubleSubmit(unsignedOpaque, unsignedOpaque, CsrfContextType.PRE_AUTH, preSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.MISSING_SIGNATURE);
        String emptySigToken = validParts[0] + "." + validParts[1] + "." + validParts[2]
                + "." + validParts[3] + "." + validParts[4] + ".";
        assertThat(service.validateSignedDoubleSubmit(emptySigToken, emptySigToken, CsrfContextType.PRE_AUTH, preSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.MISSING_SIGNATURE);

        // 6. Cookie vs header mismatch
        String otherPreToken = service.generateSignedToken(CsrfContextType.PRE_AUTH, preSid);
        assertThat(service.validateSignedDoubleSubmit(validPreToken, otherPreToken, CsrfContextType.PRE_AUTH, preSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.MISMATCH);

        // 11. Token issued for another session rejected
        String otherPreSid = service.generatePreAuthSessionId();
        assertThat(service.validateSignedDoubleSubmit(validPreToken, validPreToken, CsrfContextType.PRE_AUTH, otherPreSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.INVALID_SIGNATURE);

        String otherAuthSid = service.formatAuthSessionId(UUID.randomUUID());
        assertThat(service.validateSignedDoubleSubmit(validAuthToken, validAuthToken, CsrfContextType.AUTH_SESSION, otherAuthSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.INVALID_SIGNATURE);

        // Expired token rejected after maxAge
        Clock futureClock = Clock.fixed(fixedNow.plusSeconds(cookieProps.getCsrf().getMaxAgeSeconds() + 60), ZoneOffset.UTC);
        CsrfTokenService laterService = new CsrfTokenService(cookieProps, csrfProps, false, futureClock);
        assertThat(laterService.validateSignedDoubleSubmit(validAuthToken, validAuthToken, CsrfContextType.AUTH_SESSION, authSid))
                .extracting(CsrfValidationResult::status)
                .isEqualTo(CsrfValidationStatus.EXPIRED);
    }

    @Test
    void shouldValidateCsrfPropertiesAndProductionHostCookieRequirements() {
        CsrfProperties blankProps = new CsrfProperties();
        blankProps.setSecret(" ");
        assertThatThrownBy(() -> blankProps.validateAndDecodeSecret(false))
                .isInstanceOf(IllegalStateException.class);

        CsrfProperties shortProps = new CsrfProperties();
        shortProps.setSecret(Base64.getEncoder().encodeToString("too-short-key".getBytes(StandardCharsets.UTF_8)));
        assertThatThrownBy(() -> shortProps.validateAndDecodeSecret(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");

        CsrfProperties testOnlyOutsideTest = new CsrfProperties();
        testOnlyOutsideTest.setSecret(Base64.getEncoder().encodeToString(
                "cookly-test-only-csrf-hmac-key-2026-32bytes!".getBytes(StandardCharsets.UTF_8)
        ));
        assertThatThrownBy(() -> testOnlyOutsideTest.validateAndDecodeSecret(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("test");
        assertThat(testOnlyOutsideTest.validateAndDecodeSecret(true)).hasSizeGreaterThanOrEqualTo(32);

        JwtProperties jwtProps = new JwtProperties();
        jwtProps.setSecret(UNIT_TEST_JWT_SECRET);
        CsrfProperties sameAsJwt = new CsrfProperties();
        sameAsJwt.setSecret(UNIT_TEST_JWT_SECRET);
        assertThatThrownBy(() -> sameAsJwt.validateDistinctFromJwtSecret(jwtProps, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("separate");

        AuthCookieProperties prodProps = new AuthCookieProperties();
        prodProps.validate(true);

        CsrfProperties csrfProps = new CsrfProperties();
        csrfProps.setSecret(UNIT_TEST_CSRF_SECRET);
        CsrfTokenService prodService = new CsrfTokenService(prodProps, csrfProps, false, Clock.systemUTC());
        String sid = prodService.generatePreAuthSessionId();
        ResponseCookie sessionCookie = prodService.buildSessionBindingCookie(sid);
        ResponseCookie csrfCookie = prodService.buildCsrfCookie(
                prodService.generateSignedToken(CsrfContextType.PRE_AUTH, sid)
        );
        assertThat(sessionCookie.getName()).isEqualTo("__Host-cookly_sid");
        assertThat(sessionCookie.getPath()).isEqualTo("/");
        assertThat(sessionCookie.isSecure()).isTrue();
        assertThat(sessionCookie.isHttpOnly()).isTrue();
        assertThat(sessionCookie.getDomain()).isNull();

        assertThat(csrfCookie.getName()).isEqualTo("__Host-cookly_csrf_token");
        assertThat(csrfCookie.getPath()).isEqualTo("/");
        assertThat(csrfCookie.isSecure()).isTrue();
        assertThat(csrfCookie.isHttpOnly()).isTrue();
        assertThat(csrfCookie.getDomain()).isNull();

        AuthCookieProperties noHostPrefixProd = new AuthCookieProperties();
        noHostPrefixProd.getCsrf().setName("cookly_csrf_token");
        assertThatThrownBy(() -> noHostPrefixProd.validate(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("__Host-");

        AuthCookieProperties wrongPathHostPrefix = new AuthCookieProperties();
        wrongPathHostPrefix.getCsrf().setPath("/api/v1/auth");
        assertThatThrownBy(() -> wrongPathHostPrefix.validate(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Path=/");

        AuthCookieProperties insecureProdProps = new AuthCookieProperties();
        insecureProdProps.getRefresh().setSecure(false);
        assertThatThrownBy(() -> insecureProdProps.validate(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Secure=true");

        AuthCookieProperties sameSiteNoneWithoutSecure = new AuthCookieProperties();
        sameSiteNoneWithoutSecure.getCsrf().setName("cookly_csrf_token");
        sameSiteNoneWithoutSecure.getCsrf().setSecure(false);
        sameSiteNoneWithoutSecure.getCsrf().setSameSite("None");
        assertThatThrownBy(() -> sameSiteNoneWithoutSecure.validate(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SameSite=None");
    }

    @Test
    void shouldDetectDuplicateCookiesAcrossRawHeadersAndServletCookies() {
        MockHttpServletRequest dupHeaderReq = new MockHttpServletRequest();
        dupHeaderReq.addHeader(HttpHeaders.COOKIE, "__Host-cookly_csrf_token=first; __Host-cookly_csrf_token=second");
        CookieLookup dupHeaderLookup = SecurityCookieUtils.extractUniqueCookieValue(dupHeaderReq, "__Host-cookly_csrf_token");
        assertThat(dupHeaderLookup.isDuplicate()).isTrue();

        MockHttpServletRequest dupServletReq = new MockHttpServletRequest();
        dupServletReq.setCookies(
                new Cookie("__Host-cookly_csrf_token", "first"),
                new Cookie("__Host-cookly_csrf_token", "second")
        );
        assertThat(SecurityCookieUtils.extractUniqueCookieValue(dupServletReq, "__Host-cookly_csrf_token").isDuplicate()).isTrue();

        MockHttpServletRequest unprefixedInjectionReq = new MockHttpServletRequest();
        unprefixedInjectionReq.setCookies(
                new Cookie("cookly_csrf_token", "attacker"),
                new Cookie("__Host-cookly_csrf_token", "legit")
        );
        CookieLookup hostOnlyLookup = SecurityCookieUtils.extractUniqueCookieValue(unprefixedInjectionReq, "__Host-cookly_csrf_token");
        assertThat(hostOnlyLookup.isPresent()).isTrue();
        assertThat(hostOnlyLookup.value()).isEqualTo("legit");
    }

    @Test
    void shouldBindLocalHttpDevelopmentYamlCookieSettingsWithoutHostPrefixRequirement() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(
                new ClassPathResource("application.yml"),
                new ClassPathResource("application-dev.yml")
        );
        Properties merged = yaml.getObject();
        assertThat(merged).isNotNull();

        MockEnvironment devEnv = new MockEnvironment();
        devEnv.getPropertySources().addFirst(new PropertiesPropertySource("devMergedYaml", merged));
        Binder binder = Binder.get(devEnv);
        AuthCookieProperties devCookieProps = binder.bind("app.security.cookies", AuthCookieProperties.class).get();
        devCookieProps.validate(false);

        assertThat(devCookieProps.getRefresh().getName()).isEqualTo("cookly_refresh_token");
        assertThat(devCookieProps.getRefresh().isSecure()).isFalse();
        assertThat(devCookieProps.getRefresh().getPath()).isEqualTo("/api/v1/auth");
        assertThat(devCookieProps.getSession().getName()).isEqualTo("cookly_sid");
        assertThat(devCookieProps.getSession().isSecure()).isFalse();
        assertThat(devCookieProps.getSession().getPath()).isEqualTo("/api/v1/auth");
        assertThat(devCookieProps.getCsrf().getName()).isEqualTo("cookly_csrf_token");
        assertThat(devCookieProps.getCsrf().isSecure()).isFalse();
        assertThat(devCookieProps.getCsrf().getPath()).isEqualTo("/api/v1/auth");
    }

    private static MockHttpServletRequest requestWithOrigin(String origin) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.ORIGIN, origin);
        return request;
    }
}
