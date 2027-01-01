package com.cookly.planner.entity;

import com.cookly.common.exception.BadRequestException;

import java.util.Locale;

/**
 * Fixed daily meal slots enforced across V18 {@code meal_plan_entries} (OPD-06).
 */
public enum MealSlot {
    BREAKFAST,
    LUNCH,
    DINNER;

    public static MealSlot parseStrict(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new BadRequestException("INVALID_MEAL_SLOT", "mealSlot must not be blank (expected BREAKFAST, LUNCH, or DINNER)");
        }
        String normalized = rawValue.trim().toUpperCase(Locale.ROOT);
        for (MealSlot slot : values()) {
            if (slot.name().equals(normalized)) {
                return slot;
            }
        }
        throw new BadRequestException(
                "INVALID_MEAL_SLOT",
                "Unsupported mealSlot '" + rawValue.trim() + "'; expected one of BREAKFAST, LUNCH, DINNER"
        );
    }
}
