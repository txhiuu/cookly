package com.cookly.planner;

import com.cookly.auth.security.JwtService;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.entity.RecipeDifficulty;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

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
        "app.security.rate-limit.enabled=true",
        "app.security.rate-limit.hmac-secret=Y29va2x5LXRlc3Qtb25seS1yYXRlLWxpbWl0LWhtYWMta2V5LTIwMjYtMzJieXRlcyE=",
        "app.security.rate-limit.policies.planner-write-user.capacity=2",
        "app.security.rate-limit.policies.planner-write-user.refill-rate-per-second=0.01"
})
class PlannerRateLimitPostgresIntegrationTest {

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
            jdbcTemplate.update("DELETE FROM rate_limit_buckets");
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM shopping_list_idempotency_records WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM shopping_list_items WHERE shopping_list_id IN (SELECT id FROM shopping_lists WHERE user_id = ?)", userId);
                jdbcTemplate.update("DELETE FROM shopping_lists WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM meal_plan_entries WHERE meal_plan_id IN (SELECT id FROM meal_plans WHERE user_id = ?)", userId);
                jdbcTemplate.update("DELETE FROM meal_plans WHERE user_id = ?", userId);
            }
            TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(jdbcTemplate, createdRecipeIds, createdUserIds);
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM cooking_steps WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipe_engagement_stats WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", recipeId);
            }
            for (UUID ingredientId : createdIngredientIds) {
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
    void shouldEnforcePostgresDistributedRateLimitAcrossPlannerWriteOperations() throws Exception {
        UserResponse actor = createUser("wp53a.rl.user@cookly.vn", "SuperPass!53");
        UserResponse admin = createAdmin("wp53a.rl.admin@cookly.vn", "SuperPass!53");
        String actorToken = "Bearer " + jwtService.generateAccessToken(actor.id(), Set.of(RoleName.USER));

        CategoryResponse category = categoryService.create(
                new CreateCategoryRequest("CAT53RL", "Món Nướng RL", null, null, null, null, 1, true)
        );
        createdCategoryIds.add(category.id());
        IngredientResponse ingredient = ingredientService.create(
                new CreateIngredientRequest("ING53RL", "Thịt heo ba rọi RL", "MEAT_SEAFOOD", "g", List.of("g"), null, null, true)
        );
        createdIngredientIds.add(ingredient.id());

        RecipeDetailResponse published = createAndPublish(admin.id(), category.id(), ingredient.id(), "RCP53RL", "Ba Rọi Nướng");

        MvcResult currentResult = mockMvc.perform(get("/api/v1/meal-plans/current")
                        .header(HttpHeaders.AUTHORIZATION, actorToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode currentJson = objectMapper.readTree(currentResult.getResponse().getContentAsString());
        String planId = currentJson.path("data").path("plan").path("id").asString();
        String monday = currentJson.path("data").path("fromDate").asString();

        // 1st token: PUT /slots
        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, actorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "planDate": "%s",
                                  "mealSlot": "LUNCH",
                                  "recipeId": "%s",
                                  "servings": 2
                                }
                                """.formatted(monday, published.id())))
                .andExpect(status().isCreated());

        // 2nd token: POST /shopping-lists (shared PLANNER_WRITE bucket)
        mockMvc.perform(post("/api/v1/shopping-lists")
                        .header(HttpHeaders.AUTHORIZATION, actorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Chợ cuối tuần"}
                                """))
                .andExpect(status().isCreated());

        // 3rd request hits capacity=2 -> 429 RATE_LIMIT_EXCEEDED + Retry-After
        mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, actorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "mealPlanId": "%s",
                                  "fromDate": "%s",
                                  "toDate": "%s",
                                  "idempotencyKey": "rl-block-key"
                                }
                                """.formatted(planId, monday, monday)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));
    }

    private RecipeDetailResponse createAndPublish(UUID adminId, UUID catId, UUID ingId, String code, String title) {
        RecipeDetailResponse created = recipeService.createAdminRecipe(adminId, new CreateRecipeRequest(
                code, title, null, null, null, catId, RecipeDifficulty.EASY, 5, 10, 2,
                List.of(new RecipeIngredientRequest(ingId, "Thịt heo", null, new BigDecimal("300"), "g", null, false, 0)),
                List.of(new CookingStepRequest(1, null, "Nướng chín vàng.", 300, null)),
                null, null, null
        ));
        createdRecipeIds.add(created.id());
        return recipeService.publishRecipe(created.id(), adminId);
    }

    private UserResponse createUser(String email, String password) {
        UserResponse user = userService.createUser(new CreateUserRequest(email, null, password, "User " + email));
        createdUserIds.add(user.id());
        return user;
    }

    private UserResponse createAdmin(String email, String password) {
        UserResponse admin = createUser(email, password);
        userService.assignRole(admin.id(), RoleName.ADMIN);
        return admin;
    }
}
