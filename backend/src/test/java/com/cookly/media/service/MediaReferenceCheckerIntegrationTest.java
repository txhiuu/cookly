package com.cookly.media.service;

import com.cookly.category.entity.Category;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.media.config.MediaProperties;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImage;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
class MediaReferenceCheckerIntegrationTest {

    @Autowired
    private List<MediaAssetReferenceChecker> referenceCheckers;

    @Autowired
    private MediaAssetLifecycleService mediaAssetLifecycleService;

    @Autowired
    private MediaProperties mediaProperties;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private IngredientRepository ingredientRepository;

    @Autowired
    private RecipeRepository recipeRepository;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdUserIds = new ArrayList<>();
    private final List<UUID> createdRecipeIds = new ArrayList<>();
    private final List<UUID> createdCategoryIds = new ArrayList<>();
    private final List<UUID> createdIngredientIds = new ArrayList<>();
    private final List<UUID> createdMediaIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        boolean prevCleanup = mediaProperties.getCleanup().isEnabled();
        mediaProperties.getCleanup().setEnabled(prevCleanup);
        transactionTemplate.executeWithoutResult(status -> {
            com.cookly.support.TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(
                    jdbcTemplate,
                    createdRecipeIds,
                    createdUserIds
            );
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM recipe_images WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", recipeId);
            }
            for (UUID catId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", catId);
            }
            for (UUID ingId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingId);
            }
            for (UUID mediaId : createdMediaIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE id = ?", mediaId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdCategoryIds.clear();
        createdIngredientIds.clear();
        createdMediaIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldDetectReferencesAcrossRecipeCategoryIngredientIncludingSoftDeletedRecordsAndBlockCleanupDestroy() {
        assertThat(referenceCheckers).hasSize(3);

        UserResponse authorDto = userService.createUser(new CreateUserRequest(
                "wp07d.checker@cookly.vn", null, "StrongPass!99", "Checker Author"));
        createdUserIds.add(authorDto.id());

        String recipePub = "cookly/test/recipes/2026/12/chk-recipe";
        String catPub = "cookly/test/categories/2026/12/chk-cat";
        String ingPub = "cookly/test/ingredients/2026/12/chk-ing";
        String sharedPub = "cookly/test/recipes/2026/12/chk-shared";

        UUID[] holder = new UUID[3];
        transactionTemplate.executeWithoutResult(status -> {
            User author = userRepository.findById(authorDto.id()).orElseThrow();

            Category cat = categoryRepository.saveAndFlush(new Category(
                    "CHK_CAT", "Checker Cat", "checker-cat", null,
                    "https://res.cloudinary.com/demo/" + catPub + ".jpg", catPub, 0, true));
            createdCategoryIds.add(cat.getId());
            holder[0] = cat.getId();

            Ingredient ing = ingredientRepository.saveAndFlush(new Ingredient(
                    "CHK_ING", "Checker Ing", "checker ing", "OTHER", "g", List.of("g"),
                    "https://res.cloudinary.com/demo/" + ingPub + ".jpg", ingPub, true));
            createdIngredientIds.add(ing.getId());
            holder[1] = ing.getId();

            Recipe recipe = new Recipe(
                    "CHK_REC_1", "Checker Recipe", "checker-recipe", cat, author,
                    RecipeDifficulty.EASY, 10, 15, 2, RecipeSourceType.USER_SUBMISSION);
            recipe.addImage(new RecipeImage(
                    recipe, RecipeImageType.COVER, null, recipePub,
                    "https://res.cloudinary.com/demo/" + recipePub + ".jpg", null, true, 0));
            recipe.addImage(new RecipeImage(
                    recipe, RecipeImageType.GALLERY, null, sharedPub,
                    "https://res.cloudinary.com/demo/" + sharedPub + ".jpg", null, false, 1));
            Recipe savedRecipe = recipeRepository.saveAndFlush(recipe);
            createdRecipeIds.add(savedRecipe.getId());
            holder[2] = savedRecipe.getId();

            // Category also references sharedPub temporarily
            Category sharedCat = categoryRepository.saveAndFlush(new Category(
                    "CHK_SHARED_CAT", "Shared Cat", "shared-cat", null,
                    "https://res.cloudinary.com/demo/" + sharedPub + ".jpg", sharedPub, 1, false));
            createdCategoryIds.add(sharedCat.getId());

            // Also track an expired STAGED MediaAsset for sharedPub to verify lifecycle NEVER destroys referenced asset
            MediaAsset stagedReferenced = MediaAsset.createUploadPending(
                    sharedPub, MediaAssetScope.RECIPE_IMAGE, author.getId(), Instant.now().plusSeconds(60));
            stagedReferenced.markStaged(
                    "https://res.cloudinary.com/demo/" + sharedPub + ".jpg",
                    "jpg", 100, 100, 500L, Instant.now().minusSeconds(60));
            MediaAsset savedMedia = mediaAssetRepository.saveAndFlush(stagedReferenced);
            createdMediaIds.add(savedMedia.getId());
        });

        // 1. Single and multi-module positive reference detection
        assertThat(anyInUse(recipePub)).isTrue();
        assertThat(anyInUse(catPub)).isTrue();
        assertThat(anyInUse(ingPub)).isTrue();
        assertThat(anyInUse(sharedPub)).isTrue();
        assertThat(anyInUse("cookly/test/recipes/2026/12/nonexistent")).isFalse();

        // 2. Soft-delete Recipe, Category, Ingredient -> checkers STILL return true!
        transactionTemplate.executeWithoutResult(status -> {
            Instant delTime = Instant.now();
            Recipe r = recipeRepository.findById(holder[2]).orElseThrow();
            r.softDelete(delTime);
            recipeRepository.saveAndFlush(r);

            Category c = categoryRepository.findById(holder[0]).orElseThrow();
            c.softDelete(delTime);
            categoryRepository.saveAndFlush(c);

            Ingredient i = ingredientRepository.findById(holder[1]).orElseThrow();
            i.softDelete(delTime);
            ingredientRepository.saveAndFlush(i);
        });

        assertThat(anyInUse(recipePub)).isTrue();
        assertThat(anyInUse(catPub)).isTrue();
        assertThat(anyInUse(ingPub)).isTrue();

        // 3. Scheduler MUST NEVER destroy a referenced asset even if expired STAGED
        boolean origEnabled = mediaProperties.getCleanup().isEnabled();
        try {
            mediaProperties.getCleanup().setEnabled(true);
            mediaAssetLifecycleService.runCleanupCycle();
        } finally {
            mediaProperties.getCleanup().setEnabled(origEnabled);
        }
        verify(mediaStorageProvider, never()).destroyImage(anyString());

        // 4. Physically remove references -> checkers now return false
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM recipe_images WHERE cloudinary_public_id IN (?, ?)", recipePub, sharedPub);
            jdbcTemplate.update("UPDATE categories SET image_public_id = NULL WHERE image_public_id IN (?, ?)", catPub, sharedPub);
            jdbcTemplate.update("UPDATE ingredients SET image_public_id = NULL WHERE image_public_id = ?", ingPub);
        });

        assertThat(anyInUse(recipePub)).isFalse();
        assertThat(anyInUse(catPub)).isFalse();
        assertThat(anyInUse(ingPub)).isFalse();
        assertThat(anyInUse(sharedPub)).isFalse();

        // Batch checker verification
        Set<String> batchResult = referenceCheckers.stream()
                .flatMap(ch -> ch.findPublicIdsInUse(List.of(recipePub, catPub, ingPub)).stream())
                .collect(java.util.stream.Collectors.toSet());
        assertThat(batchResult).isEmpty();
    }

    private boolean anyInUse(String publicId) {
        return referenceCheckers.stream().anyMatch(checker -> checker.isPublicIdInUse(publicId));
    }
}
