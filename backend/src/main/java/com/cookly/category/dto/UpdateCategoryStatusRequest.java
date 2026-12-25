package com.cookly.category.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Input DTO for toggling category active visibility.
 */
public record UpdateCategoryStatusRequest(
        @NotNull(message = "Active flag must not be null")
        Boolean active
) {
}
