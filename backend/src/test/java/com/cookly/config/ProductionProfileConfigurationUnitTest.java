package com.cookly.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies Spring Boot profile configuration invariants for base/dev, test, and prod/production profiles
 * defined in {@code application.yml} and {@code application-test.yml}.
 */
class ProductionProfileConfigurationUnitTest {

    private final YamlPropertySourceLoader yamlLoader = new YamlPropertySourceLoader();

    @Test
    void baseConfigurationShouldDefaultToDevAndKeepOfflineDevFallback() throws Exception {
        List<PropertySource<?>> docs = yamlLoader.load("application", new ClassPathResource("application.yml"));
        assertThat(docs).hasSize(2);

        PropertySource<?> base = docs.get(0);
        ConfigurableEnvironment env = new StandardEnvironment();
        env.getPropertySources().addLast(base);

        assertThat(env.resolveRequiredPlaceholders("${spring.profiles.active}"))
                .isEqualTo("dev");
        assertThat(env.resolveRequiredPlaceholders("${spring.datasource.url}"))
                .isEqualTo("jdbc:postgresql://localhost:5433/cookly_db");
        assertThat(env.resolveRequiredPlaceholders("${spring.datasource.username}"))
                .isEqualTo("cookly");
        assertThat(env.resolveRequiredPlaceholders("${spring.jpa.open-in-view}"))
                .isEqualTo("false");
        assertThat(env.resolveRequiredPlaceholders("${spring.jpa.hibernate.ddl-auto}"))
                .isEqualTo("validate");
        assertThat(env.resolveRequiredPlaceholders("${server.forward-headers-strategy}"))
                .isEqualTo("none");
        assertThat(env.resolveRequiredPlaceholders("${app.media.cleanup.enabled}"))
                .isEqualTo("true");
    }

    @Test
    void productionProfileOverlayShouldRejectLocalhostDbFallbackAndDisableSwaggerAndCorsDefaults() throws Exception {
        List<PropertySource<?>> docs = yamlLoader.load("application", new ClassPathResource("application.yml"));
        assertThat(docs).hasSize(2);

        PropertySource<?> base = docs.get(0);
        PropertySource<?> prodOverlay = docs.get(1);

        String onProfile = String.valueOf(prodOverlay.getProperty("spring.config.activate.on-profile"));
        Profiles prodMatcher = Profiles.of(onProfile.replace(" ", "").split("\\|"));
        assertThat(prodMatcher.matches(p -> "prod".equals(p))).isTrue();
        assertThat(prodMatcher.matches(p -> "production".equals(p))).isTrue();
        assertThat(prodMatcher.matches(p -> "dev".equals(p))).isFalse();
        assertThat(prodMatcher.matches(p -> "test".equals(p))).isFalse();

        ConfigurableEnvironment prodEnvWithoutDb = new StandardEnvironment();
        prodEnvWithoutDb.setActiveProfiles("prod");
        prodEnvWithoutDb.getPropertySources().addLast(prodOverlay);
        prodEnvWithoutDb.getPropertySources().addLast(base);

        // Production must NOT fall back to localhost:5433/cookly_db or cookly username/blank password.
        assertThatThrownBy(() -> prodEnvWithoutDb.resolveRequiredPlaceholders("${spring.datasource.url}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DB_HOST");
        assertThatThrownBy(() -> prodEnvWithoutDb.resolveRequiredPlaceholders("${spring.datasource.username}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DB_USERNAME");
        assertThatThrownBy(() -> prodEnvWithoutDb.resolveRequiredPlaceholders("${spring.datasource.password}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DB_PASSWORD");

        // Swagger/OpenAPI and CORS localhost default must fail closed on production.
        assertThat(prodEnvWithoutDb.resolveRequiredPlaceholders("${springdoc.api-docs.enabled}"))
                .isEqualTo("false");
        assertThat(prodEnvWithoutDb.resolveRequiredPlaceholders("${springdoc.swagger-ui.enabled}"))
                .isEqualTo("false");
        assertThat(prodEnvWithoutDb.resolveRequiredPlaceholders("${app.cors.allowed-origins}"))
                .isEmpty();
    }

    @Test
    void testProfileConfigurationShouldTargetCooklyTestAndDisableBackgroundSchedulersByDefault() throws Exception {
        List<PropertySource<?>> baseDocs = yamlLoader.load("application", new ClassPathResource("application.yml"));
        List<PropertySource<?>> testDocs = yamlLoader.load("application-test", new ClassPathResource("application-test.yml"));
        assertThat(testDocs).hasSize(1);

        ConfigurableEnvironment testEnv = new StandardEnvironment();
        testEnv.setActiveProfiles("test");
        testEnv.getPropertySources().addLast(testDocs.get(0));
        testEnv.getPropertySources().addLast(baseDocs.get(0));

        assertThat(testEnv.resolveRequiredPlaceholders("${spring.datasource.url}"))
                .isEqualTo("jdbc:postgresql://localhost:5433/cookly_test");
        assertThat(testEnv.resolveRequiredPlaceholders("${spring.jpa.hibernate.ddl-auto}"))
                .isEqualTo("validate");
        assertThat(testEnv.resolveRequiredPlaceholders("${app.security.rate-limit.cleanup.enabled}"))
                .isEqualTo("false");
        assertThat(testEnv.resolveRequiredPlaceholders("${app.media.cleanup.enabled}"))
                .isEqualTo("false");
        assertThat(testEnv.resolveRequiredPlaceholders("${app.media.cleanup.trigger-after-commit}"))
                .isEqualTo("false");
    }
}
