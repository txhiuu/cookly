package com.cookly.config;

import com.cookly.auth.security.CooklyAccessDeniedHandler;
import com.cookly.auth.security.CooklyAuthenticationEntryPoint;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsUtils;

/**
 * Stateless Spring Security configuration (WP04-A3.2):
 * wires CookieCsrfValidationFilter (Double-Submit HttpOnly CSRF + Origin validation for Web cookie flows),
 * JwtAuthenticationFilter, JSON 401/403 handlers, and endpoint authorization rules.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CookieCsrfValidationFilter cookieCsrfValidationFilter,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            CooklyAuthenticationEntryPoint authenticationEntryPoint,
            CooklyAccessDeniedHandler accessDeniedHandler,
            @Value("${springdoc.swagger-ui.enabled:true}") boolean swaggerUiEnabled,
            @Value("${springdoc.api-docs.enabled:true}") boolean apiDocsEnabled
    ) throws Exception {
        return http
                // Spring's default session/CookieCsrfTokenRepository is replaced by stateless CookieCsrfValidationFilter.
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(CorsUtils::isPreFlightRequest).permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/health").permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll();
                    auth.requestMatchers(
                            HttpMethod.GET,
                            "/api/v1/categories",
                            "/api/v1/categories/{slug}",
                            "/api/v1/ingredients",
                            "/api/v1/recipes",
                            "/api/v1/recipes/{slugOrId}",
                            "/api/v1/recipes/{id}/cooking-mode",
                            "/api/v1/recipes/{recipeId}/reviews",
                            "/api/v1/recipes/{recipeId}/comments",
                            "/api/v1/community/posts",
                            "/api/v1/community/posts/{postId}",
                            "/api/v1/community/posts/{postId}/comments"
                    ).permitAll();
                    auth.requestMatchers(
                            HttpMethod.POST,
                            "/api/v1/recipes/search/smart-ingredients"
                    ).permitAll();
                    auth.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                    auth.requestMatchers("/actuator/**").hasRole("ADMIN");
                    if (swaggerUiEnabled) {
                        auth.requestMatchers("/swagger-ui.html", "/swagger-ui/**").permitAll();
                    }
                    if (apiDocsEnabled) {
                        auth.requestMatchers("/v3/api-docs", "/v3/api-docs/**").permitAll();
                    }
                    auth.requestMatchers(
                            HttpMethod.POST,
                            "/api/v1/auth/register",
                            "/api/v1/auth/login",
                            "/api/v1/auth/refresh",
                            "/api/v1/auth/email/verify",
                            "/api/v1/auth/email/resend",
                            "/api/v1/auth/password/forgot",
                            "/api/v1/auth/password/reset",
                            "/api/v1/auth/oauth/google"
                    ).permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated();
                    auth.requestMatchers(
                            HttpMethod.POST,
                            "/api/v1/auth/logout",
                            "/api/v1/auth/logout-all",
                            "/api/v1/auth/password/change"
                    ).authenticated();
                    auth.requestMatchers("/api/v1/media/**").authenticated();
                    auth.requestMatchers("/api/v1/admin/**").hasRole("ADMIN");
                    auth.anyRequest().authenticated();
                })
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(cookieCsrfValidationFilter, JwtAuthenticationFilter.class)
                .build();
    }
}
