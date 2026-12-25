package com.cookly.auth.security;

import com.cookly.auth.controller.CsrfController;
import com.cookly.auth.dto.RegisterRequest;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.security.CsrfTokenService.CsrfContextType;
import com.cookly.auth.service.AuthService;
import com.cookly.auth.service.AuthSessionResult;
import com.cookly.auth.service.ClientRequestMetadata;
import com.cookly.auth.service.RefreshTokenService;
import com.cookly.auth.service.RefreshTokenService.IssuedRefreshToken;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.CorsFilter;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@TestPropertySource(properties = "app.cors.allowed-origins=http://localhost:3000,https://cookly.vn")
@Import({
        SecurityFilterChainIntegrationTest.SecurityProbeController.class,
        CsrfAndOriginSecurityIntegrationTest.ApiProbeController.class
})
class CsrfAndOriginSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private CsrfTokenService csrfTokenService;

    @Autowired
    private AuthService authService;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SecurityErrorResponseWriter errorResponseWriter;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter springSecurityFilterChain;

    @Autowired
    private FilterRegistrationBean<CookieCsrfValidationFilter> cookieCsrfValidationFilterRegistration;

    @Test
    void shouldIssueHostOnlyHttpOnlySignedCsrfAndSessionBindingCookiesWithoutSession() throws Exception {
        MvcResult first = mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://cookly.vn"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andReturn();

        assertThat(first.getRequest().getSession(false)).isNull();

        List<String> setCookies = first.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(setCookies).hasSize(2);

        String sessionSetCookie = findSetCookie(setCookies, "__Host-cookly_sid=");
        String csrfSetCookie = findSetCookie(setCookies, "__Host-cookly_csrf_token=");

        assertThat(sessionSetCookie)
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/")
                .doesNotContain("Domain=");

        assertThat(csrfSetCookie)
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/")
                .doesNotContain("Domain=");

        String firstToken = objectMapper.readTree(first.getResponse().getContentAsString())
                .get("data").get("token").asString();
        assertThat(firstToken).startsWith("v1.pre.");
        assertThat(csrfSetCookie).contains("__Host-cookly_csrf_token=" + firstToken);

        String firstPreSid = extractCookieValueFromSetCookie(sessionSetCookie, "__Host-cookly_sid");
        assertThat(csrfTokenService.isPreAuthSessionId(firstPreSid)).isTrue();
        assertThat(csrfTokenService.validateSignedDoubleSubmit(
                firstToken, firstToken, CsrfContextType.PRE_AUTH, firstPreSid).isValid()).isTrue();

        MvcResult second = mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        String secondToken = objectMapper.readTree(second.getResponse().getContentAsString())
                .get("data").get("token").asString();
        assertThat(secondToken).isNotEqualTo(firstToken);
    }

    @Test
    void shouldRegisterCsrfFilterOnceBeforeJwtFilterInSecurityFilterChain() {
        assertThat(cookieCsrfValidationFilterRegistration.isEnabled()).isFalse();
        assertThat(springSecurityFilterChain).isInstanceOf(FilterChainProxy.class);

        FilterChainProxy proxy = (FilterChainProxy) springSecurityFilterChain;
        List<Filter> filters = proxy.getFilters("/api/v1/auth/refresh");

        long csrfFilterCount = filters.stream()
                .filter(CookieCsrfValidationFilter.class::isInstance)
                .count();
        assertThat(csrfFilterCount).isEqualTo(1L);

        int corsIdx = indexOfFilter(filters, CorsFilter.class);
        int csrfIdx = indexOfFilter(filters, CookieCsrfValidationFilter.class);
        int jwtIdx = indexOfFilter(filters, JwtAuthenticationFilter.class);

        assertThat(corsIdx).isGreaterThanOrEqualTo(0);
        assertThat(csrfIdx).isGreaterThan(corsIdx);
        assertThat(jwtIdx).isGreaterThan(csrfIdx);
    }

    @Test
    void shouldEnforceSignedDoubleSubmitContextBindingAndCookieInjectionDefenses() throws Exception {
        // Bootstrap legitimate Pre-Auth browser session
        CsrfBundle preBundle = bootstrapPreAuth("http://localhost:3000");

        // Missing CSRF cookie -> 403
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(preBundle.sessionCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // Missing CSRF header -> 403
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .cookie(preBundle.sessionCookie(), preBundle.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // 2. Wrong HMAC signature -> 403
        String[] preParts = preBundle.token().split("\\.");
        byte[] badSigBytes = Base64.getUrlDecoder().decode(preParts[5]);
        badSigBytes[0] ^= 0x7F;
        String wrongHmacToken = preParts[0] + "." + preParts[1] + "." + preParts[2]
                + "." + preParts[3] + "." + preParts[4] + "."
                + Base64.getUrlEncoder().withoutPadding().encodeToString(badSigBytes);
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", wrongHmacToken)
                        .cookie(preBundle.sessionCookie(), new Cookie(csrfTokenService.getCsrfCookieName(), wrongHmacToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // 3. Modified random nonce component -> 403
        String modifiedNonceToken = preParts[0] + "." + preParts[1] + "." + preParts[2]
                + "." + preParts[3] + "." + TokenHashUtils.generateOpaqueToken() + "." + preParts[5];
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", modifiedNonceToken)
                        .cookie(preBundle.sessionCookie(), new Cookie(csrfTokenService.getCsrfCookieName(), modifiedNonceToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // 5. Missing signature (unsigned high-entropy token) -> 403
        String unsignedToken = TokenHashUtils.generateOpaqueToken();
        mockMvc.perform(post("/api/v1/auth/register")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", unsignedToken)
                        .cookie(preBundle.sessionCookie(), new Cookie(csrfTokenService.getCsrfCookieName(), unsignedToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // 6. Mismatched cookie and header signed tokens -> 403
        String secondValidPreToken = csrfTokenService.generateSignedToken(
                CsrfContextType.PRE_AUTH, preBundle.sessionId());
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", secondValidPreToken)
                        .cookie(preBundle.sessionCookie(), preBundle.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // 7. Duplicate CSRF cookie via servlet cookies AND raw Cookie header -> 403
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(preBundle.sessionCookie(), preBundle.csrfCookie(),
                                new Cookie(csrfTokenService.getCsrfCookieName(), secondValidPreToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        String rawDuplicateCookieHeader = csrfTokenService.getSessionCookieName() + "=" + preBundle.sessionId()
                + "; " + csrfTokenService.getCsrfCookieName() + "=" + preBundle.token()
                + "; " + csrfTokenService.getCsrfCookieName() + "=" + secondValidPreToken;
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .header(HttpHeaders.COOKIE, rawDuplicateCookieHeader))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.COOKIE,
                                csrfTokenService.getCsrfCookieName() + "=" + preBundle.token()
                                        + "; " + csrfTokenService.getCsrfCookieName() + "=" + secondValidPreToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // 8. Parent-domain cookie injection simulation:
        // (a) Unprefixed sibling cookie alone without __Host- cookie fails
        String injectedUnprefixed = TokenHashUtils.generateOpaqueToken();
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", injectedUnprefixed)
                        .cookie(
                                new Cookie("cookly_sid", preBundle.sessionId()),
                                new Cookie("cookly_csrf_token", injectedUnprefixed)
                        ))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // (b) Unprefixed injected sibling cookie alongside valid __Host- cookies is ignored so legit flow works
        userService.createUser(
                new CreateUserRequest("csrf.legit.user@cookly.vn", null, "StrongPass!99", "Legit CSRF User")
        );
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(
                                new Cookie("cookly_csrf_token", injectedUnprefixed),
                                preBundle.sessionCookie(),
                                preBundle.csrfCookie()
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "csrf.legit.user@cookly.vn",
                                  "password": "StrongPass!99"
                                }
                                """))
                .andExpect(status().isOk());

        // 9. Pre-auth Login CSRF: attacker's token_A bound to pre_A fails inside victim's pre_B session
        CsrfBundle attackerBundle = bootstrapPreAuth("http://localhost:3000");
        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", attackerBundle.token())
                        .cookie(preBundle.sessionCookie(), attackerBundle.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // Valid PRE_AUTH flow succeeds on pre-auth endpoints
        mockMvc.perform(post("/api/v1/auth/register")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(preBundle.sessionCookie(), preBundle.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "csrf.register.user@cookly.vn",
                                  "password": "StrongPass!99",
                                  "fullName": "CSRF Register User"
                                }
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(preBundle.sessionCookie(), preBundle.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "csrf.legit.user@cookly.vn",
                                  "password": "StrongPass!99"
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(preBundle.sessionCookie(), preBundle.csrfCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"probe-invalid-token\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("GOOGLE_OAUTH_NOT_CONFIGURED"));

        // 12. Malicious sibling subdomain & disallowed origins rejected with 403 ORIGIN_NOT_ALLOWED
        for (String badOrigin : List.of(
                "https://evil.com",
                "https://evil.cookly.vn",
                "https://sub.cookly.vn",
                "http://localhost:3000.evil.com",
                "null"
        )) {
            mockMvc.perform(post("/api/v1/auth/oauth/google")
                            .header(HttpHeaders.ORIGIN, badOrigin)
                            .header("X-CSRF-TOKEN", preBundle.token())
                            .cookie(preBundle.sessionCookie(), preBundle.csrfCookie())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"idToken\":\"probe-invalid-token\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("ORIGIN_NOT_ALLOWED"));
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.REFERER, "https://evil.cookly.vn/login")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(preBundle.sessionCookie(), preBundle.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ORIGIN_NOT_ALLOWED"));
    }

    @Test
    void shouldBindCsrfAcrossRefreshRotationAndRejectCrossSessionOrContextTokens() throws Exception {
        UserResponse userA = userService.createUser(
                new CreateUserRequest("session.a@cookly.vn", null, "StrongPass!99", "Session User A")
        );
        User entityA = userRepository.findByIdAndDeletedAtIsNull(userA.id()).orElseThrow();
        IssuedRefreshToken issuedA1 = refreshTokenService.issueInitialToken(
                entityA,
                DevicePlatform.WEB,
                new ClientRequestMetadata("JUnit", "127.0.0.1")
        );
        String accessTokenA = jwtService.generateAccessToken(userA.id(), List.of(RoleName.USER));

        UUID familyA = issuedA1.tokenFamilyId();
        String authSidA = csrfTokenService.formatAuthSessionId(familyA);
        Cookie sessionCookieA = new Cookie(csrfTokenService.getSessionCookieName(), authSidA);
        Cookie refreshCookie1 = new Cookie(csrfTokenService.getRefreshCookieName(), issuedA1.rawRefreshToken());

        // Bootstrap AUTH_SESSION CSRF via GET /csrf while carrying authenticated refresh + auth_ family cookie
        MvcResult csrfResultA = mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .cookie(refreshCookie1, sessionCookieA))
                .andExpect(status().isOk())
                .andReturn();
        String authTokenA = objectMapper.readTree(csrfResultA.getResponse().getContentAsString())
                .get("data").get("token").asString();
        assertThat(authTokenA).startsWith("v1.auth.");
        Cookie csrfCookieA = new Cookie(csrfTokenService.getCsrfCookieName(), authTokenA);

        // Carrying refreshCookie without valid auth_ session binding cookie on GET /csrf -> 403
        mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .cookie(refreshCookie1))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // 4. Context mismatch: PRE_AUTH token cannot be used on AUTH_SESSION endpoints (/refresh, /logout, /logout-all)
        CsrfBundle preBundle = bootstrapPreAuth("https://cookly.vn");
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(refreshCookie1, preBundle.sessionCookie(), preBundle.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // Even with authSidA cookie present, a PRE_AUTH signed token fails context check
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header("X-CSRF-TOKEN", preBundle.token())
                        .cookie(refreshCookie1, sessionCookieA, preBundle.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));

        // 10. Refresh Token Rotation: RT_1 -> RT_2 -> RT_3 within same familyA keeps CSRF valid across rotations
        MvcResult rot1 = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header("X-CSRF-TOKEN", authTokenA)
                        .cookie(refreshCookie1, sessionCookieA, csrfCookieA))
                .andExpect(status().isOk())
                .andReturn();
        String rotatedRaw2 = extractCookieValueFromSetCookie(
                findSetCookie(rot1.getResponse().getHeaders(HttpHeaders.SET_COOKIE), csrfTokenService.getRefreshCookieName() + "="),
                csrfTokenService.getRefreshCookieName()
        );
        Cookie refreshCookie2 = new Cookie(csrfTokenService.getRefreshCookieName(), rotatedRaw2);

        MvcResult rot2 = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header("X-CSRF-TOKEN", authTokenA)
                        .cookie(refreshCookie2, sessionCookieA, csrfCookieA))
                .andExpect(status().isOk())
                .andReturn();
        String rotatedRaw3 = extractCookieValueFromSetCookie(
                findSetCookie(rot2.getResponse().getHeaders(HttpHeaders.SET_COOKIE), csrfTokenService.getRefreshCookieName() + "="),
                csrfTokenService.getRefreshCookieName()
        );
        Cookie refreshCookie3 = new Cookie(csrfTokenService.getRefreshCookieName(), rotatedRaw3);

        String changePasswordPayload = """
                {
                  "currentPassword": "StrongPass!99",
                  "newPassword": "RotatedCsrfPass!99",
                  "confirmPassword": "RotatedCsrfPass!99"
                }
                """;

        for (String cookieAuthenticatedPost : List.of(
                "/api/v1/auth/logout",
                "/api/v1/auth/logout-all",
                "/api/v1/auth/password/change"
        )) {
            mockMvc.perform(post(cookieAuthenticatedPost)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessTokenA)
                            .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(changePasswordPayload)
                            .cookie(refreshCookie3, sessionCookieA))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));
        }

        // Valid CSRF + Origin + Bearer succeeds across cookie-authenticated endpoints (run password/change last since it invalidates auth_version)
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessTokenA)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", authTokenA)
                        .cookie(refreshCookie3, sessionCookieA, csrfCookieA))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/logout-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessTokenA)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", authTokenA)
                        .cookie(refreshCookie3, sessionCookieA, csrfCookieA))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessTokenA)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", authTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changePasswordPayload)
                        .cookie(refreshCookie3, sessionCookieA, csrfCookieA))
                .andExpect(status().isOk());

        // 11. Token from session A rejected when presented inside session B
        UUID familyB = UUID.randomUUID();
        String authSidB = csrfTokenService.formatAuthSessionId(familyB);
        Cookie sessionCookieB = new Cookie(csrfTokenService.getSessionCookieName(), authSidB);
        Cookie refreshCookieB = new Cookie(csrfTokenService.getRefreshCookieName(), TokenHashUtils.generateOpaqueToken());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header("X-CSRF-TOKEN", authTokenA)
                        .cookie(refreshCookieB, sessionCookieB, csrfCookieA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));
    }

    @Test
    void shouldAllowNativeMobileWithoutCsrfUnlessAuthCookiePresent() throws Exception {
        AuthSessionResult mobileSession = authService.register(
                new RegisterRequest("mobile.native@cookly.vn", null, "StrongPass!99", "Mobile Native User", DevicePlatform.IOS),
                DevicePlatform.IOS,
                new ClientRequestMetadata("Expo", "127.0.0.1")
        );
        String accessToken = mobileSession.accessToken();

        mockMvc.perform(post("/api/v1/auth/register")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "mobile.native.2@cookly.vn",
                                  "password": "StrongPass!99",
                                  "fullName": "Mobile Native Two"
                                }
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auth/login")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "mobile.native@cookly.vn",
                                  "password": "StrongPass!99"
                                }
                                """))
                .andExpect(status().isOk());

        MvcResult mobileRefreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + mobileSession.rawRefreshToken() + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String rotatedMobileRefresh = objectMapper.readTree(mobileRefreshRes.getResponse().getContentAsString())
                .get("data").get("refreshToken").asString();

        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"probe-invalid-token\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("GOOGLE_OAUTH_NOT_CONFIGURED"));

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + rotatedMobileRefresh + "\"}"))
                .andExpect(status().isOk());

        for (String bearerOnlyEndpoint : List.of(
                "/api/v1/auth/logout-all",
                "/api/v1/recipes/probe"
        )) {
            mockMvc.perform(post(bearerOnlyEndpoint)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(post("/api/v1/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentPassword": "StrongPass!99",
                                  "newPassword": "MobileUpdated!99",
                                  "confirmPassword": "MobileUpdated!99"
                                }
                                """))
                .andExpect(status().isOk());

        Cookie refreshCookie = new Cookie(csrfTokenService.getRefreshCookieName(), TokenHashUtils.generateOpaqueToken());
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .cookie(refreshCookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ORIGIN_NOT_ALLOWED"));

        mockMvc.perform(post("/api/v1/recipes/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "ANDROID")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .cookie(refreshCookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_INVALID"));
    }

    @Test
    void shouldSupportLocalHttpDevelopmentCookiesWithoutPrefixOverHttpLocalhost() throws Exception {
        // 14. Dedicated non-__Host- HTTP dev compatibility check
        AuthCookieProperties devCookies = new AuthCookieProperties();
        devCookies.getRefresh().setSecure(false);
        devCookies.getSession().setName("cookly_sid");
        devCookies.getSession().setPath("/api/v1/auth");
        devCookies.getSession().setSecure(false);
        devCookies.getCsrf().setName("cookly_csrf_token");
        devCookies.getCsrf().setPath("/api/v1/auth");
        devCookies.getCsrf().setSecure(false);
        devCookies.validate(false);

        CsrfProperties devCsrfProps = new CsrfProperties();
        devCsrfProps.setSecret(Base64.getEncoder().encodeToString(
                "cookly-local-dev-csrf-hmac-key-2026-32!".getBytes(StandardCharsets.UTF_8)
        ));

        CsrfTokenService devTokenService = new CsrfTokenService(devCookies, devCsrfProps, false, Clock.systemUTC());
        CookieCsrfValidationFilter devFilter = new CookieCsrfValidationFilter(
                devTokenService,
                new OriginAllowlistValidator("http://localhost:3000"),
                errorResponseWriter
        );

        MockMvc devMvc = MockMvcBuilders
                .standaloneSetup(
                        new CsrfController(devTokenService, errorResponseWriter),
                        new DevPreAuthProbeController()
                )
                .addFilters(devFilter)
                .build();

        MvcResult csrfRes = devMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000"))
                .andExpect(status().isOk())
                .andReturn();

        List<String> devSetCookies = csrfRes.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        String devSessionHeader = findSetCookie(devSetCookies, "cookly_sid=");
        String devCsrfHeader = findSetCookie(devSetCookies, "cookly_csrf_token=");
        assertThat(devSessionHeader).contains("HttpOnly").contains("Path=/api/v1/auth").doesNotContain("Secure");
        assertThat(devCsrfHeader).contains("HttpOnly").contains("Path=/api/v1/auth").doesNotContain("Secure");

        String devSid = extractCookieValueFromSetCookie(devSessionHeader, "cookly_sid");
        String devCsrfToken = objectMapper.readTree(csrfRes.getResponse().getContentAsString())
                .get("data").get("token").asString();

        devMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header("X-CSRF-TOKEN", devCsrfToken)
                        .cookie(
                                new Cookie("cookly_sid", devSid),
                                new Cookie("cookly_csrf_token", devCsrfToken)
                        ))
                .andExpect(status().isOk());
    }

    @Test
    void shouldEmitRequiredCorsHeadersAndVaryOriginOnPreflight() throws Exception {
        mockMvc.perform(options("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://cookly.vn")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, X-CSRF-TOKEN, X-Client-Platform"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://cookly.vn"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("X-CSRF-TOKEN")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("X-Client-Platform")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("Authorization")))
                .andExpect(header().string(HttpHeaders.VARY, containsString("Origin")));
    }

    private CsrfBundle bootstrapPreAuth(String origin) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf")
                        .header(HttpHeaders.ORIGIN, origin))
                .andExpect(status().isOk())
                .andReturn();
        List<String> setCookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        String sessionSetCookie = findSetCookie(setCookies, csrfTokenService.getSessionCookieName() + "=");
        String sessionId = extractCookieValueFromSetCookie(sessionSetCookie, csrfTokenService.getSessionCookieName());
        String token = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("token").asString();
        return new CsrfBundle(
                sessionId,
                token,
                new Cookie(csrfTokenService.getSessionCookieName(), sessionId),
                new Cookie(csrfTokenService.getCsrfCookieName(), token)
        );
    }

    private static String findSetCookie(List<String> setCookieHeaders, String prefix) {
        return setCookieHeaders.stream()
                .filter(header -> header.startsWith(prefix))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing Set-Cookie starting with " + prefix));
    }

    private static String extractCookieValueFromSetCookie(String setCookieHeader, String cookieName) {
        int start = cookieName.length() + 1;
        int semi = setCookieHeader.indexOf(';', start);
        return semi >= 0 ? setCookieHeader.substring(start, semi) : setCookieHeader.substring(start);
    }

    private static int indexOfFilter(List<Filter> filters, Class<? extends Filter> filterClass) {
        for (int i = 0; i < filters.size(); i++) {
            if (filterClass.isInstance(filters.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private record CsrfBundle(
            String sessionId,
            String token,
            Cookie sessionCookie,
            Cookie csrfCookie
    ) {
    }

    @RestController
    static class ApiProbeController {

        @PostMapping("/api/v1/recipes/probe")
        public ResponseEntity<Map<String, String>> recipeProbe() {
            return ResponseEntity.ok(Map.of("status", "OK"));
        }
    }

    @RestController
    private static class DevPreAuthProbeController {

        @PostMapping("/api/v1/auth/oauth/google")
        public ResponseEntity<Map<String, String>> googlePreAuthProbe() {
            return ResponseEntity.ok(Map.of("status", "OK"));
        }
    }
}
