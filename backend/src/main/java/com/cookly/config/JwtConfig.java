package com.cookly.config;

import com.cookly.auth.security.AuthCookieProperties;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfProperties;
import com.cookly.auth.security.JwtAuthenticationFilter;
import com.cookly.auth.security.JwtProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.time.Clock;

/**
 * Registers JWT and cookie configuration properties, UTC clock bean, fail-fast startup validation,
 * and disables automatic servlet-level registration for security filters wired explicitly in SecurityFilterChain.
 */
@Configuration
@EnableConfigurationProperties({JwtProperties.class, AuthCookieProperties.class, CsrfProperties.class})
public class JwtConfig {

    private static final Logger log = LoggerFactory.getLogger(JwtConfig.class);

    @Bean
    public Clock jwtClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnBean(JwtAuthenticationFilter.class)
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthenticationFilterRegistration(
            JwtAuthenticationFilter jwtAuthenticationFilter
    ) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration =
                new FilterRegistrationBean<>(jwtAuthenticationFilter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    @ConditionalOnBean(CookieCsrfValidationFilter.class)
    public FilterRegistrationBean<CookieCsrfValidationFilter> cookieCsrfValidationFilterRegistration(
            CookieCsrfValidationFilter cookieCsrfValidationFilter
    ) {
        FilterRegistrationBean<CookieCsrfValidationFilter> registration =
                new FilterRegistrationBean<>(cookieCsrfValidationFilter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public InitializingBean jwtPropertiesStartupValidator(
            JwtProperties jwtProperties,
            Environment environment
    ) {
        return () -> {
            boolean allowTestSecret = environment.acceptsProfiles(Profiles.of("test"));
            jwtProperties.validateAndDecodeSecret(allowTestSecret);
            log.info(
                    "JWT configuration validated (issuer={}, audience={}, accessExpirationSeconds={}, refreshExpirationSeconds={})",
                    jwtProperties.getIssuer(),
                    jwtProperties.getAudience(),
                    jwtProperties.getAccessExpirationSeconds(),
                    jwtProperties.getRefreshExpirationSeconds()
            );
        };
    }

    @Bean
    public InitializingBean authCookiePropertiesStartupValidator(
            AuthCookieProperties authCookieProperties,
            Environment environment
    ) {
        return () -> {
            boolean prodProfile = environment.acceptsProfiles(Profiles.of("prod", "production"));
            authCookieProperties.validate(prodProfile);
            log.info(
                    "Cookie configuration validated (refreshSecure={}, refreshSameSite={}, sessionCookie={}, sessionSecure={}, csrfCookie={}, csrfSecure={}, csrfSameSite={})",
                    authCookieProperties.getRefresh().isSecure(),
                    authCookieProperties.getRefresh().getSameSite(),
                    authCookieProperties.getSession().getName(),
                    authCookieProperties.getSession().isSecure(),
                    authCookieProperties.getCsrf().getName(),
                    authCookieProperties.getCsrf().isSecure(),
                    authCookieProperties.getCsrf().getSameSite()
            );
        };
    }

    @Bean
    public InitializingBean csrfPropertiesStartupValidator(
            CsrfProperties csrfProperties,
            JwtProperties jwtProperties,
            Environment environment
    ) {
        return () -> {
            boolean allowTestSecret = environment.acceptsProfiles(Profiles.of("test"));
            csrfProperties.validateDistinctFromJwtSecret(jwtProperties, allowTestSecret);
            log.info(
                    "CSRF HMAC configuration validated (clockSkewSeconds={}, csrfTtlSeconds={})",
                    csrfProperties.getClockSkewSeconds(),
                    csrfProperties.getClockSkewSeconds() >= 0 ? "configured" : "invalid"
            );
        };
    }
}
