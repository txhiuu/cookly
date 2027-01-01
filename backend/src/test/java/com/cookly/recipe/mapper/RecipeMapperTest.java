package com.cookly.recipe.mapper;

import com.cookly.category.entity.Category;
import com.cookly.category.mapper.CategoryMapper;
import com.cookly.recipe.dto.CookingModeResponse;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageResponse;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.TagResponse;
import com.cookly.recipe.entity.CookingStep;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeEngagementStats;
import com.cookly.recipe.entity.RecipeImage;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeNutrition;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.entity.Tag;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecipeMapperTest {

    private final RecipeMapper recipeMapper = new RecipeMapper(new CategoryMapper(), new UserMapper());

    @Test
    void shouldMapSummaryWithTotalTimeSafeCoverImageAndTags() {
        Category category = new Category("MON_NUOC", "Món Nước", "mon-nuoc", null, "https://cdn.example/cat.jpg", null, 1, true);
        ReflectionTestUtils.setField(category, "id", UUID.randomUUID());

        User author = new User("chef@cookly.vn", "chef_an", "$2a$10$secret", "Đầu Bếp An");
        ReflectionTestUtils.setField(author, "id", UUID.randomUUID());

        Recipe recipe = new Recipe(
                "RCP-01",
                "Bún Bò Huế",
                "bun-bo-hue",
                category,
                author,
                RecipeDifficulty.HARD,
                25,
                180,
                4,
                RecipeSourceType.MANUAL
        );
        ReflectionTestUtils.setField(recipe, "id", UUID.randomUUID());
        recipe.setStatus(RecipeStatus.PUBLISHED);
        recipe.setPublishedAt(Instant.parse("2026-12-25T10:00:00Z"));

        RecipeImage unsafePrimary = new RecipeImage(
                recipe, RecipeImageType.GALLERY, null, "pub-unsafe", "javascript:alert(1)", null, true, 0
        );
        RecipeImage safeCover = new RecipeImage(
                recipe, RecipeImageType.COVER, null, "pub-cover", "https://res.cloudinary.com/demo/bun-bo.jpg", "Bún bò", false, 1
        );
        RecipeNutrition nutrition = new RecipeNutrition(
                recipe, 640, new BigDecimal("35.00"), new BigDecimal("60.00"), new BigDecimal("22.00"), null, null, null, "1 tô"
        );

        RecipeSummaryResponse summary = recipeMapper.toSummaryResponse(
                recipe,
                category,
                author,
                List.of(unsafePrimary, safeCover),
                nutrition,
                List.of(new TagResponse(UUID.randomUUID(), "Đặc Sản", "dac-san"))
        );

        assertThat(summary.totalTimeMinutes()).isEqualTo(205);
        assertThat(summary.coverImageUrl()).isEqualTo("https://res.cloudinary.com/demo/bun-bo.jpg");
        assertThat(summary.calories()).isEqualTo(640);
        assertThat(summary.author().username()).isEqualTo("chef_an");
        assertThat(summary.category().slug()).isEqualTo("mon-nuoc");
        assertThat(summary.tags()).hasSize(1);
    }

    @Test
    void shouldMaskModerationMetadataForPublicDetailAndExposeForOwnerOrAdmin() {
        Category category = new Category("CAT", "Danh mục", "danh-muc", null, null, null, 0, true);
        User author = new User("author@cookly.vn", "author", "$2a$10$hash", "Author");
        User reviewer = new User("admin@cookly.vn", "admin", "$2a$10$hash", "Admin Reviewer");
        ReflectionTestUtils.setField(category, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(author, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(reviewer, "id", UUID.randomUUID());

        Recipe recipe = new Recipe(
                "RCP-MOD",
                "Cơm Tấm",
                "com-tam",
                category,
                author,
                RecipeDifficulty.EASY,
                15,
                25,
                2,
                RecipeSourceType.USER_SUBMISSION
        );
        ReflectionTestUtils.setField(recipe, "id", UUID.randomUUID());
        recipe.setStatus(RecipeStatus.REJECTED);
        recipe.setReviewedBy(reviewer);
        recipe.setReviewedAt(Instant.parse("2026-12-25T11:00:00Z"));
        recipe.setRejectionReason("Cần bổ sung định lượng nước mắm.");

        RecipeDetailResponse publicHidden = recipeMapper.toDetailResponse(
                recipe, category, author, reviewer, List.of(), List.of(), List.of(), null, List.of(), false
        );
        assertThat(publicHidden.reviewedBy()).isNull();
        assertThat(publicHidden.reviewedAt()).isNull();
        assertThat(publicHidden.rejectionReason()).isNull();

        RecipeDetailResponse ownerVisible = recipeMapper.toDetailResponse(
                recipe, category, author, reviewer, List.of(), List.of(), List.of(), null, List.of(), true
        );
        assertThat(ownerVisible.reviewedBy()).isNotNull();
        assertThat(ownerVisible.reviewedBy().username()).isEqualTo("admin");
        assertThat(ownerVisible.rejectionReason()).isEqualTo("Cần bổ sung định lượng nước mắm.");
    }

    @Test
    void shouldMapCookingModeAndResolveStepImagesUsingStepNumberIndexWithoutProxyInit() {
        Category category = new Category("CAT", "Danh mục", "danh-muc", null, null, null, 0, true);
        User author = new User("author@cookly.vn", "author", "$2a$10$hash", "Author");
        Recipe recipe = new Recipe(
                "RCP-COOK", "Trứng Chiên", "trung-chien", category, author, RecipeDifficulty.EASY, 5, 5, 1, RecipeSourceType.MANUAL
        );
        ReflectionTestUtils.setField(recipe, "id", UUID.randomUUID());

        CookingStep step1 = new CookingStep(recipe, 1, "Đánh trứng", "Đánh tan trứng với hành lá.", 60, "Đánh nhẹ tay");
        UUID step1Id = UUID.randomUUID();
        ReflectionTestUtils.setField(step1, "id", step1Id);

        CookingStep step2 = new CookingStep(recipe, 2, "Chiên trứng", "Chiên vàng hai mặt.", 180, null);
        UUID step2Id = UUID.randomUUID();
        ReflectionTestUtils.setField(step2, "id", step2Id);

        RecipeIngredient ing = new RecipeIngredient(recipe, null, "Trứng gà", null, new BigDecimal("2.000"), "quả", null, false, 0);
        ReflectionTestUtils.setField(ing, "id", UUID.randomUUID());

        RecipeImage cover = new RecipeImage(recipe, RecipeImageType.COVER, null, "pub-cover", "https://cdn.example/cover.jpg", "Cover", true, 0);
        ReflectionTestUtils.setField(cover, "id", UUID.randomUUID());
        RecipeImage stepImg = new RecipeImage(recipe, RecipeImageType.STEP, step2, "pub-step2", "https://cdn.example/step2.jpg", "Step 2", false, 1);
        ReflectionTestUtils.setField(stepImg, "id", UUID.randomUUID());

        CookingModeResponse cookingMode = recipeMapper.toCookingModeResponse(
                recipe, List.of(ing), List.of(step2, step1), List.of(cover, stepImg)
        );

        assertThat(cookingMode.coverImageUrl()).isEqualTo("https://cdn.example/cover.jpg");
        assertThat(cookingMode.steps()).hasSize(2);
        assertThat(cookingMode.steps().get(0).stepNumber()).isEqualTo(1);
        assertThat(cookingMode.steps().get(0).durationSeconds()).isEqualTo(60);
        assertThat(cookingMode.steps().get(0).tip()).isEqualTo("Đánh nhẹ tay");
        assertThat(cookingMode.steps().get(0).images()).isEmpty();
        assertThat(cookingMode.steps().get(1).stepNumber()).isEqualTo(2);
        assertThat(cookingMode.steps().get(1).images()).hasSize(1);
        assertThat(cookingMode.steps().get(1).images().get(0).imageUrl()).isEqualTo("https://cdn.example/step2.jpg");

        // Verify uninitialized Hibernate proxy case: passing stepNumberById resolves stepNumber without calling proxy.getStepNumber()
        CookingStep lazyProxyStep = mock(CookingStep.class);
        when(lazyProxyStep.getId()).thenReturn(step1Id);
        RecipeImage proxyLinkedImg = new RecipeImage(recipe, RecipeImageType.STEP, lazyProxyStep, "pub-proxy", "https://cdn.example/s1.jpg", null, false, 0);
        RecipeImageResponse mappedProxyImg = recipeMapper.toImageResponse(proxyLinkedImg, Map.of(step1Id, 1));
        assertThat(mappedProxyImg.cookingStepId()).isEqualTo(step1Id);
        assertThat(mappedProxyImg.stepNumber()).isEqualTo(1);

        Tag tag = new Tag("Nhanh", "nhanh");
        ReflectionTestUtils.setField(tag, "id", UUID.randomUUID());
        assertThat(recipeMapper.toTagResponse(tag).slug()).isEqualTo("nhanh");
    }

    @Test
    void shouldMapEngagementStatsAndViewerFavoritedWithoutDefaultLeakage() {
        Category category = new Category("MON_NUOC", "Món Nước", "mon-nuoc", null, null, null, 1, true);
        ReflectionTestUtils.setField(category, "id", UUID.randomUUID());
        User author = new User("chef@cookly.vn", "chef_an", "$2a$10$secret", "Đầu Bếp An");
        ReflectionTestUtils.setField(author, "id", UUID.randomUUID());

        Recipe recipe = new Recipe(
                "RCP-STAT", "Bún Chả", "bun-cha", category, author, RecipeDifficulty.MEDIUM, 15, 25, 2, RecipeSourceType.MANUAL
        );
        UUID recipeId = UUID.randomUUID();
        ReflectionTestUtils.setField(recipe, "id", recipeId);
        recipe.setStatus(RecipeStatus.PUBLISHED);

        RecipeEngagementStats stats = new RecipeEngagementStats(recipeId);
        ReflectionTestUtils.setField(stats, "favoriteCount", 12L);
        ReflectionTestUtils.setField(stats, "reviewCount", 4);
        ReflectionTestUtils.setField(stats, "averageRating", new BigDecimal("4.75"));

        RecipeSummaryResponse guestSummary = recipeMapper.toSummaryResponse(
                recipe, category, author, List.of(), null, List.of(), stats, null
        );
        assertThat(guestSummary.favoriteCount()).isEqualTo(12L);
        assertThat(guestSummary.reviewCount()).isEqualTo(4);
        assertThat(guestSummary.averageRating()).isEqualByComparingTo("4.75");
        assertThat(guestSummary.viewerFavorited()).isNull();

        RecipeDetailResponse memberDetail = recipeMapper.toDetailResponse(
                recipe, category, author, null, List.of(), List.of(), List.of(), null, List.of(), false, stats, Boolean.TRUE
        );
        assertThat(memberDetail.favoriteCount()).isEqualTo(12L);
        assertThat(memberDetail.reviewCount()).isEqualTo(4);
        assertThat(memberDetail.averageRating()).isEqualByComparingTo("4.75");
        assertThat(memberDetail.viewerFavorited()).isTrue();
    }
}
