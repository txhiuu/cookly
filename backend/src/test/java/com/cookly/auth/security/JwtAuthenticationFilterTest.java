package com.cookly.auth.security;

import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-22T04:00:00Z");

    @Mock
    private CooklyUserDetailsService userDetailsService;

    @Mock
    private AuthenticationEntryPoint authenticationEntryPoint;

    @Mock
    private FilterChain filterChain;

    private JwtProperties jwtProperties;
    private JwtService jwtService;
    private JwtAuthenticationFilter filterWithEntryPoint;
    private JwtAuthenticationFilter filterWithoutEntryPoint;

    @BeforeEach
    void setUp() {
        jwtProperties = createValidProperties();
        jwtService = new JwtService(jwtProperties, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        filterWithEntryPoint = new JwtAuthenticationFilter(jwtService, userDetailsService, authenticationEntryPoint);
        filterWithoutEntryPoint = new JwtAuthenticationFilter(jwtService, userDetailsService);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldPassThroughAsUnauthenticatedWhenAuthorizationHeaderMissingOrNonBearer() throws Exception {
        MockHttpServletRequest noHeaderRequest = new MockHttpServletRequest();
        MockHttpServletResponse noHeaderResponse = new MockHttpServletResponse();

        filterWithEntryPoint.doFilter(noHeaderRequest, noHeaderResponse, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(filterChain).doFilter(noHeaderRequest, noHeaderResponse);
        verifyNoInteractions(userDetailsService, authenticationEntryPoint);

        MockHttpServletRequest basicAuthRequest = new MockHttpServletRequest();
        basicAuthRequest.addHeader(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz");
        MockHttpServletResponse basicAuthResponse = new MockHttpServletResponse();

        filterWithEntryPoint.doFilter(basicAuthRequest, basicAuthResponse, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(filterChain).doFilter(basicAuthRequest, basicAuthResponse);
        verifyNoInteractions(userDetailsService, authenticationEntryPoint);
    }

    @Test
    void shouldAuthenticateValidBearerTokenUsingPostgresAuthoritiesInsteadOfJwtClaims() throws Exception {
        UUID userId = UUID.randomUUID();
        // Token claims ADMIN, but PostgreSQL currently only grants USER
        String token = jwtService.generateAccessToken(userId, List.of(RoleName.ADMIN));
        CooklyUserPrincipal dbPrincipal = CooklyUserPrincipal.from(
                buildUser(userId, "user@cookly.vn", UserStatus.ACTIVE, RoleName.USER)
        );
        when(userDetailsService.loadActiveUserById(userId)).thenReturn(dbPrincipal);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filterWithEntryPoint.doFilter(request, response, filterChain);

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getPrincipal()).isEqualTo(dbPrincipal);
        assertThat(authentication.getCredentials()).isNull();
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(authenticationEntryPoint);
    }

    @Test
    void shouldRejectMalformedExpiredEmptyBearerAndWrongSignatureTokensAndClearExistingContext() throws Exception {
        JwtService otherKeyService = new JwtService(createValidProperties(), Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        JwtService expiredIssuerService = new JwtService(
                jwtProperties,
                Clock.fixed(FIXED_NOW.minusSeconds(1200), ZoneOffset.UTC)
        );

        String expiredToken = expiredIssuerService.generateAccessToken(UUID.randomUUID(), List.of(RoleName.USER));
        String wrongSigToken = otherKeyService.generateAccessToken(UUID.randomUUID(), List.of(RoleName.USER));

        for (String badHeader : List.of("Bearer", "Bearer   ", "Bearer malformed.jwt.value", "Bearer " + expiredToken, "Bearer " + wrongSigToken)) {
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated("stale-user", null, List.of())
            );
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader(HttpHeaders.AUTHORIZATION, badHeader);
            MockHttpServletResponse response = new MockHttpServletResponse();

            filterWithEntryPoint.doFilter(request, response, filterChain);

            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
            assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_CODE_ATTRIBUTE))
                    .isEqualTo(JwtAuthenticationFilter.ERROR_CODE_INVALID_TOKEN);
            assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_STATUS_ATTRIBUTE))
                    .isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
        }

        verifyNoInteractions(filterChain, userDetailsService);
        verify(authenticationEntryPoint, org.mockito.Mockito.times(5))
                .commence(any(), any(), any(BadCredentialsException.class));
    }

    @Test
    void shouldRejectMissingSoftDeletedLockedAndDisabledUsersEvenWithValidJwt() throws Exception {
        UUID missingId = UUID.randomUUID();
        String missingToken = jwtService.generateAccessToken(missingId, List.of(RoleName.USER));
        when(userDetailsService.loadActiveUserById(missingId))
                .thenThrow(new UsernameNotFoundException("User account could not be found"));

        MockHttpServletRequest missingReq = new MockHttpServletRequest();
        missingReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + missingToken);
        MockHttpServletResponse missingRes = new MockHttpServletResponse();
        filterWithoutEntryPoint.doFilter(missingReq, missingRes, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(missingRes.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
        assertThat(missingReq.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_CODE_ATTRIBUTE))
                .isEqualTo(JwtAuthenticationFilter.ERROR_CODE_INVALID_TOKEN);

        UUID lockedId = UUID.randomUUID();
        String lockedToken = jwtService.generateAccessToken(lockedId, List.of(RoleName.USER));
        when(userDetailsService.loadActiveUserById(lockedId))
                .thenThrow(new LockedException("User account is locked"));

        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("stale", null, List.of())
        );
        MockHttpServletRequest lockedReq = new MockHttpServletRequest();
        lockedReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + lockedToken);
        MockHttpServletResponse lockedRes = new MockHttpServletResponse();
        filterWithEntryPoint.doFilter(lockedReq, lockedRes, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(lockedReq.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_CODE_ATTRIBUTE))
                .isEqualTo(JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_LOCKED);
        assertThat(lockedReq.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_STATUS_ATTRIBUTE))
                .isEqualTo(HttpServletResponse.SC_FORBIDDEN);
        verify(authenticationEntryPoint).commence(eq(lockedReq), eq(lockedRes), any(LockedException.class));

        UUID disabledId = UUID.randomUUID();
        String disabledToken = jwtService.generateAccessToken(disabledId, List.of(RoleName.USER));
        when(userDetailsService.loadActiveUserById(disabledId))
                .thenThrow(new DisabledException("User account is disabled"));

        MockHttpServletRequest disabledReq = new MockHttpServletRequest();
        disabledReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + disabledToken);
        MockHttpServletResponse disabledRes = new MockHttpServletResponse();
        filterWithEntryPoint.doFilter(disabledReq, disabledRes, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(disabledReq.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_CODE_ATTRIBUTE))
                .isEqualTo(JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_DISABLED);
        assertThat(disabledReq.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_STATUS_ATTRIBUTE))
                .isEqualTo(HttpServletResponse.SC_FORBIDDEN);
        verify(authenticationEntryPoint).commence(eq(disabledReq), eq(disabledRes), any(DisabledException.class));

        verifyNoInteractions(filterChain);
    }

    @Test
    void shouldNotOverwriteExistingValidUnrelatedAuthentication() throws Exception {
        Authentication unrelatedAuth = UsernamePasswordAuthenticationToken.authenticated(
                "preauthenticated-principal",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        SecurityContextHolder.getContext().setAuthentication(unrelatedAuth);

        UUID userId = UUID.randomUUID();
        String token = jwtService.generateAccessToken(userId, List.of(RoleName.ADMIN));
        CooklyUserPrincipal dbPrincipal = CooklyUserPrincipal.from(
                buildUser(userId, "admin@cookly.vn", UserStatus.ACTIVE, RoleName.USER, RoleName.ADMIN)
        );
        when(userDetailsService.loadActiveUserById(userId)).thenReturn(dbPrincipal);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filterWithEntryPoint.doFilter(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(unrelatedAuth);
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void shouldRejectStaleAuthVersionTokenWith401AndClearSecurityContext() throws Exception {
        UUID userId = UUID.randomUUID();
        String staleToken = jwtService.generateAccessToken(userId, List.of(RoleName.USER), 0L);

        User updatedUser = buildUser(userId, "rotated@cookly.vn", UserStatus.ACTIVE, RoleName.USER);
        updatedUser.incrementAuthVersion();
        CooklyUserPrincipal dbPrincipal = CooklyUserPrincipal.from(updatedUser);
        when(userDetailsService.loadActiveUserById(userId)).thenReturn(dbPrincipal);

        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("stale", null, List.of())
        );

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + staleToken);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filterWithEntryPoint.doFilter(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_CODE_ATTRIBUTE))
                .isEqualTo(JwtAuthenticationFilter.ERROR_CODE_INVALID_TOKEN);
        assertThat(request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_STATUS_ATTRIBUTE))
                .isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
        verify(authenticationEntryPoint).commence(eq(request), eq(response), any(BadCredentialsException.class));
        verifyNoInteractions(filterChain);
    }

    private static JwtProperties createValidProperties() {
        byte[] keyBytes = new byte[32];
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

    private static User buildUser(UUID id, String email, UserStatus status, RoleName... roles) {
        User user = new User(email, null, "bcrypt-hash", "Cookly User");
        ReflectionTestUtils.setField(user, "id", id);
        user.setStatus(status);
        for (RoleName roleName : roles) {
            Role role = new Role(roleName, roleName.name());
            ReflectionTestUtils.setField(role, "id", UUID.randomUUID());
            user.assignRole(role);
        }
        return user;
    }
}
