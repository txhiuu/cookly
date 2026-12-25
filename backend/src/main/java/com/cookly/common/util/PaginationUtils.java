package com.cookly.common.util;

import com.cookly.common.exception.BadRequestException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Shared {@link Pageable} clamping and sort property allowlist validation.
 */
public final class PaginationUtils {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    private PaginationUtils() {
    }

    public static Pageable normalizePageable(
            Pageable pageable,
            Sort defaultSort,
            Set<String> allowedSortFields,
            String domainLabel
    ) {
        Objects.requireNonNull(defaultSort, "defaultSort must not be null");
        Objects.requireNonNull(allowedSortFields, "allowedSortFields must not be null");

        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, DEFAULT_PAGE_SIZE, defaultSort);
        }

        int page = Math.max(0, pageable.getPageNumber());
        int size = Math.min(Math.max(1, pageable.getPageSize()), MAX_PAGE_SIZE);
        Sort requestedSort = pageable.getSort();
        if (requestedSort.isUnsorted()) {
            return PageRequest.of(page, size, defaultSort);
        }

        for (Sort.Order order : requestedSort) {
            if (!allowedSortFields.contains(order.getProperty())) {
                throw new BadRequestException("Unsupported " + domainLabel + " sort field: " + order.getProperty());
            }
        }
        return PageRequest.of(page, size, requestedSort);
    }

    public static Pageable normalizeUnsortedPageable(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, DEFAULT_PAGE_SIZE);
        }
        int page = Math.max(0, pageable.getPageNumber());
        int size = Math.min(Math.max(1, pageable.getPageSize()), MAX_PAGE_SIZE);
        return PageRequest.of(page, size);
    }

    /**
     * Parses query sort parameters ({@code property} or {@code property,asc|desc}) against an allowlist.
     */
    public static Sort parseSort(
            String[] rawSortValues,
            Sort defaultSort,
            Set<String> allowedSortFields,
            String domainLabel
    ) {
        Objects.requireNonNull(defaultSort, "defaultSort must not be null");
        Objects.requireNonNull(allowedSortFields, "allowedSortFields must not be null");

        if (rawSortValues == null || rawSortValues.length == 0) {
            return defaultSort;
        }

        List<Sort.Order> orders = new ArrayList<>();
        for (String rawEntry : rawSortValues) {
            String trimmedEntry = NormalizationUtils.trimToNull(rawEntry);
            if (trimmedEntry == null) {
                continue;
            }
            String[] parts = trimmedEntry.split(",", -1);
            if (parts.length > 2) {
                throw new BadRequestException("Invalid " + domainLabel + " sort format: " + trimmedEntry);
            }
            String property = parts[0].trim();
            if (property.isEmpty() || !allowedSortFields.contains(property)) {
                throw new BadRequestException("Unsupported " + domainLabel + " sort field: " + property);
            }
            Sort.Direction direction = Sort.Direction.ASC;
            if (parts.length == 2 && !parts[1].trim().isEmpty()) {
                String dir = parts[1].trim().toLowerCase(Locale.ROOT);
                if ("asc".equals(dir)) {
                    direction = Sort.Direction.ASC;
                } else if ("desc".equals(dir)) {
                    direction = Sort.Direction.DESC;
                } else {
                    throw new BadRequestException("Unsupported " + domainLabel + " sort direction: " + parts[1].trim());
                }
            }
            orders.add(new Sort.Order(direction, property));
        }
        return orders.isEmpty() ? defaultSort : Sort.by(orders);
    }
}
