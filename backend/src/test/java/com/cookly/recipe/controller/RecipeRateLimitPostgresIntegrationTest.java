package com.cookly.recipe.controller;

import com.cookly.auth.ratelimit.RateLimitKeyGenerator;
import com.cookly.auth.ratelimit.RateLimitScope;
import com.cookly.auth.security.JwtService;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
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
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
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
        "app.security.trusted-proxy.cidrs=10.0.0.0/8",
        "app.security.rate-limit.policies.recipe-smart-search-ip.capacity=3",
        "app.security.rate-limit.policies.recipe-smart-search-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.recipe-smart-search-ip.cooldown-seconds=0",
        "app.security.rate-limit.policies.recipe-write-user.capacity=2",
        "app.security.rate-limit.policies.recipe-write-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.recipe-write-user.cooldown-seconds=0",
        "app.security.rate-limit.policies.recipe-write-ip.capacity=5",
        "app.security.rate-limit.policies.recipe-write-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.recipe-write-ip.cooldown-seconds=0"
})
class RecipeRateLimitPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private RateLimitProperties rateLimitProperties;

    @Autowired
    private RateLimitKeyGenerator keyGenerator;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupTestData() {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM rate_limit_buckets");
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
            for (UUID categoryId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", categoryId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldEnforcePostgresSmartSearchIpLimitResistSpoofedForwardedForAndStoreHmacKeys() throws Exception {
        String smartBody = "{\"ingredientNames\":[\"Thịt bò\"]}";
        String untrustedRemoteIp = "198.51.100.40";

        // Capacity = 3: first 3 succeed from same remote IP
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                            .with(req -> {
                                req.setRemoteAddr(untrustedRemoteIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(smartBody))
                    .andExpect(status().isOk());
        }

        // 4th attempt MUST return 429 + Retry-After + no-store; spoofed X-Forwarded-For MUST NOT bypass!
        MvcResult limitedResult = mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .with(req -> {
                            req.setRemoteAddr(untrustedRemoteIp);
                            return req;
                        })
                        .header("X-Forwarded-For", "203.0.113.250")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(smartBody))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andReturn();

        int retryAfter = Integer.parseInt(limitedResult.getResponse().getHeader(HttpHeaders.RETRY_AFTER));
        assertThat(retryAfter).isGreaterThanOrEqualTo(1);

        // Request via trusted proxy (10.1.2.3 -> X-Forwarded-For 203.0.113.250) uses real forwarded IP -> isolated bucket succeeds
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .with(req -> {
                            req.setRemoteAddr("10.1.2.3");
                            return req;
                        })
                        .header("X-Forwarded-For", "203.0.113.250")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(smartBody))
                .andExpect(status().isOk());

        // Verify PostgreSQL bucket rows use HMAC keys and never store plaintext IP addresses
        String expectedBucketKey = keyGenerator.deriveStorageBucketKey(
                rateLimitProperties.getPolicies().toRecipeSmartSearchIpPolicy(),
                RateLimitScope.IP,
                untrustedRemoteIp
        );
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT bucket_key, policy_name FROM rate_limit_buckets WHERE policy_name = 'RECIPE_SMART_SEARCH_IP'"
        );
        assertThat(rows).hasSize(2);
        assertThat(rows).extracting(r -> (String) r.get("bucket_key"))
                .contains(expectedBucketKey)
                .noneMatch(k -> k.contains(untrustedRemoteIp) || k.contains("203.0.113.250"));
    }

    @Test
    void shouldEnforceAuthenticatedUserAndIpRateLimitsOnRecipeWriteWithoutBreakingAnotherUser() throws Exception {
        UserResponse user1 = userService.createUser(new CreateUserRequest("rl.user1@cookly.vn", null, "StrongPass!99", "User One"));
        UserResponse user2 = userService.createUser(new CreateUserRequest("rl.user2@cookly.vn", null, "StrongPass!99", "User Two"));
        createdUserIds.add(user1.id());
        createdUserIds.add(user2.id());

        String token1 = jwtService.generateAccessToken(user1.id(), Set.of(RoleName.USER), 0L);
        String token2 = jwtService.generateAccessToken(user2.id(), Set.of(RoleName.USER), 0L);

        CategoryResponse category = categoryService.create(
                new CreateCategoryRequest("RL_CAT", "Món Thử Nghiệm", null, null, null, null, 1, true)
        );
        createdCategoryIds.add(category.id());

        String createBody = """
                {
                  "title": "Món Rate Limit",
                  "categoryId": "%s",
                  "difficulty": "EASY",
                  "prepTimeMinutes": 5,
                  "cookTimeMinutes": 10,
                  "servings": 2
                }
                """.formatted(category.id());

        // User 1 capacity = 2 writes
        for (int i = 0; i < 2; i++) {
            MvcResult res = mockMvc.perform(post("/api/v1/recipes")
                            .with(req -> {
                                req.setRemoteAddr("198.51.100.77");
                                return req;
                            })
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token1)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createBody))
                    .andExpect(status().isCreated())
                    .andReturn();
            String idText = objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asString();
            createdRecipeIds.add(UUID.fromString(idText));
        }

        // User 1's 3rd write hits USER quota (even from a new IP via trusted proxy) -> 429 + Retry-After
        mockMvc.perform(post("/api/v1/recipes")
                        .with(req -> {
                            req.setRemoteAddr("10.0.0.5");
                            return req;
                        })
                        .header("X-Forwarded-For", "203.0.113.88")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        // User 2 on same IP (IP cap = 5 > 2 used) still succeeds independently!
        MvcResult user2Res = mockMvc.perform(post("/api/v1/recipes")
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.77");
                            return req;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn();
        String user2RecipeId = objectMapper.readTree(user2Res.getResponse().getContentAsString()).path("data").path("id").asString();
        createdRecipeIds.add(UUID.fromString(user2RecipeId));

        assertThat(rateLimitProperties.getPolicies().toLoginIpPolicy().capacity()).isEqualByComparingTo("10.000000");
    }
}
