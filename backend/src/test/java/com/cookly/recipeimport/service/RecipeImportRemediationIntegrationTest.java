package com.cookly.recipeimport.service;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.media.dto.MediaUploadResponse;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.provider.MediaUploadResult;
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.media.service.MediaService;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.ImportRecipeUpsertCommand;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageRequest;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.entity.ModerationAction;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.service.RecipeService;
import com.cookly.recipeimport.dto.ImportBatchDetailResponse;
import com.cookly.recipeimport.dto.ImportBatchItemResponse;
import com.cookly.recipeimport.entity.ImportBatch;
import com.cookly.recipeimport.entity.ImportBatchAction;
import com.cookly.recipeimport.entity.ImportBatchItem;
import com.cookly.recipeimport.entity.ImportBatchItemStatus;
import com.cookly.recipeimport.entity.ImportBatchStatus;
import com.cookly.recipeimport.excel.RecipeImportWorkbookSchema;
import com.cookly.recipeimport.model.ImportBatchResultPayload;
import com.cookly.recipeimport.model.UploadedImportMediaRecord;
import com.cookly.recipeimport.repository.ImportBatchItemRepository;
import com.cookly.recipeimport.repository.ImportBatchRepository;
import com.cookly.recipeimport.storage.ImportArchiveStorage;
import com.cookly.support.TestModerationLogCleanupSupport;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * Targeted PostgreSQL 18 integration tests proving WP04-C-R1 guarantees:
 * R1-A batch states (`PREVIEW_FAILED`, `can_confirm = false`, cleanup/history preservation),
 * R1-B partial unique index and `ERROR`/`INVALID`/`VALID`/`APPLIED` separation without `SKIP`,
 * R1-C multi-worker Confirm fencing tokens (`confirm_attempt_id`) and isolated media recovery,
 * R1-E explicit `PUBLISHED` downgrade intent and `RecipeServiceImpl.importUpdateRecipe` defense.
 */
@SpringBootTest(properties = {
        "app.media.strict-asset-verification=true",
        "app.media.cleanup.trigger-after-commit=false",
        "app.media.cleanup.enabled=false"
})
@ActiveProfiles("test")
class RecipeImportRemediationIntegrationTest {

    @Autowired
    private RecipeImportServiceImpl recipeImportService;

    @Autowired
    private RecipeService recipeService;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private RecipeRepository recipeRepository;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private MediaService mediaService;

    @Autowired
    private ImportBatchRepository importBatchRepository;

    @Autowired
    private ImportBatchItemRepository importBatchItemRepository;

    @Autowired
    private ImportArchiveStorage importArchiveStorage;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdBatchIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdMediaIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupTestData() {
        reset(mediaStorageProvider);
        List<String> keysToDelete = new ArrayList<>();
        transactionTemplate.executeWithoutResult(status -> {
            for (UUID batchId : createdBatchIds) {
                importBatchRepository.findById(batchId).ifPresent(b -> {
                    if (b.getStagingArchiveKey() != null) {
                        keysToDelete.add(b.getStagingArchiveKey());
                    }
                });
                jdbcTemplate.update("DELETE FROM import_batch_items WHERE batch_id = ?", batchId);
                jdbcTemplate.update("DELETE FROM import_batches WHERE id = ?", batchId);
            }
            for (UUID userId : createdUserIds) {
                List<UUID> actorBatchIds = jdbcTemplate.queryForList(
                        "SELECT id FROM import_batches WHERE uploaded_by = ? OR confirmed_by = ?",
                        UUID.class,
                        userId,
                        userId
                );
                for (UUID bId : actorBatchIds) {
                    jdbcTemplate.update("DELETE FROM import_batch_items WHERE batch_id = ?", bId);
                    jdbcTemplate.update("DELETE FROM import_batches WHERE id = ?", bId);
                }
            }

            TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(jdbcTemplate, createdRecipeIds, createdUserIds);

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
            for (UUID ingId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingId);
            }
            for (UUID mediaId : createdMediaIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE id = ?", mediaId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE uploaded_by = ?", userId);
                jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        for (String key : keysToDelete) {
            importArchiveStorage.deleteIfExists(key);
        }
        createdBatchIds.clear();
        createdRecipeIds.clear();
        createdCategoryIds.clear();
        createdIngredientIds.clear();
        createdMediaIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldEnforcePreviewFailedBatchLifecycleAndPreserveCompletedHistory() throws Exception {
        UserResponse admin = createAdmin("r1a.state");
        String suffix = uniqueCodeSuffix();
        CategoryResponse category = categoryService.create(new CreateCategoryRequest("CAT_R1A_" + suffix, "Cat R1A " + suffix, null, null, null, null, 0, true));
        IngredientResponse ing = ingredientService.create(new CreateIngredientRequest("ING_R1A_" + suffix, "Ing R1A " + suffix, "VEG", "gram", List.of("gram"), null, null, true));
        createdCategoryIds.add(category.id());
        createdIngredientIds.add(ing.id());

        // 1. Invalid preview enters PREVIEW_FAILED (canConfirm = false), blocks confirm, allows cancel -> CANCELLED
        byte[] invalidZip = buildZip(
                buildWorkbook(
                        List.of(recipeRow("FAIL_1_" + suffix, "Bad Status", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "PUBLISHED")),
                        List.of(ingRow("FAIL_1_" + suffix, "1", null, ing.code(), ing.name(), "10", "gram", null, "false")),
                        List.of(stepRow("FAIL_1_" + suffix, "1", "S1", "Do step", "10", null)),
                        List.of()
                ),
                Map.of()
        );
        ImportBatchDetailResponse failedPreview = recipeImportService.previewImport(
                admin.id(),
                new MockMultipartFile("file", "invalid.zip", "application/zip", invalidZip)
        );
        createdBatchIds.add(failedPreview.batchId());

        assertThat(failedPreview.status()).isEqualTo(ImportBatchStatus.PREVIEW_FAILED);
        assertThat(failedPreview.canConfirm()).isFalse();
        assertThat(importBatchRepository.findById(failedPreview.batchId()).orElseThrow().getStagingArchiveKey()).isNull();
        assertThatThrownBy(() -> recipeImportService.confirmImport(failedPreview.batchId(), admin.id()))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_BATCH_HAS_ERRORS");

        ImportBatchDetailResponse cancelled = recipeImportService.cancelBatch(failedPreview.batchId(), admin.id());
        assertThat(cancelled.status()).isEqualTo(ImportBatchStatus.CANCELLED);
        assertThat(cancelled.canConfirm()).isFalse();

        // 2. Expired PREVIEW_FAILED transitions cleanly to EXPIRED during cleanup
        ImportBatchDetailResponse expiredFailedPreview = recipeImportService.previewImport(
                admin.id(),
                new MockMultipartFile("file", "invalid-exp.zip", "application/zip", invalidZip)
        );
        createdBatchIds.add(expiredFailedPreview.batchId());
        transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "UPDATE import_batches SET expires_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)),
                expiredFailedPreview.batchId()
        ));

        // 3. Forced DB row with status = PREVIEWED and can_confirm = false still cannot be confirmed
        byte[] validZip = buildZip(
                buildWorkbook(
                        List.of(recipeRow("OK_R1A_" + suffix, "Valid Dish", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT")),
                        List.of(ingRow("OK_R1A_" + suffix, "1", null, ing.code(), ing.name(), "10", "gram", null, "false")),
                        List.of(stepRow("OK_R1A_" + suffix, "1", "S1", "Do step", "10", null)),
                        List.of()
                ),
                Map.of()
        );
        ImportBatchDetailResponse forcedFlagBatch = recipeImportService.previewImport(
                admin.id(),
                new MockMultipartFile("file", "forced-flag.zip", "application/zip", validZip)
        );
        createdBatchIds.add(forcedFlagBatch.batchId());
        transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "UPDATE import_batches SET can_confirm = FALSE WHERE id = ?",
                forcedFlagBatch.batchId()
        ));
        assertThatThrownBy(() -> recipeImportService.confirmImport(forcedFlagBatch.batchId(), admin.id()))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_BATCH_HAS_ERRORS");

        // 4. COMPLETED batch + history preserved across cleanup even when expires_at is in the past
        ImportBatchDetailResponse okPreview = recipeImportService.previewImport(
                admin.id(),
                new MockMultipartFile("file", "ok.zip", "application/zip", validZip)
        );
        createdBatchIds.add(okPreview.batchId());
        ImportBatchResultPayload completedResult = recipeImportService.confirmImport(okPreview.batchId(), admin.id());
        createdRecipeIds.add(completedResult.items().get(0).recipeId());

        transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "UPDATE import_batches SET expires_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minusSeconds(120)),
                okPreview.batchId()
        ));

        int cleaned = recipeImportService.runCleanupCycle();
        assertThat(cleaned).isGreaterThanOrEqualTo(1);
        assertThat(importBatchRepository.findById(expiredFailedPreview.batchId()).orElseThrow().getStatus())
                .isEqualTo(ImportBatchStatus.EXPIRED);

        ImportBatch completedBatch = importBatchRepository.findById(okPreview.batchId()).orElseThrow();
        assertThat(completedBatch.getStatus()).isEqualTo(ImportBatchStatus.COMPLETED);
        assertThat(completedBatch.getResultJson()).isNotNull();
        assertThat(importBatchItemRepository.findAllByBatchIdOrderByRowNumberAsc(okPreview.batchId()))
                .allMatch(item -> item.getStatus() == ImportBatchItemStatus.APPLIED);
    }

    @Test
    void shouldEnforcePartialUniqueIndexAndPersistDuplicateAndMissingFieldRowsWithoutCrash() throws Exception {
        UserResponse admin = createAdmin("r1b.dup");
        String suffix = uniqueCodeSuffix();
        CategoryResponse category = categoryService.create(new CreateCategoryRequest("CAT_R1B_" + suffix, "Cat R1B " + suffix, null, null, null, null, 0, true));
        IngredientResponse ing = ingredientService.create(new CreateIngredientRequest("ING_R1B_" + suffix, "Ing R1B " + suffix, "MEAT", "gram", List.of("gram"), null, null, true));
        createdCategoryIds.add(category.id());
        createdIngredientIds.add(ing.id());

        String dupCode = "DUP_MULTI_" + suffix;
        String okCode = "OK_R1B_" + suffix;

        byte[] zip = buildZip(
                buildWorkbook(
                        List.of(
                                recipeRow(dupCode, "Duplicate Valid 1", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT"),
                                recipeRow(dupCode, "Duplicate Valid 2", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT"),
                                recipeRow(dupCode, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, "DRAFT"),
                                recipeRow(okCode, "Valid Non-Dup", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT")
                        ),
                        List.of(
                                ingRow(dupCode, "1", null, ing.code(), ing.name(), "100", "gram", null, "false"),
                                ingRow(okCode, "1", null, ing.code(), ing.name(), "50", "gram", null, "false")
                        ),
                        List.of(
                                stepRow(dupCode, "1", "S1", "Step 1", "10", null),
                                stepRow(okCode, "1", "S1", "Step 1", "10", null)
                        ),
                        List.of()
                ),
                Map.of()
        );

        ImportBatchDetailResponse preview = recipeImportService.previewImport(
                admin.id(),
                new MockMultipartFile("file", "dup_matrix.zip", "application/zip", zip)
        );
        createdBatchIds.add(preview.batchId());

        assertThat(preview.status()).isEqualTo(ImportBatchStatus.PREVIEW_FAILED);
        assertThat(preview.canConfirm()).isFalse();
        assertThat(preview.totalRecipes()).isEqualTo(4);
        assertThat(preview.validCount()).isEqualTo(1);
        assertThat(preview.errorCount()).isEqualTo(3);
        assertThat(preview.errorItemCount()).isEqualTo(3);
        assertThat(preview.createCount()).isEqualTo(1);

        List<ImportBatchItemResponse> items = preview.items();
        assertThat(items).hasSize(4);
        for (int i = 0; i < 3; i++) {
            assertThat(items.get(i).action()).isEqualTo(ImportBatchAction.ERROR);
            assertThat(items.get(i).status()).isEqualTo(ImportBatchItemStatus.INVALID);
            assertThat(items.get(i).errors().toString()).contains("DUPLICATE_RECIPE_CODE_IN_WORKBOOK");
        }
        assertThat(items.get(2).errors().toString()).contains("REQUIRED_FIELD_MISSING");
        assertThat(items.get(3).action()).isEqualTo(ImportBatchAction.CREATE);
        assertThat(items.get(3).status()).isEqualTo(ImportBatchItemStatus.VALID);

        assertThatThrownBy(() -> recipeImportService.confirmImport(preview.batchId(), admin.id()))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_BATCH_HAS_ERRORS");

        // Verify PostgreSQL partial unique index & action/status CHECK constraints directly
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "INSERT INTO import_batch_items (id, batch_id, row_number, recipe_code, title, action, status) VALUES (?, ?, 99, ?, 'Active Dup', 'CREATE', 'VALID')",
                UUID.randomUUID(), preview.batchId(), okCode
        ))).isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "INSERT INTO import_batch_items (id, batch_id, row_number, recipe_code, title, action, status) VALUES (?, ?, 100, 'BAD_ACT', 'Bad Action', 'SKIP', 'INVALID')",
                UUID.randomUUID(), preview.batchId()
        ))).isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "INSERT INTO import_batch_items (id, batch_id, row_number, recipe_code, title, action, status) VALUES (?, ?, 101, 'BAD_WARN', 'Bad Status', 'CREATE', 'WARNING')",
                UUID.randomUUID(), preview.batchId()
        ))).isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "INSERT INTO import_batch_items (id, batch_id, row_number, recipe_code, title, action, status) VALUES (?, ?, 102, 'BAD_MIX', 'Inconsistent', 'ERROR', 'VALID')",
                UUID.randomUUID(), preview.batchId()
        ))).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldFenceStaleConfirmWorkerIsolateStagedMediaAndPreventOverwriteByAttemptA() throws Exception {
        UserResponse admin = createAdmin("r1c.fence");
        String suffix = uniqueCodeSuffix();
        CategoryResponse category = categoryService.create(new CreateCategoryRequest("CAT_R1C_" + suffix, "Cat R1C " + suffix, null, null, null, null, 0, true));
        IngredientResponse ing = ingredientService.create(new CreateIngredientRequest("ING_R1C_" + suffix, "Ing R1C " + suffix, "MEAT", "gram", List.of("gram"), null, null, true));
        createdCategoryIds.add(category.id());
        createdIngredientIds.add(ing.id());

        stubMockCloudinarySuccess();

        byte[] png1 = createPngBytes(Color.RED);
        byte[] png2 = createPngBytes(Color.BLUE);

        // Part A: Worker A claims lease -> lease expires -> Cleanup marks FAILED & deletes Worker A staged asset -> Stale Worker A rejected
        String codeA1 = "FENCE_A1_" + suffix;
        String codeA2 = "FENCE_A2_" + suffix;
        byte[] zipA = buildZip(
                buildWorkbook(
                        List.of(
                                recipeRow(codeA1, "Fence A1", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT"),
                                recipeRow(codeA2, "Fence A2", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT")
                        ),
                        List.of(
                                ingRow(codeA1, "1", null, ing.code(), ing.name(), "100", "gram", null, "false"),
                                ingRow(codeA2, "1", null, ing.code(), ing.name(), "200", "gram", null, "false")
                        ),
                        List.of(
                                stepRow(codeA1, "1", "S1", "Cook A1", "10", null),
                                stepRow(codeA2, "1", "S1", "Cook A2", "10", null)
                        ),
                        List.of(
                                imgRow(codeA1, "a1.png", "COVER", null, "true", "Alt 1", "0"),
                                imgRow(codeA2, "a2.png", "COVER", null, "true", "Alt 2", "0")
                        )
                ),
                Map.of("images/a1.png", png1, "images/a2.png", png2)
        );
        ImportBatchDetailResponse previewA = recipeImportService.previewImport(
                admin.id(),
                new MockMultipartFile("file", "fenceA.zip", "application/zip", zipA)
        );
        createdBatchIds.add(previewA.batchId());

        Instant t0 = Instant.now();
        RecipeImportServiceImpl.ConfirmLeaseAcquisition leaseA = transactionTemplate.execute(st ->
                recipeImportService.acquireConfirmLeaseOrThrow(previewA.batchId(), admin.id(), t0)
        );
        assertThat(leaseA).isNotNull();
        UUID attemptA = leaseA.attemptId();
        assertThat(attemptA).isNotNull();
        assertThat(importBatchRepository.findById(previewA.batchId()).orElseThrow().getConfirmAttemptId()).isEqualTo(attemptA);

        MediaUploadResponse uploadA1 = mediaService.uploadStagedBytes(admin.id(), MediaAssetScope.RECIPE_IMAGE, png1, "a1.png");
        createdMediaIds.add(uploadA1.assetId());
        UploadedImportMediaRecord recA1 = new UploadedImportMediaRecord(
                attemptA, "images/a1.png", uploadA1.assetId(), uploadA1.publicId(), uploadA1.imageUrl(), true
        );
        UUID itemA1Id = leaseA.items().get(0).itemId();
        UUID itemA2Id = leaseA.items().get(1).itemId();
        recipeImportService.persistUploadedMediaForItemIfOwned(
                previewA.batchId(), itemA1Id, attemptA, List.of(recA1), t0.plusSeconds(1)
        );

        // Lease expires while Worker A stalls -> Recovery transitions batch to FAILED & discards Attempt A asset
        transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "UPDATE import_batches SET confirm_lease_expires_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)),
                previewA.batchId()
        ));
        recipeImportService.runCleanupCycle();

        ImportBatch afterRecovery = importBatchRepository.findById(previewA.batchId()).orElseThrow();
        assertThat(afterRecovery.getStatus()).isEqualTo(ImportBatchStatus.FAILED);
        assertThat(afterRecovery.getConfirmAttemptId()).isNull();
        assertThat(mediaAssetRepository.findById(uploadA1.assetId()).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.DELETED);

        // Stale Worker A resumes and is rejected at every checkpoint
        Instant tLate = Instant.now();
        assertThat(recipeImportService.renewConfirmLeaseIfOwned(previewA.batchId(), attemptA, tLate)).isFalse();
        assertThatThrownBy(() -> recipeImportService.persistUploadedMediaForItemIfOwned(
                previewA.batchId(), itemA2Id, attemptA, List.of(recA1), tLate
        )).isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_CONFIRM_FENCING_CONFLICT");
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(st ->
                recipeImportService.commitConfirmedRecipesAtomically(
                        previewA.batchId(), admin.id(), attemptA, t0, Map.of(itemA1Id, Map.of("images/a1.png", recA1))
                )
        )).isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_CONFIRM_FENCING_CONFLICT");
        assertThat(recipeImportService.markBatchFailedIfOwned(previewA.batchId(), attemptA, "late worker failure")).isFalse();
        assertThat(recipeRepository.findByRecipeCodeIgnoreCase(codeA1)).isEmpty();
        assertThat(recipeRepository.findByRecipeCodeIgnoreCase(codeA2)).isEmpty();

        // Part B: Attempt A vs Attempt B ownership isolation — Attempt A cannot clobber Attempt B's lease, media JSON, assets, or final commit
        String codeB = "FENCE_B_" + suffix;
        byte[] zipB = buildZip(
                buildWorkbook(
                        List.of(recipeRow(codeB, "Fence B", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT")),
                        List.of(ingRow(codeB, "1", null, ing.code(), ing.name(), "100", "gram", null, "false")),
                        List.of(stepRow(codeB, "1", "S1", "Cook B", "10", null)),
                        List.of(imgRow(codeB, "b1.png", "COVER", null, "true", "Alt B", "0"))
                ),
                Map.of("images/b1.png", png2)
        );
        ImportBatchDetailResponse previewB = recipeImportService.previewImport(
                admin.id(),
                new MockMultipartFile("file", "fenceB.zip", "application/zip", zipB)
        );
        createdBatchIds.add(previewB.batchId());

        RecipeImportServiceImpl.ConfirmLeaseAcquisition leaseB = transactionTemplate.execute(st ->
                recipeImportService.acquireConfirmLeaseOrThrow(previewB.batchId(), admin.id(), Instant.now())
        );
        UUID attemptB = leaseB.attemptId();
        UUID staleAttemptA = UUID.randomUUID();
        UUID itemBId = leaseB.items().get(0).itemId();

        MediaUploadResponse uploadB = mediaService.uploadStagedBytes(admin.id(), MediaAssetScope.RECIPE_IMAGE, png2, "b1.png");
        createdMediaIds.add(uploadB.assetId());
        UploadedImportMediaRecord recB = new UploadedImportMediaRecord(
                attemptB, "images/b1.png", uploadB.assetId(), uploadB.publicId(), uploadB.imageUrl(), true
        );
        recipeImportService.persistUploadedMediaForItemIfOwned(
                previewB.batchId(), itemBId, attemptB, List.of(recB), Instant.now()
        );

        // Stale Attempt A cannot renew, overwrite item checkpoint, mark FAILED, or commit Attempt B's batch
        assertThat(recipeImportService.renewConfirmLeaseIfOwned(previewB.batchId(), staleAttemptA, Instant.now())).isFalse();
        assertThatThrownBy(() -> recipeImportService.persistUploadedMediaForItemIfOwned(
                previewB.batchId(), itemBId, staleAttemptA, List.of(recA1), Instant.now()
        )).isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_CONFIRM_FENCING_CONFLICT");
        assertThat(recipeImportService.markBatchFailedIfOwned(previewB.batchId(), staleAttemptA, "stale clobber")).isFalse();
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(st ->
                recipeImportService.commitConfirmedRecipesAtomically(
                        previewB.batchId(), admin.id(), staleAttemptA, Instant.now(), Map.of(itemBId, Map.of("images/b1.png", recB))
                )
        )).isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_CONFIRM_FENCING_CONFLICT");

        ImportBatch stillOwnedByB = importBatchRepository.findById(previewB.batchId()).orElseThrow();
        assertThat(stillOwnedByB.getStatus()).isEqualTo(ImportBatchStatus.CONFIRMING);
        assertThat(stillOwnedByB.getConfirmAttemptId()).isEqualTo(attemptB);
        ImportBatchItem itemStillB = importBatchItemRepository.findById(itemBId).orElseThrow();
        assertThat(itemStillB.getUploadedMediaJson()).hasSize(1);
        assertThat(itemStillB.getUploadedMediaJson().get(0).attemptId()).isEqualTo(attemptB);
        assertThat(mediaAssetRepository.findById(uploadB.assetId()).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.STAGED);

        // Legitimate Worker B completes commit cleanly and claims assetB -> ATTACHED
        ImportBatchResultPayload resultB = transactionTemplate.execute(st ->
                recipeImportService.commitConfirmedRecipesAtomically(
                        previewB.batchId(), admin.id(), attemptB, Instant.now(), Map.of(itemBId, Map.of("images/b1.png", recB))
                )
        );
        createdRecipeIds.add(resultB.items().get(0).recipeId());
        assertThat(resultB.status()).isEqualTo(ImportBatchStatus.COMPLETED);
        assertThat(mediaAssetRepository.findById(uploadB.assetId()).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.ATTACHED);
    }

    @Test
    void shouldEnforceExplicitPublishedUpdateIntentAndDefensiveRecipeServiceGuard() throws Exception {
        UserResponse authorUser = createUser("r1e.author");
        UserResponse admin = createAdmin("r1e.admin");
        String suffix = uniqueCodeSuffix();

        CategoryResponse category = categoryService.create(new CreateCategoryRequest("CAT_R1E_" + suffix, "Cat R1E " + suffix, null, null, null, null, 0, true));
        IngredientResponse ing = ingredientService.create(new CreateIngredientRequest("ING_R1E_" + suffix, "Ing R1E " + suffix, "SPICE", "gram", List.of("gram"), null, null, true));
        createdCategoryIds.add(category.id());
        createdIngredientIds.add(ing.id());

        String targetCode = "PUB_R1E_" + suffix;
        RecipeDetailResponse created = recipeService.createUserRecipe(authorUser.id(), new CreateRecipeRequest(
                targetCode, "Orig Pub Title", null, "Orig Sum", "Orig Desc", category.id(), RecipeDifficulty.EASY, 10, 15, 2,
                List.of(new RecipeIngredientRequest(ing.id(), ing.name(), null, BigDecimal.TEN, "gram", null, false, 1)),
                List.of(new CookingStepRequest(1, "S1", "Orig instruction", 30, null)),
                List.of(), null, List.of()
        ));
        recipeService.submitForReview(created.id(), authorUser.id());
        RecipeDetailResponse published = recipeService.publishRecipe(created.id(), admin.id());
        createdRecipeIds.add(published.id());

        // 1. Direct RecipeServiceImpl.importUpdateRecipe defense: null targetStatus must reject without clearing published metadata
        ImportRecipeUpsertCommand nullStatusCmd = new ImportRecipeUpsertCommand(
                targetCode,
                "Should Reject",
                null,
                "Should Reject Sum",
                null,
                category.id(),
                RecipeDifficulty.EASY,
                10,
                15,
                2,
                List.of(new RecipeIngredientRequest(ing.id(), ing.name(), null, BigDecimal.TEN, "gram", null, false, 1)),
                List.of(new CookingStepRequest(1, "S1", "New instruction", 30, null)),
                List.of(),
                null,
                List.of(),
                null
        );
        assertThatThrownBy(() -> recipeService.importUpdateRecipe(published.id(), admin.id(), published.version(), nullStatusCmd))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "PUBLISHED_UPDATE_REQUIRES_EXPLICIT_IMPORT_STATUS");

        transactionTemplate.executeWithoutResult(st -> {
            Recipe intact = recipeRepository.findById(published.id()).orElseThrow();
            assertThat(intact.getStatus()).isEqualTo(RecipeStatus.PUBLISHED);
            assertThat(intact.getPublishedAt()).isNotNull();
            assertThat(intact.getReviewedBy()).isNotNull();
            assertThat(intact.getReviewedBy().getId()).isEqualTo(admin.id());
            assertThat(intact.getReviewedAt()).isNotNull();
            assertThat(intact.getVersion()).isEqualTo(published.version());
        });

        // 2. Explicit import_status = DRAFT downgrades PUBLISHED -> DRAFT, clears review/publish metadata, preserves identity & author
        byte[] zipDraft = buildZip(
                buildWorkbook(
                        List.of(recipeRow(targetCode, "Updated to Draft", null, "New Sum", "New Desc", category.code(), "MEDIUM", "15", "20", "4", null, null, null, null, null, null, "DRAFT")),
                        List.of(ingRow(targetCode, "1", null, ing.code(), ing.name(), "25", "gram", "Finely sliced", "false")),
                        List.of(stepRow(targetCode, "1", "S1", "Updated step", "40", null)),
                        List.of()
                ),
                Map.of()
        );
        ImportBatchDetailResponse previewDraft = recipeImportService.previewImport(
                admin.id(),
                new MockMultipartFile("file", "pub-to-draft.zip", "application/zip", zipDraft)
        );
        createdBatchIds.add(previewDraft.batchId());

        assertThat(previewDraft.status()).isEqualTo(ImportBatchStatus.PREVIEWED);
        assertThat(previewDraft.canConfirm()).isTrue();
        assertThat(previewDraft.warningCount()).isEqualTo(1);
        assertThat(previewDraft.items().get(0).action()).isEqualTo(ImportBatchAction.UPDATE);
        assertThat(previewDraft.items().get(0).status()).isEqualTo(ImportBatchItemStatus.VALID);
        assertThat(previewDraft.items().get(0).targetStatus()).isEqualTo(RecipeStatus.DRAFT);
        assertThat(previewDraft.items().get(0).warnings().toString()).contains("UPDATING_PUBLISHED_RECIPE");

        ImportBatchResultPayload result = recipeImportService.confirmImport(previewDraft.batchId(), admin.id());
        assertThat(result.updatedCount()).isEqualTo(1);

        transactionTemplate.executeWithoutResult(st -> {
            Recipe updated = recipeRepository.findById(published.id()).orElseThrow();
            assertThat(updated.getId()).isEqualTo(published.id());
            assertThat(updated.getRecipeCode()).isEqualTo(targetCode);
            assertThat(updated.getCreatedAt()).isEqualTo(published.createdAt());
            assertThat(updated.getAuthor().getId()).isEqualTo(authorUser.id());
            assertThat(updated.getSourceType()).isEqualTo(RecipeSourceType.USER_SUBMISSION);
            assertThat(updated.getStatus()).isEqualTo(RecipeStatus.DRAFT);
            assertThat(updated.getPublishedAt()).isNull();
            assertThat(updated.getReviewedBy()).isNull();
            assertThat(updated.getReviewedAt()).isNull();
            assertThat(updated.getRejectionReason()).isNull();
        });

        Integer importUpdateCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM moderation_logs WHERE recipe_id = ? AND action = ?",
                Integer.class,
                published.id(),
                ModerationAction.IMPORT_UPDATE.name()
        );
        assertThat(importUpdateCount).isEqualTo(1);
    }

    private void stubMockCloudinarySuccess() {
        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString())).thenAnswer(inv -> {
            byte[] bytes = inv.getArgument(0);
            String folder = inv.getArgument(1);
            String leaf = inv.getArgument(2);
            String pubId = folder + "/" + leaf;
            return new MediaUploadResult(pubId, "https://res.cloudinary.com/test/image/upload/v1/" + pubId + ".png", "png", 32, 32, bytes.length);
        });
        when(mediaStorageProvider.destroyImage(anyString())).thenAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"));
    }

    private UserResponse createAdmin(String prefix) {
        UserResponse user = createUser(prefix);
        userService.assignRole(user.id(), RoleName.ADMIN);
        return user;
    }

    private UserResponse createUser(String prefix) {
        UserResponse created = userService.createUser(new CreateUserRequest(
                prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn",
                null,
                "Str0ng!Pass#2026",
                "Test User"
        ));
        createdUserIds.add(created.id());
        return created;
    }

    private static String uniqueCodeSuffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    }

    private static byte[] createPngBytes(Color color) throws IOException {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 32, 32);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static byte[] buildZip(byte[] xlsx, Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry(RecipeImportWorkbookSchema.EXPECTED_WORKBOOK_FILENAME));
            zos.write(xlsx);
            zos.closeEntry();
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private static byte[] buildWorkbook(
            List<List<String>> recipes,
            List<List<String>> ingredients,
            List<List<String>> steps,
            List<List<String>> images
    ) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            writeSheetRows(wb, RecipeImportWorkbookSchema.SHEET_RECIPES, RecipeImportWorkbookSchema.RECIPES_HEADERS, recipes);
            writeSheetRows(wb, RecipeImportWorkbookSchema.SHEET_INGREDIENTS, RecipeImportWorkbookSchema.INGREDIENTS_HEADERS, ingredients);
            writeSheetRows(wb, RecipeImportWorkbookSchema.SHEET_COOKING_STEPS, RecipeImportWorkbookSchema.COOKING_STEPS_HEADERS, steps);
            writeSheetRows(wb, RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES, RecipeImportWorkbookSchema.RECIPE_IMAGES_HEADERS, images);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static void writeSheetRows(XSSFWorkbook wb, String name, List<String> headers, List<List<String>> rows) {
        Sheet sheet = wb.createSheet(name);
        Row header = sheet.createRow(0);
        for (int c = 0; c < headers.size(); c++) {
            header.createCell(c).setCellValue(headers.get(c));
        }
        for (int r = 0; r < rows.size(); r++) {
            Row row = sheet.createRow(r + 1);
            List<String> values = rows.get(r);
            for (int c = 0; c < values.size(); c++) {
                String v = values.get(c);
                Cell cell = row.createCell(c);
                if (v != null) {
                    cell.setCellValue(v);
                }
            }
        }
    }

    private static List<String> recipeRow(
            String code, String title, String slug, String summary, String description,
            String categoryCode, String difficulty, String prep, String cook, String servings,
            String tags, String cal, String pro, String carb, String fat, String fiber, String importStatus
    ) {
        List<String> row = new ArrayList<>();
        row.add(code); row.add(title); row.add(slug); row.add(summary); row.add(description);
        row.add(categoryCode); row.add(difficulty); row.add(prep); row.add(cook); row.add(servings);
        row.add(tags); row.add(cal); row.add(pro); row.add(carb); row.add(fat); row.add(fiber); row.add(importStatus);
        return row;
    }

    private static List<String> ingRow(String code, String sort, String grp, String ingCode, String ingName, String qty, String unit, String prep, String opt) {
        List<String> row = new ArrayList<>();
        row.add(code); row.add(sort); row.add(grp); row.add(ingCode); row.add(ingName);
        row.add(qty); row.add(unit); row.add(prep); row.add(opt);
        return row;
    }

    private static List<String> stepRow(String code, String stepNum, String title, String instruction, String duration, String tip) {
        List<String> row = new ArrayList<>();
        row.add(code); row.add(stepNum); row.add(title); row.add(instruction); row.add(duration); row.add(tip);
        return row;
    }

    private static List<String> imgRow(String code, String fileName, String type, String stepNum, String primary, String alt, String sort) {
        List<String> row = new ArrayList<>();
        row.add(code); row.add(fileName); row.add(type); row.add(stepNum); row.add(primary); row.add(alt); row.add(sort);
        return row;
    }
}
