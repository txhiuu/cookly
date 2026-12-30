package com.cookly.recipe.controller;

import com.cookly.auth.security.JwtProperties;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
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

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RecipeEndToEndIntegrationTest {

    private static final String TEST_PASSWORD = "StrongE2ePass!2026";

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
    private IngredientService ingredientService;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<String> createdTagLowerNames = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupTestData() {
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
            for (String lowerTag : createdTagLowerNames) {
                jdbcTemplate.update(
                        "DELETE FROM recipe_tags WHERE tag_id IN (SELECT id FROM tags WHERE LOWER(name) = ?)",
                        lowerTag
                );
                jdbcTemplate.update("DELETE FROM tags WHERE LOWER(name) = ?", lowerTag);
            }
            for (UUID ingredientId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE ingredient_id = ?", ingredientId);
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingredientId);
            }
            for (UUID categoryId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", categoryId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdTagLowerNames.clear();
        createdIngredientIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldExecuteComplete11StepRecipeLifecycleAcrossHttpAuthAndPostgres() throws Exception {
        UserResponse userA = createUser("e2e.usera@cookly.vn", "Chef User A");
        UserResponse userB = createUser("e2e.userb@cookly.vn", "Chef User B");
        UserResponse admin = createAdmin("e2e.admin@cookly.vn", "Chef Admin");

        // Step 1 prerequisite: Real HTTP login via /api/v1/auth/login
        String tokenA = loginAndGetAccessToken("e2e.usera@cookly.vn");
        String tokenB = loginAndGetAccessToken("e2e.userb@cookly.vn");
        String adminToken = loginAndGetAccessToken("e2e.admin@cookly.vn");

        CategoryResponse category = createCategory("E2E_CAT", "Món Nướng");
        IngredientResponse pork = createIngredient("E2E_PORK", "Thịt ba chỉ", "g", List.of("g", "kg"));
        createdTagLowerNames.add("cơm gia đình");
        createdTagLowerNames.add("cuối tuần");

        String createBody = """
                {
                  "recipeCode": "RCP_E2E_FULL_1",
                  "title": "Thịt Ba Chỉ Nướng Mật Ong",
                  "summary": "Thơm mềm óng ả",
                  "description": "Món nướng đậm đà thích hợp cuối tuần.",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 20,
                  "cookTimeMinutes": 30,
                  "servings": 4,
                  "authorId": "%s",
                  "status": "PUBLISHED",
                  "sourceType": "MANUAL",
                  "ingredients": [
                    {
                      "ingredientId": "%s",
                      "quantity": 500.000,
                      "unit": "g",
                      "preparationNote": "Thái miếng vừa",
                      "optional": false,
                      "sortOrder": 0
                    },
                    {
                      "ingredientName": "Mật ong rừng",
                      "quantity": 2.000,
                      "unit": "muỗng",
                      "optional": true,
                      "sortOrder": 1
                    }
                  ],
                  "cookingSteps": [
                    {
                      "stepNumber": 1,
                      "title": "Ướp thịt",
                      "instruction": "Ướp thịt với mật ong 20 phút.",
                      "durationSeconds": 1200,
                      "tip": "Không ướp quá mặn"
                    },
                    {
                      "stepNumber": 2,
                      "title": "Nướng vàng",
                      "instruction": "Nướng 180 độ trong 30 phút.",
                      "durationSeconds": 1800,
                      "tip": "Trở đều hai mặt"
                    }
                  ],
                  "images": [
                    {
                      "imageType": "COVER",
                      "cloudinaryPublicId": "cookly/e2e/cover",
                      "imageUrl": "https://res.cloudinary.com/demo/e2e-cover.jpg",
                      "altText": "Thịt nướng",
                      "primary": true,
                      "sortOrder": 0
                    },
                    {
                      "imageType": "STEP",
                      "stepNumber": 2,
                      "cloudinaryPublicId": "cookly/e2e/step2",
                      "imageUrl": "https://res.cloudinary.com/demo/e2e-step2.jpg",
                      "altText": "Nướng lò",
                      "primary": false,
                      "sortOrder": 1
                    }
                  ],
                  "nutrition": {
                    "calories": 550,
                    "proteinG": 32.00,
                    "carbsG": 14.00,
                    "fatG": 38.00,
                    "servingUnit": "1 phần"
                  },
                  "tags": ["Cơm Gia Đình", "Cuối Tuần"]
                }
                """.formatted(category.id(), userB.id(), pork.id());

        // Step 1 – USER A creates DRAFT Recipe
        MvcResult createRes = mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.sourceType").value("USER_SUBMISSION"))
                .andExpect(jsonPath("$.data.author.id").value(userA.id().toString()))
                .andReturn();

        JsonNode createdData = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data");
        UUID recipeId = UUID.fromString(createdData.path("id").asString());
        String slug = createdData.path("slug").asString();
        createdRecipeIds.add(recipeId);
        assertThat(createRes.getResponse().getHeader(HttpHeaders.LOCATION)).endsWith("/api/v1/recipes/" + recipeId);

        // Step 2 – GUEST cannot see DRAFT anywhere
        mockMvc.perform(get("/api/v1/recipes").param("q", "Mật Ong"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", slug)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes/{id}/cooking-mode", recipeId)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ingredientIds\":[\"" + pork.id() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        // Step 3 – Owner accesses private DRAFT by UUID (no private leaks)
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.author.email").doesNotExist())
                .andExpect(jsonPath("$.data.deletedAt").doesNotExist());

        // Step 4 – USER B denied GET/PUT/submit/DELETE on USER A's recipe (403)
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Blocked IDOR Update",
                                  "categoryId": "%s",
                                  "difficulty": "EASY",
                                  "prepTimeMinutes": 10,
                                  "cookTimeMinutes": 10,
                                  "servings": 1,
                                  "version": 0
                                }
                                """.formatted(category.id())))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // Step 5 – Submit Review: DRAFT -> PENDING_REVIEW
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.data.reviewedBy").value(nullValue()));
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId)).andExpect(status().isNotFound());

        // Step 6 – ADMIN cannot be spoofed via normal user or forged JWT claim
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buildForgedAdminJwt(userB.id())))
                .andExpect(status().isForbidden());

        // Step 7 – ADMIN inspects list/detail & rejects with mandatory reason
        mockMvc.perform(get("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("status", "PENDING_REVIEW"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recipeId.toString()));
        MvcResult adminDetailRes = mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        String rejectEtag = adminDetailRes.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(rejectEtag).isNotBlank();

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, rejectEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"  \"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, rejectEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Cần bổ sung nhiệt độ nướng rõ hơn.\",\"reviewedBy\":\"" + userB.id() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.reviewedBy.id").value(admin.id().toString()))
                .andExpect(jsonPath("$.data.rejectionReason").value("Cần bổ sung nhiệt độ nướng rõ hơn."));
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", slug)).andExpect(status().isNotFound());

        // Step 8 – Owner updates REJECTED recipe (preserving rejectionReason until resubmit), USER B still blocked, then resubmits
        String updateBody = """
                {
                  "title": "Thịt Ba Chỉ Nướng Mật Ong Giòn Bì",
                  "summary": "Thơm mềm giòn bì",
                  "description": "Cập nhật nhiệt độ lò chi tiết.",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 20,
                  "cookTimeMinutes": 35,
                  "servings": 4,
                  "ingredients": [
                    {
                      "ingredientId": "%s",
                      "quantity": 500.000,
                      "unit": "g",
                      "sortOrder": 0
                    }
                  ],
                  "cookingSteps": [
                    {
                      "stepNumber": 1,
                      "title": "Nướng 190 độ",
                      "instruction": "Nướng 190 độ C trong 35 phút.",
                      "durationSeconds": 2100,
                      "tip": "Quét mật ong ở 10 phút cuối"
                    }
                  ],
                  "images": [
                    {
                      "imageType": "COVER",
                      "cloudinaryPublicId": "cookly/e2e/cover",
                      "imageUrl": "https://res.cloudinary.com/demo/e2e-cover.jpg",
                      "primary": true,
                      "sortOrder": 0
                    }
                  ],
                  "nutrition": {
                    "calories": 540,
                    "proteinG": 33.00,
                    "servingUnit": "1 phần"
                  },
                  "tags": ["Cơm Gia Đình"],
                  "version": 2
                }
                """.formatted(category.id(), pork.id());

        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectionReason").value("Cần bổ sung nhiệt độ nướng rõ hơn."));

        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.data.rejectionReason").value(nullValue()));

        // Step 9 – ADMIN publishes recipe -> PUBLISHED
        String publishEtag = fetchAdminDetailEtag(adminToken, recipeId);
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, publishEtag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.reviewedBy.id").value(admin.id().toString()))
                .andExpect(jsonPath("$.data.rejectionReason").value(nullValue()));

        // Step 10 – GUEST discovers via all filters, detail, smart search & cooking mode without moderation metadata
        mockMvc.perform(get("/api/v1/recipes")
                        .param("category", category.slug())
                        .param("difficulty", "MEDIUM")
                        .param("maxCookTime", "40")
                        .param("maxCalories", "600")
                        .param("tag", "Cơm Gia Đình")
                        .param("q", "Giòn Bì"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recipeId.toString()))
                .andExpect(jsonPath("$.meta.totalElements").value(1));

        mockMvc.perform(get("/api/v1/recipes")
                        .param("q", "mat ong"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recipeId.toString()));

        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewedBy").value(nullValue()))
                .andExpect(jsonPath("$.data.reviewedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.rejectionReason").value(nullValue()))
                .andExpect(jsonPath("$.data.author.email").doesNotExist());

        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ingredientIds\":[\"" + pork.id() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].recipe.id").value(recipeId.toString()))
                .andExpect(jsonPath("$.data[0].matchRatio").value(1.0));

        mockMvc.perform(get("/api/v1/recipes/{id}/cooking-mode", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.steps[0].durationSeconds").value(2100))
                .andExpect(jsonPath("$.data.steps[0].tip").value("Quét mật ong ở 10 phút cuối"));

        // Step 11 – Owner soft-deletes recipe -> disappears publicly while physical row & deletedAt remain in PostgreSQL
        mockMvc.perform(delete("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/recipes").param("q", "Ba Chỉ"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", slug)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes/{id}/cooking-mode", recipeId)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ingredientIds\":[\"" + pork.id() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        Map<String, Object> dbRow = jdbcTemplate.queryForMap(
                "SELECT id, deleted_at, status FROM recipes WHERE id = ?", recipeId
        );
        assertThat(dbRow.get("deleted_at")).isNotNull();

        // After recipe soft delete, both Category and Ingredient can be soft-deleted cleanly via Admin endpoints
        mockMvc.perform(delete("/api/v1/admin/categories/{id}", category.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/admin/ingredients/{id}", pork.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void shouldEnforceCategoryAndIngredientReferenceIntegrityAcrossInactiveAndSoftDeleteStatesE2E() throws Exception {
        UserResponse user = createUser("e2e.ref.user@cookly.vn", "Ref User");
        UserResponse disabledUser = createUser("e2e.disabled@cookly.vn", "Disabled User");
        UserResponse admin = createAdmin("e2e.ref.admin@cookly.vn", "Ref Admin");

        String userToken = loginAndGetAccessToken("e2e.ref.user@cookly.vn");
        String disabledToken = loginAndGetAccessToken("e2e.disabled@cookly.vn");
        String adminToken = loginAndGetAccessToken("e2e.ref.admin@cookly.vn");

        CategoryResponse activeCat = createCategory("REF_ACT_CAT", "Món Nước");
        CategoryResponse otherInactiveCat = createCategory("REF_OFF_CAT", "Món Tắt");
        IngredientResponse activeIng = createIngredient("REF_ACT_ING", "Bún Tươi", "g", List.of("g"));
        IngredientResponse otherInactiveIng = createIngredient("REF_OFF_ING", "Gia Vị Tắt", "g", List.of("g"));

        // Case A: Active references succeed
        MvcResult createRes = mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bún Cá",
                                  "categoryId": "%s",
                                  "difficulty": "EASY",
                                  "prepTimeMinutes": 10,
                                  "cookTimeMinutes": 20,
                                  "servings": 2,
                                  "ingredients": [{"ingredientId": "%s", "quantity": 200.000, "unit": "g"}],
                                  "cookingSteps": [{"stepNumber": 1, "instruction": "Trụng bún."}]
                                }
                                """.formatted(activeCat.id(), activeIng.id())))
                .andExpect(status().isCreated())
                .andReturn();
        UUID recipeId = UUID.fromString(
                objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data").path("id").asString()
        );
        createdRecipeIds.add(recipeId);

        // Admin deactivates all four catalog items
        for (UUID catId : List.of(activeCat.id(), otherInactiveCat.id())) {
            mockMvc.perform(patch("/api/v1/admin/categories/{id}/status", catId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false}"))
                    .andExpect(status().isOk());
        }
        for (UUID ingId : List.of(activeIng.id(), otherInactiveIng.id())) {
            mockMvc.perform(patch("/api/v1/admin/ingredients/{id}/status", ingId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"active\":false}"))
                    .andExpect(status().isOk());
        }

        // Case B & D: Existing DRAFT recipe reads cleanly and updates when retaining same inactive references
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bún Cá Hà Nội",
                                  "categoryId": "%s",
                                  "difficulty": "EASY",
                                  "prepTimeMinutes": 15,
                                  "cookTimeMinutes": 20,
                                  "servings": 2,
                                  "ingredients": [{"ingredientId": "%s", "quantity": 250.000, "unit": "g"}],
                                  "cookingSteps": [{"stepNumber": 1, "instruction": "Trụng bún qua nước sôi."}],
                                  "version": 0
                                }
                                """.formatted(activeCat.id(), activeIng.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Bún Cá Hà Nội"));

        // Switching to another inactive Category -> 400 CATEGORY_INACTIVE
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bún Cá Đổi Danh Mục",
                                  "categoryId": "%s",
                                  "difficulty": "EASY",
                                  "prepTimeMinutes": 15,
                                  "cookTimeMinutes": 20,
                                  "servings": 2,
                                  "ingredients": [{"ingredientId": "%s", "quantity": 250.000, "unit": "g"}],
                                  "cookingSteps": [{"stepNumber": 1, "instruction": "Trụng bún."}],
                                  "version": 1
                                }
                                """.formatted(otherInactiveCat.id(), activeIng.id())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("CATEGORY_INACTIVE"));

        // Adding another inactive Ingredient -> 400 INGREDIENT_INACTIVE
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Bún Cá Thêm Gia Vị",
                                  "categoryId": "%s",
                                  "difficulty": "EASY",
                                  "prepTimeMinutes": 15,
                                  "cookTimeMinutes": 20,
                                  "servings": 2,
                                  "ingredients": [
                                    {"ingredientId": "%s", "quantity": 250.000, "unit": "g"},
                                    {"ingredientId": "%s", "quantity": 5.000, "unit": "g"}
                                  ],
                                  "cookingSteps": [{"stepNumber": 1, "instruction": "Trụng bún."}],
                                  "version": 1
                                }
                                """.formatted(activeCat.id(), activeIng.id(), otherInactiveIng.id())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INGREDIENT_INACTIVE"));

        // DRAFT recipe still blocks Admin soft-delete with 409 CATEGORY_IN_USE / INGREDIENT_IN_USE
        mockMvc.perform(delete("/api/v1/admin/categories/{id}", activeCat.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CATEGORY_IN_USE"));
        mockMvc.perform(delete("/api/v1/admin/ingredients/{id}", activeIng.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INGREDIENT_IN_USE"));

        // Soft-delete recipe -> now Category & Ingredient soft-delete succeed cleanly (Case C & D)
        mockMvc.perform(delete("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/admin/categories/{id}", activeCat.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/admin/ingredients/{id}", activeIng.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Verify DISABLED user cannot execute authenticated actions -> 403 ACCOUNT_DISABLED
        transactionTemplate.executeWithoutResult(status -> {
            User managed = userRepository.findById(disabledUser.id()).orElseThrow();
            managed.setStatus(UserStatus.DISABLED);
            userRepository.saveAndFlush(managed);
        });
        mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + disabledToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Blocked\",\"categoryId\":\"" + otherInactiveCat.id()
                                + "\",\"difficulty\":\"EASY\",\"prepTimeMinutes\":5,\"cookTimeMinutes\":5,\"servings\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_DISABLED"));
    }

    private String fetchAdminDetailEtag(String adminToken, UUID recipeId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        String etag = res.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(etag).isNotBlank();
        return etag;
    }

    private String loginAndGetAccessToken(String email) throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Client-Platform", "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + TEST_PASSWORD + "\",\"devicePlatform\":\"IOS\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .path("data")
                .path("accessToken")
                .asString();
    }

    private String buildForgedAdminJwt(UUID userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(jwtProperties.getIssuer())
                .audience().add(jwtProperties.getAudience()).and()
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .claim("auth_version", 0L)
                .claim("roles", List.of("USER", "ADMIN"))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.getSecret())), Jwts.SIG.HS256)
                .compact();
    }

    private UserResponse createUser(String email, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, TEST_PASSWORD, fullName));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String fullName) {
        UserResponse created = createUser(email, fullName);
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
