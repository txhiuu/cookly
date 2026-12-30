package com.cookly.media.service;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.dto.UpdateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.ConflictException;
import com.cookly.media.config.MediaProperties;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageRequest;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.service.RecipeService;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = {
        "app.media.strict-asset-verification=true",
        "app.media.cleanup.trigger-after-commit=true",
        "app.media.cleanup.enabled=true",
        "app.media.cleanup.initial-delay-ms=600000",
        "app.media.cleanup.fixed-delay-ms=600000",
        "app.media.cleanup.scheduler-lease-seconds=90"
})
@ActiveProfiles("test")
class MediaLifecycleConcurrencyIntegrationTest {

    @Autowired
    private RecipeService recipeService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private MediaAssetLifecycleService lifecycleService;

    @Autowired
    private MediaProperties mediaProperties;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdMediaIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    private boolean originalCleanupEnabled;

    @BeforeEach
    void captureAndEnable() {
        originalCleanupEnabled = mediaProperties.getCleanup().isEnabled();
        mediaProperties.getCleanup().setEnabled(true);
    }

    @AfterEach
    void cleanup() {
        reset(mediaStorageProvider);
        mediaProperties.getCleanup().setEnabled(originalCleanupEnabled);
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
            for (UUID catId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", catId);
            }
            for (UUID mediaId : createdMediaIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE id = ?", mediaId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdCategoryIds.clear();
        createdMediaIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldAllowExactlyOneThreadToClaimSameStagedRecipeAssetUnderConcurrentWrites() throws Exception {
        UUID userId = createUser("wp07d.conc.claim@cookly.vn");
        CategoryResponse category = categoryService.create(
                new CreateCategoryRequest("WP07D_CC_CAT", "Concurrency Cat", null, null, null, null, 0, true)
        );
        createdCategoryIds.add(category.id());

        String sharedPub = "cookly/test/recipes/2026/12/conc-claim-1";
        String trustedUrl = "https://res.cloudinary.com/demo/image/upload/v1/" + sharedPub + ".jpg";
        seedStagedAsset(sharedPub, trustedUrl, MediaAssetScope.RECIPE_IMAGE, userId, Instant.now().plusSeconds(3600));

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                final int idx = i;
                futures.add(executor.submit((Callable<Object>) () -> {
                    ready.countDown();
                    assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                    try {
                        RecipeDetailResponse created = recipeService.createUserRecipe(
                                userId,
                                new CreateRecipeRequest(
                                        null,
                                        "Concurrent Recipe " + idx,
                                        null,
                                        "Summary",
                                        "Description",
                                        category.id(),
                                        RecipeDifficulty.EASY,
                                        5,
                                        10,
                                        2,
                                        null,
                                        List.of(new CookingStepRequest(1, "Step 1", "Cook", 60, null)),
                                        List.of(new RecipeImageRequest(
                                                RecipeImageType.COVER, null, sharedPub, trustedUrl, "alt", true, 0
                                        )),
                                        null,
                                        null
                                )
                        );
                        createdRecipeIds.add(created.id());
                        return created;
                    } catch (ConflictException ex) {
                        return ex;
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            Object r0 = futures.get(0).get(15, TimeUnit.SECONDS);
            Object r1 = futures.get(1).get(15, TimeUnit.SECONDS);
            List<Object> results = List.of(r0, r1);

            long successes = results.stream().filter(RecipeDetailResponse.class::isInstance).count();
            long conflicts = results.stream()
                    .filter(ConflictException.class::isInstance)
                    .map(ConflictException.class::cast)
                    .filter(ex -> "MEDIA_ASSET_NOT_STAGED".equals(ex.getErrorCode()))
                    .count();

            assertThat(successes).isEqualTo(1);
            assertThat(conflicts).isEqualTo(1);
            assertThat(mediaAssetRepository.findByPublicId(sharedPub).orElseThrow().getStatus())
                    .isEqualTo(MediaAssetStatus.ATTACHED);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldPreventActiveAssetCorruptionWhenTwoAdminsConcurrentlySwapCategoryImage() throws Exception {
        UUID adminA = createAdmin("wp07d.conc.admina@cookly.vn");
        UUID adminB = createAdmin("wp07d.conc.adminb@cookly.vn");

        String pub1 = "cookly/test/categories/2026/12/conc-cat-1";
        String pub2 = "cookly/test/categories/2026/12/conc-cat-2";
        String pub3 = "cookly/test/categories/2026/12/conc-cat-3";

        String url1 = "https://res.cloudinary.com/demo/image/upload/v1/" + pub1 + ".jpg";
        String url2 = "https://res.cloudinary.com/demo/image/upload/v2/" + pub2 + ".jpg";
        String url3 = "https://res.cloudinary.com/demo/image/upload/v3/" + pub3 + ".jpg";

        seedStagedAsset(pub1, url1, MediaAssetScope.CATEGORY_IMAGE, adminA, Instant.now().plusSeconds(3600));
        seedStagedAsset(pub2, url2, MediaAssetScope.CATEGORY_IMAGE, adminA, Instant.now().plusSeconds(3600));
        seedStagedAsset(pub3, url3, MediaAssetScope.CATEGORY_IMAGE, adminB, Instant.now().plusSeconds(3600));

        doAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"))
                .when(mediaStorageProvider).destroyImage(anyString());

        CategoryResponse initial = categoryService.create(
                adminA,
                new CreateCategoryRequest("WP07D_CC_SWAP", "Swap Category", null, null, url1, pub1, 1, true)
        );
        createdCategoryIds.add(initial.id());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<CategoryResponse> fA = executor.submit(() -> {
                ready.countDown();
                assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                return categoryService.update(
                        adminA,
                        initial.id(),
                        new UpdateCategoryRequest("WP07D_CC_SWAP", "Swap Category", null, null, url2, pub2, 1, true)
                );
            });
            Future<CategoryResponse> fB = executor.submit(() -> {
                ready.countDown();
                assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                return categoryService.update(
                        adminB,
                        initial.id(),
                        new UpdateCategoryRequest("WP07D_CC_SWAP", "Swap Category", null, null, url3, pub3, 1, true)
                );
            });

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            CategoryResponse resA = fA.get(15, TimeUnit.SECONDS);
            CategoryResponse resB = fB.get(15, TimeUnit.SECONDS);
            assertThat(resA).isNotNull();
            assertThat(resB).isNotNull();

            CategoryResponse persisted = categoryService.getById(initial.id());
            String activePub = persisted.imagePublicId();
            assertThat(activePub).isIn(pub2, pub3);

            String inactiveNewPub = pub2.equals(activePub) ? pub3 : pub2;
            assertThat(mediaAssetRepository.findByPublicId(activePub).orElseThrow().getStatus())
                    .isEqualTo(MediaAssetStatus.ATTACHED);
            assertThat(mediaAssetRepository.findByPublicId(pub1).orElseThrow().getStatus())
                    .isEqualTo(MediaAssetStatus.DELETED);
            assertThat(mediaAssetRepository.findByPublicId(inactiveNewPub).orElseThrow().getStatus())
                    .isEqualTo(MediaAssetStatus.DELETED);

            // Winner asset was NEVER destroyed; old + overwritten assets were each cleanly destroyed
            verify(mediaStorageProvider, never()).destroyImage(activePub);
            verify(mediaStorageProvider, times(1)).destroyImage(pub1);
            verify(mediaStorageProvider, times(1)).destroyImage(inactiveNewPub);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldDestroyDueDeletePendingAssetStrictlyOnceUnderOverlappingCleanupWorkers() throws Exception {
        UUID userId = createUser("wp07d.conc.worker@cookly.vn");
        String pub = "cookly/test/recipes/2026/12/conc-worker-1";
        MediaAsset asset = MediaAsset.createUploadPending(
                pub, MediaAssetScope.RECIPE_IMAGE, userId, Instant.now().plusSeconds(60)
        );
        asset.markStaged("https://res.cloudinary.com/demo/image/upload/v1/" + pub + ".jpg",
                "jpg", 500, 500, 12000L, Instant.now().plusSeconds(3600));
        asset.markAttached(Instant.now().minusSeconds(60));
        asset.markDeletePendingFromAttachedRelease(Instant.now().minusSeconds(10));
        createdMediaIds.add(mediaAssetRepository.saveAndFlush(asset).getId());

        CountDownLatch insideSlowDestroy = new CountDownLatch(1);
        CountDownLatch secondWorkerDone = new CountDownLatch(1);
        AtomicInteger destroyInvocations = new AtomicInteger(0);

        doAnswer(inv -> {
            destroyInvocations.incrementAndGet();
            insideSlowDestroy.countDown();
            assertThat(secondWorkerDone.await(10, TimeUnit.SECONDS)).isTrue();
            return new MediaDeleteResult(inv.getArgument(0), true, false, "ok");
        }).when(mediaStorageProvider).destroyImage(pub);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<MediaCleanupCycleResult> worker1 = executor.submit(() -> lifecycleService.runCleanupCycle());

            // Wait until worker1 has already released DB lease transaction and entered Cloudinary destroyImage()
            assertThat(insideSlowDestroy.await(10, TimeUnit.SECONDS)).isTrue();

            Future<MediaCleanupCycleResult> worker2 = executor.submit(() -> lifecycleService.runCleanupCycle());
            MediaCleanupCycleResult worker2Result = worker2.get(10, TimeUnit.SECONDS);
            secondWorkerDone.countDown();

            MediaCleanupCycleResult worker1Result = worker1.get(10, TimeUnit.SECONDS);

            assertThat(worker1Result.deletePendingDeleted()).isEqualTo(1);
            assertThat(worker2Result.deletePendingProcessed()).isZero();
            assertThat(destroyInvocations.get()).isEqualTo(1);
            assertThat(mediaAssetRepository.findByPublicId(pub).orElseThrow().getStatus())
                    .isEqualTo(MediaAssetStatus.DELETED);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldBlockRecipeClaimWhenAssetIsAlreadyDeletePending() {
        UUID userId = createUser("wp07d.conc.delpend@cookly.vn");
        CategoryResponse category = categoryService.create(
                new CreateCategoryRequest("WP07D_CC_DP", "DelPend Cat", null, null, null, null, 0, true)
        );
        createdCategoryIds.add(category.id());

        String pub = "cookly/test/recipes/2026/12/conc-delpend-1";
        String trustedUrl = "https://res.cloudinary.com/demo/image/upload/v1/" + pub + ".jpg";
        MediaAsset asset = MediaAsset.createUploadPending(
                pub, MediaAssetScope.RECIPE_IMAGE, userId, Instant.now().plusSeconds(60)
        );
        asset.markStaged(trustedUrl, "jpg", 500, 500, 12000L, Instant.now().plusSeconds(3600));
        asset.markAttached(Instant.now().minusSeconds(60));
        asset.markDeletePendingFromAttachedRelease(Instant.now().minusSeconds(5));
        createdMediaIds.add(mediaAssetRepository.saveAndFlush(asset).getId());

        CreateRecipeRequest req = new CreateRecipeRequest(
                null,
                "Blocked DeletePending Recipe",
                null,
                "Summary",
                "Description",
                category.id(),
                RecipeDifficulty.EASY,
                5,
                10,
                2,
                null,
                List.of(new CookingStepRequest(1, "Step 1", "Cook", 60, null)),
                List.of(new RecipeImageRequest(RecipeImageType.COVER, null, pub, trustedUrl, "alt", true, 0)),
                null,
                null
        );

        assertThatThrownBy(() -> recipeService.createUserRecipe(userId, req))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).getErrorCode()).isEqualTo("MEDIA_ASSET_NOT_STAGED"));

        assertThat(mediaAssetRepository.findByPublicId(pub).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.DELETE_PENDING);
    }

    @Test
    void shouldSafelyResolveRaceBetweenStagedExpiryCleanupAndRecipeClaimWithoutOrphaningOrDestroyingAttached() throws Exception {
        UUID userId = createUser("wp07d.conc.exrace@cookly.vn");
        CategoryResponse category = categoryService.create(
                new CreateCategoryRequest("WP07D_CC_EXP", "ExpiryRace Cat", null, null, null, null, 0, true)
        );
        createdCategoryIds.add(category.id());

        String expiredPub = "cookly/test/recipes/2026/12/conc-exp-race";
        String trustedUrl = "https://res.cloudinary.com/demo/image/upload/v1/" + expiredPub + ".jpg";
        seedStagedAsset(expiredPub, trustedUrl, MediaAssetScope.RECIPE_IMAGE, userId, Instant.now().minusSeconds(2));

        doAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"))
                .when(mediaStorageProvider).destroyImage(anyString());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Object> claimFuture = executor.submit(() -> {
                ready.countDown();
                assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                try {
                    RecipeDetailResponse created = recipeService.createUserRecipe(
                            userId,
                            new CreateRecipeRequest(
                                    null,
                                    "Expired Race Recipe",
                                    null,
                                    "Summary",
                                    "Description",
                                    category.id(),
                                    RecipeDifficulty.EASY,
                                    5,
                                    10,
                                    2,
                                    null,
                                    List.of(new CookingStepRequest(1, "Step 1", "Cook", 60, null)),
                                    List.of(new RecipeImageRequest(
                                            RecipeImageType.COVER, null, expiredPub, trustedUrl, "alt", true, 0
                                    )),
                                    null,
                                    null
                            )
                    );
                    createdRecipeIds.add(created.id());
                    return created;
                } catch (ConflictException ex) {
                    return ex;
                }
            });

            Future<MediaCleanupCycleResult> cleanupFuture = executor.submit(() -> {
                ready.countDown();
                assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
                return lifecycleService.runCleanupCycle();
            });

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            Object claimOutcome = claimFuture.get(15, TimeUnit.SECONDS);
            MediaCleanupCycleResult cleanupOutcome = cleanupFuture.get(15, TimeUnit.SECONDS);

            assertThat(claimOutcome).isInstanceOf(ConflictException.class);
            assertThat(((ConflictException) claimOutcome).getErrorCode())
                    .isIn("MEDIA_ASSET_EXPIRED", "MEDIA_ASSET_NOT_STAGED");
            assertThat(cleanupOutcome.stagedTransitioned()).isEqualTo(1);
            assertThat(cleanupOutcome.stagedImmediateDeleted()).isEqualTo(1);
            assertThat(mediaAssetRepository.findByPublicId(expiredPub).orElseThrow().getStatus())
                    .isEqualTo(MediaAssetStatus.DELETED);
            verify(mediaStorageProvider, times(1)).destroyImage(expiredPub);
        } finally {
            executor.shutdownNow();
        }
    }

    private UUID createUser(String email) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, "StrongPass!2026", "Conc User"));
        createdUserIds.add(created.id());
        return created.id();
    }

    private UUID createAdmin(String email) {
        UUID userId = createUser(email);
        userService.assignRole(userId, RoleName.ADMIN);
        return userId;
    }

    private void seedStagedAsset(
            String publicId,
            String secureUrl,
            MediaAssetScope scope,
            UUID ownerId,
            Instant stagedExpiresAt
    ) {
        MediaAsset asset = MediaAsset.createUploadPending(
                publicId, scope, ownerId, Instant.now().plusSeconds(120)
        );
        asset.markStaged(secureUrl, "jpg", 800, 600, 42000L, stagedExpiresAt);
        createdMediaIds.add(mediaAssetRepository.saveAndFlush(asset).getId());
    }
}
