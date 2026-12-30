package com.cookly.auth.security;

import com.cookly.config.CorsConfig;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityConfigAndCorsUnitTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SecurityErrorResponseWriter writer = new SecurityErrorResponseWriter(objectMapper);
    private final CooklyAuthenticationEntryPoint entryPoint = new CooklyAuthenticationEntryPoint(writer);
    private final CooklyAccessDeniedHandler accessDeniedHandler = new CooklyAccessDeniedHandler(writer);

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldRejectWildcardCorsOriginWhenCredentialsEnabledAndIncludeAuthHeaders() {
        CorsConfig corsConfig = new CorsConfig();

        assertThatThrownBy(() -> corsConfig.corsConfigurationSource("*"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("*");

        CorsConfigurationSource source = corsConfig.corsConfigurationSource("http://localhost:3000, https://cookly.vn");
        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/api/v1/auth/login");
        CorsConfiguration config = source.getCorsConfiguration(request);

        assertThat(config).isNotNull();
        assertThat(config.getAllowedOrigins()).containsExactly("http://localhost:3000", "https://cookly.vn");
        assertThat(config.getAllowCredentials()).isTrue();
        assertThat(config.getAllowedHeaders()).containsExactlyInAnyOrder(
                "Authorization",
                "Content-Type",
                "Accept",
                "If-Match",
                "X-Requested-With",
                "X-CSRF-TOKEN",
                "X-Client-Platform"
        );
        assertThat(config.getExposedHeaders()).containsExactly("Retry-After", "Content-Disposition", "ETag");
    }

    @Test
    void shouldPreserveJwtFilterFailureStatusAndErrorCodeInAuthenticationEntryPoint() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.setAttribute(JwtAuthenticationFilter.AUTH_FAILURE_STATUS_ATTRIBUTE, HttpServletResponse.SC_FORBIDDEN);
        request.setAttribute(JwtAuthenticationFilter.AUTH_FAILURE_CODE_ATTRIBUTE, JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_LOCKED);
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, null);

        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);
        assertThat(response.getHeader("WWW-Authenticate")).isNull();
        JsonNode json = objectMapper.readTree(response.getContentAsString());
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("status").asInt()).isEqualTo(403);
        assertThat(json.get("errorCode").asString()).isEqualTo("ACCOUNT_LOCKED");
        assertThat(json.get("path").asString()).isEqualTo("/api/v1/auth/me");
    }

    @Test
    void shouldReturnForbiddenJsonFromAccessDeniedHandlerWithoutTurningIntoUnauthorized() throws Exception {
        User user = new User("locked@cookly.vn", null, "hash", "Locked");
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        Role role = new Role(RoleName.USER, "USER");
        ReflectionTestUtils.setField(role, "id", UUID.randomUUID());
        user.assignRole(role);
        user.setStatus(UserStatus.LOCKED);

        CooklyUserPrincipal lockedPrincipal = CooklyUserPrincipal.from(user);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(lockedPrincipal, null, lockedPrincipal.getAuthorities())
        );

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/admin/probe");
        MockHttpServletResponse response = new MockHttpServletResponse();

        accessDeniedHandler.handle(request, response, new AccessDeniedException("Denied"));

        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);
        JsonNode json = objectMapper.readTree(response.getContentAsString());
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("status").asInt()).isEqualTo(403);
        assertThat(json.get("errorCode").asString()).isEqualTo("ACCOUNT_LOCKED");
    }
}
