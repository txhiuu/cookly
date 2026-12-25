package com.cookly.common.util;

import java.util.Locale;

/**
 * Shared normalization helpers for user identifiers and text inputs.
 */
public final class NormalizationUtils {

    private NormalizationUtils() {
    }

    public static String normalizeEmail(String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
