package com.cookly.admin.controller;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.entity.Category;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.service.RecipeService;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.admin.controller.AdminDashboardSummaryIntegrationTest$SqlQueryInspector"
})
class AdminDashboardSummaryIntegrationTest {

    public static class SqlQueryInspector implements StatementInspector {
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

    private static final String TEST_PASSWORD = "StrongPass!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private RecipeService recipeService;

    @Autowired
    private RecipeRepository recipeRepository;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdMediaIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            com.cookly.support.TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(
                    jdbcTemplate,
                    createdRecipeIds,
                    createdUserIds
            );
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", recipeId);
            }
            for (UUID mediaId : createdMediaIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE id = ?", mediaId);
            }
            for (UUID catId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", catId);
            }
            for (UUID ingId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdMediaIds.clear();
        createdCategoryIds.clear();
        createdIngredientIds.clear();
        createdUserIds.clear();
        SqlQueryInspector.clear();
    }

    @Test
    void shouldReturnExactPlatformAggregatesOrderedPendingQueueConstantQueriesAndEnforceRbac() throws Exception {
        Integer softDeletedCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recipes WHERE deleted_at IS NOT NULL",
                Integer.class
        );
        int baselineSoftDeleted = softDeletedCount != null ? softDeletedCount : 0;

        // Users: 2 active (admin1 verified, member1 unverified), 1 locked, 1 disabled (emailVerified=true), 1 soft-deleted
        UserResponse admin = createAdmin("dash.admin@cookly.vn", "Dashboard Admin", true, UserStatus.ACTIVE);
        UserResponse author = createUser("dash.author@cookly.vn", "Dashboard Author", false, UserStatus.ACTIVE);
        createUser("dash.locked@cookly.vn", "Locked User", false, UserStatus.LOCKED);
        createUser("dash.disabled@cookly.vn", "Disabled User", true, UserStatus.DISABLED);
        User deletedUser = transactionTemplate.execute(status -> {
            User u = new User("dash.deleted@cookly.vn", null, "$2a$10$hash", "Deleted User");
            u.softDelete();
            return userRepository.saveAndFlush(u);
        });
        createdUserIds.add(deletedUser.getId());

        // Catalog: 1 active cat, 1 inactive cat, 1 soft-deleted cat; 2 active ing, 1 inactive ing, 1 soft-deleted ing
        CategoryResponse activeCat = createCategory("DASH_CAT_1", "Món Chính", true);
        createCategory("DASH_CAT_2", "Món Tạm Ẩn", false);
        CategoryResponse doomedCat = createCategory("DASH_CAT_DEL", "Món Xóa", true);
        categoryService.softDelete(doomedCat.id());

        createIngredient("DASH_ING_1", "Thịt bò", true);
        createIngredient("DASH_ING_2", "Hành lá", true);
        createIngredient("DASH_ING_3", "Gia vị cũ", false);
        IngredientResponse doomedIng = createIngredient("DASH_ING_DEL", "Nguyên liệu xóa", true);
        ingredientService.softDelete(doomedIng.id());

        // Recipes: 1 DRAFT (MANUAL), 3 PENDING_REVIEW (USER_SUBMISSION), 1 PUBLISHED (MANUAL), 1 REJECTED (MANUAL), 1 ARCHIVED (IMPORT), 1 soft-deleted PUBLISHED
        RecipeDetailResponse draft = createRecipe(admin.id(), activeCat.id(), "DASH-DRAFT", "Draft Recipe", true);
        RecipeDetailResponse pending1 = createRecipe(author.id(), activeCat.id(), "DASH-PEND-1", "Oldest Pending", false);
        RecipeDetailResponse pending2 = createRecipe(author.id(), activeCat.id(), "DASH-PEND-2", "Middle Pending", false);
        RecipeDetailResponse pending3 = createRecipe(author.id(), activeCat.id(), "DASH-PEND-3", "Newest Pending", false);
        recipeService.submitForReview(pending1.id(), author.id());
        recipeService.submitForReview(pending2.id(), author.id());
        recipeService.submitForReview(pending3.id(), author.id());
        // Assign deterministic created_at order: pending1 (oldest) < pending2 < pending3
        Instant baseTime = Instant.parse("2026-01-10T08:00:00Z");
        jdbcTemplate.update("UPDATE recipes SET created_at = ? WHERE id = ?", Timestamp.from(baseTime), pending1.id());
        jdbcTemplate.update("UPDATE recipes SET created_at = ? WHERE id = ?", Timestamp.from(baseTime.plusSeconds(60)), pending2.id());
        jdbcTemplate.update("UPDATE recipes SET created_at = ? WHERE id = ?", Timestamp.from(baseTime.plusSeconds(120)), pending3.id());

        RecipeDetailResponse published = createRecipe(admin.id(), activeCat.id(), "DASH-PUB", "Published Recipe", true);
        recipeService.publishRecipe(published.id(), admin.id());

        RecipeDetailResponse rejected = createRecipe(author.id(), activeCat.id(), "DASH-REJ", "Rejected Recipe", false);
        recipeService.submitForReview(rejected.id(), author.id());
        recipeService.rejectRecipe(rejected.id(), admin.id(), new com.cookly.recipe.dto.RejectRecipeRequest("Thiếu bước"));

        RecipeDetailResponse archivedTarget = createRecipe(admin.id(), activeCat.id(), "DASH-ARCH", "Archived Recipe", true);
        recipeService.publishRecipe(archivedTarget.id(), admin.id());
        recipeService.archiveRecipe(archivedTarget.id(), admin.id());

        // Seed 1 IMPORT non-deleted ARCHIVED -> wait let's keep archivedTarget as IMPORT via direct repository entity
        Recipe importedRecipe = transactionTemplate.execute(status -> {
            Category catRef = categoryRepository.findById(activeCat.id()).orElseThrow();
            User authorRef = userRepository.findById(admin.id()).orElseThrow();
            Recipe r = new Recipe(
                    "DASH-IMPORT", "Imported Recipe", "dash-imported-recipe",
                    catRef, authorRef, RecipeDifficulty.EASY, 10, 15, 2, RecipeSourceType.IMPORT
            );
            r.setStatus(RecipeStatus.PUBLISHED);
            r.setPublishedAt(Instant.now());
            return recipeRepository.saveAndFlush(r);
        });
        createdRecipeIds.add(importedRecipe.getId());

        RecipeDetailResponse deletedRecipe = createRecipe(admin.id(), activeCat.id(), "DASH-DEL", "Soft Deleted Recipe", true);
        recipeService.softDeleteAdminRecipe(deletedRecipe.id(), admin.id());

        // Seed MediaAssets across ALL 6 statuses
        Instant future = Instant.now().plusSeconds(3600);
        seedMedia(admin.id(), "cookly/dash/up", MediaState.UPLOAD_PENDING, future);
        seedMedia(admin.id(), "cookly/dash/st", MediaState.STAGED, future);
        seedMedia(admin.id(), "cookly/dash/at1", MediaState.ATTACHED, future);
        seedMedia(admin.id(), "cookly/dash/at2", MediaState.ATTACHED, future);
        seedMedia(admin.id(), "cookly/dash/dp", MediaState.DELETE_PENDING, future);
        seedMedia(admin.id(), "cookly/dash/de", MediaState.DELETED, future);
        seedMedia(admin.id(), "cookly/dash/df", MediaState.DELETE_FAILED, future);

        String adminToken = login(admin.email());
        String userToken = login(author.email());

        // RBAC + Validation checks
        mockMvc.perform(get("/api/v1/admin/dashboard/summary")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("queueLimit", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("queueLimit", "21"))
                .andExpect(status().isBadRequest());

        // Measure query count for queueLimit=1 vs queueLimit=2
        SqlQueryInspector.clear();
        mockMvc.perform(get("/api/v1/admin/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("queueLimit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingReviewQueue.length()").value(1));
        int queriesFor1 = SqlQueryInspector.snapshot().size();

        SqlQueryInspector.clear();
        mockMvc.perform(get("/api/v1/admin/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("queueLimit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                // Recipes: 1 draft + 3 pending + 2 published (DASH-PUB + DASH-IMPORT) + 1 rejected + 1 archived = 8 non-deleted; 1 soft-deleted
                .andExpect(jsonPath("$.data.recipes.totalNonDeleted").value(8))
                .andExpect(jsonPath("$.data.recipes.draft").value(1))
                .andExpect(jsonPath("$.data.recipes.pendingReview").value(3))
                .andExpect(jsonPath("$.data.recipes.published").value(2))
                .andExpect(jsonPath("$.data.recipes.rejected").value(1))
                .andExpect(jsonPath("$.data.recipes.archived").value(1))
                .andExpect(jsonPath("$.data.recipes.softDeleted").value(baselineSoftDeleted + 1))
                .andExpect(jsonPath("$.data.recipes.bySource.manual").value(3))
                .andExpect(jsonPath("$.data.recipes.bySource.imported").value(1))
                .andExpect(jsonPath("$.data.recipes.bySource.userSubmission").value(4))
                // Users: 4 non-deleted (2 active, 1 locked, 1 disabled, 2 emailVerified, 1 activeAdmin)
                .andExpect(jsonPath("$.data.users.total").value(4))
                .andExpect(jsonPath("$.data.users.active").value(2))
                .andExpect(jsonPath("$.data.users.locked").value(1))
                .andExpect(jsonPath("$.data.users.disabled").value(1))
                .andExpect(jsonPath("$.data.users.emailVerified").value(2))
                .andExpect(jsonPath("$.data.users.activeAdmins").value(1))
                // Catalog
                .andExpect(jsonPath("$.data.catalog.totalCategories").value(2))
                .andExpect(jsonPath("$.data.catalog.activeCategories").value(1))
                .andExpect(jsonPath("$.data.catalog.inactiveCategories").value(1))
                .andExpect(jsonPath("$.data.catalog.totalIngredients").value(3))
                .andExpect(jsonPath("$.data.catalog.activeIngredients").value(2))
                .andExpect(jsonPath("$.data.catalog.inactiveIngredients").value(1))
                // Media
                .andExpect(jsonPath("$.data.media.totalAssets").value(7))
                .andExpect(jsonPath("$.data.media.uploadPending").value(1))
                .andExpect(jsonPath("$.data.media.staged").value(1))
                .andExpect(jsonPath("$.data.media.attached").value(2))
                .andExpect(jsonPath("$.data.media.deletePending").value(1))
                .andExpect(jsonPath("$.data.media.deleted").value(1))
                .andExpect(jsonPath("$.data.media.deleteFailed").value(1))
                // Pending Review Queue strictly oldest-first bounded by queueLimit=2
                .andExpect(jsonPath("$.data.pendingReviewQueue.length()").value(2))
                .andExpect(jsonPath("$.data.pendingReviewQueue[0].id").value(pending1.id().toString()))
                .andExpect(jsonPath("$.data.pendingReviewQueue[1].id").value(pending2.id().toString()))
                .andExpect(jsonPath("$.data.pendingReviewQueue[0].author.email").doesNotExist());
        int queriesFor2 = SqlQueryInspector.snapshot().size();

        assertThat(queriesFor1).isLessThanOrEqualTo(15);
        assertThat(queriesFor2).isEqualTo(queriesFor1);
        assertThat(draft.id()).isNotNull();
    }

    private enum MediaState {
        UPLOAD_PENDING, STAGED, ATTACHED, DELETE_PENDING, DELETED, DELETE_FAILED
    }

    private void seedMedia(UUID ownerId, String publicId, MediaState state, Instant future) {
        MediaAsset asset = MediaAsset.createUploadPending(publicId, MediaAssetScope.RECIPE_IMAGE, ownerId, future);
        if (state != MediaState.UPLOAD_PENDING) {
            asset.markStaged("https://res.cloudinary.com/demo/image/upload/v1/" + publicId + ".jpg", "jpg", 800, 600, 20000L, future);
        }
        switch (state) {
            case ATTACHED -> asset.markAttached(Instant.now());
            case DELETE_PENDING -> asset.markDeletePending(future, "Cleanup test");
            case DELETED -> asset.markDeleted(Instant.now());
            case DELETE_FAILED -> asset.markDeleteFailedFromPendingRecovery("Failed test");
            case UPLOAD_PENDING, STAGED -> {}
        }
        MediaAsset saved = mediaAssetRepository.saveAndFlush(asset);
        createdMediaIds.add(saved.getId());
    }

    private RecipeDetailResponse createRecipe(
            UUID authorId,
            UUID categoryId,
            String code,
            String title,
            boolean adminCreate
    ) {
        CreateRecipeRequest req = new CreateRecipeRequest(
                code,
                title,
                null,
                "Summary",
                "Description",
                categoryId,
                RecipeDifficulty.MEDIUM,
                10,
                20,
                2,
                List.of(new RecipeIngredientRequest(null, "Thịt", null, new BigDecimal("200.000"), "g", null, false, 0)),
                List.of(new CookingStepRequest(1, "Nấu", "Nấu chín đều.", 120, null)),
                null,
                null,
                null
        );
        RecipeDetailResponse created = adminCreate
                ? recipeService.createAdminRecipe(authorId, req)
                : recipeService.createUserRecipe(authorId, req);
        createdRecipeIds.add(created.id());
        return created;
    }

    private String login(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Client-Platform", "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + TEST_PASSWORD + "\",\"devicePlatform\":\"IOS\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("accessToken").asString();
    }

    private UserResponse createUser(String email, String fullName, boolean emailVerified, UserStatus userStatus) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, TEST_PASSWORD, fullName));
        createdUserIds.add(created.id());
        if (emailVerified || userStatus != UserStatus.ACTIVE) {
            transactionTemplate.executeWithoutResult(status -> {
                User managed = userRepository.findById(created.id()).orElseThrow();
                if (emailVerified) {
                    managed.markEmailVerified(Instant.now());
                }
                managed.setStatus(userStatus);
                userRepository.saveAndFlush(managed);
            });
        }
        return created;
    }

    private UserResponse createAdmin(String email, String fullName, boolean emailVerified, UserStatus userStatus) {
        UserResponse created = createUser(email, fullName, emailVerified, userStatus);
        userService.assignRole(created.id(), RoleName.ADMIN);
        return created;
    }

    private CategoryResponse createCategory(String code, String name, boolean active) {
        CategoryResponse created = categoryService.create(
                new CreateCategoryRequest(code, name, null, null, null, null, 1, active)
        );
        createdCategoryIds.add(created.id());
        return created;
    }

    private IngredientResponse createIngredient(String code, String name, boolean active) {
        IngredientResponse created = ingredientService.create(
                new CreateIngredientRequest(code, name, "MEAT_SEAFOOD", "g", List.of("g"), null, null, active)
        );
        createdIngredientIds.add(created.id());
        return created;
    }
}
