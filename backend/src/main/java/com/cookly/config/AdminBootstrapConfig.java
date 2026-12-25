package com.cookly.config;

import com.cookly.auth.security.AdminBootstrapProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Registers externalized first-admin bootstrap configuration properties and fail-fast startup validation.
 */
@Configuration
@EnableConfigurationProperties(AdminBootstrapProperties.class)
public class AdminBootstrapConfig {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapConfig.class);

    @Bean
    public InitializingBean adminBootstrapPropertiesStartupValidator(
            AdminBootstrapProperties properties,
            Environment environment
    ) {
        return () -> {
            boolean allowTestCredentials = environment.acceptsProfiles(Profiles.of("test"));
            properties.validateConfiguration(allowTestCredentials);
            log.info(
                    "Admin bootstrap configuration validated (enabled={}, secretVerificationConfigured={})",
                    properties.isEnabled(),
                    properties.isSecretVerificationConfigured()
            );
        };
    }
}
