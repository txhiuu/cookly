package com.cookly.config;

import com.cookly.auth.security.GoogleOAuthProperties;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.googleapis.auth.oauth2.GooglePublicKeysManager;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.time.Clock;
import java.util.List;

/**
 * Registers externalized Google OAuth configuration and official {@link GoogleIdTokenVerifier}
 * backed by Google's public certs manager and Gson JSON parsing.
 */
@Configuration
@EnableConfigurationProperties(GoogleOAuthProperties.class)
public class GoogleOAuthConfig {

    private static final Logger log = LoggerFactory.getLogger(GoogleOAuthConfig.class);

    @Bean
    public GooglePublicKeysManager googlePublicKeysManager(Clock clock) {
        HttpTransport transport = new NetHttpTransport();
        JsonFactory jsonFactory = GsonFactory.getDefaultInstance();
        return new GooglePublicKeysManager.Builder(transport, jsonFactory)
                .setClock(clock::millis)
                .build();
    }

    @Bean
    public GoogleIdTokenVerifier googleIdTokenVerifier(
            GooglePublicKeysManager googlePublicKeysManager,
            GoogleOAuthProperties properties,
            Clock clock
    ) {
        List<String> clientIds = properties.getNormalizedClientIds();
        return new GoogleIdTokenVerifier.Builder(googlePublicKeysManager)
                .setIssuers(properties.getNormalizedAllowedIssuers())
                .setAudience(clientIds)
                .setAcceptableTimeSkewSeconds(properties.getClockSkewSeconds())
                .setClock(clock::millis)
                .build();
    }

    @Bean
    public InitializingBean googleOAuthStartupValidator(
            GoogleOAuthProperties properties,
            Environment environment
    ) {
        return () -> {
            boolean allowTestClientIds = environment.acceptsProfiles(Profiles.of("test"));
            properties.validateConfiguration(allowTestClientIds);
            log.info(
                    "Google OAuth configuration validated (enabled={}, clientIdsCount={}, clockSkewSeconds={})",
                    properties.isEnabled(),
                    properties.getNormalizedClientIds().size(),
                    properties.getClockSkewSeconds()
            );
        };
    }
}
