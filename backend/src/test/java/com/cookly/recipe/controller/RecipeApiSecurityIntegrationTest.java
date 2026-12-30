package com.cookly.recipe.controller;

import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.JwtService;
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
import jakarta.servlet.http.Cookie;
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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RecipeApiSecurityIntegrationTest {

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
    private JwtService jwtService;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private CsrfTokenService csrfTokenService;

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
            for (String tagLowerName : createdTagLowerNames) {
                jdbcTemplate.update(
                        "DELETE FROM recipe_tags WHERE tag_id IN (SELECT id FROM tags WHERE LOWER(name) = ?)",
                        tagLowerName
                );
                jdbcTemplate.update("DELETE FROM tags WHERE LOWER(name) = ?", tagLowerName);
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
        createdTagLowerNames.clear();
        createdIngredientIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldEnforceFullSecurityMatrixIdorOwnershipLifecycleAndPublicVsAdminBoundaries() throws Exception {
        UserResponse owner = createUser("wp06e.owner@cookly.vn", "Owner Chef");
        UserResponse otherUser = createUser("wp06e.other@cookly.vn", "Other Chef");
        UserResponse admin = createAdmin("wp06e.admin@cookly.vn", "Recipe Admin");

        String ownerToken = jwtService.generateAccessToken(owner.id(), Set.of(RoleName.USER), 0L);
        String otherToken = jwtService.generateAccessToken(otherUser.id(), Set.of(RoleName.USER), 0L);
        String adminToken = jwtService.generateAccessToken(admin.id(), Set.of(RoleName.USER, RoleName.ADMIN), 0L);

        CategoryResponse category = createCategory("WP06E_CAT", "Món Việt");
        IngredientResponse beef = createIngredient("WP06E_BEEF", "Thịt bò", "g", List.of("g", "kg"));
        createdTagLowerNames.add("đặc sản");

        String userCreatePayload = """
                {
                  "recipeCode": "RCP_WP06E_1",
                  "title": "Phở Bò Gia Truyền",
                  "summary": "Thơm ngon chuẩn vị",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 20,
                  "cookTimeMinutes": 40,
                  "servings": 4,
                  "authorId": "%s",
                  "status": "PUBLISHED",
                  "sourceType": "MANUAL",
                  "reviewedBy": "%s",
                  "ingredients": [
                    {
                      "ingredientId": "%s",
                      "quantity": 400.000,
                      "unit": "g",
                      "sortOrder": 0
                    }
                  ],
                  "cookingSteps": [
                    {
                      "stepNumber": 1,
                      "title": "Ninh xương",
                      "instruction": "Hầm xương trong 40 phút.",
                      "durationSeconds": 2400,
                      "tip": "Hớt bọt kỹ"
                    }
                  ],
                  "images": [
                    {
                      "imageType": "COVER",
                      "cloudinaryPublicId": "cookly/wp06e/cover",
                      "imageUrl": "https://res.cloudinary.com/demo/pho.jpg",
                      "primary": true,
                      "sortOrder": 0
                    }
                  ],
                  "tags": ["Đặc Sản"]
                }
                """.formatted(category.id(), otherUser.id(), otherUser.id(), beef.id());

        // 1. GUEST cannot invoke authenticated USER write routes -> 401
        mockMvc.perform(post("/api/v1/recipes").contentType(MediaType.APPLICATION_JSON).content(userCreatePayload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/recipes/{id}", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(userCreatePayload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/recipes/{id}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());

        // 2. USER creates recipe -> 201 Created, server principal overrides spoofed authorId/status/sourceType
        MvcResult createResult = mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userCreatePayload))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.sourceType").value("USER_SUBMISSION"))
                .andExpect(jsonPath("$.data.author.id").value(owner.id().toString()))
                .andExpect(jsonPath("$.data.author.email").doesNotExist())
                .andReturn();

        JsonNode createdNode = objectMapper.readTree(createResult.getResponse().getContentAsString()).path("data");
        UUID recipeId = UUID.fromString(createdNode.path("id").asString());
        String recipeSlug = createdNode.path("slug").asString();
        createdRecipeIds.add(recipeId);
        assertThat(createResult.getResponse().getHeader(HttpHeaders.LOCATION)).endsWith("/api/v1/recipes/" + recipeId);

        // 3. Private DRAFT hidden from GUEST (404), non-owner USER (403 on UUID / 404 on slug), and client ?status=DRAFT filter
        mockMvc.perform(get("/api/v1/recipes").param("status", "DRAFT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeSlug))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes/{id}/cooking-mode", recipeId))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes/not-a-uuid/cooking-mode"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/recipes/not-a-existing-slug"))
                .andExpect(status().isNotFound());

        // Owner CAN view own DRAFT by UUID; non-owner gets 403 on UUID & 404 on slug
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeSlug)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        // 4. IDOR: Non-owner USER cannot edit, submit-review, or delete another user's recipe -> 403
        String userUpdatePayload = """
                {
                  "title": "Phở Bò Gia Truyền Cập Nhật",
                  "summary": "Thơm ngon đặc biệt",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 20,
                  "cookTimeMinutes": 45,
                  "servings": 4,
                  "ingredients": [{"ingredientId": "%s", "quantity": 450.000, "unit": "g", "sortOrder": 0}],
                  "cookingSteps": [{"stepNumber": 1, "instruction": "Hầm xương trong 45 phút.", "durationSeconds": 2700}],
                  "images": [{"imageType": "COVER", "cloudinaryPublicId": "cookly/wp06e/cover", "imageUrl": "https://res.cloudinary.com/demo/pho.jpg", "primary": true, "sortOrder": 0}],
                  "tags": ["Đặc Sản"],
                  "version": 0
                }
                """.formatted(category.id(), beef.id());

        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userUpdatePayload))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isForbidden());

        // 5. Owner submits for review -> PENDING_REVIEW
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        // 6. RBAC: GUEST -> 401, USER -> 403, forged JWT with ADMIN claim -> 403 on ALL Admin Recipe APIs
        String forgedAdminJwt = buildForgedAdminJwt(otherUser.id());
        for (String badAuthHeader : List.of("", ownerToken, forgedAdminJwt)) {
            if (badAuthHeader.isEmpty()) {
                mockMvc.perform(get("/api/v1/admin/recipes")).andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)).andExpect(status().isUnauthorized());
                mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)).andExpect(status().isUnauthorized());
                mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"rejectionReason\":\"No\"}"))
                        .andExpect(status().isUnauthorized());
                mockMvc.perform(delete("/api/v1/admin/recipes/{id}", recipeId)).andExpect(status().isUnauthorized());
            } else {
                mockMvc.perform(get("/api/v1/admin/recipes").header(HttpHeaders.AUTHORIZATION, "Bearer " + badAuthHeader))
                        .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId).header(HttpHeaders.AUTHORIZATION, "Bearer " + badAuthHeader))
                        .andExpect(status().isForbidden());
                mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId).header(HttpHeaders.AUTHORIZATION, "Bearer " + badAuthHeader))
                        .andExpect(status().isForbidden());
                mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + badAuthHeader)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"rejectionReason\":\"Forged\"}"))
                        .andExpect(status().isForbidden());
                mockMvc.perform(delete("/api/v1/admin/recipes/{id}", recipeId).header(HttpHeaders.AUTHORIZATION, "Bearer " + badAuthHeader))
                        .andExpect(status().isForbidden());
            }
        }

        // 7. ADMIN rejects with mandatory reason (blank -> 400), owner sees rejectionReason, edits, resubmits, ADMIN publishes
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, fetchAdminDetailEtag(adminToken, recipeId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Cần bổ sung thời gian hầm cụ thể.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.reviewedBy.id").value(admin.id().toString()))
                .andExpect(jsonPath("$.data.rejectionReason").value("Cần bổ sung thời gian hầm cụ thể."));

        // Rejected still hidden from GUEST (404), visible to owner by UUID (200 with rejectionReason)
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rejectionReason").value("Cần bổ sung thời gian hầm cụ thể."));

        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userUpdatePayload.replace("\"version\": 0", "\"version\": 2")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, fetchAdminDetailEtag(adminToken, recipeId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.reviewedBy.id").value(admin.id().toString()));

        // Re-publishing an already PUBLISHED recipe with current ETag -> 422 INVALID_RECIPE_STATE_TRANSITION
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, fetchAdminDetailEtag(adminToken, recipeId)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("INVALID_RECIPE_STATE_TRANSITION"));

        // 8. Public discovery, Cooking Mode, and Public Smart Ingredient Search (WITHOUT CSRF cookie!) succeed
        mockMvc.perform(get("/api/v1/recipes").param("category", category.slug()).param("tag", "Đặc Sản"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recipeId.toString()))
                .andExpect(jsonPath("$.meta.totalElements").value(1));

        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeSlug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewedBy").value(nullValue()))
                .andExpect(jsonPath("$.data.reviewedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.rejectionReason").value(nullValue()))
                .andExpect(jsonPath("$.data.author.email").doesNotExist());

        // Other authenticated user viewing PUBLISHED recipe also does NOT receive moderation metadata
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewedBy").value(nullValue()))
                .andExpect(jsonPath("$.data.reviewedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.rejectionReason").value(nullValue()));

        mockMvc.perform(get("/api/v1/recipes/{id}/cooking-mode", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.steps[0].durationSeconds").value(2700));

        // Public POST Smart Ingredient Search works cleanly for GUEST without CSRF cookie/header
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ingredientIds\":[\"" + beef.id() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].recipe.id").value(recipeId.toString()))
                .andExpect(jsonPath("$.data[0].matchedCount").value(1));

        // Carrying a Web Refresh Cookie without X-CSRF-TOKEN MUST still fail CSRF check (403)
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), "web-cookie-present"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ingredientIds\":[\"" + beef.id() + "\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value(CookieCsrfValidationFilter.ERROR_CODE_CSRF_TOKEN_INVALID));

        // 9. CORS Preflight on public Smart Search & authenticated create
        mockMvc.perform(options("/api/v1/recipes/search/smart-ingredients")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, "Retry-After, Content-Disposition, ETag"));

        mockMvc.perform(options("/api/v1/recipes")
                        .header(HttpHeaders.ORIGIN, "https://evil.cookly-attacker.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden());

        // 10. Admin list & detail across statuses + Admin create + update + WP05 catalog non-regression
        mockMvc.perform(get("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("status", "PUBLISHED")
                        .param("authorId", owner.id().toString())
                        .param("sourceType", "USER_SUBMISSION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recipeId.toString()));
        mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewedBy.id").value(admin.id().toString()));

        // Admin editorial create (MANUAL), update, and admin soft delete
        String adminCreatePayload = """
                {
                  "recipeCode": "RCP_WP06E_ADM",
                  "title": "Bún Chả Hà Nội",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 25,
                  "cookTimeMinutes": 20,
                  "servings": 2,
                  "ingredients": [{"ingredientId": "%s", "quantity": 250.000, "unit": "g", "sortOrder": 0}],
                  "cookingSteps": [{"stepNumber": 1, "instruction": "Nướng chả thơm.", "durationSeconds": 900}]
                }
                """.formatted(category.id(), beef.id());
        MvcResult adminCreateRes = mockMvc.perform(post("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adminCreatePayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.sourceType").value("MANUAL"))
                .andExpect(jsonPath("$.data.author.id").value(admin.id().toString()))
                .andReturn();
        UUID adminCreatedId = UUID.fromString(
                objectMapper.readTree(adminCreateRes.getResponse().getContentAsString()).path("data").path("id").asString()
        );
        createdRecipeIds.add(adminCreatedId);

        mockMvc.perform(put("/api/v1/admin/recipes/{id}", adminCreatedId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userUpdatePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(adminCreatedId.toString()));

        mockMvc.perform(delete("/api/v1/admin/recipes/{id}", adminCreatedId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/recipes/{id}", adminCreatedId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        // WP05 Admin Catalog APIs unaffected
        mockMvc.perform(get("/api/v1/admin/categories")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        // 11. LOCKED user with valid JWT cannot invoke authenticated USER routes -> 403 ACCOUNT_LOCKED
        transactionTemplate.executeWithoutResult(status -> {
            User managedOther = userRepository.findById(otherUser.id()).orElseThrow();
            managedOther.setStatus(UserStatus.LOCKED);
            userRepository.saveAndFlush(managedOther);
        });
        mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(userCreatePayload))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));

        // 12. Soft delete hides recipe completely from public APIs (404 / empty) & admin detail (404)
        mockMvc.perform(delete("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeSlug))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes/{id}/cooking-mode", recipeId))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());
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
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, "StrongPass!99", fullName));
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
