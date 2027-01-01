package com.cookly.planner.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * Shared boundary validation, ISO week date bounds, SHA-256 canonical hashing, and
 * PostgreSQL transaction-scoped advisory locks for {@code com.cookly.planner}.
 */
@Component
public class PlannerValidationSupport {

    public static final int MAX_DATE_RANGE_DAYS = 31;

    private final UserRepository userRepository;
    private final EntityManager entityManager;

    public PlannerValidationSupport(UserRepository userRepository, EntityManager entityManager) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
    }

    public User requireActiveUser(UUID userId) {
        if (userId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        User user = userRepository.findByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new ResourceNotFoundException("USER_NOT_FOUND", "User not found"));
        if (!user.isActive()) {
            throw new ForbiddenException("Account is not active");
        }
        return user;
    }

    public void requireOwner(UUID ownerUserId, UUID callerUserId, String resourceLabel) {
        if (!Objects.equals(ownerUserId, callerUserId)) {
            throw new ForbiddenException("You do not have permission to access this " + resourceLabel);
        }
    }

    public DateRange resolveIsoWeekOrValidateRange(LocalDate fromDate, LocalDate toDate, Clock clock) {
        if (fromDate == null && toDate == null) {
            LocalDate today = LocalDate.now(clock);
            LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            return new DateRange(monday, monday.plusDays(6));
        }
        return validateRequiredDateRange(fromDate, toDate);
    }

    public DateRange validateRequiredDateRange(LocalDate fromDate, LocalDate toDate) {
        if (fromDate == null || toDate == null) {
            throw new BadRequestException("INVALID_DATE_RANGE", "Both fromDate and toDate are required");
        }
        if (fromDate.isAfter(toDate)) {
            throw new BadRequestException("INVALID_DATE_RANGE", "fromDate must not be after toDate");
        }
        long inclusiveDays = ChronoUnit.DAYS.between(fromDate, toDate) + 1L;
        if (inclusiveDays > MAX_DATE_RANGE_DAYS) {
            throw new BadRequestException(
                    "MEAL_PLAN_TOO_LONG",
                    "Date range must not exceed " + MAX_DATE_RANGE_DAYS + " days"
            );
        }
        return new DateRange(fromDate, toDate);
    }

    public String sanitizeRequiredPlainText(String rawValue, String fieldName, int maxLength) {
        String collapsed = sanitizeOptionalPlainText(rawValue, fieldName, maxLength);
        if (collapsed == null) {
            throw new BadRequestException("VALIDATION_ERROR", fieldName + " must not be blank");
        }
        return collapsed;
    }

    public String sanitizeOptionalPlainText(String rawValue, String fieldName, int maxLength) {
        String collapsed = NormalizationUtils.collapseWhitespace(rawValue);
        if (collapsed == null) {
            return null;
        }
        NormalizationUtils.rejectHtmlMarkup(collapsed, fieldName);
        if (collapsed.length() > maxLength) {
            throw new BadRequestException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return collapsed;
    }

    public void acquireDefaultPlanLock(UUID userId) {
        acquireAdvisoryLock("cookly:meal-plan-default:" + userId);
    }

    public void acquireShoppingIdempotencyLock(UUID userId, String idempotencyKey) {
        acquireAdvisoryLock("cookly:shopping-idem:" + userId + ":" + idempotencyKey);
    }

    public String sha256Hex(String canonicalInput) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonicalInput.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private void acquireAdvisoryLock(String namespacedKey) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(namespacedKey.getBytes(StandardCharsets.UTF_8));
            long lockKey = ByteBuffer.wrap(hash).getLong();
            entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(:lockKey)")
                    .setParameter("lockKey", lockKey)
                    .getSingleResult();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    public record DateRange(LocalDate fromDate, LocalDate toDate) {
    }
}
