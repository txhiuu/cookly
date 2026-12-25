package com.cookly.common.dto;

/**
 * Public health probe payload for Backend and PostgreSQL readiness.
 */
public record HealthStatusResponse(
        String status,
        String service,
        String database,
        String activeProfile
) {
}
