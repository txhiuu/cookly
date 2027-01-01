package com.cookly.recipe.service;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.recipe.dto.CookingModeResponse;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageRequest;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.dto.RecipeNutritionRequest;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.SmartIngredientSearchRequest;
import com.cookly.recipe.dto.SmartIngredientSearchResult;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.repository.RecipeNutritionRepository;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.recipe.service.RecipeServiceIntegrationTest$SqlCaptureInspector"
})
class RecipeServiceIntegrationTest {

    public static class SqlCaptureInspector implements StatementInspector {
        private static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

        @Override
        public String inspect(String sql) {
            STATEMENTS.add(sql);
            return sql;
        }

        static void clear() {
            STATEMENTS.clear();
        }

        static List<String> snapshot() {
            return List.copyOf(STATEMENTS);
        }
    }

    @Autowired
    private RecipeService recipeService;

    @Autowired
    private RecipeNutritionRepository recipeNutritionRepository;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<String> createdTagLowerNames = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupTestData() {
        transactionTemplate.executeWithoutResult(status -> {
            com.cookly.support.TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(
                    jdbcTemplate,
                    createdRecipeIds,
                    createdUserIds
            );
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM recipe_tags WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipe_images WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM cooking_steps WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipe_nutrition WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", recipeId);
            }
            for (String tagLowerName : createdTagLowerNames) {
                jdbcTemplate.update(
                        "DELETE FROM recipe_tags WHERE tag_id IN (SELECT id FROM tags WHERE LOWER(name) = ?)",
                        tagLowerName
                );
                jdbcTemplate.update("DELETE FROM tags WHERE LOWER(name) = ?", tagLowerName);
            }
            for (UUID ingredientId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE ingredient_id = ?", ingredientId);
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingredientId);
            }
            for (UUID categoryId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", categoryId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdTagLowerNames.clear();
        createdIngredientIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
        SqlCaptureInspector.clear();
    }

    @Test
    void shouldCreateUpdateReplaceChildrenSafelyAndSyncSharedPrimaryKeyNutrition() {
        User author = createTrackedUser("author.create@cookly.vn", "author_create");
        CategoryResponse cat = createTrackedCategory("MAIN_CREATE", "Món Chính");
        IngredientResponse beef = createTrackedIngredient("BEEF_CREATE", "Thịt bò", "g", List.of("g", "kg"));
        IngredientResponse onion = createTrackedIngredient("ONION_CREATE", "Hành tây", "củ", List.of("củ", "g"));
        createdTagLowerNames.add("món gia đình");
        createdTagLowerNames.add("đậm đà");
        createdTagLowerNames.add("nhanh gọn");

        SqlCaptureInspector.clear();
        RecipeDetailResponse created = recipeService.createUserRecipe(
                author.getId(),
                new CreateRecipeRequest(
                        null,
                        "Bò Xào Hành Tây",
                        null,
                        "Món bò xào mềm thơm đậm vị",
                        "Phù hợp cho bữa cơm tối nhanh gọn.",
                        cat.id(),
                        RecipeDifficulty.EASY,
                        10,
                        15,
                        2,
                        List.of(
                                new RecipeIngredientRequest(
                                        beef.id(), null, "Phần chính", new BigDecimal("300.000"), "g", "Thái mỏng", false, 0
                                ),
                                new RecipeIngredientRequest(
                                        null, "Tiêu xay", "Gia vị", new BigDecimal("1.000"), "muỗng", null, true, 1
                                )
                        ),
                        List.of(
                                new CookingStepRequest(1, "Ướp thịt", "Ướp thịt bò 10 phút.", 600, "Ướp ít dầu để thịt mềm"),
                                new CookingStepRequest(2, "Xào nhanh", "Xào lửa lớn với hành tây.", 300, null)
                        ),
                        List.of(
                                new RecipeImageRequest(RecipeImageType.COVER, null, "pub/cover-1", "https://cdn.example/cover1.jpg", "Cover", true, 0),
                                new RecipeImageRequest(RecipeImageType.STEP, 2, "pub/step-2", "https://cdn.example/step2.jpg", "Step 2", false, 1)
                        ),
                        new RecipeNutritionRequest(
                                420,
                                new BigDecimal("28.50"),
                                new BigDecimal("18.00"),
                                new BigDecimal("24.00"),
                                new BigDecimal("2.00"),
                                new BigDecimal("4.50"),
                                new BigDecimal("540.00"),
                                "1 phần"
                        ),
                        List.of("Món Gia Đình", "món gia đình", "Đậm Đà")
                )
        );
        createdRecipeIds.add(created.id());

        List<String> createSql = SqlCaptureInspector.snapshot();
        assertThat(createSql).anyMatch(sql -> sql.toLowerCase().contains("from categories") && sql.toLowerCase().contains("for share"));
        assertThat(createSql).anyMatch(sql -> sql.toLowerCase().contains("from ingredients") && sql.toLowerCase().contains("for share"));

        assertThat(created.recipeCode()).startsWith("RCP-");
        assertThat(created.slug()).isEqualTo("bo-xao-hanh-tay");
        assertThat(created.status()).isEqualTo(RecipeStatus.DRAFT);
        assertThat(created.sourceType()).isEqualTo(RecipeSourceType.USER_SUBMISSION);
        assertThat(created.totalTimeMinutes()).isEqualTo(25);
        assertThat(created.ingredients()).hasSize(2);
        assertThat(created.cookingSteps()).hasSize(2);
        assertThat(created.images()).hasSize(2);
        assertThat(created.nutrition()).isNotNull();
        assertThat(created.nutrition().calories()).isEqualTo(420);
        assertThat(created.tags()).hasSize(2);

        // Full update: change steps [1..3], rebind primary + step image, update nutrition IN PLACE
        RecipeDetailResponse updated = recipeService.updateUserRecipe(
                created.id(),
                author.getId(),
                new UpdateRecipeRequest(
                        "Bò Xào Hành Tây Đặc Biệt",
                        "bo-xao-dac-biet",
                        "Phiên bản nâng cấp",
                        "Thơm lừng tiêu đen",
                        cat.id(),
                        RecipeDifficulty.MEDIUM,
                        15,
                        20,
                        3,
                        List.of(
                                new RecipeIngredientRequest(beef.id(), "Thịt bò thăn", null, new BigDecimal("400.000"), "g", null, false, 0),
                                new RecipeIngredientRequest(onion.id(), null, null, new BigDecimal("2.000"), "củ", "Bổ múi cau", false, 1)
                        ),
                        List.of(
                                new CookingStepRequest(1, "Chuẩn bị", "Sơ chế hành tây và bò.", 300, null),
                                new CookingStepRequest(2, "Xào bò", "Đảo nhanh tay lửa lớn.", 240, null),
                                new CookingStepRequest(3, "Hoàn thiện", "Rắc tiêu và dọn nóng.", 60, null)
                        ),
                        List.of(
                                new RecipeImageRequest(RecipeImageType.COVER, null, "pub/cover-new", "https://cdn.example/cover-new.jpg", "Cover New", true, 0),
                                new RecipeImageRequest(RecipeImageType.STEP, 3, "pub/step-3", "https://cdn.example/step3.jpg", "Step 3", false, 1)
                        ),
                        new RecipeNutritionRequest(
                                490,
                                new BigDecimal("35.00"),
                                new BigDecimal("20.00"),
                                new BigDecimal("27.00"),
                                null,
                                null,
                                null,
                                "1 đĩa"
                        ),
                        List.of("Nhanh Gọn"),
                        created.version()
                )
        );

        assertThat(updated.slug()).isEqualTo("bo-xao-dac-biet");
        assertThat(updated.recipeCode()).isEqualTo(created.recipeCode());
        assertThat(updated.ingredients()).hasSize(2);
        assertThat(updated.cookingSteps()).hasSize(3);
        assertThat(updated.images()).hasSize(2);
        assertThat(updated.images().stream().filter(i -> i.primary()).count()).isEqualTo(1);
        assertThat(updated.images().stream().filter(i -> i.imageType() == RecipeImageType.STEP).findFirst().orElseThrow().stepNumber())
                .isEqualTo(3);
        assertThat(updated.nutrition().calories()).isEqualTo(490);
        assertThat(updated.nutrition().servingUnit()).isEqualTo("1 đĩa");
        assertThat(updated.tags()).extracting(t -> t.slug()).containsExactly("nhanh-gon");

        // Second update: remove nutrition (null) -> verify row is cleanly deleted
        RecipeDetailResponse withoutNutrition = recipeService.updateUserRecipe(
                created.id(),
                author.getId(),
                new UpdateRecipeRequest(
                        "Bò Xào Hành Tây Đặc Biệt",
                        null,
                        null,
                        null,
                        cat.id(),
                        RecipeDifficulty.MEDIUM,
                        15,
                        20,
                        3,
                        List.of(new RecipeIngredientRequest(beef.id(), "Thịt bò thăn", null, new BigDecimal("400.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, null, "Xào nhanh.", 180, null)),
                        List.of(),
                        null,
                        List.of(),
                        updated.version()
                )
        );

        assertThat(withoutNutrition.slug()).isEqualTo("bo-xao-dac-biet");
        assertThat(withoutNutrition.nutrition()).isNull();
        assertThat(recipeNutritionRepository.findByRecipeId(created.id())).isEmpty();
    }

    @Test
    void shouldPreserveExistingInactiveReferencesOnUpdateWhileRejectingNewlyAddedInactiveOnes() {
        User admin = createTrackedUser("admin.ref@cookly.vn", "admin_ref");
        CategoryResponse catOld = createTrackedCategory("CAT_OLD", "Món Cổ Điển");
        CategoryResponse catNewInactive = createTrackedCategory("CAT_NEW_OFF", "Món Đã Tắt");
        IngredientResponse ingKept = createTrackedIngredient("ING_KEPT", "Nấm hương", "g", List.of("g"));
        IngredientResponse ingNewInactive = createTrackedIngredient("ING_NEW_OFF", "Saffron", "g", List.of("g"));

        RecipeDetailResponse created = recipeService.createAdminRecipe(
                admin.getId(),
                new CreateRecipeRequest(
                        null,
                        "Nấm Kho",
                        null,
                        null,
                        null,
                        catOld.id(),
                        RecipeDifficulty.EASY,
                        10,
                        20,
                        2,
                        List.of(new RecipeIngredientRequest(ingKept.id(), null, null, new BigDecimal("50.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, null, "Kho nhỏ lửa.", 600, null)),
                        null,
                        null,
                        null
                )
        );
        createdRecipeIds.add(created.id());

        // Deactivate all four entities after creation
        categoryService.updateStatus(catOld.id(), false);
        categoryService.updateStatus(catNewInactive.id(), false);
        ingredientService.updateStatus(ingKept.id(), false);
        ingredientService.updateStatus(ingNewInactive.id(), false);

        // Retaining existing inactive category + existing inactive ingredient succeeds cleanly
        RecipeDetailResponse keptUpdate = recipeService.updateAdminRecipe(
                created.id(),
                admin.getId(),
                new UpdateRecipeRequest(
                        "Nấm Kho Tiêu",
                        null,
                        "Món chay thanh đạm",
                        null,
                        catOld.id(),
                        RecipeDifficulty.EASY,
                        10,
                        25,
                        2,
                        List.of(new RecipeIngredientRequest(ingKept.id(), null, null, new BigDecimal("60.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, null, "Kho nhỏ lửa 25 phút.", 1500, null)),
                        null,
                        null,
                        null,
                        created.version()
                )
        );
        assertThat(keptUpdate.category().id()).isEqualTo(catOld.id());
        assertThat(keptUpdate.ingredients().get(0).ingredientId()).isEqualTo(ingKept.id());

        // Switching to a different inactive category fails with 400 CATEGORY_INACTIVE
        assertThatThrownBy(() -> recipeService.updateAdminRecipe(
                created.id(),
                admin.getId(),
                new UpdateRecipeRequest(
                        "Nấm Kho Tiêu",
                        null,
                        null,
                        null,
                        catNewInactive.id(),
                        RecipeDifficulty.EASY,
                        10,
                        25,
                        2,
                        List.of(new RecipeIngredientRequest(ingKept.id(), null, null, new BigDecimal("60.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, null, "Kho.", null, null)),
                        null,
                        null,
                        null,
                        keptUpdate.version()
                )
        ))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("CATEGORY_INACTIVE");

        // Adding a different inactive ingredient fails with 400 INGREDIENT_INACTIVE
        assertThatThrownBy(() -> recipeService.updateAdminRecipe(
                created.id(),
                admin.getId(),
                new UpdateRecipeRequest(
                        "Nấm Kho Tiêu",
                        null,
                        null,
                        null,
                        catOld.id(),
                        RecipeDifficulty.EASY,
                        10,
                        25,
                        2,
                        List.of(
                                new RecipeIngredientRequest(ingKept.id(), null, null, new BigDecimal("60.000"), "g", null, false, 0),
                                new RecipeIngredientRequest(ingNewInactive.id(), null, null, new BigDecimal("1.000"), "g", null, false, 1)
                        ),
                        List.of(new CookingStepRequest(1, null, "Kho.", null, null)),
                        null,
                        null,
                        null,
                        keptUpdate.version()
                )
        ))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_INACTIVE");
    }

    @Test
    void shouldRunFullModerationLifecycleEnforceIdorAndHideModerationFieldsPublicly() {
        User author = createTrackedUser("author.life@cookly.vn", "author_life");
        User stranger = createTrackedUser("stranger.life@cookly.vn", "stranger_life");
        User admin = createTrackedUser("admin.life@cookly.vn", "admin_life");
        CategoryResponse cat = createTrackedCategory("DESSERT", "Tráng Miệng");

        // 1. Draft missing steps fails submitForReview with 422 RECIPE_INCOMPLETE
        RecipeDetailResponse incomplete = recipeService.createUserRecipe(
                author.getId(),
                new CreateRecipeRequest(
                        "RCP_CH_BI",
                        "Chè Bí Đỏ",
                        null,
                        null,
                        null,
                        cat.id(),
                        RecipeDifficulty.EASY,
                        10,
                        20,
                        2,
                        List.of(new RecipeIngredientRequest(null, "Bí đỏ", null, new BigDecimal("300.000"), "g", null, false, 0)),
                        List.of(),
                        null,
                        null,
                        null
                )
        );
        createdRecipeIds.add(incomplete.id());

        assertThatThrownBy(() -> recipeService.submitForReview(incomplete.id(), author.getId()))
                .isInstanceOf(UnprocessableEntityException.class)
                .extracting(ex -> ((UnprocessableEntityException) ex).getErrorCode())
                .isEqualTo("RECIPE_INCOMPLETE");

        // Non-owner cannot read private draft or update/delete it
        assertThatThrownBy(() -> recipeService.getUserRecipeDetail(incomplete.id(), stranger.getId()))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> recipeService.softDeleteUserRecipe(incomplete.id(), stranger.getId()))
                .isInstanceOf(ForbiddenException.class);

        // Public detail returns 404 for unpublished
        assertThatThrownBy(() -> recipeService.getPublishedRecipeDetail(incomplete.slug()))
                .isInstanceOf(ResourceNotFoundException.class);

        // Complete recipe -> submit -> reject -> verify rejection metadata -> edit -> resubmit -> publish
        recipeService.updateUserRecipe(
                incomplete.id(),
                author.getId(),
                new UpdateRecipeRequest(
                        "Chè Bí Đỏ",
                        null,
                        "Thơm béo nước cốt dừa",
                        null,
                        cat.id(),
                        RecipeDifficulty.EASY,
                        10,
                        20,
                        2,
                        List.of(new RecipeIngredientRequest(null, "Bí đỏ", null, new BigDecimal("300.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Nấu bí", "Nấu chín mềm bí đỏ với đường.", 1200, null)),
                        null,
                        null,
                        null,
                        incomplete.version()
                )
        );

        RecipeDetailResponse pending = recipeService.submitForReview(incomplete.id(), author.getId());
        assertThat(pending.status()).isEqualTo(RecipeStatus.PENDING_REVIEW);

        RecipeDetailResponse rejected = recipeService.rejectRecipe(
                incomplete.id(),
                admin.getId(),
                new RejectRecipeRequest("Vui lòng bổ sung lượng nước cốt dừa.")
        );
        assertThat(rejected.status()).isEqualTo(RecipeStatus.REJECTED);
        assertThat(rejected.rejectionReason()).isEqualTo("Vui lòng bổ sung lượng nước cốt dừa.");
        assertThat(rejected.reviewedBy().id()).isEqualTo(admin.getId());

        // Cannot publish directly from REJECTED without editing/resubmitting
        assertThatThrownBy(() -> recipeService.publishRecipe(incomplete.id(), admin.getId()))
                .isInstanceOf(UnprocessableEntityException.class)
                .extracting(ex -> ((UnprocessableEntityException) ex).getErrorCode())
                .isEqualTo("INVALID_RECIPE_STATE_TRANSITION");

        // Author updates rejected recipe (keeps rejection metadata until resubmit)
        RecipeDetailResponse editedRejected = recipeService.updateUserRecipe(
                incomplete.id(),
                author.getId(),
                new UpdateRecipeRequest(
                        "Chè Bí Đỏ Nước Cốt Dừa",
                        null,
                        "Thơm béo nước cốt dừa",
                        null,
                        cat.id(),
                        RecipeDifficulty.EASY,
                        10,
                        25,
                        2,
                        List.of(
                                new RecipeIngredientRequest(null, "Bí đỏ", null, new BigDecimal("300.000"), "g", null, false, 0),
                                new RecipeIngredientRequest(null, "Nước cốt dừa", null, new BigDecimal("150.000"), "ml", null, false, 1)
                        ),
                        List.of(new CookingStepRequest(1, "Nấu bí", "Nấu chín bí rồi chan nước cốt dừa.", 1500, null)),
                        null,
                        null,
                        null,
                        rejected.version()
                )
        );
        assertThat(editedRejected.status()).isEqualTo(RecipeStatus.REJECTED);
        assertThat(editedRejected.rejectionReason()).isEqualTo("Vui lòng bổ sung lượng nước cốt dừa.");

        // Resubmit clears prior review metadata
        RecipeDetailResponse resubmitted = recipeService.submitForReview(incomplete.id(), author.getId());
        assertThat(resubmitted.status()).isEqualTo(RecipeStatus.PENDING_REVIEW);
        assertThat(resubmitted.rejectionReason()).isNull();
        assertThat(resubmitted.reviewedBy()).isNull();
        assertThat(resubmitted.reviewedAt()).isNull();

        RecipeDetailResponse published = recipeService.publishRecipe(incomplete.id(), admin.getId());
        assertThat(published.status()).isEqualTo(RecipeStatus.PUBLISHED);
        assertThat(published.publishedAt()).isNotNull();
        assertThat(published.reviewedBy().id()).isEqualTo(admin.getId());

        // Public reads hide moderation metadata; stranger user read on published hides moderation metadata
        RecipeDetailResponse publicBySlug = recipeService.getPublishedRecipeDetail(published.slug());
        assertThat(publicBySlug.reviewedBy()).isNull();
        assertThat(publicBySlug.reviewedAt()).isNull();
        assertThat(publicBySlug.rejectionReason()).isNull();

        RecipeDetailResponse strangerPublishedView = recipeService.getUserRecipeDetail(published.id(), stranger.getId());
        assertThat(strangerPublishedView.reviewedBy()).isNull();

        // Soft delete releases slug (partial index) while recipeCode stays globally unique
        recipeService.softDeleteAdminRecipe(published.id(), admin.getId());
        assertThatThrownBy(() -> recipeService.getPublishedRecipeDetail(published.id().toString()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> recipeService.getAdminRecipeDetail(published.id()))
                .isInstanceOf(ResourceNotFoundException.class);

        // Reuse released slug succeeds
        RecipeDetailResponse slugReused = recipeService.createAdminRecipe(
                admin.getId(),
                new CreateRecipeRequest(
                        "RCP_CH_BI_V2",
                        "Chè Bí Đỏ Phiên Bản 2",
                        published.slug(),
                        null,
                        null,
                        cat.id(),
                        RecipeDifficulty.EASY,
                        10,
                        20,
                        2,
                        null,
                        null,
                        null,
                        null,
                        null
                )
        );
        createdRecipeIds.add(slugReused.id());
        assertThat(slugReused.slug()).isEqualTo(published.slug());

        // Reusing old recipeCode still conflicts globally per uq_recipes_recipe_code
        assertThatThrownBy(() -> recipeService.createAdminRecipe(
                admin.getId(),
                new CreateRecipeRequest(
                        "RCP_CH_BI",
                        "Trùng Mã",
                        null,
                        null,
                        null,
                        cat.id(),
                        RecipeDifficulty.EASY,
                        10,
                        20,
                        2,
                        null,
                        null,
                        null,
                        null,
                        null
                )
        ))
                .isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("RECIPE_CODE_ALREADY_EXISTS");
    }

    @Test
    void shouldFilterPublicAndAdminRecipesWithoutNPlusOneAndSupportPgTrgmAndCookingMode() {
        User authorA = createTrackedUser("chef.a@cookly.vn", "chef_a");
        User admin = createTrackedUser("admin.search@cookly.vn", "admin_search");
        CategoryResponse noodleCat = createTrackedCategory("NOODLE_S", "Món Nước");
        CategoryResponse saladCat = createTrackedCategory("SALAD_S", "Món Gỏi");
        IngredientResponse beef = createTrackedIngredient("BEEF_S", "Thịt bò", "g", List.of("g"));
        createdTagLowerNames.add("truyền thống");
        createdTagLowerNames.add("healthy");

        // Publish 10 recipes in Noodle category + 1 Salad + 1 Draft + 1 Soft-Deleted Published
        for (int i = 1; i <= 10; i++) {
            RecipeDetailResponse r = recipeService.createAdminRecipe(
                    admin.getId(),
                    new CreateRecipeRequest(
                            "RCP_PHO_" + i,
                            "Phở Bò Đặc Biệt Số " + i,
                            null,
                            "Công thức chuẩn vị truyền thống",
                            null,
                            noodleCat.id(),
                            i <= 5 ? RecipeDifficulty.EASY : RecipeDifficulty.MEDIUM,
                            15,
                            20 + i,
                            2,
                            List.of(new RecipeIngredientRequest(beef.id(), null, null, new BigDecimal("200.000"), "g", null, false, 0)),
                            List.of(
                                    new CookingStepRequest(1, "Sơ chế", "Rửa sạch xương và thịt.", 120, "Ngâm nước muối loãng"),
                                    new CookingStepRequest(2, "Nấu phở", "Nấu nước dùng đậm đà.", 1200, null)
                            ),
                            List.of(
                                    new RecipeImageRequest(RecipeImageType.COVER, null, "pub/pho-cover-" + i, "https://cdn.example/pho-" + i + ".jpg", null, true, 0),
                                    new RecipeImageRequest(RecipeImageType.STEP, 2, "pub/pho-step2-" + i, "https://cdn.example/pho-step2-" + i + ".jpg", null, false, 1)
                            ),
                            i == 1
                                    ? new RecipeNutritionRequest(350, new BigDecimal("25.00"), new BigDecimal("40.00"), new BigDecimal("8.00"), null, null, null, "1 tô")
                                    : null,
                            List.of("Truyền Thống")
                    )
            );
            createdRecipeIds.add(r.id());
            recipeService.publishRecipe(r.id(), admin.getId());
        }

        RecipeDetailResponse salad = recipeService.createAdminRecipe(
                admin.getId(),
                new CreateRecipeRequest(
                        "RCP_SALAD_1",
                        "Gỏi Ngó Sen Tôm Thịt",
                        null,
                        "Thanh mát ít calo",
                        null,
                        saladCat.id(),
                        RecipeDifficulty.EASY,
                        20,
                        10,
                        2,
                        List.of(new RecipeIngredientRequest(null, "Ngó sen", null, new BigDecimal("250.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Trộn gỏi", "Trộn ngó sen với nước mắm chua ngọt.", 300, null)),
                        null,
                        new RecipeNutritionRequest(240, null, null, null, null, null, null, "1 đĩa"),
                        List.of("Healthy")
                )
        );
        createdRecipeIds.add(salad.id());
        recipeService.publishRecipe(salad.id(), admin.getId());

        // User draft that must NEVER appear in public search
        RecipeDetailResponse userDraft = recipeService.createUserRecipe(
                authorA.getId(),
                new CreateRecipeRequest(
                        "RCP_DRAFT_SECRET",
                        "Phở Bò Bí Mật Nháp",
                        null,
                        null,
                        null,
                        noodleCat.id(),
                        RecipeDifficulty.EASY,
                        5,
                        10,
                        1,
                        List.of(new RecipeIngredientRequest(beef.id(), null, null, new BigDecimal("100.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, null, "Bước nháp", 60, null)),
                        null,
                        null,
                        null
                )
        );
        createdRecipeIds.add(userDraft.id());

        // Verify constant O(1) statement count regardless of page size (2 vs 10)
        SqlCaptureInspector.clear();
        Page<RecipeSummaryResponse> pageOf2 = recipeService.searchPublishedRecipes(
                RecipeSearchCriteria.forPublic(null, null, null, null, null, null),
                PageRequest.of(0, 2)
        );
        int queriesFor2 = SqlCaptureInspector.snapshot().size();

        SqlCaptureInspector.clear();
        Page<RecipeSummaryResponse> pageOf10 = recipeService.searchPublishedRecipes(
                RecipeSearchCriteria.forPublic(null, null, null, null, null, null),
                PageRequest.of(0, 10)
        );
        int queriesFor10 = SqlCaptureInspector.snapshot().size();

        assertThat(pageOf2.getTotalElements()).isEqualTo(11);
        assertThat(pageOf10.getContent()).hasSize(10);
        assertThat(queriesFor2).isLessThanOrEqualTo(8); // +1 constant IN query for recipe_engagement_stats (V12)
        assertThat(queriesFor10).isEqualTo(queriesFor2);

        // Filter by maxCalories (only recipes with calories <= 350; recipes with NULL nutrition excluded)
        Page<RecipeSummaryResponse> lowCal = recipeService.searchPublishedRecipes(
                RecipeSearchCriteria.forPublic(null, null, null, null, 350, null),
                PageRequest.of(0, 20)
        );
        assertThat(lowCal.getContent()).extracting(RecipeSummaryResponse::recipeCode)
                .containsExactlyInAnyOrder("RCP_PHO_1", "RCP_SALAD_1");

        // Filter by tag + category slug + difficulty + maxCookTime
        Page<RecipeSummaryResponse> filtered = recipeService.searchPublishedRecipes(
                RecipeSearchCriteria.forPublic(null, noodleCat.slug(), RecipeDifficulty.EASY, 23, null, "Truyền Thống"),
                PageRequest.of(0, 20)
        );
        assertThat(filtered.getContent()).extracting(RecipeSummaryResponse::recipeCode)
                .containsExactlyInAnyOrder("RCP_PHO_1", "RCP_PHO_2", "RCP_PHO_3");

        // Filter by unaccented / fuzzy pg_trgm keyword & ingredient name match ("ngo sen")
        Page<RecipeSummaryResponse> fuzzyTitle = recipeService.searchPublishedRecipes(
                RecipeSearchCriteria.forPublic("Pho Bo Dac Biet So 1", null, null, null, null, null),
                PageRequest.of(0, 20)
        );
        assertThat(fuzzyTitle.getContent()).extracting(RecipeSummaryResponse::recipeCode).contains("RCP_PHO_1");
        assertThat(fuzzyTitle.getContent()).extracting(RecipeSummaryResponse::recipeCode).doesNotContain("RCP_DRAFT_SECRET");

        Page<RecipeSummaryResponse> byIngredient = recipeService.searchPublishedRecipes(
                RecipeSearchCriteria.forPublic("ngó sen", null, null, null, null, null),
                PageRequest.of(0, 20)
        );
        assertThat(byIngredient.getContent()).extracting(RecipeSummaryResponse::recipeCode).containsExactly("RCP_SALAD_1");

        // Admin search filters by author + status + sourceType
        Page<RecipeSummaryResponse> adminFiltered = recipeService.searchAdminRecipes(
                new RecipeSearchCriteria(null, null, null, null, null, null, RecipeStatus.DRAFT, authorA.getId(), RecipeSourceType.USER_SUBMISSION),
                PageRequest.of(0, 10)
        );
        assertThat(adminFiltered.getContent()).extracting(RecipeSummaryResponse::recipeCode).containsExactly("RCP_DRAFT_SECRET");

        // Cooking Mode succeeds for published & fails 404 for draft
        UUID pho1Id = lowCal.getContent().stream()
                .filter(r -> r.recipeCode().equals("RCP_PHO_1"))
                .findFirst().orElseThrow().id();
        CookingModeResponse cookingMode = recipeService.getCookingMode(pho1Id);
        assertThat(cookingMode.steps()).hasSize(2);
        assertThat(cookingMode.steps().get(0).tip()).isEqualTo("Ngâm nước muối loãng");
        assertThat(cookingMode.steps().get(1).images()).hasSize(1);
        assertThat(cookingMode.steps().get(1).images().get(0).imageUrl()).isEqualTo("https://cdn.example/pho-step2-1.jpg");
        assertThat(cookingMode.coverImageUrl()).isEqualTo("https://cdn.example/pho-1.jpg");

        assertThatThrownBy(() -> recipeService.getCookingMode(userDraft.id()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void shouldRankSmartIngredientSearchDeterministicallyAndHandleOptionalAndInactiveIngredients() {
        User admin = createTrackedUser("admin.smart@cookly.vn", "admin_smart");
        CategoryResponse cat = createTrackedCategory("SMART_CAT", "Món Gia Đình");
        IngredientResponse egg = createTrackedIngredient("EGG_SMART", "Trứng gà", "quả", List.of("quả"));
        IngredientResponse tomato = createTrackedIngredient("TOMATO_SMART", "Cà chua", "quả", List.of("quả", "g"));
        IngredientResponse pork = createTrackedIngredient("PORK_SMART", "Thịt heo", "g", List.of("g"));
        IngredientResponse disabledIng = createTrackedIngredient("OFF_SMART", "Gia vị bí mật", "g", List.of("g"));

        // Recipe 1: Trứng chiên cà chua (2 required: egg + tomato; 1 optional: hành lá -> matchRatio = 1.0000 when optional excluded)
        RecipeDetailResponse r1 = recipeService.createAdminRecipe(
                admin.getId(),
                new CreateRecipeRequest(
                        "RCP_SMART_1", "Trứng Chiên Cà Chua", null, null, null, cat.id(), RecipeDifficulty.EASY, 5, 10, 2,
                        List.of(
                                new RecipeIngredientRequest(egg.id(), null, null, new BigDecimal("2.000"), "quả", null, false, 0),
                                new RecipeIngredientRequest(tomato.id(), null, null, new BigDecimal("1.000"), "quả", null, false, 1),
                                new RecipeIngredientRequest(null, "Hành lá", null, new BigDecimal("10.000"), "g", null, true, 2)
                        ),
                        List.of(new CookingStepRequest(1, null, "Chiên trứng với cà chua.", 600, null)),
                        null, null, null
                )
        );
        createdRecipeIds.add(r1.id());
        recipeService.publishRecipe(r1.id(), admin.getId());

        // Recipe 2: Trứng thịt bằm (2 required: egg + pork -> matchRatio = 0.5000 when pantry only has egg + tomato)
        RecipeDetailResponse r2 = recipeService.createAdminRecipe(
                admin.getId(),
                new CreateRecipeRequest(
                        "RCP_SMART_2", "Trứng Hấp Thịt", null, null, null, cat.id(), RecipeDifficulty.EASY, 10, 15, 2,
                        List.of(
                                new RecipeIngredientRequest(egg.id(), null, null, new BigDecimal("2.000"), "quả", null, false, 0),
                                new RecipeIngredientRequest(pork.id(), null, null, new BigDecimal("150.000"), "g", null, false, 1)
                        ),
                        List.of(new CookingStepRequest(1, null, "Hấp cách thủy.", 900, null)),
                        null, null, null
                )
        );
        createdRecipeIds.add(r2.id());
        recipeService.publishRecipe(r2.id(), admin.getId());

        // Recipe 3: Uses disabledIng -> later we disable disabledIng; querying disabledIng ID should not match
        RecipeDetailResponse r3 = recipeService.createAdminRecipe(
                admin.getId(),
                new CreateRecipeRequest(
                        "RCP_SMART_3", "Món Bí Mật", null, null, null, cat.id(), RecipeDifficulty.EASY, 5, 5, 1,
                        List.of(new RecipeIngredientRequest(disabledIng.id(), null, null, BigDecimal.ONE, "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, null, "Nấu.", 60, null)),
                        null, null, null
                )
        );
        createdRecipeIds.add(r3.id());
        recipeService.publishRecipe(r3.id(), admin.getId());
        ingredientService.updateStatus(disabledIng.id(), false);

        // Pantry has egg (by ID), "ca chua" (by Vietnamese unaccented name), and disabledIng ID (ignored because inactive)
        SqlCaptureInspector.clear();
        Page<SmartIngredientSearchResult> defaultResult = recipeService.smartSearchPublishedRecipes(
                new SmartIngredientSearchRequest(List.of(egg.id(), disabledIng.id()), List.of("ca chua"), false),
                PageRequest.of(0, 10)
        );
        int smartSqlCount = SqlCaptureInspector.snapshot().size();

        assertThat(defaultResult.getContent()).hasSize(2);
        assertThat(defaultResult.getContent().get(0).recipe().recipeCode()).isEqualTo("RCP_SMART_1");
        assertThat(defaultResult.getContent().get(0).matchedCount()).isEqualTo(2);
        assertThat(defaultResult.getContent().get(0).totalRequiredIngredients()).isEqualTo(2);
        assertThat(defaultResult.getContent().get(0).missingCount()).isZero();
        assertThat(defaultResult.getContent().get(0).matchRatio()).isEqualByComparingTo("1.0000");

        assertThat(defaultResult.getContent().get(1).recipe().recipeCode()).isEqualTo("RCP_SMART_2");
        assertThat(defaultResult.getContent().get(1).matchRatio()).isEqualByComparingTo("0.5000");
        assertThat(defaultResult.getContent().get(1).missingIngredients()).containsExactly("Thịt heo");
        assertThat(smartSqlCount).isLessThanOrEqualTo(8); // +1 constant IN query for recipe_engagement_stats (V12)

        // OPD-04: optional ingredients remain excluded from denominator even if includeOptionalIngredients=true
        Page<SmartIngredientSearchResult> withOptional = recipeService.smartSearchPublishedRecipes(
                new SmartIngredientSearchRequest(List.of(egg.id(), tomato.id()), List.of(), true),
                PageRequest.of(0, 10)
        );
        assertThat(withOptional.getContent().get(0).recipe().recipeCode()).isEqualTo("RCP_SMART_1");
        assertThat(withOptional.getContent().get(0).totalRequiredIngredients()).isEqualTo(2);
        assertThat(withOptional.getContent().get(0).missingIngredients()).isEmpty();
        assertThat(withOptional.getContent().get(0).matchRatio()).isEqualByComparingTo("1.0000");

        // Exact canonical name of inactive linked ingredient must NOT bypass status via SQL free-text fallback
        Page<SmartIngredientSearchResult> inactiveByName = recipeService.smartSearchPublishedRecipes(
                new SmartIngredientSearchRequest(List.of(), List.of("Gia vị bí mật"), false),
                PageRequest.of(0, 10)
        );
        assertThat(inactiveByName.getContent()).isEmpty();
    }

    @Test
    void shouldSerializeConcurrentPublishAndRejectUnderPostgresForUpdateLock() throws Exception {
        User author = createTrackedUser("author.race@cookly.vn", "author_race");
        User admin = createTrackedUser("admin.race@cookly.vn", "admin_race");
        CategoryResponse cat = createTrackedCategory("RACE_CAT", "Món Đua");

        RecipeDetailResponse created = recipeService.createUserRecipe(
                author.getId(),
                new CreateRecipeRequest(
                        null,
                        "Món Kiểm Tra Đồng Thời",
                        null,
                        null,
                        null,
                        cat.id(),
                        RecipeDifficulty.MEDIUM,
                        10,
                        20,
                        2,
                        List.of(new RecipeIngredientRequest(null, "Thịt gà", null, new BigDecimal("500.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, null, "Chế biến.", 600, null)),
                        null,
                        null,
                        null
                )
        );
        createdRecipeIds.add(created.id());
        recipeService.submitForReview(created.id(), author.getId());

        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<String> publishTask = () -> {
                readyLatch.countDown();
                startLatch.await(5, TimeUnit.SECONDS);
                try {
                    recipeService.publishRecipe(created.id(), admin.getId());
                    return "PUBLISHED";
                } catch (UnprocessableEntityException ex) {
                    return "REJECTED_BY_STATE:" + ex.getErrorCode();
                }
            };
            Callable<String> rejectTask = () -> {
                readyLatch.countDown();
                startLatch.await(5, TimeUnit.SECONDS);
                try {
                    recipeService.rejectRecipe(created.id(), admin.getId(), new RejectRecipeRequest("Không đạt chuẩn"));
                    return "REJECTED";
                } catch (UnprocessableEntityException ex) {
                    return "REJECTED_BY_STATE:" + ex.getErrorCode();
                }
            };

            Future<String> publishFuture = executor.submit(publishTask);
            Future<String> rejectFuture = executor.submit(rejectTask);
            assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
            startLatch.countDown();

            String res1 = publishFuture.get(10, TimeUnit.SECONDS);
            String res2 = rejectFuture.get(10, TimeUnit.SECONDS);

            assertThat(List.of(res1, res2))
                    .anyMatch(r -> r.equals("PUBLISHED") || r.equals("REJECTED"))
                    .anyMatch(r -> r.equals("REJECTED_BY_STATE:INVALID_RECIPE_STATE_TRANSITION"));
        } finally {
            executor.shutdownNow();
        }
    }

    private CategoryResponse createTrackedCategory(String code, String name) {
        CategoryResponse created = categoryService.create(
                new CreateCategoryRequest(code, name, null, null, null, null, 1, true)
        );
        createdCategoryIds.add(created.id());
        return created;
    }

    private IngredientResponse createTrackedIngredient(
            String code,
            String name,
            String defaultUnit,
            List<String> allowedUnits
    ) {
        IngredientResponse created = ingredientService.create(
                new CreateIngredientRequest(code, name, "OTHER", defaultUnit, allowedUnits, null, null, true)
        );
        createdIngredientIds.add(created.id());
        return created;
    }

    private User createTrackedUser(String email, String username) {
        User saved = userRepository.saveAndFlush(new User(email, username, "$2a$10$hash", "Chef " + username));
        createdUserIds.add(saved.getId());
        return saved;
    }
}
