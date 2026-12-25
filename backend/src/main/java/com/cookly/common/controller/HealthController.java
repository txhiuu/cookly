package com.cookly.common.controller;

import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.HealthStatusResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Minimal REST health endpoint verifying application availability and PostgreSQL connectivity.
 */
@RestController
@RequestMapping("/api/v1/health")
@Tag(name = "System Health", description = "Public system and PostgreSQL health probes")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final DataSource dataSource;
    private final String applicationName;
    private final String activeProfile;

    public HealthController(
            DataSource dataSource,
            @Value("${spring.application.name:cookly-backend}") String applicationName,
            @Value("${spring.profiles.active:default}") String activeProfile
    ) {
        this.dataSource = dataSource;
        this.applicationName = applicationName;
        this.activeProfile = activeProfile;
    }

    @GetMapping
    @Operation(
            summary = "Check API & PostgreSQL health",
            description = "Public (GUEST) endpoint verifying backend availability and PostgreSQL connectivity. Does not require Bearer JWT authentication."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<HealthStatusResponse>> checkHealth() {
        boolean dbUp = isDatabaseReachable();
        String dbStatus = dbUp ? "UP" : "DOWN";
        String overallStatus = dbUp ? "UP" : "DEGRADED";

        HealthStatusResponse payload = new HealthStatusResponse(
                overallStatus,
                applicationName,
                dbStatus,
                activeProfile
        );

        if (!dbUp) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.ok("Backend is running, database is unreachable", payload));
        }

        return ResponseEntity.ok(ApiResponse.ok("Backend and PostgreSQL are healthy", payload));
    }

    private boolean isDatabaseReachable() {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT 1")) {
            return connection.isValid(2) && statement.execute();
        } catch (SQLException ex) {
            log.warn("PostgreSQL health probe failed: {}", ex.getMessage());
            return false;
        }
    }
}
