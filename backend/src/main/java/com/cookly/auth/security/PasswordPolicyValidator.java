package com.cookly.auth.security;

import com.cookly.common.exception.BadRequestException;

import java.util.function.Function;

/**
 * Enforces password complexity across user password flows and first-admin bootstrap.
 */
public final class PasswordPolicyValidator {

    public static final int MIN_LENGTH = 8;
    public static final int ADMIN_MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 100;
    public static final String ERROR_CODE_WEAK_PASSWORD = "WEAK_PASSWORD";

    private PasswordPolicyValidator() {
    }

    public static void validateOrThrow(String rawPassword) {
        validateComplexity(
                rawPassword,
                MIN_LENGTH,
                false,
                message -> new BadRequestException(ERROR_CODE_WEAK_PASSWORD, message)
        );
    }

    public static void validateAdminPasswordOrThrow(String rawPassword) {
        validateComplexity(
                rawPassword,
                ADMIN_MIN_LENGTH,
                true,
                IllegalStateException::new
        );
    }

    private static void validateComplexity(
            String rawPassword,
            int minLength,
            boolean requireSpecialChar,
            Function<String, RuntimeException> errorFactory
    ) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw errorFactory.apply("Password must not be blank");
        }
        int length = rawPassword.length();
        if (length < minLength || length > MAX_LENGTH) {
            throw errorFactory.apply(
                    "Password must be between " + minLength + " and " + MAX_LENGTH + " characters"
            );
        }

        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasSpecial = false;
        for (int i = 0; i < length; i++) {
            char ch = rawPassword.charAt(i);
            if (Character.isISOControl(ch)) {
                throw errorFactory.apply("Password contains invalid control characters");
            }
            if (Character.isUpperCase(ch)) {
                hasUpper = true;
            } else if (Character.isLowerCase(ch)) {
                hasLower = true;
            } else if (Character.isDigit(ch)) {
                hasDigit = true;
            } else if (!Character.isWhitespace(ch)) {
                hasSpecial = true;
            }
        }

        if (!hasUpper || !hasLower || !hasDigit || (requireSpecialChar && !hasSpecial)) {
            String requirement = requireSpecialChar
                    ? "Password must include at least one uppercase letter, one lowercase letter, one digit, and one special character"
                    : "Password must include at least one uppercase letter, one lowercase letter, and one digit";
            throw errorFactory.apply(requirement);
        }
    }
}
