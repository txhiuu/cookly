package com.cookly.common.util;

import org.hibernate.exception.ConstraintViolationException;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts PostgreSQL unique constraint names (SQLState 23505) without requiring a compile dependency on driver classes.
 */
public final class PostgresConstraintUtils {

    private static final String POSTGRES_UNIQUE_VIOLATION_SQLSTATE = "23505";
    private static final Pattern PG_UNIQUE_CONSTRAINT_PATTERN =
            Pattern.compile("unique constraint \"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    private PostgresConstraintUtils() {
    }

    public static Optional<String> findUniqueConstraintViolationName(Throwable throwable) {
        Throwable current = throwable;
        for (int depth = 0; current != null && depth < 20; depth++) {
            if (current instanceof ConstraintViolationException cve
                    && POSTGRES_UNIQUE_VIOLATION_SQLSTATE.equals(cve.getSQLState())) {
                String constraintName = cve.getConstraintName();
                if (constraintName != null && !constraintName.isBlank()) {
                    return Optional.of(constraintName.trim().toLowerCase(Locale.ROOT));
                }
            }
            if (current instanceof SQLException sqlEx
                    && POSTGRES_UNIQUE_VIOLATION_SQLSTATE.equals(sqlEx.getSQLState())
                    && sqlEx.getMessage() != null) {
                Matcher matcher = PG_UNIQUE_CONSTRAINT_PATTERN.matcher(sqlEx.getMessage());
                if (matcher.find()) {
                    return Optional.of(matcher.group(1).trim().toLowerCase(Locale.ROOT));
                }
            }
            current = current.getCause();
        }
        return Optional.empty();
    }
}
