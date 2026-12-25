package com.cookly.config;

import com.cookly.auth.security.IpCidrRange;
import com.cookly.auth.security.TrustedProxyProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Registers trusted reverse-proxy configuration properties and validates configured CIDRs fail-fast.
 */
@Configuration
@EnableConfigurationProperties(TrustedProxyProperties.class)
public class TrustedProxyConfig {

    private static final Logger log = LoggerFactory.getLogger(TrustedProxyConfig.class);

    @Bean
    public InitializingBean trustedProxyPropertiesStartupValidator(TrustedProxyProperties properties) {
        return () -> {
            List<IpCidrRange> parsedCidrs = properties.parseAndValidateCidrs();
            log.info(
                    "Trusted proxy configuration validated (trustedCidrCount={}, maxHeaderLength={}, maxHops={})",
                    parsedCidrs.size(),
                    properties.getMaxHeaderLength(),
                    properties.getMaxHops()
            );
        };
    }
}
