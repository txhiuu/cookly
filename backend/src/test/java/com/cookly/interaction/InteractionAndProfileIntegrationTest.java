package com.cookly.interaction;

import com.cookly.auth.security.JwtService;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InteractionAndProfileIntegrationTest {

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
                jdbcTemplate.update("DELETE FROM favorites WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipe_engagement_stats WHERE recipe_id = ?", recipeId);
            }
            for (UUID userId : createdUserIds) {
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
    void shouldUpdateOwnProfileWithPrincipalOnlyOwnershipConflictDetectionAndHtmlRejection() throws Exception {
        UserResponse userA = createUser("wp05x1.profa@cookly.vn", "prof_user_a", "Nguyễn Văn A");
        UserResponse userB = createUser("wp05x1.profb@cookly.vn", "prof_user_b", "Trần Thị B");
        String tokenA = jwtService.generateAccessToken(userA.id(), Set.of(RoleName.USER), 0L);

        mockMvc.perform(get("/api/v1/profile"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userA.id().toString()))
                .andExpect(jsonPath("$.data.username").value("prof_user_a"))
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn A"));

        // Spoofed userId in request body is ignored cleanly; HTML in bio rejected as INVALID_TEXT_INPUT
        mockMvc.perform(put("/api/v1/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "userId": "%s",
                                  "username": "prof_user_a_v2",
                                  "fullName": "Nguyễn Minh An",
                                  "bio": "<script>xss()</script>"
                                }
                                """.formatted(userB.id())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TEXT_INPUT"));

        // Case-insensitive username collision -> 409 USERNAME_ALREADY_EXISTS
        mockMvc.perform(put("/api/v1/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "PROF_USER_B",
                                  "fullName": "Nguyễn Minh An",
                                  "bio": "Yêu bếp Việt"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("USERNAME_ALREADY_EXISTS"));

        // Unsafe javascript avatarUrl -> 400 BAD_REQUEST
        mockMvc.perform(put("/api/v1/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "prof_user_a_v2",
                                  "fullName": "Nguyễn Minh An",
                                  "avatarUrl": "javascript:alert(1)"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        // Valid update succeeds and persists only to userA
        mockMvc.perform(put("/api/v1/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "userId": "%s",
                                  "username": "prof_user_a_v2",
                                  "fullName": "  Nguyễn   Minh An ",
                                  "bio": "Đam mê ẩm thực gia đình Việt"
                                }
                                """.formatted(userB.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userA.id().toString()))
                .andExpect(jsonPath("$.data.username").value("prof_user_a_v2"))
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Minh An"))
                .andExpect(jsonPath("$.data.bio").value("Đam mê ẩm thực gia đình Việt"));

        UserResponse reloadedB = userService.getById(userB.id());
        assertThat(reloadedB.username()).isEqualTo("prof_user_b");
        assertThat(reloadedB.fullName()).isEqualTo("Trần Thị B");
    }

    @Test
    void shouldInitializeEngagementStatsAcrossAllCreationPathsAndManageFavoritesSafelyWithoutTouchingRecipeVersionOrEtag() throws Exception {
        UserResponse userA = createUser("wp05x1.fava@cookly.vn", "fav_user_a", "Lan Phương");
        UserResponse userB = createUser("wp05x1.favb@cookly.vn", "fav_user_b", "Quốc Bảo");
        UserResponse admin = createAdmin("wp05x1.admin@cookly.vn", "Admin X1");

        String tokenA = jwtService.generateAccessToken(userA.id(), Set.of(RoleName.USER), 0L);
        String tokenB = jwtService.generateAccessToken(userB.id(), Set.of(RoleName.USER), 0L);
        String adminToken = jwtService.generateAccessToken(admin.id(), Set.of(RoleName.USER, RoleName.ADMIN), 0L);

        CategoryResponse category = createCategory("WP05X1_CAT", "Món Đặc Sản");
        IngredientResponse beef = createIngredient("WP05X1_BEEF", "Thịt bò X1", "g", List.of("g"));

        // Verify all 3 creation paths initialize 1:1 recipe_engagement_stats rows automatically
        RecipeDetailResponse userDraft = recipeService.createUserRecipe(
                userA.id(),
                buildCreateRecipeRequest("RCP_X1_USER", "Bún Bò X1 Draft", category.id(), beef.id())
        );
        createdRecipeIds.add(userDraft.id());

        RecipeDetailResponse adminRecipe = recipeService.createAdminRecipe(
                admin.id(),
                buildCreateRecipeRequest("RCP_X1_ADMIN", "Phở Bò X1 Đặc Biệt", category.id(), beef.id())
        );
        createdRecipeIds.add(adminRecipe.id());

        RecipeDetailResponse importedRecipe = recipeService.importCreateRecipe(
                admin.id(),
                new ImportRecipeUpsertCommand(
                        "RCP_X1_IMPORT",
                        "Chả Cá X1",
                        "cha-ca-x1",
                        "Thơm ngon",
                        "Chi tiết",
                        category.id(),
                        RecipeDifficulty.EASY,
                        10,
                        15,
                        2,
                        List.of(new RecipeIngredientRequest(beef.id(), "Thịt bò X1", null, new BigDecimal("200"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Áp chảo", "Làm nóng chảo và chế biến.", 300, null)),
                        List.of(),
                        null,
                        List.of(),
                        RecipeStatus.PENDING_REVIEW
                )
        );
        createdRecipeIds.add(importedRecipe.id());
        String importedEtag = fetchAdminDetailEtag(adminToken, importedRecipe.id());
        RecipeDetailResponse publishedImported = recipeService.publishRecipe(importedRecipe.id(), admin.id(), importedEtag);

        for (UUID id : List.of(userDraft.id(), adminRecipe.id(), importedRecipe.id())) {
            Integer statsCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM recipe_engagement_stats WHERE recipe_id = ?",
                    Integer.class,
                    id
            );
            assertThat(statsCount).isEqualTo(1);
        }

        // Publish adminRecipe cleanly using ETag
        String initialEtag = fetchAdminDetailEtag(adminToken, adminRecipe.id());
        RecipeDetailResponse published = recipeService.publishRecipe(adminRecipe.id(), admin.id(), initialEtag);
        String publishedEtag = fetchAdminDetailEtag(adminToken, published.id());
        long publishedVersionBeforeFav = published.version();

        // Draft recipe cannot be favorited -> 422 RECIPE_NOT_PUBLIC
        mockMvc.perform(post("/api/v1/favorites/{recipeId}", userDraft.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_PUBLIC"));

        // Non-existent recipe -> 404 RECIPE_NOT_FOUND
        mockMvc.perform(post("/api/v1/favorites/{recipeId}", UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_FOUND"));

        // Guest GET recipe detail & list: favoriteCount = 0, viewerFavorited = null
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", published.slug()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favoriteCount").value(0))
                .andExpect(jsonPath("$.data.viewerFavorited").value(nullValue()));

        // User A favorites -> idempotent repeat -> recipes.version & ETag remain unchanged!
        mockMvc.perform(post("/api/v1/favorites/{recipeId}", published.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(true))
                .andExpect(jsonPath("$.data.favoriteCount").value(1));

        mockMvc.perform(post("/api/v1/favorites/{recipeId}", published.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(true))
                .andExpect(jsonPath("$.data.favoriteCount").value(1));

        String etagAfterFav = fetchAdminDetailEtag(adminToken, published.id());
        Long dbVersionAfterFav = jdbcTemplate.queryForObject(
                "SELECT version FROM recipes WHERE id = ?", Long.class, published.id()
        );
        assertThat(dbVersionAfterFav).isEqualTo(publishedVersionBeforeFav);
        assertThat(etagAfterFav).isEqualTo(publishedEtag);

        // User A sees viewerFavorited=true on detail & search; User B sees viewerFavorited=false & isolated /favorites
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", published.slug())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favoriteCount").value(1))
                .andExpect(jsonPath("$.data.viewerFavorited").value(true));

        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", published.slug())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favoriteCount").value(1))
                .andExpect(jsonPath("$.data.viewerFavorited").value(false));

        mockMvc.perform(get("/api/v1/favorites")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(0));

        // IDOR check: User B deleting recipeId does NOT delete User A's bookmark
        mockMvc.perform(delete("/api/v1/favorites/{recipeId}", published.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(false))
                .andExpect(jsonPath("$.data.favoriteCount").value(1));

        // Admin archives recipe -> unavailable badge in User A's list, but removable via DELETE
        recipeService.archiveRecipe(published.id(), admin.id());

        mockMvc.perform(get("/api/v1/favorites")
                        .param("includeUnavailable", "true")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].recipeAvailable").value(false))
                .andExpect(jsonPath("$.data[0].recipe.id").value(published.id().toString()));

        mockMvc.perform(get("/api/v1/favorites")
                        .param("includeUnavailable", "false")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(0));

        // Cannot re-favorite archived recipe -> 422 RECIPE_NOT_PUBLIC (when not already saved by User B)
        mockMvc.perform(post("/api/v1/favorites/{recipeId}", published.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_PUBLIC"));

        // Owner can always unfavorite archived recipe
        mockMvc.perform(delete("/api/v1/favorites/{recipeId}", published.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(false))
                .andExpect(jsonPath("$.data.favoriteCount").value(0));

        // Concurrency test on publishedImported (which is PUBLISHED) across 6 users running parallel POST favorites
        List<String> concurrentTokens = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UserResponse u = createUser("wp05x1.conc." + i + "@cookly.vn", "conc_u_" + i, "Conc " + i);
            concurrentTokens.add(jwtService.generateAccessToken(u.id(), Set.of(RoleName.USER), 0L));
        }
        int totalTasks = 12; // 2 parallel requests per user -> tests race ON CONFLICT DO NOTHING too!
        ExecutorService pool = Executors.newFixedThreadPool(totalTasks);
        CountDownLatch ready = new CountDownLatch(totalTasks);
        CountDownLatch go = new CountDownLatch(1);
        List<Callable<Integer>> callables = new ArrayList<>();
        for (int i = 0; i < totalTasks; i++) {
            String tok = concurrentTokens.get(i % 6);
            callables.add(() -> {
                ready.countDown();
                assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
                return mockMvc.perform(post("/api/v1/favorites/{recipeId}", publishedImported.id())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tok))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            });
        }
        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> c : callables) {
            futures.add(pool.submit(c));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        for (Future<Integer> f : futures) {
            assertThat(f.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        }
        pool.shutdown();

        Long exactRowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM favorites WHERE recipe_id = ?", Long.class, publishedImported.id()
        );
        Long statsFavCount = jdbcTemplate.queryForObject(
                "SELECT favorite_count FROM recipe_engagement_stats WHERE recipe_id = ?", Long.class, publishedImported.id()
        );
        Long importedVersionAfter = jdbcTemplate.queryForObject(
                "SELECT version FROM recipes WHERE id = ?", Long.class, publishedImported.id()
        );
        assertThat(exactRowCount).isEqualTo(6L);
        assertThat(statsFavCount).isEqualTo(6L);
        assertThat(importedVersionAfter).isEqualTo(publishedImported.version());
    }

    private String fetchAdminDetailEtag(String adminToken, UUID recipeId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        assertThat(root.path("success").asBoolean()).isTrue();
        return res.getResponse().getHeader(HttpHeaders.ETAG);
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
                List.of(new RecipeIngredientRequest(ingredientId, "Thịt bò X1", null, new BigDecimal("250"), "g", null, false, 0)),
                List.of(new CookingStepRequest(1, "Sơ chế", "Rửa sạch và thái lát vừa ăn.", 300, null)),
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
