package com.cookly.recipeimport.config;

import jakarta.annotation.PostConstruct;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Enables {@link RecipeImportProperties}, applies fail-closed configuration validation,
 * and configures global Apache POI {@link ZipSecureFile} OOXML inflation/entry guards.
 */
@Configuration
@EnableConfigurationProperties(RecipeImportProperties.class)
public class RecipeImportConfiguration {

    private final RecipeImportProperties properties;
    private final Environment environment;

    public RecipeImportConfiguration(RecipeImportProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @PostConstruct
    void initializeImportGuards() {
        boolean prodProfile = environment != null && environment.acceptsProfiles(Profiles.of("prod", "production"));
        properties.validateConfiguration(prodProfile);
        applyPoiZipSecureLimits(properties.getWorkbook());
    }

    public static void applyPoiZipSecureLimits(RecipeImportProperties.WorkbookProperties workbookProperties) {
        ZipSecureFile.setMinInflateRatio(workbookProperties.getPoiMinInflateRatio());
        ZipSecureFile.setMaxEntrySize(workbookProperties.getPoiMaxEntrySizeBytes());
        ZipSecureFile.setMaxFileCount(workbookProperties.getPoiMaxFileCount());
    }
}
