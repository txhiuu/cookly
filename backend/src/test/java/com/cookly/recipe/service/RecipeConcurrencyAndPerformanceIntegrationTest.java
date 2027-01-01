package com.cookly.recipe.service;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.ConflictException;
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
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.recipe.service.RecipeConcurrencyAndPerformanceIntegrationTest$SqlPerfInspector"
})
class RecipeConcurrencyAndPerformanceIntegrationTest {

    public static class SqlPerfInspector implements StatementInspector {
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
    private CategoryService categoryService;

    @Autowired
    private IngredientService ingredientService;

    @MockitoSpyBean
    private TagService tagService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<String> createdTagLowerNames = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupTestData() {
        Mockito.reset(tagService);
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
            for (String lowerTag : createdTagLowerNames) {
                jdbcTemplate.update(
                        "DELETE FROM recipe_tags WHERE tag_id IN (SELECT id FROM tags WHERE LOWER(name) = ?)",
                        lowerTag
                );
                jdbcTemplate.update("DELETE FROM tags WHERE LOWER(name) = ?", lowerTag);
            }
            for (UUID ingredientId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE ingredient_id = ?", ingredientId);
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingredientId);
            }
            for (UUID categoryId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", categoryId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdTagLowerNames.clear();
        createdIngredientIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
        SqlPerfInspector.clear();
    }

    @Test
    void shouldCoordinatePostgresLocksBetweenCreateUserRecipeAndSoftDeleteCasesC1ToC4AndConcurrentTagAndModeration() throws Exception {
        UserResponse author = createUser("conc.author@cookly.vn", "Conc Author");
        UserResponse admin = createAdmin("conc.admin@cookly.vn", "Conc Admin");

        // C1 & C2: RecipeService.createUserRecipe acquires FOR SHARE on Category & Ingredient, blocking Admin softDelete until commit -> 409
        CategoryResponse catC1 = createCategory("CAT_C1", "Món C1");
        IngredientResponse ingC2 = createIngredient("ING_C2", "Nguyên Liệu C2", "g", List.of("g"));
        createdTagLowerNames.add("tag c1");

        CountDownLatch writerLockedAndPaused = new CountDownLatch(1);
        CountDownLatch releaseWriterCommit = new CountDownLatch(1);
        doAnswer(invocation -> {
            writerLockedAndPaused.countDown();
            assertThat(releaseWriterCommit.await(10, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(tagService).resolveTags(anyList());

        try (ExecutorService executor = Executors.newFixedThreadPool(3)) {
            Future<RecipeDetailResponse> createFuture = executor.submit(() -> {
                RecipeDetailResponse res = recipeService.createUserRecipe(
                        author.id(),
                        new CreateRecipeRequest(
                                null, "Món Khóa Chia Sẻ", null, null, null,
                                catC1.id(), RecipeDifficulty.EASY, 10, 15, 2,
                                List.of(new RecipeIngredientRequest(ingC2.id(), null, null, BigDecimal.TEN, "g", null, false, 0)),
                                List.of(new CookingStepRequest(1, null, "Bước 1", null, null)),
                                null, null, List.of("Tag C1")
                        )
                );
                createdRecipeIds.add(res.id());
                return res;
            });

            assertThat(writerLockedAndPaused.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> deleteCatAttempt = executor.submit(() -> {
                try {
                    categoryService.softDelete(catC1.id());
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });
            Future<Throwable> deleteIngAttempt = executor.submit(() -> {
                try {
                    ingredientService.softDelete(ingC2.id());
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });

            waitUntilPostgresLockWaitPresent("from categories");
            waitUntilPostgresLockWaitPresent("from ingredients");
            assertThat(deleteCatAttempt.isDone()).isFalse();
            assertThat(deleteIngAttempt.isDone()).isFalse();

            releaseWriterCommit.countDown();

            assertThat(createFuture.get(10, TimeUnit.SECONDS)).isNotNull();
            assertThat(deleteCatAttempt.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ConflictException.class)
                    .extracting(ex -> ((ConflictException) ex).getErrorCode())
                    .isEqualTo("CATEGORY_IN_USE");
            assertThat(deleteIngAttempt.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ConflictException.class)
                    .extracting(ex -> ((ConflictException) ex).getErrorCode())
                    .isEqualTo("INGREDIENT_IN_USE");
        }

        Mockito.reset(tagService);

        // C3 & C4: Admin softDelete acquires FOR UPDATE first, blocking RecipeService.createUserRecipe until commit -> 404
        CategoryResponse catC3 = createCategory("CAT_C3", "Món C3");
        CategoryResponse catC4Active = createCategory("CAT_C4_OK", "Món C4 Active");
        IngredientResponse ingC4 = createIngredient("ING_C4", "Nguyên Liệu C4", "g", List.of("g"));

        CountDownLatch catDeleteLocked = new CountDownLatch(1);
        CountDownLatch releaseCatDelete = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Void> catDeleteFuture = executor.submit(() -> {
                transactionTemplate.executeWithoutResult(status -> {
                    categoryService.softDelete(catC3.id());
                    catDeleteLocked.countDown();
                    try {
                        assertThat(releaseCatDelete.await(10, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                });
                return null;
            });

            assertThat(catDeleteLocked.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Throwable> writerBlockedOnCat = executor.submit(() -> {
                try {
                    recipeService.createUserRecipe(
                            author.id(),
                            new CreateRecipeRequest(
                                    null, "Bị Chặn Category", null, null, null,
                                    catC3.id(), RecipeDifficulty.EASY, 5, 5, 1,
                                    List.of(), List.of(), null, null, null
                            )
                    );
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });

            waitUntilPostgresLockWaitPresent("from categories");
            assertThat(writerBlockedOnCat.isDone()).isFalse();
            releaseCatDelete.countDown();
            catDeleteFuture.get(10, TimeUnit.SECONDS);
            assertThat(writerBlockedOnCat.get(10, TimeUnit.SECONDS)).isInstanceOf(ResourceNotFoundException.class);
        }

        CountDownLatch ingDeleteLocked = new CountDownLatch(1);
        CountDownLatch releaseIngDelete = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Void> ingDeleteFuture = executor.submit(() -> {
                transactionTemplate.executeWithoutResult(status -> {
                    ingredientService.softDelete(ingC4.id());
                    ingDeleteLocked.countDown();
                    try {
                        assertThat(releaseIngDelete.await(10, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                });
                return null;
            });

            assertThat(ingDeleteLocked.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Throwable> writerBlockedOnIng = executor.submit(() -> {
                try {
                    recipeService.createUserRecipe(
                            author.id(),
                            new CreateRecipeRequest(
                                    null, "Bị Chặn Ingredient", null, null, null,
                                    catC4Active.id(), RecipeDifficulty.EASY, 5, 5, 1,
                                    List.of(new RecipeIngredientRequest(ingC4.id(), null, null, BigDecimal.ONE, "g", null, false, 0)),
                                    List.of(), null, null, null
                            )
                    );
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });

            waitUntilPostgresLockWaitPresent("from ingredients");
            assertThat(writerBlockedOnIng.isDone()).isFalse();
            releaseIngDelete.countDown();
            ingDeleteFuture.get(10, TimeUnit.SECONDS);
            assertThat(writerBlockedOnIng.get(10, TimeUnit.SECONDS)).isInstanceOf(ResourceNotFoundException.class);
        }

        // C5 & C6: Concurrent Tag resolution via two parallel createUserRecipe calls + Concurrent publish vs reject
        createdTagLowerNames.add("bữa trưa nhanh");
        CountDownLatch tagReady = new CountDownLatch(2);
        CountDownLatch tagStart = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<RecipeDetailResponse> createWithSameTag = () -> {
                tagReady.countDown();
                assertThat(tagStart.await(5, TimeUnit.SECONDS)).isTrue();
                RecipeDetailResponse res = recipeService.createUserRecipe(
                        author.id(),
                        new CreateRecipeRequest(
                                null, "Món Song Song " + UUID.randomUUID().toString().substring(0, 6), null, null, null,
                                catC4Active.id(), RecipeDifficulty.EASY, 10, 10, 2,
                                List.of(new RecipeIngredientRequest(null, "Gạo", null, BigDecimal.ONE, "kg", null, false, 0)),
                                List.of(new CookingStepRequest(1, null, "Nấu cơm.", null, null)),
                                null, null, List.of("Bữa Trưa Nhanh")
                        )
                );
                createdRecipeIds.add(res.id());
                return res;
            };
            Future<RecipeDetailResponse> f1 = executor.submit(createWithSameTag);
            Future<RecipeDetailResponse> f2 = executor.submit(createWithSameTag);
            assertThat(tagReady.await(5, TimeUnit.SECONDS)).isTrue();
            tagStart.countDown();

            RecipeDetailResponse r1 = f1.get(10, TimeUnit.SECONDS);
            RecipeDetailResponse r2 = f2.get(10, TimeUnit.SECONDS);
            assertThat(r1.tags()).hasSize(1);
            assertThat(r2.tags()).hasSize(1);
            assertThat(r1.tags().getFirst().id()).isEqualTo(r2.tags().getFirst().id());

            Integer tagCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tags WHERE LOWER(name) = 'bữa trưa nhanh'", Integer.class
            );
            assertThat(tagCount).isEqualTo(1);

            // C5: Concurrent publish vs reject on pending r1
            recipeService.submitForReview(r1.id(), author.id());
            CountDownLatch modReady = new CountDownLatch(2);
            CountDownLatch modStart = new CountDownLatch(1);
            Future<String> pubRes = executor.submit(() -> {
                modReady.countDown();
                modStart.await(5, TimeUnit.SECONDS);
                try {
                    recipeService.publishRecipe(r1.id(), admin.id());
                    return "PUBLISHED";
                } catch (UnprocessableEntityException ex) {
                    return "422:" + ex.getErrorCode();
                }
            });
            Future<String> rejRes = executor.submit(() -> {
                modReady.countDown();
                modStart.await(5, TimeUnit.SECONDS);
                try {
                    recipeService.rejectRecipe(r1.id(), admin.id(), new RejectRecipeRequest("Tranh chấp kiểm duyệt"));
                    return "REJECTED";
                } catch (UnprocessableEntityException ex) {
                    return "422:" + ex.getErrorCode();
                }
            });
            assertThat(modReady.await(5, TimeUnit.SECONDS)).isTrue();
            modStart.countDown();
            List<String> outcomes = List.of(pubRes.get(10, TimeUnit.SECONDS), rejRes.get(10, TimeUnit.SECONDS));
            assertThat(outcomes)
                    .anyMatch(s -> s.equals("PUBLISHED") || s.equals("REJECTED"))
                    .anyMatch(s -> s.equals("422:INVALID_RECIPE_STATE_TRANSITION"));
        }
    }

    @Test
    void shouldMaintainConstantO1SqlCountsWithoutNPlusOneFor1_10_And_30RecipesAndVerifyIndexes() {
        UserResponse admin = createAdmin("perf.admin@cookly.vn", "Perf Admin");
        CategoryResponse category = createCategory("PERF_CAT", "Món Gia Đình");
        IngredientResponse beef = createIngredient("PERF_BEEF", "Thịt bò", "g", List.of("g"));
        createdTagLowerNames.add("dinh dưỡng");
        createdTagLowerNames.add("nhanh gọn");

        List<UUID> seededIds = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            RecipeDetailResponse created = recipeService.createAdminRecipe(
                    admin.id(),
                    new CreateRecipeRequest(
                            "RCP_PERF_" + i,
                            "Công Thức Hiệu Năng " + i,
                            null,
                            "Tóm tắt món số " + i,
                            null,
                            category.id(),
                            RecipeDifficulty.EASY,
                            10,
                            20 + (i % 10),
                            2,
                            List.of(
                                    new RecipeIngredientRequest(beef.id(), null, null, new BigDecimal("250.000"), "g", null, false, 0),
                                    new RecipeIngredientRequest(null, "Tiêu đen", null, BigDecimal.ONE, "g", null, false, 1)
                            ),
                            List.of(
                                    new CookingStepRequest(1, "Sơ chế", "Chuẩn bị nguyên liệu.", 120, null),
                                    new CookingStepRequest(2, "Nấu chín", "Nấu vừa chín tới.", 600, "Giữ lửa vừa")
                            ),
                            List.of(
                                    new RecipeImageRequest(RecipeImageType.COVER, null, "pub/perf-c-" + i, "https://cdn.example/perf-c-" + i + ".jpg", null, true, 0),
                                    new RecipeImageRequest(RecipeImageType.STEP, 2, "pub/perf-s-" + i, "https://cdn.example/perf-s-" + i + ".jpg", null, false, 1)
                            ),
                            new RecipeNutritionRequest(320 + i, new BigDecimal("24.00"), null, null, null, null, null, "1 phần"),
                            List.of("Dinh Dưỡng", "Nhanh Gọn")
                    )
            );
            createdRecipeIds.add(created.id());
            seededIds.add(created.id());
            recipeService.publishRecipe(created.id(), admin.id());
        }

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        // Verify constant O(1) SQL statement count across page sizes 1, 10, 30 on Public Search (including maxCalories + tag)
        RecipeSearchCriteria criteria = RecipeSearchCriteria.forPublic(null, null, null, null, 400, "Dinh Dưỡng");

        int sqlCount1 = measureSqlCount(stats, () -> {
            Page<RecipeSummaryResponse> p = recipeService.searchPublishedRecipes(criteria, PageRequest.of(0, 1));
            assertThat(p.getTotalElements()).isEqualTo(30);
            assertThat(p.getContent()).hasSize(1);
        });
        int sqlCount10 = measureSqlCount(stats, () -> {
            Page<RecipeSummaryResponse> p = recipeService.searchPublishedRecipes(criteria, PageRequest.of(0, 10));
            assertThat(p.getTotalElements()).isEqualTo(30);
            assertThat(p.getContent()).hasSize(10);
        });
        int sqlCount30 = measureSqlCount(stats, () -> {
            Page<RecipeSummaryResponse> p = recipeService.searchPublishedRecipes(criteria, PageRequest.of(0, 30));
            assertThat(p.getTotalElements()).isEqualTo(30);
            assertThat(p.getContent()).hasSize(30);
        });

        System.out.println("PERF_PUBLIC_SEARCH_SQL_COUNTS: size1=" + sqlCount1 + ", size10=" + sqlCount10 + ", size30=" + sqlCount30);
        // Strictly constant O(1): +1 IN query for 1:1 recipe_engagement_stats (V12)
        assertThat(sqlCount1).isLessThanOrEqualTo(8);
        assertThat(sqlCount10).isEqualTo(sqlCount1);
        assertThat(sqlCount30).isEqualTo(sqlCount1);

        // Admin List size 30 -> O(1)
        int sqlAdminList30 = measureSqlCount(stats, () -> {
            Page<RecipeSummaryResponse> p = recipeService.searchAdminRecipes(
                    new RecipeSearchCriteria(null, null, null, null, null, null, null, admin.id(), null),
                    PageRequest.of(0, 30)
            );
            assertThat(p.getContent()).hasSize(30);
        });
        System.out.println("PERF_ADMIN_LIST_30_SQL_COUNT=" + sqlAdminList30);
        assertThat(sqlAdminList30).isLessThanOrEqualTo(8);

        // Smart Ingredient Search across 30 published recipes -> O(1)
        int sqlSmartSearch30 = measureSqlCount(stats, () -> {
            Page<SmartIngredientSearchResult> smart = recipeService.smartSearchPublishedRecipes(
                    new SmartIngredientSearchRequest(List.of(beef.id()), List.of(), false),
                    PageRequest.of(0, 30)
            );
            assertThat(smart.getTotalElements()).isEqualTo(30);
            assertThat(smart.getContent()).hasSize(30);
        });
        System.out.println("PERF_SMART_SEARCH_30_SQL_COUNT=" + sqlSmartSearch30);
        assertThat(sqlSmartSearch30).isLessThanOrEqualTo(8);

        // Public Detail, Admin Detail & Cooking Mode -> bounded single-recipe hydration without N+1
        UUID sampleId = seededIds.getFirst();
        int sqlPublicDetail = measureSqlCount(stats, () -> {
            RecipeDetailResponse d = recipeService.getPublishedRecipeDetail(sampleId.toString());
            assertThat(d.ingredients()).hasSize(2);
            assertThat(d.cookingSteps()).hasSize(2);
            assertThat(d.images()).hasSize(2);
            assertThat(d.tags()).hasSize(2);
            assertThat(d.nutrition()).isNotNull();
        });
        int sqlAdminDetail = measureSqlCount(stats, () -> {
            RecipeDetailResponse d = recipeService.getAdminRecipeDetail(sampleId);
            assertThat(d.reviewedBy()).isNotNull();
        });
        int sqlCookingMode = measureSqlCount(stats, () -> {
            CookingModeResponse c = recipeService.getCookingMode(sampleId);
            assertThat(c.steps()).hasSize(2);
            assertThat(c.steps().get(1).images()).hasSize(1);
        });
        System.out.println("PERF_SINGLE_READ_SQL_COUNTS: publicDetail=" + sqlPublicDetail
                + ", adminDetail=" + sqlAdminDetail + ", cookingMode=" + sqlCookingMode);
        assertThat(sqlPublicDetail).isLessThanOrEqualTo(7);
        assertThat(sqlAdminDetail).isLessThanOrEqualTo(7);
        assertThat(sqlCookingMode).isLessThanOrEqualTo(4);

        // Verify PostgreSQL indexes exist and execute EXPLAIN cleanly (on 30-row test table planner may choose Seq Scan or Index)
        List<String> indexNames = jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename IN "
                        + "('recipes','recipe_ingredients','cooking_steps','recipe_images','recipe_nutrition','recipe_tags')",
                String.class
        );
        assertThat(indexNames).contains(
                "idx_recipes_public_catalog",
                "idx_recipes_title_trgm",
                "idx_recipes_difficulty_cook_time",
                "idx_recipe_ingredients_recipe_sort",
                "idx_recipe_images_recipe_sort",
                "recipe_nutrition_pkey",
                "idx_recipe_tags_tag_id"
        );

        List<String> publicExplain = jdbcTemplate.queryForList(
                "EXPLAIN SELECT id, title FROM recipes WHERE status = 'PUBLISHED' AND deleted_at IS NULL ORDER BY published_at DESC LIMIT 20",
                String.class
        );
        List<String> trgmExplain = jdbcTemplate.queryForList(
                "EXPLAIN SELECT id, title FROM recipes WHERE title ILIKE '%Hiệu Năng%'",
                String.class
        );
        System.out.println("EXPLAIN_PUBLIC_CATALOG: " + String.join(" | ", publicExplain));
        System.out.println("EXPLAIN_TRGM_TITLE: " + String.join(" | ", trgmExplain));
        assertThat(publicExplain).isNotEmpty();
        assertThat(trgmExplain).isNotEmpty();
    }

    private int measureSqlCount(Statistics stats, Runnable action) {
        stats.clear();
        SqlPerfInspector.clear();
        action.run();
        return SqlPerfInspector.snapshot().size();
    }

    private void waitUntilPostgresLockWaitPresent(String tableClause) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadlineNanos) {
            Integer waiting = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM pg_stat_activity
                    WHERE datname = current_database()
                      AND pid <> pg_backend_pid()
                      AND state = 'active'
                      AND wait_event_type = 'Lock'
                      AND LOWER(query) LIKE ?
                    """,
                    Integer.class,
                    "%" + tableClause + "%"
            );
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Timed out waiting for PostgreSQL Lock wait on: " + tableClause);
    }

    private UserResponse createUser(String email, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, "StrongPass!99", fullName));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String fullName) {
        UserResponse created = createUser(email, fullName);
        userService.assignRole(created.id(), RoleName.ADMIN);
        return created;
    }

    private CategoryResponse createCategory(String code, String name) {
        CategoryResponse created = categoryService.create(
                new CreateCategoryRequest(code, name, null, null, null, null, 1, true)
        );
        createdCategoryIds.add(created.id());
        return created;
    }

    private IngredientResponse createIngredient(String code, String name, String defaultUnit, List<String> allowedUnits) {
        IngredientResponse created = ingredientService.create(
                new CreateIngredientRequest(code, name, "MEAT_SEAFOOD", defaultUnit, allowedUnits, null, null, true)
        );
        createdIngredientIds.add(created.id());
        return created;
    }
}
