package com.cookly.recipe.service;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.entity.Category;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.entity.RecipeTag;
import com.cookly.recipe.entity.Tag;
import com.cookly.recipe.repository.RecipeIngredientRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.repository.RecipeTagRepository;
import com.cookly.recipe.repository.TagRepository;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import org.hibernate.Hibernate;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.recipe.service.TagAndReferenceIntegrityIntegrationTest$SqlLockInspector"
})
class TagAndReferenceIntegrityIntegrationTest {

    public static class SqlLockInspector implements StatementInspector {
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
    private TagService tagService;

    @Autowired
    private TagRepository tagRepository;

    @Autowired
    private RecipeTagRepository recipeTagRepository;

    @Autowired
    private RecipeRepository recipeRepository;

    @Autowired
    private RecipeIngredientRepository recipeIngredientRepository;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private IngredientRepository ingredientRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdTagIds = new CopyOnWriteArrayList<>();
    private final List<String> createdTagLowerNames = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupTestData() {
        transactionTemplate.executeWithoutResult(status -> {
            com.cookly.support.TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(
                    jdbcTemplate,
                    createdRecipeIds,
                    createdUserIds
            );
            if (!createdRecipeIds.isEmpty()) {
                for (UUID recipeId : createdRecipeIds) {
                    jdbcTemplate.update("DELETE FROM recipe_tags WHERE recipe_id = ?", recipeId);
                    jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE recipe_id = ?", recipeId);
                    jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", recipeId);
                }
            }
            for (UUID tagId : createdTagIds) {
                jdbcTemplate.update("DELETE FROM recipe_tags WHERE tag_id = ?", tagId);
                jdbcTemplate.update("DELETE FROM tags WHERE id = ?", tagId);
            }
            for (String lowerName : createdTagLowerNames) {
                jdbcTemplate.update(
                        "DELETE FROM recipe_tags WHERE tag_id IN (SELECT id FROM tags WHERE LOWER(name) = ?)",
                        lowerName
                );
                jdbcTemplate.update("DELETE FROM tags WHERE LOWER(name) = ?", lowerName);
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
        createdTagIds.clear();
        createdTagLowerNames.clear();
        createdCategoryIds.clear();
        createdIngredientIds.clear();
        createdUserIds.clear();
        SqlLockInspector.clear();
    }

    @Test
    void shouldCreateResolveDeduplicateTagsAndEnforceUniqueConstraintsAndSlugCollisions() {
        createdTagLowerNames.add("đồ ăn sáng");
        createdTagLowerNames.add("món chay");

        Tag created = tagService.resolveOrCreate("  Đồ   Ăn   Sáng ");
        createdTagIds.add(created.getId());
        assertThat(created.getId()).isNotNull();
        assertThat(created.getName()).isEqualTo("Đồ Ăn Sáng");
        assertThat(created.getSlug()).isEqualTo("do-an-sang");
        assertThat(created.getCreatedAt()).isNotNull();
        assertThat(created.getUpdatedAt()).isNotNull();

        Tag reused = tagService.resolveOrCreate("đồ ăn sáng");
        assertThat(reused.getId()).isEqualTo(created.getId());

        List<Tag> resolved = tagService.resolveTags(List.of("Món Chay", "  món   chay ", "Đồ Ăn Sáng"));
        resolved.forEach(tag -> createdTagIds.add(tag.getId()));
        assertThat(resolved).hasSize(2);
        assertThat(resolved.get(0).getSlug()).isEqualTo("mon-chay");
        assertThat(resolved.get(1).getId()).isEqualTo(created.getId());

        assertThatThrownBy(() -> tagService.resolveOrCreate("Do An Sang"))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("TAG_SLUG_CONFLICT");

        assertThatThrownBy(() -> tagRepository.saveAndFlush(new Tag("đồ ăn sáng", "unique-slug-check")))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> tagRepository.saveAndFlush(new Tag("Khác Tên", "do-an-sang")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldResolveConcurrentSameTagCreationWithoutDuplicateOrAbortedTransactionFailure() throws Exception {
        String tagName = "Ăn Vặt Cuối Tuần";
        createdTagLowerNames.add(tagName.toLowerCase());

        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<UUID> task = () -> {
                readyLatch.countDown();
                assertThat(startLatch.await(5, TimeUnit.SECONDS)).isTrue();
                return tagService.resolveOrCreate(tagName).getId();
            };
            Future<UUID> f1 = executor.submit(task);
            Future<UUID> f2 = executor.submit(task);
            assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
            startLatch.countDown();

            UUID id1 = f1.get(10, TimeUnit.SECONDS);
            UUID id2 = f2.get(10, TimeUnit.SECONDS);
            assertThat(id1).isNotNull().isEqualTo(id2);
            createdTagIds.add(id1);
        }

        Integer rowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tags WHERE LOWER(name) = LOWER(?)",
                Integer.class,
                tagName
        );
        assertThat(rowCount).isEqualTo(1);
    }

    @Test
    void shouldPersistRecipeTagCompositeKeyStayLazyAndAvoidDeletingTagOnAssociationRemoval() {
        Category cat = createTrackedCategory("CAT_RTAG", "Món Cuốn");
        Ingredient ing = createTrackedIngredient("ING_RTAG", "Bánh Tráng");
        User author = createTrackedUser("rtag@cookly.vn", "rtag_chef");
        createdTagLowerNames.add("cuốn tươi");
        Tag tag = tagService.resolveOrCreate("Cuốn Tươi");
        createdTagIds.add(tag.getId());

        UUID recipeId = transactionTemplate.execute(status -> {
            Recipe recipe = new Recipe(
                    "REC-RTAG-1", "Gỏi Cuốn Tôm Thịt", "goi-cuon-tom-thit",
                    cat, author, RecipeDifficulty.EASY, 15, 5, 2, RecipeSourceType.MANUAL
            );
            recipe.addIngredient(new RecipeIngredient(
                    recipe, ing, "Bánh tráng", null, new BigDecimal("100.000"), "g", null, false, 0
            ));
            recipe.addTag(tag);
            recipe.addTag(tag);
            Recipe saved = recipeRepository.saveAndFlush(recipe);
            createdRecipeIds.add(saved.getId());
            return saved.getId();
        });

        transactionTemplate.executeWithoutResult(status -> {
            Recipe loaded = recipeRepository.findByIdAndDeletedAtIsNull(recipeId).orElseThrow();
            assertThat(Hibernate.isInitialized(loaded.getRecipeTags())).isFalse();

            List<RecipeTag> associations = recipeTagRepository.findAllWithTagByRecipeId(recipeId);
            assertThat(associations).hasSize(1);
            assertThat(associations.getFirst().getId().getRecipeId()).isEqualTo(recipeId);
            assertThat(associations.getFirst().getId().getTagId()).isEqualTo(tag.getId());
            assertThat(associations.getFirst().getCreatedAt()).isNotNull();
            assertThat(associations.getFirst().isNew()).isFalse();
            assertThat(recipeTagRepository.existsByIdRecipeIdAndIdTagId(recipeId, tag.getId())).isTrue();
        });

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            Recipe managedRecipe = recipeRepository.getReferenceById(recipeId);
            Tag managedTag = tagRepository.getReferenceById(tag.getId());
            recipeTagRepository.saveAndFlush(new RecipeTag(managedRecipe, managedTag));
        })).isInstanceOf(DataIntegrityViolationException.class);

        transactionTemplate.executeWithoutResult(status -> {
            recipeTagRepository.deleteAllByRecipeId(recipeId);
        });

        assertThat(recipeTagRepository.existsByIdTagId(tag.getId())).isFalse();
        assertThat(tagRepository.findById(tag.getId())).isPresent();
    }

    @Test
    void shouldBlockCategoryAndIngredientSoftDeleteAcrossAllNonDeletedStatusesAndAllowAfterRecipeSoftDelete() {
        Category draftCategory = createTrackedCategory("CAT_DRAFT_REF", "Bữa Phụ");
        Category publishedCategory = createTrackedCategory("CAT_PUB_REF", "Món Nước Đặc Biệt");
        Ingredient rejectedRecipeIngredient = createTrackedIngredient("ING_REJ_REF", "Sa Tế Tôm");
        Ingredient activeRecipeIngredient = createTrackedIngredient("ING_ACT_REF", "Mắm Tôm");
        User author = createTrackedUser("guard@cookly.vn", "guard_chef");

        Recipe draftRecipe = createTrackedRecipe("REC-GUARD-DRAFT", "draft-guard", draftCategory, author, RecipeStatus.DRAFT, null);
        Recipe pubRecipe = createTrackedRecipe("REC-GUARD-PUB", "pub-guard", publishedCategory, author, RecipeStatus.PUBLISHED, activeRecipeIngredient);
        Recipe rejRecipe = createTrackedRecipe("REC-GUARD-REJ", "rej-guard", publishedCategory, author, RecipeStatus.REJECTED, rejectedRecipeIngredient);

        assertThatThrownBy(() -> categoryService.softDelete(draftCategory.getId()))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("CATEGORY_IN_USE");
        assertThat(categoryRepository.findByIdAndDeletedAtIsNull(draftCategory.getId())).isPresent();

        assertThatThrownBy(() -> categoryService.softDelete(publishedCategory.getId()))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("CATEGORY_IN_USE");

        assertThatThrownBy(() -> ingredientService.softDelete(rejectedRecipeIngredient.getId()))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_IN_USE");
        assertThat(ingredientRepository.findByIdAndDeletedAtIsNull(rejectedRecipeIngredient.getId())).isPresent();

        assertThatThrownBy(() -> ingredientService.softDelete(activeRecipeIngredient.getId()))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_IN_USE");

        transactionTemplate.executeWithoutResult(status -> {
            Instant now = Instant.now();
            Recipe d = recipeRepository.findById(draftRecipe.getId()).orElseThrow();
            d.softDelete(now);
            Recipe r = recipeRepository.findById(rejRecipe.getId()).orElseThrow();
            r.softDelete(now);
            recipeRepository.saveAllAndFlush(List.of(d, r));
        });

        // DRAFT recipe soft-deleted -> draftCategory can now be soft-deleted
        categoryService.softDelete(draftCategory.getId());
        assertThat(categoryRepository.findByIdAndDeletedAtIsNull(draftCategory.getId())).isEmpty();

        // REJECTED recipe soft-deleted -> rejectedRecipeIngredient can now be soft-deleted
        ingredientService.softDelete(rejectedRecipeIngredient.getId());
        assertThat(ingredientRepository.findByIdAndDeletedAtIsNull(rejectedRecipeIngredient.getId())).isEmpty();

        // PUBLISHED recipe still active -> publishedCategory & activeRecipeIngredient remain blocked
        assertThatThrownBy(() -> categoryService.softDelete(publishedCategory.getId()))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> ingredientService.softDelete(activeRecipeIngredient.getId()))
                .isInstanceOf(ConflictException.class);

        transactionTemplate.executeWithoutResult(status -> {
            Recipe p = recipeRepository.findById(pubRecipe.getId()).orElseThrow();
            p.softDelete(Instant.now());
            recipeRepository.saveAndFlush(p);
        });

        categoryService.softDelete(publishedCategory.getId());
        ingredientService.softDelete(activeRecipeIngredient.getId());
        assertThat(categoryRepository.findByIdAndDeletedAtIsNull(publishedCategory.getId())).isEmpty();
        assertThat(ingredientRepository.findByIdAndDeletedAtIsNull(activeRecipeIngredient.getId())).isEmpty();
    }

    @Test
    void shouldEmitExplicitPostgresLockClausesAndLockMultipleIngredientsInAscendingUuidOrder() {
        Category cat = createTrackedCategory("CAT_SQL_LOCK", "Lẩu & Nướng");
        Ingredient ing1 = createTrackedIngredient("ING_LOCK_1", "Nấm Kim Châm");
        Ingredient ing2 = createTrackedIngredient("ING_LOCK_2", "Nấm Đùi Gà");
        Ingredient ing3 = createTrackedIngredient("ING_LOCK_3", "Nấm Hương");

        List<UUID> reverseInputIds = List.of(ing1.getId(), ing2.getId(), ing3.getId()).stream()
                .sorted((a, b) -> b.toString().compareTo(a.toString()))
                .toList();

        SqlLockInspector.clear();
        transactionTemplate.executeWithoutResult(status -> {
            categoryService.requireUsableCategoryForReference(cat.getId());
            Map<UUID, Ingredient> locked = ingredientService.findUsableByIdsForReference(reverseInputIds);
            assertThat(locked).hasSize(3);
            List<UUID> returnedOrder = new ArrayList<>(locked.keySet());
            assertThat(returnedOrder).containsExactlyElementsOf(
                    reverseInputIds.stream().sorted((a, b) -> a.toString().compareTo(b.toString())).toList()
            );
        });

        List<String> shareSqls = SqlLockInspector.snapshot();
        String categoryShareSql = shareSqls.stream()
                .filter(s -> s.toLowerCase().contains("from categories") && s.toLowerCase().contains("for "))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected category lock SQL, got: " + shareSqls));
        String ingredientShareSql = shareSqls.stream()
                .filter(s -> s.toLowerCase().contains("from ingredients") && s.toLowerCase().contains("for "))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected ingredient lock SQL, got: " + shareSqls));

        System.out.println("OBSERVED_CATEGORY_SHARE_SQL: " + categoryShareSql);
        System.out.println("OBSERVED_INGREDIENT_SHARE_SQL: " + ingredientShareSql);
        assertThat(categoryShareSql.toLowerCase())
                .contains("is_active=true")
                .contains("deleted_at is null")
                .contains("for share");
        assertThat(ingredientShareSql.toLowerCase())
                .contains("is_active=true")
                .contains("deleted_at is null")
                .contains("order by i1_0.id")
                .contains("for share");

        SqlLockInspector.clear();
        categoryService.softDelete(cat.getId());
        ingredientService.softDelete(ing1.getId());
        List<String> updateSqls = SqlLockInspector.snapshot();

        String categoryUpdateSql = updateSqls.stream()
                .filter(s -> s.toLowerCase().contains("from categories") && s.toLowerCase().contains("for "))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected category update lock SQL, got: " + updateSqls));
        String ingredientUpdateSql = updateSqls.stream()
                .filter(s -> s.toLowerCase().contains("from ingredients") && s.toLowerCase().contains("for "))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected ingredient update lock SQL, got: " + updateSqls));

        System.out.println("OBSERVED_CATEGORY_UPDATE_SQL: " + categoryUpdateSql);
        System.out.println("OBSERVED_INGREDIENT_UPDATE_SQL: " + ingredientUpdateSql);
        assertThat(categoryUpdateSql.toLowerCase()).contains("for update").doesNotContain("for no key update");
        assertThat(ingredientUpdateSql.toLowerCase()).contains("for update").doesNotContain("for no key update");
    }

    @Test
    void concurrencyCaseA_recipeWriterHoldsShareLock_blocksSoftDeleteUntilCommitThenReturns409() throws Exception {
        Category category = createTrackedCategory("CAT_CONC_A", "Món Hầm");
        Ingredient ingredient = createTrackedIngredient("ING_CONC_A", "Sườn Heo");
        User author = createTrackedUser("conca@cookly.vn", "conca_chef");

        CountDownLatch shareLockAndInsertReady = new CountDownLatch(1);
        CountDownLatch releaseWriterCommit = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<UUID> writerFuture = executor.submit(() -> transactionTemplate.execute(status -> {
                Category lockedCategory = categoryService.requireUsableCategoryForReference(category.getId());
                Map<UUID, Ingredient> lockedIngredients =
                        ingredientService.findUsableByIdsForReference(List.of(ingredient.getId()));
                Ingredient lockedIngredient = lockedIngredients.get(ingredient.getId());
                assertThat(lockedIngredient).isNotNull();

                Recipe recipe = new Recipe(
                        "REC-CONC-A", "Canh Sườn Hầm", "canh-suon-ham",
                        lockedCategory, author, RecipeDifficulty.EASY, 10, 45, 3, RecipeSourceType.MANUAL
                );
                recipe.addIngredient(new RecipeIngredient(
                        recipe, lockedIngredient, "Sườn heo", null,
                        new BigDecimal("400.000"), "g", null, false, 0
                ));
                Recipe saved = recipeRepository.saveAndFlush(recipe);
                createdRecipeIds.add(saved.getId());

                shareLockAndInsertReady.countDown();
                try {
                    assertThat(releaseWriterCommit.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                return saved.getId();
            }));

            assertThat(shareLockAndInsertReady.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> deleteCategoryAttempt = executor.submit(() -> {
                try {
                    categoryService.softDelete(category.getId());
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });

            waitUntilPostgresLockWaitPresent("from categories");
            assertThat(deleteCategoryAttempt.isDone()).isFalse();

            releaseWriterCommit.countDown();

            assertThat(writerFuture.get(10, TimeUnit.SECONDS)).isNotNull();
            Throwable deleteCatResult = deleteCategoryAttempt.get(10, TimeUnit.SECONDS);
            assertThat(deleteCatResult)
                    .isInstanceOf(ConflictException.class)
                    .extracting(ex -> ((ConflictException) ex).getErrorCode())
                    .isEqualTo("CATEGORY_IN_USE");

            assertThatThrownBy(() -> ingredientService.softDelete(ingredient.getId()))
                    .isInstanceOf(ConflictException.class)
                    .extracting(ex -> ((ConflictException) ex).getErrorCode())
                    .isEqualTo("INGREDIENT_IN_USE");
        }

        assertThat(categoryRepository.findByIdAndDeletedAtIsNull(category.getId())).isPresent();
        assertThat(ingredientRepository.findByIdAndDeletedAtIsNull(ingredient.getId())).isPresent();
    }

    @Test
    void concurrencyCaseB_adminHoldsWriteLockToSoftDelete_blocksRecipeReferenceUntilCommitThenFails() throws Exception {
        Category category = createTrackedCategory("CAT_CONC_B", "Món Trộn");
        Ingredient ingredient = createTrackedIngredient("ING_CONC_B", "Dầu Mè");

        CountDownLatch catDeleteLocked = new CountDownLatch(1);
        CountDownLatch releaseCatDeleteCommit = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Void> adminDeleteCat = executor.submit(() -> {
                transactionTemplate.executeWithoutResult(status -> {
                    categoryService.softDelete(category.getId());
                    catDeleteLocked.countDown();
                    try {
                        assertThat(releaseCatDeleteCommit.await(10, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                });
                return null;
            });

            assertThat(catDeleteLocked.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> readerCategoryAttempt = executor.submit(() -> {
                try {
                    categoryService.requireUsableCategoryForReference(category.getId());
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            });

            waitUntilPostgresLockWaitPresent("from categories");
            assertThat(readerCategoryAttempt.isDone()).isFalse();

            releaseCatDeleteCommit.countDown();

            adminDeleteCat.get(10, TimeUnit.SECONDS);
            Throwable catRefError = readerCategoryAttempt.get(10, TimeUnit.SECONDS);
            assertThat(catRefError).isInstanceOf(ResourceNotFoundException.class);
        }

        CountDownLatch ingDeleteLocked = new CountDownLatch(1);
        CountDownLatch releaseIngDeleteCommit = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Void> adminDeleteIng = executor.submit(() -> {
                transactionTemplate.executeWithoutResult(status -> {
                    ingredientService.softDelete(ingredient.getId());
                    ingDeleteLocked.countDown();
                    try {
                        assertThat(releaseIngDeleteCommit.await(10, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                });
                return null;
            });

            assertThat(ingDeleteLocked.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Map<UUID, Ingredient>> readerIngredientAttempt = executor.submit(() ->
                    ingredientService.findUsableByIdsForReference(List.of(ingredient.getId()))
            );

            waitUntilPostgresLockWaitPresent("from ingredients");
            assertThat(readerIngredientAttempt.isDone()).isFalse();

            releaseIngDeleteCommit.countDown();

            adminDeleteIng.get(10, TimeUnit.SECONDS);
            Map<UUID, Ingredient> usableIngredientsAfterDelete = readerIngredientAttempt.get(10, TimeUnit.SECONDS);
            assertThat(usableIngredientsAfterDelete).isEmpty();
        }

        assertThat(categoryRepository.findByIdAndDeletedAtIsNull(category.getId())).isEmpty();
        assertThat(ingredientRepository.findByIdAndDeletedAtIsNull(ingredient.getId())).isEmpty();
    }

    @Test
    void shouldRejectInactiveAndSoftDeletedCategoryForNewReferenceWhilePreservingExistingRecipeReadAndGuard() {
        Category category = createTrackedCategory("CAT_INACTIVE_REF", "Món Cổ Truyền");
        User author = createTrackedUser("inactive.cat@cookly.vn", "inactive_cat_chef");
        Recipe existingRecipe = createTrackedRecipe(
                "REC-INACT-CAT", "mon-co-truyen-rec", category, author, RecipeStatus.PUBLISHED, null
        );

        categoryService.updateStatus(category.getId(), false);

        // Inactive category cannot be bound as a new recipe reference
        SqlLockInspector.clear();
        assertThatThrownBy(() -> categoryService.requireUsableCategoryForReference(category.getId()))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("CATEGORY_INACTIVE");
        String refSql = SqlLockInspector.snapshot().stream()
                .filter(s -> s.toLowerCase().contains("from categories") && s.toLowerCase().contains("for share"))
                .findFirst()
                .orElseThrow();
        assertThat(refSql.toLowerCase()).contains("is_active=true").contains("deleted_at is null");

        // Inactive category was neither mutated nor soft-deleted
        Category stillInactive = categoryRepository.findByIdAndDeletedAtIsNull(category.getId()).orElseThrow();
        assertThat(stillInactive.isActive()).isFalse();
        assertThat(stillInactive.isDeleted()).isFalse();

        // Existing recipe still preserves its category reference and can read category details
        transactionTemplate.executeWithoutResult(status -> {
            Recipe reloaded = recipeRepository.findByIdAndDeletedAtIsNull(existingRecipe.getId()).orElseThrow();
            assertThat(reloaded.getCategory().getId()).isEqualTo(category.getId());
            assertThat(reloaded.getCategory().getName()).isEqualTo("Món Cổ Truyền");
            assertThat(reloaded.getCategory().isActive()).isFalse();
        });

        // Existing recipe referencing an inactive category still blocks soft-delete with 409 CATEGORY_INUSE
        assertThatThrownBy(() -> categoryService.softDelete(category.getId()))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("CATEGORY_IN_USE");

        // After existing recipe is soft-deleted, category can be soft-deleted, and then is rejected as not found
        transactionTemplate.executeWithoutResult(status -> {
            Recipe managed = recipeRepository.findById(existingRecipe.getId()).orElseThrow();
            managed.softDelete(Instant.now());
            recipeRepository.saveAndFlush(managed);
        });
        categoryService.softDelete(category.getId());
        assertThat(categoryRepository.findByIdAndDeletedAtIsNull(category.getId())).isEmpty();

        assertThatThrownBy(() -> categoryService.requireUsableCategoryForReference(category.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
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
        throw new AssertionError("Timed out waiting for PostgreSQL Lock wait on query containing: " + tableClause);
    }

    private Category createTrackedCategory(String code, String name) {
        CategoryResponse created = categoryService.create(
                new CreateCategoryRequest(code, name, null, null, null, null, 1, true)
        );
        createdCategoryIds.add(created.id());
        return categoryRepository.findById(created.id()).orElseThrow();
    }

    private Ingredient createTrackedIngredient(String code, String name) {
        IngredientResponse created = ingredientService.create(
                new CreateIngredientRequest(code, name, "OTHER", "g", List.of("g"), null, null, true)
        );
        createdIngredientIds.add(created.id());
        return ingredientRepository.findById(created.id()).orElseThrow();
    }

    private User createTrackedUser(String email, String username) {
        User saved = userRepository.saveAndFlush(new User(email, username, "$2a$10$hash", "Chef " + username));
        createdUserIds.add(saved.getId());
        return saved;
    }

    private Recipe createTrackedRecipe(
            String code,
            String slug,
            Category cat,
            User author,
            RecipeStatus status,
            Ingredient ingredient
    ) {
        return transactionTemplate.execute(txStatus -> {
            Recipe recipe = new Recipe(
                    code, "Title " + code, slug, cat, author, RecipeDifficulty.EASY, 10, 15, 2, RecipeSourceType.MANUAL
            );
            recipe.setStatus(status);
            if (ingredient != null) {
                recipe.addIngredient(new RecipeIngredient(
                        recipe, ingredient, ingredient.getName(), null,
                        new BigDecimal("100.000"), "g", null, false, 0
                ));
            }
            Recipe saved = recipeRepository.saveAndFlush(recipe);
            createdRecipeIds.add(saved.getId());
            return saved;
        });
    }
}
