package com.cookly.recipe.repository;

import com.cookly.category.entity.Category;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.config.JpaAuditingConfig;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.recipe.entity.CookingStep;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImage;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeNutrition;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.hibernate.Hibernate;
import org.hibernate.SessionFactory;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(JpaAuditingConfig.class)
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.recipe.repository.RecipePersistenceIntegrationTest$SqlCaptureInspector"
})
class RecipePersistenceIntegrationTest {

    public static class SqlCaptureInspector implements StatementInspector {
        private static final List<String> STATEMENTS = new ArrayList<>();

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
    private RecipeRepository recipeRepository;

    @Autowired
    private RecipeIngredientRepository recipeIngredientRepository;

    @Autowired
    private CookingStepRepository cookingStepRepository;

    @Autowired
    private RecipeImageRepository recipeImageRepository;

    @Autowired
    private RecipeNutritionRepository recipeNutritionRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private IngredientRepository ingredientRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldPersistFullRecipeAggregateAndPreserveLazyAssociationsOnReload() {
        Category category = saveCategory("PHO_BUN", "Phở & Bún", "pho-bun");
        User author = saveUser("chef.pho@cookly.vn", "chef_pho");
        User reviewer = saveUser("editor.cookly@cookly.vn", "editor_cookly");
        Ingredient beef = saveIngredient("THIT_BO", "Thịt bò thăn", "thit bo than", "MEAT", "g");

        Recipe recipe = new Recipe(
                "REC-PHO-001",
                "Phở Bò Hà Nội",
                "pho-bo-ha-noi",
                category,
                author,
                RecipeDifficulty.MEDIUM,
                30,
                180,
                4,
                RecipeSourceType.MANUAL
        );
        recipe.setSummary("Hương vị truyền thống nước dùng trong ngọt thanh.");
        recipe.setDescription("Ninh xương bò với gừng nướng, hành tây và thảo quả.");
        recipe.setStatus(RecipeStatus.PUBLISHED);
        recipe.setReviewedBy(reviewer);
        recipe.setReviewedAt(Instant.parse("2026-01-01T08:00:00Z"));
        recipe.setPublishedAt(Instant.parse("2026-01-01T09:00:00Z"));

        RecipeIngredient riCatalog = new RecipeIngredient(
                null, beef, "Thịt bò tái", "Thịt chính",
                new BigDecimal("350.125"), "g", "Thái thật mỏng", false, 0
        );
        RecipeIngredient riFreeText = new RecipeIngredient(
                null, null, "Hành lá chẻ", "Rau thơm",
                null, null, "Tùy khẩu vị", true, 1
        );
        recipe.addIngredient(riCatalog);
        recipe.addIngredient(riFreeText);

        CookingStep step1 = new CookingStep(
                null, 1, "Nướng gia vị", "Nướng gừng, hành tím trên bếp lửa đến khi dậy mùi thơm.",
                600, "Không để cháy đen vỏ gừng"
        );
        CookingStep step2 = new CookingStep(
                null, 2, "Ninh nước dùng", "Hầm xương ống ở lửa nhỏ, thường xuyên hớt bọt.",
                10800, null
        );
        recipe.addCookingStep(step1);
        recipe.addCookingStep(step2);

        RecipeImage coverImage = new RecipeImage(
                null, RecipeImageType.COVER, null, "cookly/pho/cover",
                "https://cdn.example.com/pho-cover.jpg", "Tô phở bò nóng", true, 0
        );
        RecipeImage galleryImage = new RecipeImage(
                null, RecipeImageType.GALLERY, null, "cookly/pho/gallery-1",
                "https://cdn.example.com/pho-gallery-1.jpg", "Góc cận nước dùng", false, 1
        );
        RecipeImage step1Image = new RecipeImage(
                null, RecipeImageType.STEP, step1, "cookly/pho/step-1",
                "https://cdn.example.com/pho-step-1.jpg", "Nướng gừng và hành", false, 2
        );
        recipe.addImage(coverImage);
        recipe.addImage(galleryImage);
        recipe.addImage(step1Image);

        Recipe saved = recipeRepository.saveAndFlush(recipe);
        UUID recipeId = saved.getId();
        assertThat(recipeId).isNotNull();

        RecipeNutrition nutrition = new RecipeNutrition(
                saved,
                485,
                new BigDecimal("32.45"),
                new BigDecimal("54.20"),
                new BigDecimal("14.80"),
                new BigDecimal("2.10"),
                new BigDecimal("4.55"),
                new BigDecimal("950.25"),
                "1 tô"
        );
        RecipeNutrition savedNutrition = recipeNutritionRepository.saveAndFlush(nutrition);
        assertThat(savedNutrition.getRecipeId()).isEqualTo(recipeId);
        assertThat(savedNutrition.getId()).isEqualTo(recipeId);
        assertThat(savedNutrition.isNew()).isFalse();
        entityManager.clear();

        Recipe reloaded = recipeRepository.findByIdAndDeletedAtIsNull(recipeId).orElseThrow();
        assertThat(reloaded.getRecipeCode()).isEqualTo("REC-PHO-001");
        assertThat(reloaded.getStatus()).isEqualTo(RecipeStatus.PUBLISHED);
        assertThat(reloaded.getCreatedAt()).isNotNull();
        assertThat(reloaded.getUpdatedAt()).isNotNull();

        assertThat(Hibernate.isInitialized(reloaded.getCategory())).isFalse();
        assertThat(Hibernate.isInitialized(reloaded.getAuthor())).isFalse();
        assertThat(Hibernate.isInitialized(reloaded.getReviewedBy())).isFalse();
        assertThat(Hibernate.isInitialized(reloaded.getRecipeIngredients())).isFalse();
        assertThat(Hibernate.isInitialized(reloaded.getCookingSteps())).isFalse();
        assertThat(Hibernate.isInitialized(reloaded.getRecipeImages())).isFalse();

        List<RecipeIngredient> ingredients = recipeIngredientRepository.findAllByRecipeIdOrderBySortOrderAsc(recipeId);
        assertThat(ingredients).hasSize(2);
        assertThat(ingredients.get(0).getQuantity()).isEqualByComparingTo("350.125");
        assertThat(ingredients.get(0).getIngredient().getId()).isEqualTo(beef.getId());
        assertThat(ingredients.get(1).getIngredient()).isNull();
        assertThat(ingredients.get(1).getQuantity()).isNull();
        assertThat(ingredients.get(1).isOptional()).isTrue();

        List<CookingStep> steps = cookingStepRepository.findAllByRecipeIdOrderByStepNumberAsc(recipeId);
        assertThat(steps).extracting(CookingStep::getStepNumber).containsExactly(1, 2);
        assertThat(cookingStepRepository.findByRecipeIdAndStepNumber(recipeId, 2)).isPresent();

        List<RecipeImage> images = recipeImageRepository.findAllByRecipeIdOrderBySortOrderAsc(recipeId);
        assertThat(images).hasSize(3);
        assertThat(images.get(2).getImageType()).isEqualTo(RecipeImageType.STEP);
        assertThat(images.get(2).getCookingStep().getId()).isEqualTo(step1.getId());
        assertThat(recipeImageRepository.findByRecipeIdAndPrimaryTrue(recipeId))
                .map(RecipeImage::getId)
                .contains(coverImage.getId());

        RecipeNutrition loadedNutrition = recipeNutritionRepository.findByRecipeId(recipeId).orElseThrow();
        assertThat(loadedNutrition.getRecipeId()).isEqualTo(recipeId);
        assertThat(loadedNutrition.isNew()).isFalse();
        assertThat(loadedNutrition.getCalories()).isEqualTo(485);
        assertThat(loadedNutrition.getProteinG()).isEqualByComparingTo("32.45");
        assertThat(loadedNutrition.getSodiumMg()).isEqualByComparingTo("950.25");
        assertThat(loadedNutrition.getCreatedAt()).isNotNull();
        assertThat(loadedNutrition.getUpdatedAt()).isNotNull();
    }

    @Test
    void shouldRejectStepImageWithoutCookingStepInPostgres() {
        Recipe recipe = saveSimpleRecipe("REC-IMG-01", "Món 1", "mon-1");

        RecipeImage invalidStepImage = new RecipeImage(
                recipe,
                RecipeImageType.STEP,
                null,
                "cookly/err/no-step",
                "https://cdn.example.com/no-step.jpg",
                null,
                false,
                0
        );

        assertThatThrownBy(() -> recipeImageRepository.saveAndFlush(invalidStepImage))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldRejectCoverOrGalleryImageWithCookingStepInPostgres() {
        Recipe recipe = saveSimpleRecipe("REC-IMG-02", "Món 2", "mon-2");
        CookingStep step = cookingStepRepository.saveAndFlush(
                new CookingStep(recipe, 1, "Sơ chế", "Rửa sạch nguyên liệu", null, null)
        );

        RecipeImage invalidCover = new RecipeImage(
                recipe,
                RecipeImageType.COVER,
                step,
                "cookly/err/cover-with-step",
                "https://cdn.example.com/cover-step.jpg",
                null,
                true,
                0
        );

        assertThatThrownBy(() -> recipeImageRepository.saveAndFlush(invalidCover))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldRejectStepImageLinkedToForeignRecipeStepViaCompositeForeignKey() {
        Category cat = saveCategory("CAT_FK", "Món Xào", "mon-xao");
        User author = saveUser("fk.chef@cookly.vn", "fk_chef");

        Recipe recipeA = recipeRepository.saveAndFlush(new Recipe(
                "REC-FK-A", "Món A", "mon-a", cat, author, RecipeDifficulty.EASY, 10, 10, 2, null
        ));
        Recipe recipeB = recipeRepository.saveAndFlush(new Recipe(
                "REC-FK-B", "Món B", "mon-b", cat, author, RecipeDifficulty.EASY, 10, 10, 2, null
        ));
        CookingStep stepOfRecipeB = cookingStepRepository.saveAndFlush(
                new CookingStep(recipeB, 1, "Bước của B", "Xào nhanh tay", 120, null)
        );

        RecipeImage crossRecipeImage = new RecipeImage(
                recipeA,
                RecipeImageType.STEP,
                stepOfRecipeB,
                "cookly/err/cross-recipe-step",
                "https://cdn.example.com/cross.jpg",
                null,
                false,
                0
        );

        assertThatThrownBy(() -> recipeImageRepository.saveAndFlush(crossRecipeImage))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldEnforceSinglePrimaryImagePerRecipeInPostgres() {
        Recipe recipe = saveSimpleRecipe("REC-IMG-PRIM", "Món chính", "mon-chinh-prim");

        recipeImageRepository.saveAndFlush(new RecipeImage(
                recipe, RecipeImageType.COVER, null, "id-1", "https://cdn.example.com/1.jpg", null, true, 0
        ));

        RecipeImage secondPrimary = new RecipeImage(
                recipe, RecipeImageType.GALLERY, null, "id-2", "https://cdn.example.com/2.jpg", null, true, 1
        );

        assertThatThrownBy(() -> recipeImageRepository.saveAndFlush(secondPrimary))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldEnforceUniqueStepNumberPerRecipeInPostgres() {
        Recipe recipe = saveSimpleRecipe("REC-STEP-UQ", "Canh Bí", "canh-bi");
        cookingStepRepository.saveAndFlush(new CookingStep(recipe, 1, "Bước 1", "Thái bí", 60, null));

        CookingStep duplicateStepNumber = new CookingStep(recipe, 1, "Bước trùng", "Đun nước", 120, null);

        assertThatThrownBy(() -> cookingStepRepository.saveAndFlush(duplicateStepNumber))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldEnforceCaseInsensitivePartialUniqueSlugAndAllowReuseAfterSoftDelete() {
        Category cat = saveCategory("CAT_SLUG", "Món Nướng", "mon-nuong");
        User author = saveUser("slug.chef@cookly.vn", "slug_chef");

        Recipe first = recipeRepository.saveAndFlush(new Recipe(
                "REC-SLUG-1", "Sườn Nướng", "suon-nuong", cat, author, RecipeDifficulty.MEDIUM, 15, 25, 2, null
        ));

        Recipe duplicateActive = new Recipe(
                "REC-SLUG-2", "Sườn Nướng Khác", "SUON-NUONG", cat, author, RecipeDifficulty.EASY, 10, 20, 2, null
        );
        assertThatThrownBy(() -> recipeRepository.saveAndFlush(duplicateActive))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldAllowSlugReuseAfterSoftDelete() {
        Category cat = saveCategory("CAT_REUSE", "Món Hấp", "mon-hap");
        User author = saveUser("reuse.chef@cookly.vn", "reuse_chef");

        Recipe original = recipeRepository.saveAndFlush(new Recipe(
                "REC-REUSE-1", "Cá Hấp", "ca-hap-giam-beo", cat, author, RecipeDifficulty.EASY, 10, 20, 2, null
        ));
        original.softDelete(Instant.now());
        recipeRepository.saveAndFlush(original);
        entityManager.clear();

        Recipe recreated = recipeRepository.saveAndFlush(new Recipe(
                "REC-REUSE-2", "Cá Hấp Mới", "ca-hap-giam-beo", cat, author, RecipeDifficulty.EASY, 10, 20, 2, null
        ));

        assertThat(recreated.getId()).isNotEqualTo(original.getId());
        assertThat(recipeRepository.findBySlugIgnoreCaseAndDeletedAtIsNull("CA-HAP-GIAM-BEO"))
                .map(Recipe::getId)
                .contains(recreated.getId());
    }

    @Test
    void shouldKeepRecipeCodeGloballyUniqueEvenAfterSoftDelete() {
        Category cat = saveCategory("CAT_CODE", "Món Kho", "mon-kho");
        User author = saveUser("code.chef@cookly.vn", "code_chef");

        Recipe original = recipeRepository.saveAndFlush(new Recipe(
                "REC-GLOBAL-001", "Thịt Kho Tàu", "thit-kho-tau", cat, author, RecipeDifficulty.MEDIUM, 15, 60, 4, null
        ));
        original.softDelete(Instant.now());
        recipeRepository.saveAndFlush(original);
        entityManager.clear();

        assertThat(recipeRepository.findByRecipeCodeIgnoreCase("rec-global-001")).isPresent();
        assertThat(recipeRepository.findByRecipeCodeIgnoreCaseAndDeletedAtIsNull("rec-global-001")).isEmpty();

        Recipe reuseCode = new Recipe(
                "REC-GLOBAL-001", "Thịt Kho Mới", "thit-kho-moi", cat, author, RecipeDifficulty.MEDIUM, 15, 60, 4, null
        );
        assertThatThrownBy(() -> recipeRepository.saveAndFlush(reuseCode))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldAcceptArchivedStatusAndRejectUnknownStatusViaPostgresCheckConstraint() {
        Category cat = saveCategory("CAT_CHK_STATUS", "Món Chay", "mon-chay");
        User author = saveUser("chk.status@cookly.vn", "chk_status");

        int inserted = entityManager.createNativeQuery(
                        """
                        INSERT INTO recipes (
                            id, recipe_code, title, slug, category_id, author_id,
                            difficulty, prep_time_minutes, cook_time_minutes, servings, status, source_type
                        ) VALUES (
                            gen_random_uuid(), 'REC-ARCHIVED', 'Test Archived', 'test-archived', :catId, :authorId,
                            'EASY', 5, 10, 1, 'ARCHIVED', 'MANUAL'
                        )
                        """
                )
                .setParameter("catId", cat.getId())
                .setParameter("authorId", author.getId())
                .executeUpdate();
        entityManager.flush();
        assertThat(inserted).isEqualTo(1);

        assertThatThrownBy(() -> {
            entityManager.createNativeQuery(
                    """
                    INSERT INTO recipes (
                        id, recipe_code, title, slug, category_id, author_id,
                        difficulty, prep_time_minutes, cook_time_minutes, servings, status, source_type
                    ) VALUES (
                        gen_random_uuid(), 'REC-BOGUS-STATUS', 'Test Bogus', 'test-bogus-status', :catId, :authorId,
                        'EASY', 5, 10, 1, 'INVALID_STATUS', 'MANUAL'
                    )
                    """
            )
                    .setParameter("catId", cat.getId())
                    .setParameter("authorId", author.getId())
                    .executeUpdate();
            entityManager.flush();
        }).isInstanceOf(Exception.class);
    }

    @Test
    void shouldRejectZeroServingsViaPostgresCheckConstraint() {
        Category cat = saveCategory("CAT_CHK_SERV", "Món Gỏi", "mon-goi");
        User author = saveUser("chk.serv@cookly.vn", "chk_serv");

        assertThatThrownBy(() -> {
            entityManager.createNativeQuery(
                    """
                    INSERT INTO recipes (
                        id, recipe_code, title, slug, category_id, author_id,
                        difficulty, prep_time_minutes, cook_time_minutes, servings, status, source_type
                    ) VALUES (
                        gen_random_uuid(), 'REC-ZERO-SERV', 'Zero Servings', 'zero-servings', :catId, :authorId,
                        'EASY', 5, 10, 0, 'DRAFT', 'MANUAL'
                    )
                    """
            )
                    .setParameter("catId", cat.getId())
                    .setParameter("authorId", author.getId())
                    .executeUpdate();
            entityManager.flush();
        }).isInstanceOf(Exception.class);
    }

    @Test
    void shouldRejectZeroIngredientQuantityViaPostgresCheckConstraint() {
        Recipe recipe = saveSimpleRecipe("REC-CHK-QTY", "Gỏi Cuốn", "goi-cuon");

        assertThatThrownBy(() -> {
            entityManager.createNativeQuery(
                    """
                    INSERT INTO recipe_ingredients (
                        id, recipe_id, ingredient_name, quantity, sort_order
                    ) VALUES (
                        gen_random_uuid(), :recipeId, 'Bún tươi', 0, 0
                    )
                    """
            )
                    .setParameter("recipeId", recipe.getId())
                    .executeUpdate();
            entityManager.flush();
        }).isInstanceOf(Exception.class);
    }

    @Test
    void shouldRejectNegativeNutritionCaloriesViaPostgresCheckConstraint() {
        Recipe recipe = saveSimpleRecipe("REC-CHK-CAL", "Chè Đậu Đỏ", "che-dau-do");

        assertThatThrownBy(() -> {
            entityManager.createNativeQuery(
                    """
                    INSERT INTO recipe_nutrition (
                        recipe_id, calories
                    ) VALUES (
                        :recipeId, -10
                    )
                    """
            )
                    .setParameter("recipeId", recipe.getId())
                    .executeUpdate();
            entityManager.flush();
        }).isInstanceOf(Exception.class);
    }

    @Test
    void shouldLoad1And10And30RecipesWithSingleSqlStatementAndZeroNutritionNPlusOne() {
        Category cat = saveCategory("CAT_PERF", "Món Thử", "mon-thu");
        User author = saveUser("perf.chef@cookly.vn", "perf_chef");

        List<UUID> batch1 = seedRecipesWithMixedNutrition(cat, author, 1, "P1");
        entityManager.flush();
        entityManager.clear();

        Statistics stats = entityManager.getEntityManagerFactory()
                .unwrap(SessionFactory.class)
                .getStatistics();
        stats.setStatisticsEnabled(true);

        assertSingleQueryListLoad("POST_FIX_BATCH_1", batch1, stats);

        List<UUID> batch10 = seedRecipesWithMixedNutrition(cat, author, 10, "P10");
        entityManager.flush();
        entityManager.clear();
        assertSingleQueryListLoad("POST_FIX_BATCH_10", batch10, stats);

        List<UUID> batch30 = seedRecipesWithMixedNutrition(cat, author, 30, "P30");
        entityManager.flush();
        entityManager.clear();
        assertSingleQueryListLoad("POST_FIX_BATCH_30", batch30, stats);

        UUID withNutritionId = batch30.get(0);
        UUID withoutNutritionId = batch30.get(1);
        assertThat(recipeNutritionRepository.findByRecipeId(withNutritionId))
                .isPresent()
                .get()
                .satisfies(n -> {
                    assertThat(n.getRecipeId()).isEqualTo(withNutritionId);
                    assertThat(n.getCalories()).isEqualTo(300);
                });
        assertThat(recipeNutritionRepository.findByRecipeId(withoutNutritionId)).isEmpty();

        stats.clear();
        SqlCaptureInspector.clear();
        List<RecipeNutrition> batchNutrition = recipeNutritionRepository.findAllByRecipeIdIn(batch30);
        List<String> batchSqls = SqlCaptureInspector.snapshot();
        assertThat(batchNutrition).hasSize(15);
        assertThat(batchSqls).hasSize(1);
        assertThat(batchSqls.getFirst().toLowerCase()).contains("from recipe_nutrition");
    }

    @Test
    void shouldPersistAndUpdateUnidirectionalSharedPkNutritionWithoutIndependentIdOrPreSelect() {
        Recipe recipe = saveSimpleRecipe("REC-SHARED-PK", "Gà Nướng Mật Ong", "ga-nuong-mat-ong");
        Recipe noNutrition = saveSimpleRecipe("REC-NO-NUT", "Canh Rau Ngót", "canh-rau-ngot");

        Statistics stats = entityManager.getEntityManagerFactory()
                .unwrap(SessionFactory.class)
                .getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        SqlCaptureInspector.clear();

        RecipeNutrition nutrition = new RecipeNutrition(
                recipe,
                610,
                new BigDecimal("42.50"),
                new BigDecimal("28.00"),
                new BigDecimal("35.00"),
                new BigDecimal("1.50"),
                new BigDecimal("12.00"),
                new BigDecimal("740.00"),
                "1 phần"
        );
        RecipeNutrition saved = recipeNutritionRepository.saveAndFlush(nutrition);
        List<String> insertSqls = SqlCaptureInspector.snapshot();

        assertThat(saved.getRecipeId()).isEqualTo(recipe.getId());
        assertThat(saved.getId()).isEqualTo(recipe.getId());
        assertThat(saved.isNew()).isFalse();
        assertThat(insertSqls).hasSize(1);
        assertThat(insertSqls.getFirst().toLowerCase()).startsWith("insert into recipe_nutrition");
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);

        entityManager.clear();

        RecipeNutrition reloaded = recipeNutritionRepository.findByRecipeId(recipe.getId()).orElseThrow();
        assertThat(reloaded.isNew()).isFalse();
        assertThat(reloaded.getCalories()).isEqualTo(610);
        reloaded.setCalories(645);
        recipeNutritionRepository.saveAndFlush(reloaded);
        entityManager.clear();

        RecipeNutrition updated = recipeNutritionRepository.findById(recipe.getId()).orElseThrow();
        assertThat(updated.getCalories()).isEqualTo(645);
        assertThat(recipeNutritionRepository.findByRecipeId(noNutrition.getId())).isEmpty();
    }

    private void assertSingleQueryListLoad(String label, List<UUID> ids, Statistics stats) {
        stats.clear();
        SqlCaptureInspector.clear();

        List<Recipe> loaded = recipeRepository.findAllById(ids);
        List<String> sqls = SqlCaptureInspector.snapshot();
        long nutritionSelects = sqls.stream()
                .filter(s -> s.toLowerCase().contains("from recipe_nutrition"))
                .count();
        long recipeSelects = sqls.stream()
                .filter(s -> s.toLowerCase().contains("from recipes"))
                .count();

        System.out.println("=== " + label + " ===");
        System.out.println("LoadedRecipes=" + loaded.size()
                + ", PreparedStatements=" + stats.getPrepareStatementCount()
                + ", CapturedSqlCount=" + sqls.size()
                + ", EntityFetchCount=" + stats.getEntityFetchCount()
                + ", RecipeSelects=" + recipeSelects
                + ", NutritionSelects=" + nutritionSelects);

        assertThat(loaded).hasSize(ids.size());
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        assertThat(sqls).hasSize(1);
        assertThat(recipeSelects).isEqualTo(1);
        assertThat(nutritionSelects).isZero();
        assertThat(stats.getEntityFetchCount()).isZero();
    }

    private List<UUID> seedRecipesWithMixedNutrition(Category cat, User author, int count, String prefix) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String code = prefix + "-" + i;
            Recipe recipe = recipeRepository.save(new Recipe(
                    code, "Title " + code, code.toLowerCase(),
                    cat, author, RecipeDifficulty.EASY, 5, 10, 2, RecipeSourceType.MANUAL
            ));
            if (i % 2 == 0) {
                recipeNutritionRepository.save(new RecipeNutrition(
                        recipe, 300 + i, new BigDecimal("10.00"), new BigDecimal("30.00"),
                        new BigDecimal("8.00"), null, null, null, "1 phần"
                ));
            }
            ids.add(recipe.getId());
        }
        return ids;
    }

    private Category saveCategory(String code, String name, String slug) {
        return categoryRepository.saveAndFlush(new Category(code, name, slug, null, null, null, 1, true));
    }

    private User saveUser(String email, String username) {
        return userRepository.saveAndFlush(new User(email, username, "$2a$10$hash", "Chef " + username));
    }

    private Ingredient saveIngredient(String code, String name, String normalizedName, String group, String unit) {
        return ingredientRepository.saveAndFlush(
                new Ingredient(code, name, normalizedName, group, unit, List.of(unit), null, null, true)
        );
    }

    private Recipe saveSimpleRecipe(String code, String title, String slug) {
        Category cat = saveCategory("CAT_" + code, "Cat " + code, "cat-" + slug);
        User author = saveUser(slug + "@cookly.vn", "u_" + code.toLowerCase().replace('-', '_'));
        return recipeRepository.saveAndFlush(
                new Recipe(code, title, slug, cat, author, RecipeDifficulty.EASY, 10, 15, 2, RecipeSourceType.MANUAL)
        );
    }
}
