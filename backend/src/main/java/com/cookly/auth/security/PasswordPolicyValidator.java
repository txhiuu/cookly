package com.cookly.auth.security;

import com.cookly.common.exception.BadRequestException;

/**
 * Enforces minimum password complexity across password reset and password change flows.
 */
public final class PasswordPolicyValidator {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 100;
    public static final String ERROR_CODE_WEAK_PASSWORD = "WEAK_PASSWORD";

    private PasswordPolicyValidator() {
    }

    public static void validateOrThrow(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BadRequestException(ERROR_CODE_WEAK_PASSWORD, "Password must not be blank");
        }
        int length = rawPassword.length();
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            throw new BadRequestException(
                    ERROR_CODE_WEAK_PASSWORD,
                    "Password must be between 8 and 100 characters"
            );
        }

        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        for (int i = 0; i < length; i++) {
            char ch = rawPassword.charAt(i);
            if (Character.isISOControl(ch)) {
                throw new BadRequestException(
                        ERROR_CODE_WEAK_PASSWORD,
                        "Password contains invalid control characters"
                );
            }
            if (Character.isUpperCase(ch)) {
                hasUpper = true;
            } else if (Character.isLowerCase(ch)) {
                hasLower = true;
            } else if (Character.isDigit(ch)) {
                hasDigit = true;
            }
        }

        if (!hasUpper || !hasLower || !hasDigit) {
            throw new BadRequestException(
                    ERROR_CODE_WEAK_PASSWORD,
                    "Password must include at least one uppercase letter, one lowercase letter, and one digit"
            );
        }
    }
}
