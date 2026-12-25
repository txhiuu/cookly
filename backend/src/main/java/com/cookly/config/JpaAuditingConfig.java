package com.cookly.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Enables JPA auditing separately from the main application class so WebMvc slice tests remain isolated.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {
}
