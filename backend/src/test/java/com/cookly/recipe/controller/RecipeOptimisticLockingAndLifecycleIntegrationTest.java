package com.cookly.recipe.controller;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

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
class RecipeOptimisticLockingAndLifecycleIntegrationTest {

    private static final String TEST_PASSWORD = "StrongPass!2026";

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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private org.springframework.transaction.support.TransactionTemplate transactionTemplate;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();
    private final List<String> createdTagLowerNames = new CopyOnWriteArrayList<>();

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
            for (UUID catId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", catId);
            }
            for (UUID ingId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingId);
            }
            for (String tagLower : createdTagLowerNames) {
                jdbcTemplate.update("DELETE FROM tags WHERE LOWER(name) = ?", tagLower);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdCategoryIds.clear();
        createdIngredientIds.clear();
        createdUserIds.clear();
        createdTagLowerNames.clear();
    }

    @Test
    void shouldEnforceOptimisticLockingPreventingLostUpdatesAndChildCorruption() throws Exception {
        UserResponse admin1 = createAdmin("opt.admin1@cookly.vn", "Admin One");
        UserResponse admin2 = createAdmin("opt.admin2@cookly.vn", "Admin Two");
        UserResponse author = createUser("opt.author@cookly.vn", "Owner");
        UserResponse stranger = createUser("opt.stranger@cookly.vn", "Stranger");

        String admin1Token = login(admin1.email());
        String admin2Token = login(admin2.email());
        String authorToken = login(author.email());
        String strangerToken = login(stranger.email());

        CategoryResponse category = createCategory("OPT_CAT", "Món Nướng");
        IngredientResponse pork = createIngredient("OPT_PORK", "Thịt heo", "g", List.of("g"));
        createdTagLowerNames.add("cuối tuần");

        MvcResult createRes = mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayload(category.id(), pork.id(), "Thịt Kho Tàu", null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();

        UUID recipeId = UUID.fromString(
                objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data").path("id").asString()
        );
        createdRecipeIds.add(recipeId);

        // Missing version is rejected with 400 validation error
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayload(category.id(), pork.id(), "Missing Version", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Admin 1 updates with version=0 -> succeeds, version becomes 1
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayloadWithNutrition(category.id(), pork.id(), "Thịt Kho Tàu Admin 1", 0L, 420)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.title").value("Thịt Kho Tàu Admin 1"))
                .andExpect(jsonPath("$.data.nutrition.calories").value(420));

        // Admin 2 attempts stale update with version=0 -> 409 RECIPE_VERSION_CONFLICT and NO child/title overwrite
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayloadWithNutrition(category.id(), pork.id(), "Stale Admin 2 Overwrite", 0L, 999)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_VERSION_CONFLICT"));

        mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.title").value("Thịt Kho Tàu Admin 1"))
                .andExpect(jsonPath("$.data.nutrition.calories").value(420));

        // Non-owner USER with stale version still receives 403 Forbidden (ownership before version leak)
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayload(category.id(), pork.id(), "IDOR Stale Attempt", 0L)))
                .andExpect(status().isForbidden());

        // Owner with stale version=0 receives 409 RECIPE_VERSION_CONFLICT; with current version=1 & child-only change bumps 1 -> 2
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayloadWithNutrition(category.id(), pork.id(), "Thịt Kho Tàu Admin 1", 0L, 510)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_VERSION_CONFLICT"));

        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayloadWithNutrition(category.id(), pork.id(), "Thịt Kho Tàu Admin 1", 1L, 510)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.nutrition.calories").value(510));
    }

    @Test
    void shouldSupportArchiveUnarchiveRestoreIncludeDeletedAndImmutableModerationLogs() throws Exception {
        UserResponse admin = createAdmin("life.admin@cookly.vn", "Mod Admin");
        UserResponse author = createUser("life.author@cookly.vn", "Chef Author");

        String adminToken = login(admin.email());
        String authorToken = login(author.email());

        CategoryResponse activeCat = createCategory("LIFE_CAT", "Món Hầm");
        CategoryResponse doomedCat = createCategory("LIFE_CAT_DEL", "Món Tạm");
        IngredientResponse beef = createIngredient("LIFE_BEEF", "Bò bắp", "g", List.of("g"));

        // Create incomplete? No, complete recipe so we can transition full lifecycle cleanly
        MvcResult createRes = mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayload(activeCat.id(), beef.id(), "Bò Hầm Tiêu Xanh", null)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode createdData = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data");
        UUID recipeId = UUID.fromString(createdData.path("id").asString());
        String slug = createdData.path("slug").asString();
        createdRecipeIds.add(recipeId);

        // Cannot archive or unarchive DRAFT
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/archive", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("INVALID_RECIPE_STATE_TRANSITION"));
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/unarchive", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("INVALID_RECIPE_STATE_TRANSITION"));

        // Submit -> Reject (reason 1) -> Edit -> Resubmit -> Publish
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, fetchAdminDetailEtag(adminToken, recipeId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Cần nêu rõ thời gian ninh bò.\"}"))
                .andExpect(status().isOk());

        // Refresh version dynamically before owner edit
        long versionAfterReject = fetchAdminDetailVersion(adminToken, recipeId);
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayload(activeCat.id(), beef.id(), "Bò Hầm Tiêu Xanh Chuẩn Vị", versionAfterReject)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rejectionReason").value(nullValue()));

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, fetchAdminDetailEtag(adminToken, recipeId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", slug))
                .andExpect(status().isOk());

        // Archive PUBLISHED -> ARCHIVED -> hidden publicly, visible in Admin ARCHIVED filter
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/archive", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.archivedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.publishedAt").value(nullValue()));

        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", slug)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/recipes").param("q", "Tiêu Xanh"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(get("/api/v1/recipes/{id}/cooking-mode", recipeId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("status", "ARCHIVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(recipeId.toString()))
                .andExpect(jsonPath("$.data[0].archivedAt").isNotEmpty());

        // Unarchive ARCHIVED -> DRAFT (requires explicit publish)
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/unarchive", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.archivedAt").value(nullValue()));

        // Restore non-deleted -> 422
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/restore", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("INVALID_RECIPE_STATE_TRANSITION"));

        // Soft delete -> hidden from default admin list & public includeDeleted=true, shown in admin includeDeleted=true
        mockMvc.perform(delete("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + recipeId + "')]").isEmpty());

        mockMvc.perform(get("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("includeDeleted", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + recipeId + "')].deleted", org.hamcrest.Matchers.contains(true)));

        mockMvc.perform(get("/api/v1/recipes").param("includeDeleted", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='" + recipeId + "')]").isEmpty());

        // Slug collision prevents restore -> 409 RECIPE_SLUG_ALREADY_EXISTS
        MvcResult conflictCreate = mockMvc.perform(post("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayloadWithSlug(activeCat.id(), beef.id(), "Bò Hầm Khác", slug)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID conflictId = UUID.fromString(
                objectMapper.readTree(conflictCreate.getResponse().getContentAsString()).path("data").path("id").asString()
        );
        createdRecipeIds.add(conflictId);

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/restore", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_SLUG_ALREADY_EXISTS"));

        // Soft-delete conflicting recipe so slug becomes available again -> restore succeeds
        mockMvc.perform(delete("/api/v1/admin/recipes/{id}", conflictId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/restore", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.archivedAt").value(nullValue()));

        // Catalog deleted integrity check on restore -> 409 CATEGORY_DELETED
        MvcResult doomedRes = mockMvc.perform(post("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipePayload(doomedCat.id(), beef.id(), "Món Thuộc Danh Mục Xóa", null)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID doomedRecipeId = UUID.fromString(
                objectMapper.readTree(doomedRes.getResponse().getContentAsString()).path("data").path("id").asString()
        );
        createdRecipeIds.add(doomedRecipeId);

        mockMvc.perform(delete("/api/v1/admin/recipes/{id}", doomedRecipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/admin/categories/{id}", doomedCat.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/restore", doomedRecipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CATEGORY_DELETED"));

        // Verify immutable moderation logs ordering (newest first), RBAC, pagination, and preserved historical reject reason
        mockMvc.perform(get("/api/v1/admin/recipes/{id}/moderation-logs", recipeId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/recipes/{id}/moderation-logs", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken))
                .andExpect(status().isForbidden());

        MvcResult logsRes = mockMvc.perform(get("/api/v1/admin/recipes/{id}/moderation-logs", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(10))
                .andExpect(jsonPath("$.data[0].action").value("RESTORE"))
                .andExpect(jsonPath("$.data[0].toStatus").value("DRAFT"))
                .andExpect(jsonPath("$.data[0].actor.email").doesNotExist())
                .andReturn();

        JsonNode logEntries = objectMapper.readTree(logsRes.getResponse().getContentAsString()).path("data");
        List<String> actionsNewestFirst = new java.util.ArrayList<>();
        String preservedRejectReason = null;
        for (JsonNode entry : logEntries) {
            actionsNewestFirst.add(entry.path("action").asString());
            if ("REJECT".equals(entry.path("action").asString())) {
                preservedRejectReason = entry.path("reason").asString();
            }
        }
        assertThat(actionsNewestFirst).containsExactly(
                "RESTORE",
                "SOFT_DELETE",
                "UNARCHIVE",
                "ARCHIVE",
                "PUBLISH",
                "SUBMIT_REVIEW",
                "EDIT",
                "REJECT",
                "SUBMIT_REVIEW",
                "CREATE"
        );
        assertThat(preservedRejectReason).isEqualTo("Cần nêu rõ thời gian ninh bò.");

        mockMvc.perform(get("/api/v1/admin/recipes/{id}/moderation-logs", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("page", "0")
                        .param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.meta.hasNext").value(true));
    }

    private long fetchAdminDetailVersion(String adminToken, UUID recipeId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("version").asLong();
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

    private String login(String email) throws Exception {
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

    private String recipePayload(UUID categoryId, UUID ingredientId, String title, Long version) {
        String versionField = version == null ? "" : "\"version\": " + version + ",";
        return """
                {
                  "title": "%s",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 15,
                  "cookTimeMinutes": 35,
                  "servings": 4,
                  %s
                  "ingredients": [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0}],
                  "cookingSteps": [{"stepNumber": 1, "instruction": "Ướp và nấu chín đều.", "durationSeconds": 1800}]
                }
                """.formatted(title, categoryId, versionField, ingredientId);
    }

    private String recipePayloadWithSlug(UUID categoryId, UUID ingredientId, String title, String slug) {
        return """
                {
                  "title": "%s",
                  "slug": "%s",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 15,
                  "cookTimeMinutes": 35,
                  "servings": 4,
                  "ingredients": [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0}],
                  "cookingSteps": [{"stepNumber": 1, "instruction": "Nấu chín đều.", "durationSeconds": 1800}]
                }
                """.formatted(title, slug, categoryId, ingredientId);
    }

    private String recipePayloadWithNutrition(
            UUID categoryId,
            UUID ingredientId,
            String title,
            long version,
            int calories
    ) {
        return """
                {
                  "title": "%s",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 15,
                  "cookTimeMinutes": 35,
                  "servings": 4,
                  "version": %d,
                  "ingredients": [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0}],
                  "cookingSteps": [{"stepNumber": 1, "instruction": "Ướp và nấu chín đều.", "durationSeconds": 1800}],
                  "nutrition": {"calories": %d, "servingUnit": "1 phần"}
                }
                """.formatted(title, categoryId, version, ingredientId, calories);
    }
}
