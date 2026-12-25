package com.cookly.category.mapper;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CategorySummaryResponse;
import com.cookly.category.entity.Category;
import com.cookly.common.util.NormalizationUtils;
import org.springframework.stereotype.Component;

/**
 * Maps {@link Category} JPA entities to safe immutable DTOs without exposing {@code deletedAt}.
 */
@Component
public class CategoryMapper {

    public CategoryResponse toResponse(Category category) {
        return new CategoryResponse(
                category.getId(),
                category.getCode(),
                category.getName(),
                category.getSlug(),
                category.getDescription(),
                category.getImageUrl(),
                category.getImagePublicId(),
                category.getSortOrder(),
                category.isActive(),
                category.getCreatedAt(),
                category.getUpdatedAt()
        );
    }

    public CategorySummaryResponse toSummaryResponse(Category category) {
        return new CategorySummaryResponse(
                category.getId(),
                category.getCode(),
                category.getName(),
                category.getSlug(),
                category.getDescription(),
                NormalizationUtils.safeHttpUrlOrNull(category.getImageUrl()),
                category.getSortOrder()
        );
    }
}
