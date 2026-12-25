package com.cookly.common.util;

import com.cookly.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaginationUtilsTest {

    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("sortOrder"), Sort.Order.asc("name"));
    private static final Set<String> ALLOWED = Set.of("sortOrder", "name", "code");

    @Test
    void shouldParseSingleAndMultiSortParametersAndFallbackToDefault() {
        assertThat(PaginationUtils.parseSort(null, DEFAULT_SORT, ALLOWED, "category"))
                .isEqualTo(DEFAULT_SORT);
        assertThat(PaginationUtils.parseSort(new String[]{"  "}, DEFAULT_SORT, ALLOWED, "category"))
                .isEqualTo(DEFAULT_SORT);

        Sort single = PaginationUtils.parseSort(new String[]{"name,desc"}, DEFAULT_SORT, ALLOWED, "category");
        assertThat(single.getOrderFor("name")).isEqualTo(Sort.Order.desc("name"));

        Sort multi = PaginationUtils.parseSort(
                new String[]{"sortOrder,asc", "name"},
                DEFAULT_SORT,
                ALLOWED,
                "category"
        );
        assertThat(multi).containsExactly(Sort.Order.asc("sortOrder"), Sort.Order.asc("name"));
    }

    @Test
    void shouldRejectDisallowedSortFieldsAndInvalidDirections() {
        assertThatThrownBy(() -> PaginationUtils.parseSort(
                new String[]{"deletedAt,asc"}, DEFAULT_SORT, ALLOWED, "category"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("deletedAt");

        assertThatThrownBy(() -> PaginationUtils.parseSort(
                new String[]{"name,sideways"}, DEFAULT_SORT, ALLOWED, "category"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("direction");

        assertThatThrownBy(() -> PaginationUtils.parseSort(
                new String[]{"name,asc,extra"}, DEFAULT_SORT, ALLOWED, "category"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldClampOutOfRangePageableAndValidateSafeUrls() {
        Pageable clamped = PaginationUtils.normalizePageable(
                PageRequest.of(0, 500),
                DEFAULT_SORT,
                ALLOWED,
                "category"
        );
        assertThat(clamped.getPageNumber()).isZero();
        assertThat(clamped.getPageSize()).isEqualTo(PaginationUtils.MAX_PAGE_SIZE);

        assertThat(NormalizationUtils.safeHttpUrlOrNull("https://res.cloudinary.com/demo/a.jpg"))
                .isEqualTo("https://res.cloudinary.com/demo/a.jpg");
        assertThat(NormalizationUtils.safeHttpUrlOrNull("javascript:alert(1)")).isNull();
    }
}
