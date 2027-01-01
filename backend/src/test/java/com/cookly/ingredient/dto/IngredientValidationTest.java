package com.cookly.ingredient.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IngredientValidationTest {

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
    void shouldRejectInvalidCreateIngredientFields() {
        CreateIngredientRequest invalid = new CreateIngredientRequest(
                "BAD CODE",
                " ",
                "INVALID GROUP!",
                "",
                List.of(" "),
                null,
                null,
                true
        );

        Set<ConstraintViolation<CreateIngredientRequest>> violations = validator.validate(invalid);
        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .contains("code", "name", "ingredientGroup", "defaultUnit");
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().startsWith("allowedUnits"));
    }

    @Test
    void shouldAcceptValidCreateIngredientWithVietnameseUnits() {
        CreateIngredientRequest valid = new CreateIngredientRequest(
                "ING_THIT_BO",
                "Thịt bò thăn",
                "MEAT_SEAFOOD",
                "g",
                List.of("g", "kg"),
                "https://res.cloudinary.com/demo/beef.jpg",
                "cookly/ingredients/beef",
                true
        );

        assertThat(validator.validate(valid)).isEmpty();
    }

    @Test
    void shouldCreateImmutableAllowedUnitsCopiesAndHideDeletedAtInDtos() {
        List<String> mutable = new ArrayList<>(List.of("g", "kg"));
        IngredientResponse response = new IngredientResponse(
                UUID.randomUUID(),
                "ING_GAO",
                "Gạo tẻ",
                "gao te",
                "GRAIN",
                "g",
                mutable,
                null,
                null,
                true,
                Instant.now(),
                Instant.now()
        );
        mutable.add("cup");

        assertThat(response.allowedUnits()).containsExactly("g", "kg");
        assertThatThrownBy(() -> response.allowedUnits().add("oz"))
                .isInstanceOf(UnsupportedOperationException.class);

        Set<String> responseFields = Arrays.stream(IngredientResponse.class.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(Collectors.toSet());
        Set<String> summaryFields = Arrays.stream(IngredientSummaryResponse.class.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(Collectors.toSet());

        assertThat(responseFields).doesNotContain("deletedAt");
        assertThat(responseFields).contains("aliases");
        assertThat(summaryFields).doesNotContain("deletedAt", "imagePublicId", "active", "normalizedName");
        assertThat(summaryFields).contains("aliases");
    }

    @Test
    void shouldValidateAliasSizeAndItemLengthConstraints() {
        List<String> thirtyOneAliases = java.util.stream.IntStream.rangeClosed(1, 31)
                .mapToObj(i -> "Alias " + i)
                .toList();
        CreateIngredientRequest invalid = new CreateIngredientRequest(
                "ING_DUA",
                "Dứa",
                "FRUIT",
                "quả",
                List.of("quả"),
                null,
                null,
                true,
                thirtyOneAliases
        );
        assertThat(validator.validate(invalid))
                .anyMatch(v -> v.getPropertyPath().toString().equals("aliases"));

        CreateIngredientRequest shortAlias = new CreateIngredientRequest(
                "ING_DUA",
                "Dứa",
                "FRUIT",
                "quả",
                List.of("quả"),
                null,
                null,
                true,
                List.of("a")
        );
        assertThat(validator.validate(shortAlias))
                .anyMatch(v -> v.getPropertyPath().toString().startsWith("aliases"));
    }
}
