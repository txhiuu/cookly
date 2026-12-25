package com.cookly.recipe.dto;

import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class RecipeValidationTest {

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
    void shouldAcceptValidCreateRecipeRequest() {
        CreateRecipeRequest valid = new CreateRecipeRequest(
                "RCP_PHO_BO",
                "Phở Bò Hà Nội",
                "pho-bo-ha-noi",
                "Món phở truyền thống đậm đà hương vị",
                "Nước dùng ninh xương bò trong 8 tiếng cùng thảo mộc.",
                UUID.randomUUID(),
                RecipeDifficulty.MEDIUM,
                30,
                480,
                4,
                List.of(new RecipeIngredientRequest(
                        UUID.randomUUID(),
                        "Thịt bò",
                        "Phần thịt",
                        new BigDecimal("500.000"),
                        "g",
                        "Thái mỏng",
                        false,
                        0
                )),
                List.of(new CookingStepRequest(
                        1,
                        "Ninh nước dùng",
                        "Hầm xương bò với quế hồi và gừng nướng.",
                        3600,
                        "Vớt bọt thường xuyên để nước dùng trong."
                )),
                List.of(new RecipeImageRequest(
                        RecipeImageType.COVER,
                        null,
                        "cookly/recipes/pho-bo-cover",
                        "https://res.cloudinary.com/demo/pho-bo.jpg",
                        "Tô phở bò nóng hổi",
                        true,
                        0
                )),
                new RecipeNutritionRequest(
                        520,
                        new BigDecimal("32.50"),
                        new BigDecimal("58.00"),
                        new BigDecimal("14.20"),
                        new BigDecimal("2.50"),
                        new BigDecimal("4.10"),
                        new BigDecimal("890.00"),
                        "1 tô"
                ),
                List.of("Món Nước", "Bữa Sáng")
        );

        Set<ConstraintViolation<CreateRecipeRequest>> violations = validator.validate(valid);
        assertThat(violations).isEmpty();
    }

    @Test
    void shouldRejectInvalidFieldsAndNestedBoundsOnCreateRecipeRequest() {
        CreateRecipeRequest invalid = new CreateRecipeRequest(
                "BAD CODE!",
                "   ",
                "Invalid_Slug",
                null,
                null,
                null,
                null,
                -1,
                -5,
                0,
                List.of(new RecipeIngredientRequest(
                        null,
                        "Muối",
                        null,
                        new BigDecimal("0.000"),
                        null,
                        null,
                        false,
                        -1
                )),
                List.of(new CookingStepRequest(
                        0,
                        null,
                        "   ",
                        -10,
                        null
                )),
                List.of(new RecipeImageRequest(
                        null,
                        0,
                        " ",
                        "",
                        null,
                        true,
                        -1
                )),
                new RecipeNutritionRequest(
                        -10,
                        new BigDecimal("1.234"),
                        new BigDecimal("-0.50"),
                        null,
                        null,
                        null,
                        null,
                        null
                ),
                List.of("   ")
        );

        Set<ConstraintViolation<CreateRecipeRequest>> violations = validator.validate(invalid);
        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .contains(
                        "recipeCode",
                        "title",
                        "slug",
                        "categoryId",
                        "difficulty",
                        "prepTimeMinutes",
                        "cookTimeMinutes",
                        "servings",
                        "ingredients[0].quantity",
                        "ingredients[0].sortOrder",
                        "cookingSteps[0].stepNumber",
                        "cookingSteps[0].instruction",
                        "cookingSteps[0].durationSeconds",
                        "images[0].imageType",
                        "images[0].stepNumber",
                        "images[0].cloudinaryPublicId",
                        "images[0].imageUrl",
                        "images[0].sortOrder",
                        "nutrition.calories",
                        "nutrition.proteinG",
                        "nutrition.carbsG",
                        "tags[0].<list element>"
                );
    }

    @Test
    void shouldValidateRejectRecipeRequestAndSmartIngredientSearchRequest() {
        RejectRecipeRequest blankReason = new RejectRecipeRequest("   ");
        assertThat(validator.validate(blankReason))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("rejectionReason");

        SmartIngredientSearchRequest emptySmart = new SmartIngredientSearchRequest(List.of(), List.of(), false);
        assertThat(validator.validate(emptySmart)).isNotEmpty();

        SmartIngredientSearchRequest validSmart = new SmartIngredientSearchRequest(
                List.of(UUID.randomUUID()),
                List.of("Hành lá"),
                true
        );
        assertThat(validator.validate(validSmart)).isEmpty();
    }

    @Test
    void shouldPreventMassAssignmentAndSensitiveExposureInRecipeDtoContracts() {
        Set<String> createFields = recordComponentNames(CreateRecipeRequest.class);
        Set<String> updateFields = recordComponentNames(UpdateRecipeRequest.class);
        Set<String> summaryFields = recordComponentNames(RecipeSummaryResponse.class);
        Set<String> detailFields = recordComponentNames(RecipeDetailResponse.class);
        Set<String> cookingModeFields = recordComponentNames(CookingModeResponse.class);

        assertThat(createFields).doesNotContain(
                "id", "authorId", "status", "sourceType", "reviewedBy", "reviewedAt",
                "rejectionReason", "publishedAt", "deletedAt", "createdAt", "updatedAt"
        );
        assertThat(updateFields).doesNotContain(
                "id", "recipeCode", "authorId", "status", "sourceType", "reviewedBy", "reviewedAt",
                "rejectionReason", "publishedAt", "deletedAt", "createdAt", "updatedAt"
        );
        assertThat(summaryFields).doesNotContain("deletedAt", "reviewedBy", "reviewedAt", "rejectionReason");
        assertThat(detailFields).doesNotContain("deletedAt");
        assertThat(cookingModeFields).doesNotContain("deletedAt", "reviewedBy", "reviewedAt", "rejectionReason");
    }

    private static Set<String> recordComponentNames(Class<?> recordClass) {
        return Arrays.stream(recordClass.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(Collectors.toSet());
    }
}
