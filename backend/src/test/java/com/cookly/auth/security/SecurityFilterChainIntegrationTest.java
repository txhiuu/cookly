package com.cookly.auth.security;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.auth.service.AuthService;
import com.cookly.auth.service.AuthSessionResult;
import com.cookly.auth.service.ClientRequestMetadata;
import com.cookly.auth.dto.RegisterRequest;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import jakarta.persistence.EntityManager;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.access.ExceptionTranslationFilter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.ui.DefaultLoginPageGeneratingFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.CorsFilter;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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
@Import(SecurityFilterChainIntegrationTest.SecurityProbeController.class)
class SecurityFilterChainIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter springSecurityFilterChain;

    @Autowired
    private FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthenticationFilterRegistration;

    @Autowired
    private CsrfTokenService csrfTokenService;

    @Autowired
    private AuthService authService;

    @MockitoSpyBean
    private CooklyUserDetailsService spiedUserDetailsService;

    @Test
    void shouldRegisterJwtFilterOnceBeforeUsernamePasswordFilterWithNoLoginPageOrBasicChallenge() throws Exception {
        assertThat(jwtAuthenticationFilterRegistration.isEnabled()).isFalse();
        assertThat(springSecurityFilterChain).isInstanceOf(FilterChainProxy.class);

        FilterChainProxy filterChainProxy = (FilterChainProxy) springSecurityFilterChain;
        List<Filter> filters = filterChainProxy.getFilters("/api/v1/auth/me");

        long jwtFilterCount = filters.stream()
                .filter(JwtAuthenticationFilter.class::isInstance)
                .count();
        assertThat(jwtFilterCount).isEqualTo(1L);

        int corsIdx = indexOfFilter(filters, CorsFilter.class);
        int jwtIdx = indexOfFilter(filters, JwtAuthenticationFilter.class);
        int exceptionIdx = indexOfFilter(filters, ExceptionTranslationFilter.class);
        int authzIdx = indexOfFilter(filters, AuthorizationFilter.class);

        assertThat(corsIdx).isGreaterThanOrEqualTo(0);
        assertThat(jwtIdx).isGreaterThan(corsIdx);
        assertThat(exceptionIdx).isGreaterThan(jwtIdx);
        assertThat(authzIdx).isGreaterThan(exceptionIdx);

        assertThat(filters).noneMatch(DefaultLoginPageGeneratingFilter.class::isInstance);
        assertThat(filters).noneMatch(BasicAuthenticationFilter.class::isInstance);

        // Runtime verification: JwtAuthenticationFilter executes strictly once per HTTP request, with no login page or Basic challenge
        UserResponse created = userService.createUser(
                new CreateUserRequest("filter.once@cookly.vn", null, "StrongPass!99", "Filter Once")
        );
        String token = jwtService.generateAccessToken(created.id(), List.of(RoleName.USER));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(created.id().toString()));

        verify(spiedUserDetailsService, times(1)).loadActiveUserById(created.id());

        mockMvc.perform(get("/login"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));
    }

    @Test
    void shouldAllowPublicHealthAndConfiguredPublicAuthEndpointsWithoutToken() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("UP"));

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty());

        mockMvc.perform(post("/api/v1/auth/email/resend")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"public.resend@cookly.vn\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"nonexistent-public-probe-token\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_OR_EXPIRED_TOKEN"));

        mockMvc.perform(post("/api/v1/auth/password/forgot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"public.forgot@cookly.vn\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"nonexistent-reset-probe\",\"newPassword\":\"StrongNewPass!99\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_OR_EXPIRED_TOKEN"));

        // Cookie-issuing public auth endpoints still require no Bearer token, but enforce Web CSRF + Origin + session binding
        String preSessionId = csrfTokenService.generatePreAuthSessionId();
        String preCsrfToken = csrfTokenService.generateSignedToken(
                CsrfTokenService.CsrfContextType.PRE_AUTH,
                preSessionId
        );
        mockMvc.perform(post("/api/v1/auth/register")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(csrfTokenService.getHeaderName(), preCsrfToken)
                        .cookie(
                                new Cookie(csrfTokenService.getSessionCookieName(), preSessionId),
                                new Cookie(csrfTokenService.getCsrfCookieName(), preCsrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "public.register.probe@cookly.vn",
                                  "password": "StrongPass!99",
                                  "fullName": "Public Register Probe"
                                }
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(csrfTokenService.getHeaderName(), preCsrfToken)
                        .cookie(
                                new Cookie(csrfTokenService.getSessionCookieName(), preSessionId),
                                new Cookie(csrfTokenService.getCsrfCookieName(), preCsrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "public.register.probe@cookly.vn",
                                  "password": "StrongPass!99"
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(csrfTokenService.getHeaderName(), preCsrfToken)
                        .cookie(
                                new Cookie(csrfTokenService.getSessionCookieName(), preSessionId),
                                new Cookie(csrfTokenService.getCsrfCookieName(), preCsrfToken)
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"probe-invalid-token\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("GOOGLE_OAUTH_NOT_CONFIGURED"));

        AuthSessionResult webSession = authService.register(
                new RegisterRequest("public.refresh.probe@cookly.vn", null, "StrongPass!99", "Refresh Probe", DevicePlatform.WEB),
                DevicePlatform.WEB,
                new ClientRequestMetadata("JUnit", "127.0.0.1")
        );
        String authSessionId = csrfTokenService.formatAuthSessionId(webSession.tokenFamilyId());
        String authCsrfToken = csrfTokenService.generateSignedToken(
                CsrfTokenService.CsrfContextType.AUTH_SESSION,
                authSessionId
        );
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(csrfTokenService.getHeaderName(), authCsrfToken)
                        .cookie(
                                new Cookie(csrfTokenService.getRefreshCookieName(), webSession.rawRefreshToken()),
                                new Cookie(csrfTokenService.getSessionCookieName(), authSessionId),
                                new Cookie(csrfTokenService.getCsrfCookieName(), authCsrfToken)
                        ))
                .andExpect(status().isOk());
    }

    @Test
    void shouldRejectUnauthenticatedAccessToProtectedAuthEndpointsAndUnknownRoutesWith401Json() throws Exception {
        for (String protectedPost : List.of(
                "/api/v1/auth/logout",
                "/api/v1/auth/logout-all",
                "/api/v1/auth/password/change"
        )) {
            mockMvc.perform(post(protectedPost))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"))
                    .andExpect(jsonPath("$.path").value(protectedPost));
        }

        MvcResult meResult = mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.path").value("/api/v1/auth/me"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andReturn();

        assertThat(meResult.getResponse().getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(meResult.getResponse().getContentAsString())
                .doesNotContain("Exception")
                .doesNotContain("at com.cookly");
    }

    @Test
    void shouldRejectInvalidExpiredMalformedAndSoftDeletedTokensWithoutFallingBackToGuest() throws Exception {
        UserResponse created = userService.createUser(
                new CreateUserRequest("token.failures@cookly.vn", null, "StrongPass!99", "Failure Tester")
        );
        UUID userId = created.id();

        String expiredToken = new JwtService(
                jwtProperties,
                Clock.fixed(Instant.now().minusSeconds(1200), ZoneOffset.UTC)
        ).generateAccessToken(userId, List.of(RoleName.USER));

        // Invalid signature & malformed tokens rejected with 401 JSON, including against public health endpoint
        for (String badToken : List.of("malformed.jwt.token", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJiYWQifQ.invalidsig", expiredToken)) {
            MvcResult res = mockMvc.perform(get("/api/v1/auth/me")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + badToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"))
                    .andExpect(jsonPath("$.path").value("/api/v1/auth/me"))
                    .andReturn();

            assertThat(res.getResponse().getContentAsString())
                    .doesNotContain(badToken)
                    .doesNotContain("Exception");

            mockMvc.perform(get("/api/v1/health")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + badToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));
        }

        // Soft-deleted user with valid unexpired JWT -> 401 INVALID_ACCESS_TOKEN
        String validToken = jwtService.generateAccessToken(userId, List.of(RoleName.USER));
        User user = userRepository.findByIdAndDeletedAtIsNull(userId).orElseThrow();
        user.softDelete();
        userRepository.saveAndFlush(user);
        entityManager.clear();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCESS_TOKEN"));
    }

    @Test
    void shouldRejectLockedAndDisabledUsersWith403JsonAndEnforceAdminRoleAuthorization() throws Exception {
        UserResponse standardUser = userService.createUser(
                new CreateUserRequest("standard.user@cookly.vn", null, "StrongPass!99", "Standard User")
        );
        String userToken = jwtService.generateAccessToken(standardUser.id(), List.of(RoleName.USER));

        // USER accessing protected auth route -> 200
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(standardUser.id().toString()));

        // USER accessing ADMIN endpoint -> 403 FORBIDDEN JSON
        MvcResult forbiddenRes = mockMvc.perform(get("/api/v1/admin/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"))
                .andExpect(jsonPath("$.path").value("/api/v1/admin/probe"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andReturn();
        assertThat(forbiddenRes.getResponse().getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(forbiddenRes.getResponse().getContentAsString()).doesNotContain("AccessDeniedException");

        // Promote to ADMIN -> 200
        userService.assignRole(standardUser.id(), RoleName.ADMIN);
        entityManager.flush();
        entityManager.clear();

        mockMvc.perform(get("/api/v1/admin/probe")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ADMIN_OK"));

        // LOCKED user -> 403 ACCOUNT_LOCKED JSON
        User user = userRepository.findByIdAndDeletedAtIsNull(standardUser.id()).orElseThrow();
        user.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(user);
        entityManager.clear();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));

        // DISABLED user -> 403 ACCOUNT_DISABLED JSON
        user = userRepository.findByIdAndDeletedAtIsNull(standardUser.id()).orElseThrow();
        user.setStatus(UserStatus.DISABLED);
        userRepository.saveAndFlush(user);
        entityManager.clear();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_DISABLED"));
    }

    @Test
    void shouldHandleCorsPreflightOptionsWithAllowedOriginAndPreparedAuthHeaders() throws Exception {
        mockMvc.perform(options("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type, X-CSRF-TOKEN, X-Client-Platform"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
    }

    private static int indexOfFilter(List<Filter> filters, Class<? extends Filter> filterClass) {
        for (int i = 0; i < filters.size(); i++) {
            if (filterClass.isInstance(filters.get(i))) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Test-only REST probe controller verifying remaining unimplemented Admin SecurityFilterChain routes
     * without duplicating real AuthController mappings.
     */
    @RestController
    static class SecurityProbeController {

        @GetMapping("/api/v1/admin/probe")
        @PreAuthorize("hasRole('ADMIN')")
        public ResponseEntity<Map<String, String>> adminProbe() {
            return ResponseEntity.ok(Map.of("status", "ADMIN_OK"));
        }
    }
}
