package com.cookly.category.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void initValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @Test
    void shouldRejectInvalidCreateCategoryFields() {
        CreateCategoryRequest invalid = new CreateCategoryRequest(
                "BAD CODE!",
                "   ",
                "Invalid_Slug",
                null,
                null,
                null,
                -1,
                true
        );

        Set<ConstraintViolation<CreateCategoryRequest>> violations = validator.validate(invalid);
        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .contains("code", "name", "slug", "sortOrder");
    }

    @Test
    void shouldAcceptValidCreateCategoryRequestWithOptionalSlugOmitted() {
        CreateCategoryRequest valid = new CreateCategoryRequest(
                "MON_NUOC",
                "Món Nước",
                null,
                "Phở, bún và các món nước truyền thống",
                "https://res.cloudinary.com/demo/mon-nuoc.jpg",
                "cookly/categories/mon-nuoc",
                1,
                true
        );

        Set<ConstraintViolation<CreateCategoryRequest>> violations = validator.validate(valid);
        assertThat(violations).isEmpty();
    }

    @Test
    void shouldRejectNullStatusInUpdateCategoryStatusRequest() {
        UpdateCategoryStatusRequest invalid = new UpdateCategoryStatusRequest(null);

        Set<ConstraintViolation<UpdateCategoryStatusRequest>> violations = validator.validate(invalid);
        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .contains("active");
    }

    @Test
    void shouldNeverExposeDeletedAtOrInternalPublicIdInSummaryResponse() {
        Set<String> responseFields = Arrays.stream(CategoryResponse.class.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(Collectors.toSet());
        Set<String> summaryFields = Arrays.stream(CategorySummaryResponse.class.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(Collectors.toSet());

        assertThat(responseFields).doesNotContain("deletedAt");
        assertThat(summaryFields).doesNotContain("deletedAt", "imagePublicId", "active", "createdAt", "updatedAt");
    }
}
