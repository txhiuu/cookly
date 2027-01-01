package com.cookly.interaction;

import com.cookly.auth.security.JwtService;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.interaction.dto.CommentDeletionResponse;
import com.cookly.interaction.dto.CreateRecipeCommentRequest;
import com.cookly.interaction.dto.CreateRecipeReviewRequest;
import com.cookly.interaction.service.CommentService;
import com.cookly.interaction.service.ReviewService;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.ImportRecipeUpsertCommand;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.service.RecipeService;
import com.cookly.support.TestModerationLogCleanupSupport;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.hikari.maximum-pool-size=10",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.interaction.ReviewAndCommentIntegrationTest$SqlCounterInspector"
})
class ReviewAndCommentIntegrationTest {

    public static class SqlCounterInspector implements StatementInspector {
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
    private ReviewService reviewService;
    @Autowired
    private CommentService commentService;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM comments WHERE recipe_id = ? AND parent_id IS NOT NULL", recipeId);
                jdbcTemplate.update("DELETE FROM comments WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM reviews WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM favorites WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipe_engagement_stats WHERE recipe_id = ?", recipeId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM comments WHERE author_id = ? AND parent_id IS NOT NULL", userId);
                jdbcTemplate.update("DELETE FROM comments WHERE author_id = ?", userId);
                jdbcTemplate.update("DELETE FROM reviews WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM favorites WHERE user_id = ?", userId);
            }
            TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(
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
        createdIngredientIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldEnforceMandatoryEngagementStatsOnCreateAndFullReviewLifecycleWithoutMutatingRecipeEtag() throws Exception {
        UserResponse author = createUser("wp51a.author@cookly.vn", "chef_author_51a", "Tác giả Món");
        UserResponse userB = createUser("wp51a.userb@cookly.vn", "reviewer_b_51a", "Người Đánh Giá B");
        UserResponse userC = createUser("wp51a.userc@cookly.vn", "reviewer_c_51a", "Người Đánh Giá C");
        UserResponse admin = createAdmin("wp51a.admin@cookly.vn", "Quản Trị 5.1A");
        CategoryResponse category = createCategory("CAT51A", "Món 5.1A");
        IngredientResponse ingredient = createIngredient("ING51A", "Gà Ta 51A", "g", List.of("g", "kg"));

        String authorToken = bearer(author.id(), Set.of(RoleName.USER));
        String tokenB = bearer(userB.id(), Set.of(RoleName.USER));
        String tokenC = bearer(userC.id(), Set.of(RoleName.USER));
        String adminToken = bearer(admin.id(), Set.of(RoleName.USER, RoleName.ADMIN));

        // 1. Verify Mandatory 1:1 stats row across user create, admin create, and bulk import CREATE
        RecipeDetailResponse userRecipe = recipeService.createUserRecipe(
                author.id(),
                buildCreateRecipeRequest("REC-51A-U", "Gà Luộc Lá Chanh", category.id(), ingredient.id())
        );
        createdRecipeIds.add(userRecipe.id());

        RecipeDetailResponse adminRecipe = recipeService.createAdminRecipe(
                admin.id(),
                buildCreateRecipeRequest("REC-51A-A", "Bún Thang Hà Nội", category.id(), ingredient.id())
        );
        createdRecipeIds.add(adminRecipe.id());

        RecipeDetailResponse importedDraft = recipeService.importCreateRecipe(
                admin.id(),
                new ImportRecipeUpsertCommand(
                        "REC-51A-IMP",
                        "Cháo Gà Nấm",
                        null,
                        "Tóm tắt import",
                        "Mô tả import",
                        category.id(),
                        RecipeDifficulty.EASY,
                        10,
                        20,
                        2,
                        List.of(new RecipeIngredientRequest(ingredient.id(), "Gà ta", null, new BigDecimal("200"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Nấu cháo", "Ninh nhỏ lửa.", 600, null)),
                        List.of(),
                        null,
                        List.of(),
                        RecipeStatus.DRAFT
                )
        );
        createdRecipeIds.add(importedDraft.id());
        // Check 1:1 row invariant BEFORE publish
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM recipe_engagement_stats WHERE recipe_id = ?",
                Integer.class,
                importedDraft.id()
        )).isEqualTo(1);
        RecipeDetailResponse importedRecipe = recipeService.publishRecipe(importedDraft.id(), admin.id());

        for (UUID id : List.of(userRecipe.id(), adminRecipe.id(), importedRecipe.id())) {
            Integer statsExists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM recipe_engagement_stats WHERE recipe_id = ?",
                    Integer.class,
                    id
            );
            assertThat(statsExists).isEqualTo(1);
        }

        // Draft recipe: GET -> 404 RECIPE_NOT_FOUND, POST -> 422 RECIPE_NOT_PUBLIC
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", userRecipe.id()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", userRecipe.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 5, "comment": "Draft cannot be reviewed"}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_PUBLIC"));

        // Publish userRecipe and capture initial version & Admin moderation ETag
        recipeService.submitForReview(userRecipe.id(), author.id());
        RecipeDetailResponse published = recipeService.publishRecipe(userRecipe.id(), admin.id());
        String initialEtag = fetchAdminDetailEtag(adminToken, published.id());
        long initialRecipeVersion = published.version();

        // Guest empty GET
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", published.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.averageRating").value(0))
                .andExpect(jsonPath("$.data.summary.reviewCount").value(0))
                .andExpect(jsonPath("$.data.summary.distribution['5']").value(0))
                .andExpect(jsonPath("$.data.myReview").value(nullValue()))
                .andExpect(jsonPath("$.data.items").isEmpty());

        // Author self-review blocked (422 SELF_REVIEW_NOT_ALLOWED)
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", published.id())
                        .header(HttpHeaders.AUTHORIZATION, authorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 5, "comment": "Own dish"}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("SELF_REVIEW_NOT_ALLOWED"));

        // HTML markup blocked (400 INVALID_TEXT_INPUT)
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 5, "comment": "<img src=x onerror=alert(1)>"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TEXT_INPUT"));

        // User B creates 5-star review without comment
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 5}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.rating").value(5))
                .andExpect(jsonPath("$.data.comment").value(nullValue()))
                .andExpect(jsonPath("$.data.summary.averageRating").value(5.0))
                .andExpect(jsonPath("$.data.summary.reviewCount").value(1));

        // User B duplicate POST blocked (409 REVIEW_ALREADY_EXISTS)
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 4, "comment": "Second attempt"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("REVIEW_ALREADY_EXISTS"));

        // User C creates 4-star review
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 4, "comment": "Thơm và vừa miệng."}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.summary.averageRating").value(4.5))
                .andExpect(jsonPath("$.data.summary.reviewCount").value(2));

        // Authenticated GET for User B includes myReview, rating=5 filter, and sort
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", published.id())
                        .param("rating", "5")
                        .param("sort", "rating,asc")
                        .header(HttpHeaders.AUTHORIZATION, tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.myReview.rating").value(5))
                .andExpect(jsonPath("$.data.myReview.version").value(0))
                .andExpect(jsonPath("$.data.summary.reviewCount").value(2))
                .andExpect(jsonPath("$.data.summary.distribution['5']").value(1))
                .andExpect(jsonPath("$.data.summary.distribution['4']").value(1))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].rating").value(5));

        // Stale version on PUT -> 409 REVIEW_VERSION_CONFLICT; valid PUT -> 200 (version=1, rating=3)
        mockMvc.perform(put("/api/v1/recipes/{recipeId}/reviews/me", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 3, "comment": "Edited note", "version": 99}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("REVIEW_VERSION_CONFLICT"));

        mockMvc.perform(put("/api/v1/recipes/{recipeId}/reviews/me", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 3, "comment": "Edited note", "version": 0}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rating").value(3))
                .andExpect(jsonPath("$.data.comment").value("Edited note"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.summary.averageRating").value(3.5))
                .andExpect(jsonPath("$.data.summary.reviewCount").value(2));

        // Verify Recipe version and Admin moderation ETag remain completely untouched
        mockMvc.perform(post("/api/v1/favorites/{recipeId}", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB))
                .andExpect(status().isOk());
        assertThat(fetchAdminDetailEtag(adminToken, published.id())).isEqualTo(initialEtag);
        Long dbRecipeVersion = jdbcTemplate.queryForObject("SELECT version FROM recipes WHERE id = ?", Long.class, published.id());
        assertThat(dbRecipeVersion).isEqualTo(initialRecipeVersion);

        // Hide User C's review by moderation & reconcile stats -> excluded from listing/summary, PUT/DELETE -> 422
        transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "UPDATE reviews SET moderation_status = 'HIDDEN_BY_MODERATION', moderation_reason = 'Spam', moderated_at = NOW() WHERE recipe_id = ? AND user_id = ?",
                published.id(), userC.id()
        ));
        reviewService.reconcileRecipeStats(published.id());

        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.reviewCount").value(1))
                .andExpect(jsonPath("$.data.summary.averageRating").value(3.0))
                .andExpect(jsonPath("$.data.myReview").value(nullValue()))
                .andExpect(jsonPath("$.data.items.length()").value(1));

        mockMvc.perform(put("/api/v1/recipes/{recipeId}/reviews/me", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 5, "comment": "Trying to overwrite hidden", "version": 0}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("REVIEW_HIDDEN_BY_MODERATION"));

        mockMvc.perform(delete("/api/v1/recipes/{recipeId}/reviews/me", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenC))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("REVIEW_HIDDEN_BY_MODERATION"));

        // Soft-delete User B's visible review frees unique slot & recalculates stats to 0
        mockMvc.perform(delete("/api/v1/recipes/{recipeId}/reviews/me", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewCount").value(0))
                .andExpect(jsonPath("$.data.averageRating").value(0));

        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", published.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 2, "comment": "Fresh review after soft delete"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rating").value(2))
                .andExpect(jsonPath("$.data.summary.reviewCount").value(1))
                .andExpect(jsonPath("$.data.summary.averageRating").value(2.0));

        // Corrupt stats artificially -> reconcileRecipeStats restores truth without bumping recipes.version
        transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "UPDATE recipe_engagement_stats SET favorite_count = 999, review_count = 99, rating_sum = 499, average_rating = 5.00 WHERE recipe_id = ?",
                published.id()
        ));
        reviewService.reconcileRecipeStats(published.id());
        Long fixedFav = jdbcTemplate.queryForObject("SELECT favorite_count FROM recipe_engagement_stats WHERE recipe_id = ?", Long.class, published.id());
        Integer fixedCount = jdbcTemplate.queryForObject("SELECT review_count FROM recipe_engagement_stats WHERE recipe_id = ?", Integer.class, published.id());
        BigDecimal fixedAvg = jdbcTemplate.queryForObject("SELECT average_rating FROM recipe_engagement_stats WHERE recipe_id = ?", BigDecimal.class, published.id());
        assertThat(fixedFav).isEqualTo(1L);
        assertThat(fixedCount).isEqualTo(1);
        assertThat(fixedAvg).isEqualByComparingTo("2.00");
        assertThat(jdbcTemplate.queryForObject("SELECT version FROM recipes WHERE id = ?", Long.class, published.id()))
                .isEqualTo(initialRecipeVersion);

        // Transaction rollback atomicity check
        try {
            transactionTemplate.executeWithoutResult(st -> {
                reviewService.createReview(importedRecipe.id(), userB.id(), new CreateRecipeReviewRequest(5, "Will rollback"));
                throw new IllegalStateException("Forced rollback");
            });
        } catch (IllegalStateException ignored) {
        }
        Integer rollbackReviews = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reviews WHERE recipe_id = ?", Integer.class, importedRecipe.id());
        Integer rollbackStatsCount = jdbcTemplate.queryForObject("SELECT review_count FROM recipe_engagement_stats WHERE recipe_id = ?", Integer.class, importedRecipe.id());
        assertThat(rollbackReviews).isZero();
        assertThat(rollbackStatsCount).isZero();
    }

    @Test
    void shouldEnforceTwoLevelCommentsOwnershipPlaceholderPrivacyAndConstantQueryBudget() throws Exception {
        UserResponse author = createUser("wp51a.cmt.author@cookly.vn", "cmt_author", "Tác giả");
        UserResponse userB = createUser("wp51a.cmt.userb@cookly.vn", "cmt_user_b", "Bạn B");
        UserResponse userC = createUser("wp51a.cmt.userc@cookly.vn", "cmt_user_c", "Bạn C");
        UserResponse admin = createAdmin("wp51a.cmt.admin@cookly.vn", "Admin");
        CategoryResponse category = createCategory("CAT51C", "Món Bánh 5.1A");
        IngredientResponse ingredient = createIngredient("ING51C", "Bột Mì 51A", "g", List.of("g"));

        RecipeDetailResponse recipe1 = publishRecipe(author, admin, category, ingredient, "REC-CMT-1", "Bánh Mì Nướng");
        RecipeDetailResponse recipe2 = publishRecipe(author, admin, category, ingredient, "REC-CMT-2", "Bánh Bông Lan");

        String tokenB = bearer(userB.id(), Set.of(RoleName.USER));
        String tokenC = bearer(userC.id(), Set.of(RoleName.USER));

        // Create root comment + level-1 reply
        MvcResult rootRes = mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipe1.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Mình có thể thay bơ lạt bằng dầu dừa không?"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andReturn();
        UUID rootId = UUID.fromString(readData(rootRes).path("id").asString());

        MvcResult replyRes = mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipe1.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Được nhé, giữ tỉ lệ 80%% dầu dừa.", "parentId": "%s"}
                                """.formatted(rootId)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID replyId = UUID.fromString(readData(replyRes).path("id").asString());

        // Block level-2 reply (parent = replyId -> 400 COMMENT_MAX_DEPTH_EXCEEDED)
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipe1.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Cảm ơn bạn!", "parentId": "%s"}
                                """.formatted(replyId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("COMMENT_MAX_DEPTH_EXCEEDED"));

        // Block cross-recipe parent (parent in recipe1, request to recipe2 -> 400 COMMENT_PARENT_TARGET_MISMATCH)
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipe2.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Cross-target reply", "parentId": "%s"}
                                """.formatted(rootId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("COMMENT_PARENT_TARGET_MISMATCH"));

        // Non-owner edit/delete blocked (403 FORBIDDEN)
        mockMvc.perform(put("/api/v1/comments/{commentId}", rootId)
                        .header(HttpHeaders.AUTHORIZATION, tokenC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Unauthorized edit", "version": 0}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/comments/{commentId}", rootId)
                        .header(HttpHeaders.AUTHORIZATION, tokenC))
                .andExpect(status().isForbidden());

        // Owner stale version -> 409; valid edit -> 200 (version=1, editedAt != null)
        mockMvc.perform(put("/api/v1/comments/{commentId}", rootId)
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Edited question?", "version": 99}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("COMMENT_VERSION_CONFLICT"));

        mockMvc.perform(put("/api/v1/comments/{commentId}", rootId)
                        .header(HttpHeaders.AUTHORIZATION, tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Edited question?", "version": 0}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.editedAt").isNotEmpty());

        // Delete root WITH active reply -> DELETED_PLACEHOLDER, DB content IS NULL, GET leaks zero content
        mockMvc.perform(delete("/api/v1/comments/{commentId}", rootId)
                        .header(HttpHeaders.AUTHORIZATION, tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedMode").value("PLACEHOLDER"))
                .andExpect(jsonPath("$.data.placeholder").value(true));

        String rawDbContent = jdbcTemplate.queryForObject("SELECT content FROM comments WHERE id = ?", String.class, rootId);
        assertThat(rawDbContent).isNull();

        mockMvc.perform(get("/api/v1/recipes/{recipeId}/comments", recipe1.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].placeholder").value(true))
                .andExpect(jsonPath("$.data[0].content").value(nullValue()))
                .andExpect(jsonPath("$.data[0].author").value(nullValue()))
                .andExpect(jsonPath("$.data[0].lifecycleStatus").value("DELETED_PLACEHOLDER"))
                .andExpect(jsonPath("$.data[0].replies.length()").value(1))
                .andExpect(jsonPath("$.data[0].replies[0].content").value("Được nhé, giữ tỉ lệ 80% dầu dừa."));

        // Replying to placeholder root -> 422 COMMENT_PARENT_UNAVAILABLE
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipe1.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Late reply", "parentId": "%s"}
                                """.formatted(rootId)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("COMMENT_PARENT_UNAVAILABLE"));

        // Deleting last reply collapses empty DELETED_PLACEHOLDER root -> DELETED
        mockMvc.perform(delete("/api/v1/comments/{commentId}", replyId)
                        .header(HttpHeaders.AUTHORIZATION, tokenC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedMode").value("REMOVED"));

        mockMvc.perform(get("/api/v1/recipes/{recipeId}/comments", recipe1.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        // Moderated HIDDEN_BY_MODERATION root with active reply: masks content=null & author=null, preserves replies
        UUID modRootId = commentService.createComment(
                recipe1.id(),
                userB.id(),
                new CreateRecipeCommentRequest("Inappropriate root text", null)
        ).id();
        commentService.createComment(
                recipe1.id(),
                userC.id(),
                new CreateRecipeCommentRequest("Visible reply under hidden root", modRootId)
        );
        transactionTemplate.executeWithoutResult(st -> jdbcTemplate.update(
                "UPDATE comments SET lifecycle_status = 'HIDDEN_BY_MODERATION', content = NULL, moderation_reason = 'Policy', moderated_at = NOW() WHERE id = ?",
                modRootId
        ));
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/comments", recipe1.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].placeholder").value(true))
                .andExpect(jsonPath("$.data[0].lifecycleStatus").value("HIDDEN_BY_MODERATION"))
                .andExpect(jsonPath("$.data[0].content").value(nullValue()))
                .andExpect(jsonPath("$.data[0].author").value(nullValue()))
                .andExpect(jsonPath("$.data[0].replies[0].content").value("Visible reply under hidden root"));
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipe1.id())
                        .header(HttpHeaders.AUTHORIZATION, tokenC)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Reply to hidden root", "parentId": "%s"}
                                """.formatted(modRootId)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("COMMENT_PARENT_UNAVAILABLE"));

        // Populate 5 roots x 4 replies = 25 comments and prove O(1) constant query count
        for (int r = 0; r < 5; r++) {
            var rootCreated = commentService.createComment(recipe2.id(), userB.id(), new CreateRecipeCommentRequest("Root #" + r, null));
            for (int c = 0; c < 4; c++) {
                commentService.createComment(recipe2.id(), userC.id(), new CreateRecipeCommentRequest("Reply #" + c, rootCreated.id()));
            }
        }
        // Also populate 5 reviews on recipe2 for review listing query count verification
        for (int i = 0; i < 5; i++) {
            UserResponse reviewer = createUser("wp51a.rev." + i + "@cookly.vn", "rev_u_" + i, "Reviewer " + i);
            reviewService.createReview(recipe2.id(), reviewer.id(), new CreateRecipeReviewRequest(1 + (i % 5), "Note " + i));
        }

        SqlCounterInspector.clear();
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/comments", recipe2.id())
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5))
                .andExpect(jsonPath("$.data[0].replies.length()").value(4));
        int commentQueryCount = SqlCounterInspector.snapshot().size();
        assertThat(commentQueryCount).isLessThanOrEqualTo(5);

        SqlCounterInspector.clear();
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", recipe2.id())
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(5));
        int reviewQueryCount = SqlCounterInspector.snapshot().size();
        assertThat(reviewQueryCount).isLessThanOrEqualTo(6);
    }

    @Test
    void shouldHandleConcurrentDuplicateReviewsStatsRecomputeAndCommentDeleteVsReplyInPostgres() throws Exception {
        UserResponse author = createUser("wp51a.conc.author@cookly.vn", "conc_author", "Author Conc");
        UserResponse admin = createAdmin("wp51a.conc.admin@cookly.vn", "Admin Conc");
        CategoryResponse category = createCategory("CAT51CON", "Conc Category");
        IngredientResponse ingredient = createIngredient("ING51CON", "Thịt Conc", "g", List.of("g"));

        RecipeDetailResponse recipe = publishRecipe(author, admin, category, ingredient, "REC-51A-CON", "Lẩu Bò Conc");
        long initialVersion = recipe.version();

        // Concurrency 1: 6 parallel duplicate POST /reviews by the SAME user -> strictly 1 created, 5 conflicts (409)
        UserResponse dupUser = createUser("wp51a.conc.dup@cookly.vn", "conc_dup", "Dup User");
        String dupToken = bearer(dupUser.id(), Set.of(RoleName.USER));

        int dupThreads = 6;
        ExecutorService dupPool = Executors.newFixedThreadPool(dupThreads);
        CountDownLatch dupReady = new CountDownLatch(dupThreads);
        CountDownLatch dupGo = new CountDownLatch(1);
        List<Future<Integer>> dupFutures = new ArrayList<>();
        for (int i = 0; i < dupThreads; i++) {
            dupFutures.add(dupPool.submit(() -> {
                dupReady.countDown();
                dupGo.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", recipe.id())
                                .header(HttpHeaders.AUTHORIZATION, dupToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"rating": 5, "comment": "Concurrent duplicate"}
                                        """))
                        .andReturn().getResponse().getStatus();
            }));
        }
        dupReady.await(5, TimeUnit.SECONDS);
        dupGo.countDown();

        List<Integer> dupStatuses = new ArrayList<>();
        for (Future<Integer> future : dupFutures) {
            dupStatuses.add(future.get(15, TimeUnit.SECONDS));
        }
        dupPool.shutdown();
        assertThat(dupStatuses.stream().filter(s -> s == 201).count()).isEqualTo(1L);
        assertThat(dupStatuses.stream().filter(s -> s == 409).count()).isEqualTo(5L);

        // Clean dupUser's review so next concurrency test starts fresh at 0
        mockMvc.perform(delete("/api/v1/recipes/{recipeId}/reviews/me", recipe.id())
                        .header(HttpHeaders.AUTHORIZATION, dupToken))
                .andExpect(status().isOk());

        // Concurrency 2: 6 distinct users submit ratings [5,4,3,5,2,5] + 4 favorites concurrently -> sum=24, avg=4.00
        int[] ratings = {5, 4, 3, 5, 2, 5};
        List<UserResponse> raters = new ArrayList<>();
        for (int i = 0; i < ratings.length; i++) {
            raters.add(createUser("wp51a.conc.r" + i + "@cookly.vn", "conc_r_" + i, "Rater " + i));
        }

        int totalTasks = ratings.length + 4;
        ExecutorService statsPool = Executors.newFixedThreadPool(totalTasks);
        CountDownLatch statsReady = new CountDownLatch(totalTasks);
        CountDownLatch statsGo = new CountDownLatch(1);
        List<Future<Integer>> statsFutures = new ArrayList<>();

        for (int i = 0; i < ratings.length; i++) {
            final int rating = ratings[i];
            final String token = bearer(raters.get(i).id(), Set.of(RoleName.USER));
            statsFutures.add(statsPool.submit(() -> {
                statsReady.countDown();
                statsGo.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", recipe.id())
                                .header(HttpHeaders.AUTHORIZATION, token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"rating": %d, "comment": "Concurrent rating"}
                                        """.formatted(rating)))
                        .andReturn().getResponse().getStatus();
            }));
        }
        for (int i = 0; i < 4; i++) {
            final String token = bearer(raters.get(i).id(), Set.of(RoleName.USER));
            statsFutures.add(statsPool.submit(() -> {
                statsReady.countDown();
                statsGo.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/favorites/{recipeId}", recipe.id())
                                .header(HttpHeaders.AUTHORIZATION, token))
                        .andReturn().getResponse().getStatus();
            }));
        }
        statsReady.await(5, TimeUnit.SECONDS);
        statsGo.countDown();

        int reviewCreated = 0;
        int favOk = 0;
        for (int i = 0; i < statsFutures.size(); i++) {
            int code = statsFutures.get(i).get(15, TimeUnit.SECONDS);
            if (i < ratings.length) {
                if (code == 201) {
                    reviewCreated++;
                }
            } else if (code == 200) {
                favOk++;
            }
        }
        statsPool.shutdown();
        assertThat(reviewCreated).isEqualTo(6);
        assertThat(favOk).isEqualTo(4);

        Integer statsCount = jdbcTemplate.queryForObject("SELECT review_count FROM recipe_engagement_stats WHERE recipe_id = ?", Integer.class, recipe.id());
        Long statsSum = jdbcTemplate.queryForObject("SELECT rating_sum FROM recipe_engagement_stats WHERE recipe_id = ?", Long.class, recipe.id());
        BigDecimal statsAvg = jdbcTemplate.queryForObject("SELECT average_rating FROM recipe_engagement_stats WHERE recipe_id = ?", BigDecimal.class, recipe.id());
        Long statsFav = jdbcTemplate.queryForObject("SELECT favorite_count FROM recipe_engagement_stats WHERE recipe_id = ?", Long.class, recipe.id());
        Long finalRecipeVersion = jdbcTemplate.queryForObject("SELECT version FROM recipes WHERE id = ?", Long.class, recipe.id());

        assertThat(statsCount).isEqualTo(6);
        assertThat(statsSum).isEqualTo(24L);
        assertThat(statsAvg).isEqualByComparingTo("4.00");
        assertThat(statsFav).isEqualTo(4L);
        assertThat(finalRecipeVersion).isEqualTo(initialVersion);

        // Concurrency 3: Root comment delete vs concurrent child reply creation -> serialized cleanly (no orphaned reply)
        UserResponse replier = raters.getFirst();
        for (int round = 0; round < 3; round++) {
            UUID rootCommentId = commentService.createComment(
                    recipe.id(),
                    dupUser.id(),
                    new CreateRecipeCommentRequest("Concurrent root #" + round, null)
            ).id();

            ExecutorService racePool = Executors.newFixedThreadPool(2);
            CountDownLatch raceReady = new CountDownLatch(2);
            CountDownLatch raceGo = new CountDownLatch(1);
            AtomicInteger replyRejectedCount = new AtomicInteger();

            Future<CommentDeletionResponse> delFuture = racePool.submit(() -> {
                raceReady.countDown();
                raceGo.await(5, TimeUnit.SECONDS);
                return commentService.deleteComment(rootCommentId, dupUser.id());
            });
            Future<Boolean> replyFuture = racePool.submit(() -> {
                raceReady.countDown();
                raceGo.await(5, TimeUnit.SECONDS);
                try {
                    commentService.createComment(
                            recipe.id(),
                            replier.id(),
                            new CreateRecipeCommentRequest("Concurrent child", rootCommentId)
                    );
                    return true;
                } catch (UnprocessableEntityException ex) {
                    if ("COMMENT_PARENT_UNAVAILABLE".equals(ex.getErrorCode())) {
                        replyRejectedCount.incrementAndGet();
                        return false;
                    }
                    throw ex;
                }
            });
            raceReady.await(5, TimeUnit.SECONDS);
            raceGo.countDown();

            CommentDeletionResponse delOutcome = delFuture.get(15, TimeUnit.SECONDS);
            boolean replyCreated = replyFuture.get(15, TimeUnit.SECONDS);
            racePool.shutdown();

            String rootStatus = jdbcTemplate.queryForObject(
                    "SELECT lifecycle_status FROM comments WHERE id = ?",
                    String.class,
                    rootCommentId
            );
            Integer activeReplies = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM comments WHERE parent_id = ? AND deleted_at IS NULL",
                    Integer.class,
                    rootCommentId
            );
            if (replyCreated) {
                assertThat(delOutcome.placeholder()).isTrue();
                assertThat(rootStatus).isEqualTo("DELETED_PLACEHOLDER");
                assertThat(activeReplies).isEqualTo(1);
                assertThat(jdbcTemplate.queryForObject("SELECT content FROM comments WHERE id = ?", String.class, rootCommentId)).isNull();
            } else {
                assertThat(replyRejectedCount.get()).isEqualTo(1);
                assertThat(delOutcome.placeholder()).isFalse();
                assertThat(rootStatus).isEqualTo("DELETED");
                assertThat(activeReplies).isZero();
            }
        }
    }

    private RecipeDetailResponse publishRecipe(
            UserResponse author,
            UserResponse admin,
            CategoryResponse category,
            IngredientResponse ingredient,
            String code,
            String title
    ) {
        RecipeDetailResponse created = recipeService.createUserRecipe(
                author.id(),
                buildCreateRecipeRequest(code, title, category.id(), ingredient.id())
        );
        createdRecipeIds.add(created.id());
        recipeService.submitForReview(created.id(), author.id());
        return recipeService.publishRecipe(created.id(), admin.id());
    }

    private String fetchAdminDetailEtag(String adminBearer, UUID recipeId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, adminBearer))
                .andExpect(status().isOk())
                .andReturn();
        return res.getResponse().getHeader(HttpHeaders.ETAG);
    }

    private JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String bearer(UUID userId, Set<RoleName> roles) {
        return "Bearer " + jwtService.generateAccessToken(userId, roles, 0L);
    }

    private CreateRecipeRequest buildCreateRecipeRequest(
            String recipeCode,
            String title,
            UUID categoryId,
            UUID ingredientId
    ) {
        return new CreateRecipeRequest(
                recipeCode,
                title,
                null,
                "Tóm tắt ngắn",
                "Mô tả chi tiết",
                categoryId,
                RecipeDifficulty.MEDIUM,
                15,
                30,
                4,
                List.of(new RecipeIngredientRequest(ingredientId, "Nguyên liệu chính", null, new BigDecimal("250"), "g", null, false, 0)),
                List.of(new CookingStepRequest(1, "Chế biến", "Thực hiện theo hướng dẫn.", 300, null)),
                List.of(),
                null,
                List.of()
        );
    }

    private UserResponse createUser(String email, String username, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, username, "StrongPass!99", fullName));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String fullName) {
        UserResponse created = createUser(email, null, fullName);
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
