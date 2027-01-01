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

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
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
        "app.security.rate-limit.policies.profile-write-user.capacity=2",
        "app.security.rate-limit.policies.profile-write-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.interaction-write-user.capacity=3",
        "app.security.rate-limit.policies.interaction-write-user.refill-rate-per-second=0.01"
})
class ProfileAndInteractionRateLimitPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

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
                jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM cooking_steps WHERE recipe_id = ?", recipeId);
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
    void shouldEnforceDistributedPostgresRateLimitsForProfileWriteAndInteractionWrite() throws Exception {
        UserResponse admin = userService.createUser(new CreateUserRequest("wp05x1.rl.admin@cookly.vn", null, "StrongPass!99", "Admin RL"));
        createdUserIds.add(admin.id());
        userService.assignRole(admin.id(), RoleName.ADMIN);

        UserResponse user = userService.createUser(new CreateUserRequest("wp05x1.rl.user@cookly.vn", "rl_user", "StrongPass!99", "RL User"));
        createdUserIds.add(user.id());
        String userToken = jwtService.generateAccessToken(user.id(), Set.of(RoleName.USER), 0L);

        CategoryResponse category = categoryService.create(new CreateCategoryRequest("RL_CAT_X1", "Món RL", null, null, null, null, 1, true));
        createdCategoryIds.add(category.id());
        IngredientResponse ing = ingredientService.create(new CreateIngredientRequest("RL_ING_X1", "Hành", "VEGETABLES", "g", List.of("g"), null, null, true));
        createdIngredientIds.add(ing.id());

        RecipeDetailResponse created = recipeService.createAdminRecipe(admin.id(), new CreateRecipeRequest(
                "RCP_RL_X1", "Canh Rau X1", null, "Nhanh", "Chi tiết", category.id(),
                RecipeDifficulty.EASY, 5, 10, 2,
                List.of(new RecipeIngredientRequest(ing.id(), "Hành", null, new BigDecimal("50"), "g", null, false, 0)),
                List.of(new CookingStepRequest(1, "Nấu", "Đun sôi nước và cho nguyên liệu vào.", 180, null)),
                List.of(), null, List.of()
        ));
        createdRecipeIds.add(created.id());
        RecipeDetailResponse published = recipeService.publishRecipe(created.id(), admin.id());

        // PROFILE_WRITE capacity = 2
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(put("/api/v1/profile")
                            .with(req -> {
                                req.setRemoteAddr("198.51.100.70");
                                return req;
                            })
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fullName\":\"User Update " + i + "\"}"))
                    .andExpect(status().isOk());
        }
        MvcResult profileLimited = mockMvc.perform(put("/api/v1/profile")
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.70");
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Blocked Update\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andReturn();
        assertThat(Integer.parseInt(profileLimited.getResponse().getHeader(HttpHeaders.RETRY_AFTER))).isGreaterThanOrEqualTo(1);

        // INTERACTION_WRITE capacity = 3
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/favorites/{id}", published.id())
                            .with(req -> {
                                req.setRemoteAddr("198.51.100.71");
                                return req;
                            })
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/v1/favorites/{id}", published.id())
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.71");
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        mockMvc.perform(post("/api/v1/recipes/{id}/reviews", published.id())
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.71");
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"comment\":\"Rate limited\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        mockMvc.perform(post("/api/v1/recipes/{id}/comments", published.id())
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.71");
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Rate limited comment\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));
    }
}
