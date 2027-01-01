package com.cookly.community;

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
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.security.rate-limit.enabled=true",
        "app.security.rate-limit.hmac-secret=Y29va2x5LXRlc3Qtb25seS1yYXRlLWxpbWl0LWhtYWMta2V5LTIwMjYtMzJieXRlcyE=",
        "app.security.rate-limit.policies.community-write-user.capacity=2",
        "app.security.rate-limit.policies.community-write-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.report-create-user.capacity=2",
        "app.security.rate-limit.policies.report-create-user.refill-rate-per-second=0.01"
})
class CommunityAndReportRateLimitPostgresIntegrationTest {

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
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM rate_limit_buckets");
            TestModerationLogCleanupSupport.deleteReportsAndLogsForActors(jdbcTemplate, createdUserIds);
            TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(jdbcTemplate, createdRecipeIds, createdUserIds);
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM community_post_comments WHERE post_id IN (SELECT id FROM community_posts WHERE recipe_id = ?)", recipeId);
                jdbcTemplate.update("DELETE FROM community_posts WHERE recipe_id = ?", recipeId);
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
    void shouldEnforcePostgresDistributedRateLimitsForCommunityWriteAndReportCreate() throws Exception {
        UserResponse author = createUser("wp51b.rl.author@cookly.vn", "rl_author", "RL Author");
        UserResponse actor = createUser("wp51b.rl.actor@cookly.vn", "rl_actor", "RL Actor");
        UserResponse admin = createAdmin("wp51b.rl.admin@cookly.vn", "RL Admin");
        String actorToken = "Bearer " + jwtService.generateAccessToken(actor.id(), Set.of(RoleName.USER));

        CategoryResponse category = categoryService.create(
                new CreateCategoryRequest("CAT51RL", "Món Hấp", null, "Desc", null, null, 1, true)
        );
        createdCategoryIds.add(category.id());
        IngredientResponse ingredient = ingredientService.create(
                new CreateIngredientRequest("ING51RL", "Cá Lóc", "MEAT_SEAFOOD", "g", List.of("g"), null, null, true)
        );
        createdIngredientIds.add(ingredient.id());

        RecipeDetailResponse draft = recipeService.createUserRecipe(
                author.id(),
                new CreateRecipeRequest(
                        null, "Cá Hấp Bầu", null, "Thanh mát", "Hấp chín cá.",
                        category.id(), RecipeDifficulty.EASY, 10, 20, 2,
                        List.of(new RecipeIngredientRequest(ingredient.id(), "Cá lóc", null, new BigDecimal("400"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Hấp cá", "Hấp 20 phút.", 1200, null)),
                        List.of(), null, List.of()
                )
        );
        createdRecipeIds.add(draft.id());
        recipeService.submitForReview(draft.id(), author.id());
        RecipeDetailResponse published = recipeService.publishRecipe(draft.id(), admin.id());

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/community/posts")
                            .header(HttpHeaders.AUTHORIZATION, actorToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"recipeId": "%s", "content": "Showcase post #%d"}
                                    """.formatted(published.id(), i)))
                    .andExpect(status().isCreated());
        }

        mockMvc.perform(post("/api/v1/community/posts")
                        .header(HttpHeaders.AUTHORIZATION, actorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"recipeId": "%s", "content": "Showcase post rate limited"}
                                """.formatted(published.id())))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        // REPORT_CREATE: capacity=2 allows 2 report attempts (1 created, 1 duplicate 409 both consume tokens), 3rd -> 429
        mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, actorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"targetType": "RECIPE", "targetId": "%s", "reasonType": "SPAM"}
                                """.formatted(published.id())))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, actorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"targetType": "RECIPE", "targetId": "%s", "reasonType": "OTHER"}
                                """.formatted(published.id())))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, actorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"targetType": "RECIPE", "targetId": "%s", "reasonType": "OTHER"}
                                """.formatted(published.id())))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));
    }

    private UserResponse createUser(String email, String username, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(
                email, username, "StrongPass!2026", fullName
        ));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String fullName) {
        UserResponse created = createUser(email, null, fullName);
        userService.assignRole(created.id(), RoleName.ADMIN);
        return created;
    }
}
