package com.cookly.recipe.entity;

import com.cookly.category.entity.Category;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.user.entity.User;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecipeEntityUnitTest {

    @Test
    void shouldExposeV7EnumsIncludingArchivedStatus() {
        assertThat(RecipeStatus.values()).containsExactly(
                RecipeStatus.DRAFT,
                RecipeStatus.PENDING_REVIEW,
                RecipeStatus.PUBLISHED,
                RecipeStatus.REJECTED,
                RecipeStatus.ARCHIVED
        );
        assertThat(RecipeDifficulty.values()).containsExactly(
                RecipeDifficulty.EASY,
                RecipeDifficulty.MEDIUM,
                RecipeDifficulty.HARD
        );
        assertThat(RecipeSourceType.values()).containsExactly(
                RecipeSourceType.MANUAL,
                RecipeSourceType.IMPORT,
                RecipeSourceType.USER_SUBMISSION
        );
        assertThat(RecipeImageType.values()).containsExactly(
                RecipeImageType.COVER,
                RecipeImageType.GALLERY,
                RecipeImageType.STEP
        );
    }

    @Test
    void shouldInitializeDefaultsAndSupportIdempotentSoftDelete() {
        Recipe recipe = createRecipe("REC-100", "Phở Bò", "pho-bo");

        assertThat(recipe.getStatus()).isEqualTo(RecipeStatus.DRAFT);
        assertThat(recipe.getSourceType()).isEqualTo(RecipeSourceType.MANUAL);
        assertThat(recipe.isDeleted()).isFalse();
        assertThat(recipe.isPublished()).isFalse();

        recipe.setStatus(RecipeStatus.PUBLISHED);
        assertThat(recipe.isPublished()).isTrue();

        Instant firstDelete = Instant.parse("2026-01-01T10:00:00Z");
        Instant secondDelete = Instant.parse("2026-01-02T10:00:00Z");
        recipe.softDelete(firstDelete);
        recipe.softDelete(secondDelete);

        assertThat(recipe.isDeleted()).isTrue();
        assertThat(recipe.getDeletedAt()).isEqualTo(firstDelete);
        assertThat(recipe.isPublished()).isFalse();
    }

    @Test
    void shouldMaintainBidirectionalAssociationsAcrossChildren() {
        Recipe recipe = createRecipe("REC-200", "Bún Chả", "bun-cha");
        Ingredient catalogItem = new Ingredient(
                "THIT_BA_CHI", "Thịt ba chỉ", "thit ba chi", "MEAT", "g",
                List.of("g", "kg"), null, null, true
        );

        RecipeIngredient ri = new RecipeIngredient(
                null, catalogItem, "Thịt ba chỉ", "Thịt nướng",
                new BigDecimal("500.000"), "g", "Thái lát vừa", false, 0
        );
        CookingStep step = new CookingStep(
                null, 1, "Ướp thịt", "Trộn gia vị và ướp trong 30 phút", 1800, "Ướp lâu hơn sẽ đậm vị"
        );
        RecipeImage stepImage = new RecipeImage(
                null, RecipeImageType.STEP, step, "cookly/recipes/step-1",
                "https://cdn.example.com/step-1.jpg", "Bước 1", false, 1
        );

        recipe.addIngredient(ri);
        recipe.addCookingStep(step);
        recipe.addImage(stepImage);

        assertThat(ri.getRecipe()).isSameAs(recipe);
        assertThat(step.getRecipe()).isSameAs(recipe);
        assertThat(stepImage.getRecipe()).isSameAs(recipe);
        assertThat(recipe.getRecipeIngredients()).containsExactly(ri);
        assertThat(recipe.getCookingSteps()).containsExactly(step);
        assertThat(recipe.getRecipeImages()).containsExactly(stepImage);

        recipe.removeIngredient(ri);
        recipe.removeImage(stepImage);
        recipe.removeCookingStep(step);

        assertThat(ri.getRecipe()).isNull();
        assertThat(stepImage.getRecipe()).isNull();
        assertThat(step.getRecipe()).isNull();
        assertThat(recipe.getRecipeIngredients()).isEmpty();
        assertThat(recipe.getCookingSteps()).isEmpty();
        assertThat(recipe.getRecipeImages()).isEmpty();
    }

    @Test
    void shouldBindUnidirectionalRecipeNutritionWithNewStateAndRejectNullRecipe() {
        Recipe recipe = createRecipe("REC-NUT", "Bún Bò Huế", "bun-bo-hue");
        RecipeNutrition nutrition = new RecipeNutrition(
                recipe, 540, new BigDecimal("28.50"), new BigDecimal("42.00"),
                new BigDecimal("24.00"), new BigDecimal("3.20"), new BigDecimal("9.10"),
                new BigDecimal("820.00"), "1 phần"
        );

        assertThat(nutrition.getRecipe()).isSameAs(recipe);
        assertThat(nutrition.getId()).isEqualTo(recipe.getId());
        assertThat(nutrition.isNew()).isTrue();
        assertThatThrownBy(() -> new RecipeNutrition(null, 100, null, null, null, null, null, null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> nutrition.setRecipe(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldRejectInvalidStepImageAssociationInAggregateHelper() {
        Recipe recipeA = createRecipe("REC-A", "Món A", "mon-a");
        Recipe recipeB = createRecipe("REC-B", "Món B", "mon-b");
        CookingStep stepOfA = new CookingStep(recipeA, 1, "Bước 1", "Làm nóng chảo", null, null);
        CookingStep stepOfB = new CookingStep(recipeB, 1, "Bước 1", "Luộc mì", null, null);
        recipeA.addCookingStep(stepOfA);
        recipeB.addCookingStep(stepOfB);

        RecipeImage missingStep = new RecipeImage(
                null, RecipeImageType.STEP, null, "id-1", "https://cdn.example.com/1.jpg", null, false, 0
        );
        RecipeImage foreignStep = new RecipeImage(
                null, RecipeImageType.STEP, stepOfB, "id-2", "https://cdn.example.com/2.jpg", null, false, 1
        );
        RecipeImage coverWithStep = new RecipeImage(
                null, RecipeImageType.COVER, stepOfA, "id-3", "https://cdn.example.com/3.jpg", null, true, 0
        );

        assertThatThrownBy(() -> recipeA.addImage(missingStep))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("STEP");
        assertThatThrownBy(() -> recipeA.addImage(foreignStep))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("same recipe");
        assertThatThrownBy(() -> recipeA.addImage(coverWithStep))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("COVER or GALLERY");
    }

    @Test
    void shouldEnforceQuantitativeDomainBounds() {
        Recipe recipe = createRecipe("REC-300", "Canh Chua", "canh-chua");

        assertThatThrownBy(() -> recipe.setPrepTimeMinutes(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> recipe.setCookTimeMinutes(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> recipe.setServings(0)).isInstanceOf(IllegalArgumentException.class);

        RecipeIngredient ri = new RecipeIngredient(
                recipe, null, "Hành lá", null, null, null, "Vừa đủ", true, 0
        );
        assertThat(ri.getQuantity()).isNull();
        assertThatThrownBy(() -> ri.setQuantity(BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ri.setQuantity(new BigDecimal("-0.500"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ri.setSortOrder(-1)).isInstanceOf(IllegalArgumentException.class);

        CookingStep step = new CookingStep(recipe, 1, null, "Đun sôi nước", 0, null);
        assertThatThrownBy(() -> step.setStepNumber(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> step.setDurationSeconds(-5)).isInstanceOf(IllegalArgumentException.class);

        RecipeNutrition nutrition = new RecipeNutrition(
                recipe, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                null, null, null, "1 tô"
        );
        assertThatThrownBy(() -> nutrition.setCalories(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> nutrition.setProteinG(new BigDecimal("-0.01"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> nutrition.setSodiumMg(new BigDecimal("-1.00"))).isInstanceOf(IllegalArgumentException.class);
    }

    private Recipe createRecipe(String code, String title, String slug) {
        Category category = new Category("MON_NUOC", "Món nước", "mon-nuoc", null, null, null, 1, true);
        User author = new User("author@cookly.vn", "author_chef", "$2a$10$hash", "Author Chef");
        return new Recipe(
                code,
                title,
                slug,
                category,
                author,
                RecipeDifficulty.MEDIUM,
                15,
                30,
                2,
                null
        );
    }
}
