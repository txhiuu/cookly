package com.cookly.recipeimport;

import com.cookly.auth.security.JwtProperties;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaStorageErrorKind;
import com.cookly.media.provider.MediaStorageException;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.provider.MediaUploadResult;
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageRequest;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.ModerationAction;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.service.RecipeService;
import com.cookly.recipeimport.config.RecipeImportProperties;
import com.cookly.recipeimport.entity.ImportBatch;
import com.cookly.recipeimport.entity.ImportBatchStatus;
import com.cookly.recipeimport.excel.RecipeImportWorkbookSchema;
import com.cookly.recipeimport.repository.ImportBatchRepository;
import com.cookly.recipeimport.service.RecipeImportService;
import com.cookly.recipeimport.storage.ImportArchiveStorage;
import com.cookly.recipeimport.storage.StoredImportArchive;
import com.cookly.support.TestModerationLogCleanupSupport;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL 18 + MockMvc verification for Batch 04 WP04-C bulk ZIP/Excel recipe imports.
 */
@SpringBootTest(properties = {
        "app.media.strict-asset-verification=true",
        "app.media.cleanup.trigger-after-commit=false",
        "app.media.cleanup.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RecipeImportEndToEndIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private RecipeService recipeService;

    @Autowired
    private RecipeRepository recipeRepository;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private ImportBatchRepository importBatchRepository;

    @Autowired
    private RecipeImportService recipeImportService;

    @Autowired
    private ImportArchiveStorage importArchiveStorage;

    @Autowired
    private RecipeImportProperties importProperties;

    @Autowired
    private JwtProperties jwtProperties;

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
    private final List<String> createdTagNames = new CopyOnWriteArrayList<>();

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
            for (String tagName : createdTagNames) {
                jdbcTemplate.update("DELETE FROM tags WHERE LOWER(name) = LOWER(?)", tagName);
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
        createdTagNames.clear();
    }

    @Test
    void shouldEnforceAdminRbacExposeContentDispositionAndDownloadOfficialTemplate() throws Exception {
        UserResponse admin = createUser("wp04c.rbac.admin", Set.of(RoleName.ADMIN));
        UserResponse user = createUser("wp04c.rbac.user", Set.of(RoleName.USER));
        String adminToken = issueToken(admin.id(), List.of("ADMIN"));
        String userToken = issueToken(user.id(), List.of("USER"));
        UUID randomId = UUID.randomUUID();

        // Anonymous rejected (401)
        mockMvc.perform(get("/api/v1/admin/imports/template")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/imports")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/imports/" + randomId)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/admin/imports/" + randomId + "/confirm")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/admin/imports/" + randomId)).andExpect(status().isUnauthorized());

        // Non-admin USER forbidden (403)
        mockMvc.perform(get("/api/v1/admin/imports/template")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/imports")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/imports/" + randomId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/admin/imports/" + randomId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // CORS exposes Content-Disposition on allowed origin preflight
        mockMvc.perform(options("/api/v1/admin/imports/template")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, org.hamcrest.Matchers.containsString("Content-Disposition")));

        // Admin downloads genuine 4-sheet Excel template
        MvcResult templateRes = mockMvc.perform(get("/api/v1/admin/imports/template")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.containsString("cookly_recipes_template.xlsx")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        byte[] xlsxBytes = templateRes.getResponse().getContentAsByteArray();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxBytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(4);
            assertThat(wb.getSheet(RecipeImportWorkbookSchema.SHEET_RECIPES)).isNotNull();
            assertThat(wb.getSheet(RecipeImportWorkbookSchema.SHEET_INGREDIENTS)).isNotNull();
            assertThat(wb.getSheet(RecipeImportWorkbookSchema.SHEET_COOKING_STEPS)).isNotNull();
            assertThat(wb.getSheet(RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES)).isNotNull();
        }
    }

    @Test
    void shouldPreviewValidationMatrixWithoutTouchingCloudinaryOrRecipesAndRejectConfirm() throws Exception {
        UserResponse admin = createUser("wp04c.val.admin", Set.of(RoleName.ADMIN));
        String adminToken = issueToken(admin.id(), List.of("ADMIN"));
        String suffix = uniqueCodeSuffix();

        CategoryResponse activeCat = categoryService.create(new CreateCategoryRequest("CAT_ACT_" + suffix, "Active " + suffix, null, null, null, null, 0, true));
        CategoryResponse inactiveCat = categoryService.create(new CreateCategoryRequest("CAT_INA_" + suffix, "Inactive " + suffix, null, null, null, null, 1, false));
        createdCategoryIds.addAll(List.of(activeCat.id(), inactiveCat.id()));

        IngredientResponse activeIng = ingredientService.create(new CreateIngredientRequest("ING_ACT_" + suffix, "Thit bo " + suffix, "MEAT", "gram", List.of("gram", "kg"), null, null, true));
        createdIngredientIds.add(activeIng.id());

        // Soft-deleted and Archived recipes for target conflict tests
        RecipeDetailResponse softDel = recipeService.createAdminRecipe(admin.id(), new CreateRecipeRequest(
                "SOFT_DEL_" + suffix, "Soft Deleted", null, "Summary", null, activeCat.id(), RecipeDifficulty.EASY, 5, 5, 2,
                List.of(new RecipeIngredientRequest(activeIng.id(), activeIng.name(), null, BigDecimal.ONE, "gram", null, false, 1)),
                List.of(new CookingStepRequest(1, "Step 1", "Cook it.", 10, null)), List.of(), null, List.of()
        ));
        recipeService.softDeleteAdminRecipe(softDel.id(), admin.id());
        createdRecipeIds.add(softDel.id());

        RecipeDetailResponse archived = recipeService.createAdminRecipe(admin.id(), new CreateRecipeRequest(
                "ARCH_" + suffix, "Archived", null, "Summary", null, activeCat.id(), RecipeDifficulty.EASY, 5, 5, 2,
                List.of(new RecipeIngredientRequest(activeIng.id(), activeIng.name(), null, BigDecimal.ONE, "gram", null, false, 1)),
                List.of(new CookingStepRequest(1, "Step 1", "Cook it.", 10, null)), List.of(), null, List.of()
        ));
        recipeService.submitForReview(archived.id(), admin.id());
        recipeService.publishRecipe(archived.id(), admin.id());
        recipeService.archiveRecipe(archived.id(), admin.id());
        createdRecipeIds.add(archived.id());

        byte[] xlsx = buildWorkbook(
                List.of(
                        // Row 2: bad PUBLISHED status, inactive category, missing ingredients/steps
                        recipeRow("BAD_PUB_" + suffix, "Bad Pub", null, "Sum", null, inactiveCat.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "PUBLISHED"),
                        // Row 3: missing image, spoofed SVG image, bad step image ref, unsupported unit
                        recipeRow("BAD_IMG_" + suffix, "Bad Img", null, "Sum", null, activeCat.code(), "MEDIUM", "5", "5", "2", null, null, null, null, null, null, "DRAFT"),
                        // Row 4: soft-deleted target conflict
                        recipeRow("SOFT_DEL_" + suffix, "Soft Conflict", null, "Sum", null, activeCat.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT"),
                        // Row 5: archived target blocked
                        recipeRow("ARCH_" + suffix, "Archived Block", null, "Sum", null, activeCat.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT"),
                        // Row 6 & 7: duplicate recipe_code inside Recipes
                        recipeRow("DUP_" + suffix, "Dup 1", null, "Sum", null, activeCat.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT"),
                        recipeRow("DUP_" + suffix, "Dup 2", null, "Sum", null, activeCat.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT")
                ),
                List.of(
                        ingRow("BAD_IMG_" + suffix, "1", null, activeIng.code(), activeIng.name(), "100", "liter_bad", null, "false"),
                        ingRow("ORPHAN_" + suffix, "1", null, null, "Muoi", "5", "gram", null, "false"),
                        ingRow("SOFT_DEL_" + suffix, "1", null, activeIng.code(), activeIng.name(), "100", "gram", null, "false"),
                        ingRow("ARCH_" + suffix, "1", null, activeIng.code(), activeIng.name(), "100", "gram", null, "false"),
                        ingRow("DUP_" + suffix, "1", null, activeIng.code(), activeIng.name(), "100", "gram", null, "false")
                ),
                List.of(
                        stepRow("BAD_IMG_" + suffix, "1", "B1", "Nau mon", "60", null),
                        stepRow("SOFT_DEL_" + suffix, "1", "B1", "Nau mon", "60", null),
                        stepRow("ARCH_" + suffix, "1", "B1", "Nau mon", "60", null),
                        stepRow("DUP_" + suffix, "1", "B1", "Nau mon", "60", null)
                ),
                List.of(
                        imgRow("BAD_IMG_" + suffix, "missing.jpg", "COVER", null, "true", "Alt", "0"),
                        imgRow("BAD_IMG_" + suffix, "spoof.jpg", "STEP", "99", "true", "Alt", "1")
                )
        );
        byte[] zipBytes = buildZip(xlsx, Map.of("images/spoof.jpg", "<svg xmlns='http://www.w3.org/2000/svg'></svg>".getBytes(StandardCharsets.UTF_8)));

        MvcResult previewRes = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "bad_matrix.zip", "application/zip", zipBytes))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PREVIEW_FAILED"))
                .andExpect(jsonPath("$.data.canConfirm").value(false))
                .andExpect(jsonPath("$.data.errorCount").value(6))
                .andExpect(jsonPath("$.data.errorItemCount").value(6))
                .andReturn();

        JsonNode data = objectMapper.readTree(previewRes.getResponse().getContentAsString()).path("data");
        UUID batchId = UUID.fromString(data.path("batchId").asString());
        createdBatchIds.add(batchId);

        assertThat(importBatchRepository.findById(batchId).orElseThrow().getStagingArchiveKey()).isNull();
        for (JsonNode item : data.path("items")) {
            assertThat(item.path("action").asString()).isEqualTo("ERROR");
            assertThat(item.path("status").asString()).isEqualTo("INVALID");
        }

        assertThat(data.path("globalErrors").toString()).contains("ORPHAN_RECIPE_CODE");
        assertThat(data.path("items").toString())
                .contains("IMPORT_STATUS_FORBIDDEN")
                .contains("CATEGORY_INACTIVE")
                .contains("RECIPE_INGREDIENTS_REQUIRED")
                .contains("UNSUPPORTED_INGREDIENT_UNIT")
                .contains("IMAGE_FILE_NOT_FOUND")
                .contains("INVALID_STEP_IMAGE_REFERENCE")
                .contains("MULTIPLE_PRIMARY_IMAGES")
                .contains("RECIPE_SOFT_DELETED_CONFLICT")
                .contains("RECIPE_ARCHIVED_BLOCKED")
                .contains("DUPLICATE_RECIPE_CODE_IN_WORKBOOK");

        // Zero recipes created & zero Cloudinary uploads on Preview
        assertThat(recipeRepository.findByRecipeCodeIgnoreCase("BAD_PUB_" + suffix)).isEmpty();
        assertThat(recipeRepository.findByRecipeCodeIgnoreCase("BAD_IMG_" + suffix)).isEmpty();
        verifyNoInteractions(mediaStorageProvider);

        // Attempt to confirm invalid batch must fail cleanly with 422
        mockMvc.perform(post("/api/v1/admin/imports/" + batchId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_BATCH_HAS_ERRORS"));
    }

    @Test
    void shouldExecuteTwoPhaseCreateIdempotentConfirmAndWriteModerationLogs() throws Exception {
        UserResponse admin = createUser("wp04c.create.admin", Set.of(RoleName.ADMIN));
        String adminToken = issueToken(admin.id(), List.of("ADMIN"));
        String suffix = uniqueCodeSuffix();

        CategoryResponse category = categoryService.create(new CreateCategoryRequest("CAT_CR_" + suffix, "Mon Nuoc " + suffix, null, null, null, null, 0, true));
        createdCategoryIds.add(category.id());
        IngredientResponse beef = ingredientService.create(new CreateIngredientRequest("ING_BEEF_" + suffix, "Thit Bo " + suffix, "MEAT", "gram", List.of("gram"), null, null, true));
        createdIngredientIds.add(beef.id());

        String tag1 = "tag-imp-" + suffix;
        createdTagNames.add(tag1);

        stubMockCloudinarySuccess();

        byte[] pngCover = createPngBytes(Color.RED);
        byte[] pngStep = createPngBytes(Color.BLUE);
        byte[] xlsx = buildWorkbook(
                List.of(
                        recipeRow("PHO_" + suffix, "Phở bò " + suffix, null, "Nước dùng thanh ngọt", "Mô tả chi tiết", category.code(), "MEDIUM", "25", "120", "4", tag1 + ", " + tag1.toUpperCase(), "480", "28.5", "52.0", "12.0", "3.0", "DRAFT"),
                        recipeRow("BUN_" + suffix, "Bún chả " + suffix, null, "Chả nướng thơm", null, category.code(), "EASY", "20", "25", "2", tag1, null, null, null, null, null, null)
                ),
                List.of(
                        ingRow("PHO_" + suffix, "1", "Nước dùng", beef.code(), beef.name(), "500", "gram", "Thái mỏng", "false"),
                        ingRow("PHO_" + suffix, "2", "Gia vị", null, "Quế hồi " + suffix, null, "g", "Rang thơm", "true"),
                        ingRow("BUN_" + suffix, "1", null, beef.code(), beef.name(), "300", "gram", null, "false")
                ),
                List.of(
                        stepRow("PHO_" + suffix, "1", "Sơ chế", "Ninh xương bò trong 2 giờ.", "7200", "Vớt bọt kỹ"),
                        stepRow("PHO_" + suffix, "2", "Trình bày", "Chan nước dùng nóng lên bánh phở.", "60", null),
                        stepRow("BUN_" + suffix, "1", "Nướng chả", "Nướng chả trên than hoa.", "600", null)
                ),
                List.of(
                        imgRow("PHO_" + suffix, "pho-cover.png", "COVER", null, "true", "Ảnh Phở", "0"),
                        imgRow("PHO_" + suffix, "images/pho-step.png", "STEP", "1", "false", "Bước 1", "1"),
                        imgRow("BUN_" + suffix, "pho-cover.png", "COVER", null, "true", "Ảnh Bún", "0")
                )
        );
        byte[] zipBytes = buildZip(xlsx, Map.of("images/pho-cover.png", pngCover, "images/pho-step.png", pngStep));

        // Phase 1: Preview
        MvcResult previewRes = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "cookly_recipes_import.zip", "application/zip", zipBytes))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PREVIEWED"))
                .andExpect(jsonPath("$.data.canConfirm").value(true))
                .andExpect(jsonPath("$.data.createCount").value(2))
                .andExpect(jsonPath("$.data.updateCount").value(0))
                .andReturn();

        JsonNode previewData = objectMapper.readTree(previewRes.getResponse().getContentAsString()).path("data");
        UUID batchId = UUID.fromString(previewData.path("batchId").asString());
        createdBatchIds.add(batchId);

        assertThat(recipeRepository.findByRecipeCodeIgnoreCase("PHO_" + suffix)).isEmpty();
        assertThat(recipeRepository.findByRecipeCodeIgnoreCase("BUN_" + suffix)).isEmpty();
        verifyNoInteractions(mediaStorageProvider);

        // Staging file exists privately on disk between Preview and Confirm
        String stagingKey = importBatchRepository.findById(batchId).orElseThrow().getStagingArchiveKey();
        assertThat(stagingKey).isNotNull();
        assertThat(Files.exists(importProperties.resolveNormalizedStagingPath().resolve(stagingKey))).isTrue();

        // Phase 2: Confirm
        MvcResult confirmRes = mockMvc.perform(post("/api/v1/admin/imports/" + batchId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.createdCount").value(2))
                .andExpect(jsonPath("$.data.updatedCount").value(0))
                .andReturn();

        JsonNode confirmData = objectMapper.readTree(confirmRes.getResponse().getContentAsString()).path("data");
        Recipe pho = recipeRepository.findByRecipeCodeIgnoreCase("PHO_" + suffix).orElseThrow();
        Recipe bun = recipeRepository.findByRecipeCodeIgnoreCase("BUN_" + suffix).orElseThrow();
        createdRecipeIds.addAll(List.of(pho.getId(), bun.getId()));

        assertThat(pho.getStatus()).isEqualTo(RecipeStatus.DRAFT);
        assertThat(pho.getSourceType()).isEqualTo(RecipeSourceType.IMPORT);
        assertThat(bun.getStatus()).isEqualTo(RecipeStatus.PENDING_REVIEW);
        assertThat(bun.getSourceType()).isEqualTo(RecipeSourceType.IMPORT);

        // Staging ZIP deleted cleanly after completion
        assertThat(Files.exists(importProperties.resolveNormalizedStagingPath().resolve(stagingKey))).isFalse();

        // All uploaded batch assets claimed into ATTACHED
        List<MediaAsset> adminAssets = mediaAssetRepository.findAll().stream()
                .filter(a -> a.getUploadedBy().equals(admin.id()))
                .toList();
        assertThat(adminAssets).hasSize(3);
        assertThat(adminAssets).allMatch(a -> a.getStatus() == MediaAssetStatus.ATTACHED);
        createdMediaIds.addAll(adminAssets.stream().map(MediaAsset::getId).toList());

        // Moderation logs persisted with IMPORT_CREATE
        Integer phoImportCreateLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM moderation_logs WHERE recipe_id = ? AND action = ?",
                Integer.class, pho.getId(), ModerationAction.IMPORT_CREATE.name()
        );
        assertThat(phoImportCreateLogs).isEqualTo(1);

        // Idempotent replay of Confirm returns identical result without extra Cloudinary uploads
        reset(mediaStorageProvider);
        MvcResult replayRes = mockMvc.perform(post("/api/v1/admin/imports/" + batchId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andReturn();
        assertThat(objectMapper.readTree(replayRes.getResponse().getContentAsString()).path("data"))
                .isEqualTo(confirmData);
        verifyNoInteractions(mediaStorageProvider);
    }

    @Test
    void shouldUpdateExistingPublishedRecipePreserveAuthorSourceTypeAndReleaseReplacedImage() throws Exception {
        UserResponse authorUser = createUser("wp04c.orig.user", Set.of(RoleName.USER));
        UserResponse admin = createUser("wp04c.upd.admin", Set.of(RoleName.ADMIN));
        String adminToken = issueToken(admin.id(), List.of("ADMIN"));
        String suffix = uniqueCodeSuffix();

        CategoryResponse category = categoryService.create(new CreateCategoryRequest("CAT_UP_" + suffix, "Cat Up " + suffix, null, null, null, null, 0, true));
        createdCategoryIds.add(category.id());
        IngredientResponse ing = ingredientService.create(new CreateIngredientRequest("ING_UP_" + suffix, "Ing Up " + suffix, "SPICE", "gram", List.of("gram"), null, null, true));
        createdIngredientIds.add(ing.id());

        MediaAsset oldAsset = createManualAsset(authorUser.id(), "cookly/test/recipes/2026/12/old-imp-" + suffix, MediaAssetStatus.STAGED);
        createdMediaIds.add(oldAsset.getId());

        String targetCode = "EXIST_" + suffix;
        RecipeDetailResponse created = recipeService.createUserRecipe(authorUser.id(), new CreateRecipeRequest(
                targetCode, "Original Dish", null, "Orig summary", null, category.id(), RecipeDifficulty.EASY, 10, 15, 2,
                List.of(new RecipeIngredientRequest(ing.id(), ing.name(), null, BigDecimal.TEN, "gram", null, false, 1)),
                List.of(new CookingStepRequest(1, "S1", "Do work", 30, null)),
                List.of(new RecipeImageRequest(RecipeImageType.COVER, null, oldAsset.getPublicId(), oldAsset.getSecureUrl(), "Old", true, 0)),
                null, List.of()
        ));
        recipeService.submitForReview(created.id(), authorUser.id());
        RecipeDetailResponse published = recipeService.publishRecipe(created.id(), admin.id());
        createdRecipeIds.add(published.id());

        stubMockCloudinarySuccess();
        when(mediaStorageProvider.destroyImage(anyString())).thenAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"));

        byte[] blankStatusXlsx = buildWorkbook(
                List.of(recipeRow(targetCode, "Updated Dish " + suffix, null, "Updated summary", "New details", category.code(), "HARD", "20", "40", "6", null, null, null, null, null, null, null)),
                List.of(ingRow(targetCode, "1", null, ing.code(), ing.name(), "25", "gram", "Minced", "false")),
                List.of(stepRow(targetCode, "1", "Step 1", "Updated instruction", "45", "Careful")),
                List.of(imgRow(targetCode, "new-cover.png", "COVER", null, "true", "New alt", "0"))
        );
        byte[] blankStatusZip = buildZip(blankStatusXlsx, Map.of("images/new-cover.png", createPngBytes(Color.GREEN)));

        // R1-E: Blank import_status on PUBLISHED target fails preview explicitly (never auto-defaults to PENDING_REVIEW)
        MvcResult blankPreviewRes = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "update-blank-status.zip", "application/zip", blankStatusZip))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PREVIEW_FAILED"))
                .andExpect(jsonPath("$.data.canConfirm").value(false))
                .andExpect(jsonPath("$.data.validCount").value(0))
                .andExpect(jsonPath("$.data.warningCount").value(1))
                .andExpect(jsonPath("$.data.errorCount").value(1))
                .andExpect(jsonPath("$.data.errorItemCount").value(1))
                .andReturn();
        UUID rejectedBatchId = UUID.fromString(objectMapper.readTree(blankPreviewRes.getResponse().getContentAsString()).path("data").path("batchId").asString());
        createdBatchIds.add(rejectedBatchId);
        assertThat(blankPreviewRes.getResponse().getContentAsString())
                .contains("UPDATING_PUBLISHED_RECIPE")
                .contains("PUBLISHED_UPDATE_REQUIRES_EXPLICIT_IMPORT_STATUS");

        mockMvc.perform(post("/api/v1/admin/imports/" + rejectedBatchId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_BATCH_HAS_ERRORS"));
        assertThat(recipeRepository.findById(published.id()).orElseThrow().getStatus()).isEqualTo(RecipeStatus.PUBLISHED);
        assertThat(recipeRepository.findById(published.id()).orElseThrow().getPublishedAt()).isNotNull();

        // Explicit PENDING_REVIEW import_status succeeds with warning & VALID item status
        byte[] xlsx = buildWorkbook(
                List.of(recipeRow(targetCode, "Updated Dish " + suffix, null, "Updated summary", "New details", category.code(), "HARD", "20", "40", "6", null, null, null, null, null, null, "PENDING_REVIEW")),
                List.of(ingRow(targetCode, "1", null, ing.code(), ing.name(), "25", "gram", "Minced", "false")),
                List.of(stepRow(targetCode, "1", "Step 1", "Updated instruction", "45", "Careful")),
                List.of(imgRow(targetCode, "new-cover.png", "COVER", null, "true", "New alt", "0"))
        );
        byte[] zipBytes = buildZip(xlsx, Map.of("images/new-cover.png", createPngBytes(Color.GREEN)));

        MvcResult previewRes = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "update.zip", "application/zip", zipBytes))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PREVIEWED"))
                .andExpect(jsonPath("$.data.updateCount").value(1))
                .andExpect(jsonPath("$.data.validCount").value(1))
                .andExpect(jsonPath("$.data.warningCount").value(1))
                .andExpect(jsonPath("$.data.errorCount").value(0))
                .andExpect(jsonPath("$.data.canConfirm").value(true))
                .andExpect(jsonPath("$.data.items[0].action").value("UPDATE"))
                .andExpect(jsonPath("$.data.items[0].status").value("VALID"))
                .andReturn();
        UUID batch1Id = UUID.fromString(objectMapper.readTree(previewRes.getResponse().getContentAsString()).path("data").path("batchId").asString());
        createdBatchIds.add(batch1Id);

        assertThat(previewRes.getResponse().getContentAsString()).contains("UPDATING_PUBLISHED_RECIPE");

        mockMvc.perform(post("/api/v1/admin/imports/" + batch1Id + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updatedCount").value(1));

        Recipe updated = recipeRepository.findById(published.id()).orElseThrow();
        assertThat(updated.getTitle()).isEqualTo("Updated Dish " + suffix);
        assertThat(updated.getAuthor().getId()).isEqualTo(authorUser.id());
        assertThat(updated.getSourceType()).isEqualTo(RecipeSourceType.USER_SUBMISSION);
        assertThat(updated.getStatus()).isEqualTo(RecipeStatus.PENDING_REVIEW);
        assertThat(updated.getPublishedAt()).isNull();
        assertThat(updated.getVersion()).isGreaterThan(published.version());

        // Old replaced image moved out of ATTACHED to DELETE_PENDING (scheduler disabled in test context)
        MediaAsset reloadedOld = mediaAssetRepository.findById(oldAsset.getId()).orElseThrow();
        assertThat(reloadedOld.getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);

        Integer importUpdateLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM moderation_logs WHERE recipe_id = ? AND action = ?",
                Integer.class, updated.getId(), ModerationAction.IMPORT_UPDATE.name()
        );
        assertThat(importUpdateLogs).isEqualTo(1);

        // Multiple historical batches can reuse the exact same recipe_code cleanly (no global unique constraint)
        MvcResult preview2Res = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "update2.zip", "application/zip", zipBytes))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canConfirm").value(true))
                .andReturn();
        createdBatchIds.add(UUID.fromString(objectMapper.readTree(preview2Res.getResponse().getContentAsString()).path("data").path("batchId").asString()));
    }

    @Test
    void shouldRollbackAllRecipesAndDiscardStagedMediaOnVersionConflictAndCloudinaryFailure() throws Exception {
        UserResponse admin = createUser("wp04c.rb.admin", Set.of(RoleName.ADMIN));
        String adminToken = issueToken(admin.id(), List.of("ADMIN"));
        String suffix = uniqueCodeSuffix();

        CategoryResponse category = categoryService.create(new CreateCategoryRequest("CAT_RB_" + suffix, "Cat Rb " + suffix, null, null, null, null, 0, true));
        createdCategoryIds.add(category.id());
        IngredientResponse ing = ingredientService.create(new CreateIngredientRequest("ING_RB_" + suffix, "Ing Rb " + suffix, "MEAT", "gram", List.of("gram"), null, null, true));
        createdIngredientIds.add(ing.id());

        String updateCode = "UPD_RB_" + suffix;
        String createCode = "CRE_RB_" + suffix;
        RecipeDetailResponse target = recipeService.createAdminRecipe(admin.id(), new CreateRecipeRequest(
                updateCode, "Target Before", null, "Sum", null, category.id(), RecipeDifficulty.EASY, 5, 5, 2,
                List.of(new RecipeIngredientRequest(ing.id(), ing.name(), null, BigDecimal.ONE, "gram", null, false, 1)),
                List.of(new CookingStepRequest(1, "S1", "Cook", 10, null)), List.of(), null, List.of()
        ));
        createdRecipeIds.add(target.id());

        // Part A: Optimistic version conflict after Preview
        byte[] xlsx = buildWorkbook(
                List.of(
                        recipeRow(createCode, "New Rolled Back", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT"),
                        recipeRow(updateCode, "Concurrent Modified", null, "Sum", null, category.code(), "EASY", "5", "5", "2", null, null, null, null, null, null, "DRAFT")
                ),
                List.of(
                        ingRow(createCode, "1", null, ing.code(), ing.name(), "10", "gram", null, "false"),
                        ingRow(updateCode, "1", null, ing.code(), ing.name(), "20", "gram", null, "false")
                ),
                List.of(
                        stepRow(createCode, "1", "S1", "Step", "10", null),
                        stepRow(updateCode, "1", "S1", "Step", "10", null)
                ),
                List.of(
                        imgRow(createCode, "img1.png", "COVER", null, "true", "Alt 1", "0"),
                        imgRow(updateCode, "img2.png", "COVER", null, "true", "Alt 2", "0")
                )
        );
        byte[] zipBytes = buildZip(xlsx, Map.of("images/img1.png", createPngBytes(Color.CYAN), "images/img2.png", createPngBytes(Color.MAGENTA)));

        MvcResult previewRes = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "rb.zip", "application/zip", zipBytes))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        UUID batchId = UUID.fromString(objectMapper.readTree(previewRes.getResponse().getContentAsString()).path("data").path("batchId").asString());
        createdBatchIds.add(batchId);

        // Concurrent external edit bumps version
        recipeService.updateAdminRecipe(target.id(), admin.id(), new UpdateRecipeRequest(
                "Target Edited Externally", null, "Sum", null, category.id(), RecipeDifficulty.EASY, 5, 5, 2,
                List.of(new RecipeIngredientRequest(ing.id(), ing.name(), null, BigDecimal.ONE, "gram", null, false, 1)),
                List.of(new CookingStepRequest(1, "S1", "Cook", 10, null)), List.of(), null, List.of(),
                target.version()
        ));

        stubMockCloudinarySuccess();
        when(mediaStorageProvider.destroyImage(anyString())).thenAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"));

        mockMvc.perform(post("/api/v1/admin/imports/" + batchId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_VERSION_CONFLICT"));

        assertThat(recipeRepository.findByRecipeCodeIgnoreCase(createCode)).isEmpty();
        assertThat(recipeRepository.findById(target.id()).orElseThrow().getTitle()).isEqualTo("Target Edited Externally");
        assertThat(importBatchRepository.findById(batchId).orElseThrow().getStatus()).isEqualTo(ImportBatchStatus.FAILED);

        List<MediaAsset> discardedAssets = mediaAssetRepository.findAll().stream()
                .filter(a -> a.getUploadedBy().equals(admin.id()))
                .toList();
        assertThat(discardedAssets).hasSize(2);
        assertThat(discardedAssets).allMatch(a -> a.getStatus() == MediaAssetStatus.DELETED);
        createdMediaIds.addAll(discardedAssets.stream().map(MediaAsset::getId).toList());

        // Part B: Mid-Confirm Cloudinary outage discards first staged upload and fails closed
        reset(mediaStorageProvider);
        AtomicInteger callSeq = new AtomicInteger();
        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString())).thenAnswer(inv -> {
            if (callSeq.incrementAndGet() == 1) {
                String folder = inv.getArgument(1);
                String leaf = inv.getArgument(2);
                byte[] bytes = inv.getArgument(0);
                return new MediaUploadResult(folder + "/" + leaf, "https://res.cloudinary.com/test/image/upload/v1/" + folder + "/" + leaf + ".png", "png", 32, 32, bytes.length);
            }
            throw new MediaStorageException(MediaStorageErrorKind.UPSTREAM_SERVER_ERROR, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_UNAVAILABLE", "Simulated Cloudinary outage");
        });
        when(mediaStorageProvider.destroyImage(anyString())).thenAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"));

        MvcResult preview2Res = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "rb2.zip", "application/zip", zipBytes))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        UUID batch2Id = UUID.fromString(objectMapper.readTree(preview2Res.getResponse().getContentAsString()).path("data").path("batchId").asString());
        createdBatchIds.add(batch2Id);

        mockMvc.perform(post("/api/v1/admin/imports/" + batch2Id + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_STORAGE_UNAVAILABLE"));

        verify(mediaStorageProvider, atLeastOnce()).destroyImage(anyString());
        assertThat(recipeRepository.findByRecipeCodeIgnoreCase(createCode)).isEmpty();
        assertThat(importBatchRepository.findById(batch2Id).orElseThrow().getStatus()).isEqualTo(ImportBatchStatus.FAILED);
    }

    @Test
    void shouldHandleCancelHistoryConcurrentConfirmAndCleanupSchedulerRecovery() throws Exception {
        UserResponse admin = createUser("wp04c.mgmt.admin", Set.of(RoleName.ADMIN));
        String adminToken = issueToken(admin.id(), List.of("ADMIN"));
        String suffix = uniqueCodeSuffix();

        CategoryResponse category = categoryService.create(new CreateCategoryRequest("CAT_MG_" + suffix, "Cat Mg " + suffix, null, null, null, null, 0, true));
        createdCategoryIds.add(category.id());
        IngredientResponse ing = ingredientService.create(new CreateIngredientRequest("ING_MG_" + suffix, "Ing Mg " + suffix, "VEG", "gram", List.of("gram"), null, null, true));
        createdIngredientIds.add(ing.id());

        // 1. Cancel PREVIEWED batch
        byte[] zip1 = buildZip(
                buildWorkbook(
                        List.of(recipeRow("CAN_" + suffix, "Cancel Dish", null, "Sum", null, category.code(), "EASY", "5", "5", "1", null, null, null, null, null, null, "DRAFT")),
                        List.of(ingRow("CAN_" + suffix, "1", null, ing.code(), ing.name(), "10", "gram", null, "false")),
                        List.of(stepRow("CAN_" + suffix, "1", "S1", "Step", "10", null)),
                        List.of()
                ),
                Map.of()
        );
        MvcResult p1 = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "cancel.zip", "application/zip", zip1))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        UUID cancelId = UUID.fromString(objectMapper.readTree(p1.getResponse().getContentAsString()).path("data").path("batchId").asString());
        createdBatchIds.add(cancelId);
        String cancelKey = importBatchRepository.findById(cancelId).orElseThrow().getStagingArchiveKey();

        mockMvc.perform(delete("/api/v1/admin/imports/" + cancelId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        assertThat(Files.exists(importProperties.resolveNormalizedStagingPath().resolve(cancelKey))).isFalse();

        mockMvc.perform(post("/api/v1/admin/imports/" + cancelId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_BATCH_CANCELLED"));

        // 2. Concurrent double-confirm race on a valid PREVIEWED batch
        stubMockCloudinarySuccess();
        byte[] zip2 = buildZip(
                buildWorkbook(
                        List.of(recipeRow("RACE_" + suffix, "Race Dish", null, "Sum", null, category.code(), "EASY", "5", "5", "1", null, null, null, null, null, null, "PENDING_REVIEW")),
                        List.of(ingRow("RACE_" + suffix, "1", null, ing.code(), ing.name(), "10", "gram", null, "false")),
                        List.of(stepRow("RACE_" + suffix, "1", "S1", "Step", "10", null)),
                        List.of(imgRow("RACE_" + suffix, "race.png", "COVER", null, "true", "Race", "0"))
                ),
                Map.of("images/race.png", createPngBytes(Color.ORANGE))
        );
        MvcResult p2 = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "race.zip", "application/zip", zip2))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        UUID raceId = UUID.fromString(objectMapper.readTree(p2.getResponse().getContentAsString()).path("data").path("batchId").asString());
        createdBatchIds.add(raceId);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<Integer>> outcomes = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            outcomes.add(pool.submit(() -> {
                gate.await();
                return mockMvc.perform(post("/api/v1/admin/imports/" + raceId + "/confirm")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                        .andReturn().getResponse().getStatus();
            }));
        }
        gate.countDown();
        List<Integer> statuses = List.of(outcomes.get(0).get(15, TimeUnit.SECONDS), outcomes.get(1).get(15, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertThat(statuses).contains(200);
        assertThat(statuses).allMatch(s -> s == 200 || s == 409);
        Recipe raceRecipe = recipeRepository.findByRecipeCodeIgnoreCase("RACE_" + suffix).orElseThrow();
        createdRecipeIds.add(raceRecipe.getId());

        // Completed batch cannot be cancelled
        mockMvc.perform(delete("/api/v1/admin/imports/" + raceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_BATCH_ALREADY_COMPLETED"));

        // History pagination, filtering & detail
        mockMvc.perform(get("/api/v1/admin/imports?status=COMPLETED&page=0&size=10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.batchId=='" + raceId + "')]").exists());
        mockMvc.perform(get("/api/v1/admin/imports/" + raceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result.createdCount").value(1));

        // 3. Cleanup scheduler: expired PREVIEWED -> EXPIRED, stale CONFIRMING -> FAILED + discards STAGED, active CONFIRMING kept
        StoredImportArchive expArchive = importArchiveStorage.store(zip1);
        StoredImportArchive staleArchive = importArchiveStorage.store(zip1);
        StoredImportArchive activeArchive = importArchiveStorage.store(zip1);
        MediaAsset unclaimedStaged = createManualAsset(admin.id(), "cookly/test/recipes/2026/12/stale-unstaged-" + suffix, MediaAssetStatus.STAGED);
        MediaAsset untouchedAttached = createPreStagedAsset(admin.id(), "cookly/test/recipes/2026/12/active-attached-" + suffix);
        createdMediaIds.addAll(List.of(unclaimedStaged.getId(), untouchedAttached.getId()));

        when(mediaStorageProvider.destroyImage(anyString())).thenAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"));

        UUID expiredBatchId = UUID.randomUUID();
        UUID staleConfirmId = UUID.randomUUID();
        UUID activeConfirmId = UUID.randomUUID();
        createdBatchIds.addAll(List.of(expiredBatchId, staleConfirmId, activeConfirmId));

        UUID staleAttemptId = UUID.randomUUID();
        UUID activeAttemptId = UUID.randomUUID();
        Instant past = Instant.now().minusSeconds(3600);
        Instant future = Instant.now().plusSeconds(3600);
        String uploadedJson = "[{\"attemptId\":\"" + staleAttemptId + "\",\"normalizedZipPath\":\"images/a.png\",\"assetId\":\"" + unclaimedStaged.getId()
                + "\",\"publicId\":\"" + unclaimedStaged.getPublicId() + "\",\"secureUrl\":\"" + unclaimedStaged.getSecureUrl()
                + "\",\"createdInBatch\":true}]";

        transactionTemplate.executeWithoutResult(st -> {
            jdbcTemplate.update(
                    "INSERT INTO import_batches (id, uploaded_by, original_filename, archive_sha256, archive_size_bytes, staging_archive_key, status, expires_at) VALUES (?, ?, 'exp.zip', ?, ?, ?, 'PREVIEWED', ?)",
                    expiredBatchId, admin.id(), expArchive.sha256Hex(), expArchive.sizeBytes(), expArchive.storageKey(), java.sql.Timestamp.from(past)
            );
            jdbcTemplate.update(
                    "INSERT INTO import_batches (id, uploaded_by, confirmed_by, original_filename, archive_sha256, archive_size_bytes, staging_archive_key, status, confirm_attempt_id, confirm_lease_expires_at, expires_at) VALUES (?, ?, ?, 'stale.zip', ?, ?, ?, 'CONFIRMING', ?, ?, ?)",
                    staleConfirmId, admin.id(), admin.id(), staleArchive.sha256Hex(), staleArchive.sizeBytes(), staleArchive.storageKey(), staleAttemptId, java.sql.Timestamp.from(past), java.sql.Timestamp.from(future)
            );
            jdbcTemplate.update(
                    "INSERT INTO import_batch_items (id, batch_id, row_number, recipe_code, title, action, status, uploaded_media_json) VALUES (?, ?, 2, 'STALE_1', 'Stale', 'CREATE', 'VALID', CAST(? AS jsonb))",
                    UUID.randomUUID(), staleConfirmId, uploadedJson
            );
            jdbcTemplate.update(
                    "INSERT INTO import_batches (id, uploaded_by, confirmed_by, original_filename, archive_sha256, archive_size_bytes, staging_archive_key, status, confirm_attempt_id, confirm_lease_expires_at, expires_at) VALUES (?, ?, ?, 'active.zip', ?, ?, ?, 'CONFIRMING', ?, ?, ?)",
                    activeConfirmId, admin.id(), admin.id(), activeArchive.sha256Hex(), activeArchive.sizeBytes(), activeArchive.storageKey(), activeAttemptId, java.sql.Timestamp.from(future), java.sql.Timestamp.from(future)
            );
        });

        int cleaned = recipeImportService.runCleanupCycle();
        assertThat(cleaned).isGreaterThanOrEqualTo(2);

        assertThat(importBatchRepository.findById(expiredBatchId).orElseThrow().getStatus()).isEqualTo(ImportBatchStatus.EXPIRED);
        assertThat(Files.exists(importProperties.resolveNormalizedStagingPath().resolve(expArchive.storageKey()))).isFalse();

        assertThat(importBatchRepository.findById(staleConfirmId).orElseThrow().getStatus()).isEqualTo(ImportBatchStatus.FAILED);
        assertThat(Files.exists(importProperties.resolveNormalizedStagingPath().resolve(staleArchive.storageKey()))).isFalse();
        assertThat(mediaAssetRepository.findById(unclaimedStaged.getId()).orElseThrow().getStatus()).isEqualTo(MediaAssetStatus.DELETED);

        // Active confirming & untouched attached assets remain untouched
        assertThat(importBatchRepository.findById(activeConfirmId).orElseThrow().getStatus()).isEqualTo(ImportBatchStatus.CONFIRMING);
        assertThat(Files.exists(importProperties.resolveNormalizedStagingPath().resolve(activeArchive.storageKey()))).isTrue();
        assertThat(mediaAssetRepository.findById(untouchedAttached.getId()).orElseThrow().getStatus()).isEqualTo(MediaAssetStatus.ATTACHED);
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

    private MediaAsset createPreStagedAsset(UUID ownerId, String publicId) {
        return createManualAsset(ownerId, publicId, MediaAssetStatus.ATTACHED);
    }

    private MediaAsset createManualAsset(UUID ownerId, String publicId, MediaAssetStatus status) {
        MediaAsset asset = MediaAsset.createUploadPending(publicId, MediaAssetScope.RECIPE_IMAGE, ownerId, Instant.now().plusSeconds(120));
        asset.markStaged("https://res.cloudinary.com/test/image/upload/v1/" + publicId + ".png", "png", 64, 64, 1024L, Instant.now().plusSeconds(3600));
        if (status == MediaAssetStatus.ATTACHED) {
            asset.markAttached(Instant.now());
        }
        return mediaAssetRepository.saveAndFlush(asset);
    }

    private UserResponse createUser(String emailPrefix, Set<RoleName> roles) {
        UserResponse created = userService.createUser(new CreateUserRequest(
                emailPrefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn",
                null,
                "Str0ng!Pass#2026",
                "Test User"
        ));
        if (roles != null && roles.contains(RoleName.ADMIN)) {
            userService.assignRole(created.id(), RoleName.ADMIN);
        }
        createdUserIds.add(created.id());
        return created;
    }

    private String issueToken(UUID userId, List<String> roles) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(jwtProperties.getIssuer())
                .audience().add(jwtProperties.getAudience()).and()
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .claim("auth_version", 0L)
                .claim("roles", roles)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(900)))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.getSecret())))
                .compact();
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
