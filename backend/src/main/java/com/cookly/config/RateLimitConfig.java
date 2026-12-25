package com.cookly.config;

import com.cookly.auth.security.AdminBootstrapProperties;
import com.cookly.auth.security.CsrfProperties;
import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.RateLimitProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Registers externalized distributed rate-limit properties and fail-fast HMAC key validation.
 */
@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitConfig {

    private static final Logger log = LoggerFactory.getLogger(RateLimitConfig.class);

    @Bean
    public InitializingBean rateLimitPropertiesStartupValidator(
            RateLimitProperties rateLimitProperties,
            JwtProperties jwtProperties,
            CsrfProperties csrfProperties,
            AdminBootstrapProperties adminBootstrapProperties,
            Environment environment
    ) {
        return () -> {
            boolean allowTestSecret = environment.acceptsProfiles(Profiles.of("test"));
            rateLimitProperties.validateConfigurationAndDistinctness(
                    jwtProperties,
                    csrfProperties,
                    adminBootstrapProperties,
                    allowTestSecret
            );
            rateLimitProperties.validatePolicies();
            log.info(
                    "Rate limit configuration validated (enabled={}, hmacSecretConfigured={})",
                    rateLimitProperties.isEnabled(),
                    rateLimitProperties.isHmacSecretConfigured()
            );
        };
    }
}
