package com.cookly.recipe.controller;

import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.JwtService;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.support.TestModerationLogCleanupSupport;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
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

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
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
class RecipeModerationPreconditionIntegrationTest {

    private static final String TEST_PASSWORD = "StrongPass!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private CsrfTokenService csrfTokenService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();
    private final List<String> createdTagLowerNames = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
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
            for (String tagLower : createdTagLowerNames) {
                jdbcTemplate.update("DELETE FROM tags WHERE LOWER(name) = ?", tagLower);
            }
            for (UUID ingId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingId);
            }
            for (UUID catId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", catId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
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
    void shouldEmitStrongEtagThatTracksAllRepresentedMutationsAndRemainStableWithoutChanges() throws Exception {
        UserResponse admin = createAdmin("etag.admin@cookly.vn", "ETag Admin");
        String adminToken = adminJwt(admin.id());
        CategoryResponse category = createCategory("ETAG_CAT", "Món Kho");
        IngredientResponse beef = createIngredient("ETAG_BEEF", "Thịt bò", "g", List.of("g", "kg"));
        IngredientResponse ginger = createIngredient("ETAG_GINGER", "Gừng", "g", List.of("g"));
        createdTagLowerNames.add("món mặn");
        createdTagLowerNames.add("đậm đà");

        MvcResult createRes = mockMvc.perform(post("/api/v1/admin/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fullPayload(
                                category.id(),
                                "Bò Kho Gừng",
                                """
                                [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0}]""".formatted(beef.id()),
                                """
                                [{"stepNumber": 1, "instruction": "Sơ chế thịt bò.", "durationSeconds": 300},
                                 {"stepNumber": 2, "instruction": "Kho lửa nhỏ 40 phút.", "durationSeconds": 2400}]""",
                                """
                                [{"imageType": "COVER", "cloudinaryPublicId": "cookly/etag/img-1", "imageUrl": "https://res.cloudinary.com/demo/img1.jpg", "primary": true, "sortOrder": 0},
                                 {"imageType": "GALLERY", "cloudinaryPublicId": "cookly/etag/img-2", "imageUrl": "https://res.cloudinary.com/demo/img2.jpg", "primary": false, "sortOrder": 1}]""",
                                "{\"calories\": 420, \"servingUnit\": \"1 tô\"}",
                                "[\"Món Mặn\"]",
                                null
                        )))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode createdData = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data");
        UUID recipeId = UUID.fromString(createdData.path("id").asString());
        createdRecipeIds.add(recipeId);

        String etag0 = fetchEtag(adminToken, recipeId);
        String etag0Repeat = fetchEtag(adminToken, recipeId);
        assertThat(etag0)
                .startsWith("\"rcp-")
                .endsWith("\"")
                .doesNotStartWith("W/")
                .doesNotStartWith("w/")
                .isEqualTo(etag0Repeat);

        // 1. Scalar mutation changes ETag
        long v = fetchVersion(adminToken, recipeId);
        String scalarUpdate = fullPayload(
                category.id(),
                "Bò Kho Gừng Đặc Biệt",
                """
                [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0}]""".formatted(beef.id()),
                """
                [{"stepNumber": 1, "instruction": "Sơ chế thịt bò.", "durationSeconds": 300},
                 {"stepNumber": 2, "instruction": "Kho lửa nhỏ 40 phút.", "durationSeconds": 2400}]""",
                """
                [{"imageType": "COVER", "cloudinaryPublicId": "cookly/etag/img-1", "imageUrl": "https://res.cloudinary.com/demo/img1.jpg", "primary": true, "sortOrder": 0},
                 {"imageType": "GALLERY", "cloudinaryPublicId": "cookly/etag/img-2", "imageUrl": "https://res.cloudinary.com/demo/img2.jpg", "primary": false, "sortOrder": 1}]""",
                "{\"calories\": 420, \"servingUnit\": \"1 tô\"}",
                "[\"Món Mặn\"]",
                v
        );
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(scalarUpdate))
                .andExpect(status().isOk());
        String etagAfterScalar = fetchEtag(adminToken, recipeId);
        assertThat(etagAfterScalar).isNotEqualTo(etag0);

        // 2. Ingredient-only mutation changes ETag
        v = fetchVersion(adminToken, recipeId);
        String ingredientUpdate = fullPayload(
                category.id(),
                "Bò Kho Gừng Đặc Biệt",
                """
                [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0},
                 {"ingredientId": "%s", "quantity": 30.000, "unit": "g", "sortOrder": 1}]""".formatted(beef.id(), ginger.id()),
                """
                [{"stepNumber": 1, "instruction": "Sơ chế thịt bò.", "durationSeconds": 300},
                 {"stepNumber": 2, "instruction": "Kho lửa nhỏ 40 phút.", "durationSeconds": 2400}]""",
                """
                [{"imageType": "COVER", "cloudinaryPublicId": "cookly/etag/img-1", "imageUrl": "https://res.cloudinary.com/demo/img1.jpg", "primary": true, "sortOrder": 0},
                 {"imageType": "GALLERY", "cloudinaryPublicId": "cookly/etag/img-2", "imageUrl": "https://res.cloudinary.com/demo/img2.jpg", "primary": false, "sortOrder": 1}]""",
                "{\"calories\": 420, \"servingUnit\": \"1 tô\"}",
                "[\"Món Mặn\"]",
                v
        );
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ingredientUpdate))
                .andExpect(status().isOk());
        String etagAfterIngredient = fetchEtag(adminToken, recipeId);
        assertThat(etagAfterIngredient).isNotEqualTo(etagAfterScalar);

        // 3. Cooking steps reorder-only changes ETag
        v = fetchVersion(adminToken, recipeId);
        String stepsReorderUpdate = fullPayload(
                category.id(),
                "Bò Kho Gừng Đặc Biệt",
                """
                [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0},
                 {"ingredientId": "%s", "quantity": 30.000, "unit": "g", "sortOrder": 1}]""".formatted(beef.id(), ginger.id()),
                """
                [{"stepNumber": 1, "instruction": "Kho lửa nhỏ 40 phút.", "durationSeconds": 2400},
                 {"stepNumber": 2, "instruction": "Sơ chế thịt bò.", "durationSeconds": 300}]""",
                """
                [{"imageType": "COVER", "cloudinaryPublicId": "cookly/etag/img-1", "imageUrl": "https://res.cloudinary.com/demo/img1.jpg", "primary": true, "sortOrder": 0},
                 {"imageType": "GALLERY", "cloudinaryPublicId": "cookly/etag/img-2", "imageUrl": "https://res.cloudinary.com/demo/img2.jpg", "primary": false, "sortOrder": 1}]""",
                "{\"calories\": 420, \"servingUnit\": \"1 tô\"}",
                "[\"Món Mặn\"]",
                v
        );
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(stepsReorderUpdate))
                .andExpect(status().isOk());
        String etagAfterSteps = fetchEtag(adminToken, recipeId);
        assertThat(etagAfterSteps).isNotEqualTo(etagAfterIngredient);

        // 4. Image reorder-only changes ETag
        v = fetchVersion(adminToken, recipeId);
        String imageReorderUpdate = fullPayload(
                category.id(),
                "Bò Kho Gừng Đặc Biệt",
                """
                [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0},
                 {"ingredientId": "%s", "quantity": 30.000, "unit": "g", "sortOrder": 1}]""".formatted(beef.id(), ginger.id()),
                """
                [{"stepNumber": 1, "instruction": "Kho lửa nhỏ 40 phút.", "durationSeconds": 2400},
                 {"stepNumber": 2, "instruction": "Sơ chế thịt bò.", "durationSeconds": 300}]""",
                """
                [{"imageType": "COVER", "cloudinaryPublicId": "cookly/etag/img-2", "imageUrl": "https://res.cloudinary.com/demo/img2.jpg", "primary": true, "sortOrder": 0},
                 {"imageType": "GALLERY", "cloudinaryPublicId": "cookly/etag/img-1", "imageUrl": "https://res.cloudinary.com/demo/img1.jpg", "primary": false, "sortOrder": 1}]""",
                "{\"calories\": 420, \"servingUnit\": \"1 tô\"}",
                "[\"Món Mặn\"]",
                v
        );
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(imageReorderUpdate))
                .andExpect(status().isOk());
        String etagAfterImages = fetchEtag(adminToken, recipeId);
        assertThat(etagAfterImages).isNotEqualTo(etagAfterSteps);

        // 5. Nutrition-only changes ETag
        v = fetchVersion(adminToken, recipeId);
        String nutritionUpdate = fullPayload(
                category.id(),
                "Bò Kho Gừng Đặc Biệt",
                """
                [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0},
                 {"ingredientId": "%s", "quantity": 30.000, "unit": "g", "sortOrder": 1}]""".formatted(beef.id(), ginger.id()),
                """
                [{"stepNumber": 1, "instruction": "Kho lửa nhỏ 40 phút.", "durationSeconds": 2400},
                 {"stepNumber": 2, "instruction": "Sơ chế thịt bò.", "durationSeconds": 300}]""",
                """
                [{"imageType": "COVER", "cloudinaryPublicId": "cookly/etag/img-2", "imageUrl": "https://res.cloudinary.com/demo/img2.jpg", "primary": true, "sortOrder": 0},
                 {"imageType": "GALLERY", "cloudinaryPublicId": "cookly/etag/img-1", "imageUrl": "https://res.cloudinary.com/demo/img1.jpg", "primary": false, "sortOrder": 1}]""",
                "{\"calories\": 495, \"servingUnit\": \"1 tô\"}",
                "[\"Món Mặn\"]",
                v
        );
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(nutritionUpdate))
                .andExpect(status().isOk());
        String etagAfterNutrition = fetchEtag(adminToken, recipeId);
        assertThat(etagAfterNutrition).isNotEqualTo(etagAfterImages);

        // 6. Tag-only changes ETag
        v = fetchVersion(adminToken, recipeId);
        String tagUpdate = fullPayload(
                category.id(),
                "Bò Kho Gừng Đặc Biệt",
                """
                [{"ingredientId": "%s", "quantity": 400.000, "unit": "g", "sortOrder": 0},
                 {"ingredientId": "%s", "quantity": 30.000, "unit": "g", "sortOrder": 1}]""".formatted(beef.id(), ginger.id()),
                """
                [{"stepNumber": 1, "instruction": "Kho lửa nhỏ 40 phút.", "durationSeconds": 2400},
                 {"stepNumber": 2, "instruction": "Sơ chế thịt bò.", "durationSeconds": 300}]""",
                """
                [{"imageType": "COVER", "cloudinaryPublicId": "cookly/etag/img-2", "imageUrl": "https://res.cloudinary.com/demo/img2.jpg", "primary": true, "sortOrder": 0},
                 {"imageType": "GALLERY", "cloudinaryPublicId": "cookly/etag/img-1", "imageUrl": "https://res.cloudinary.com/demo/img1.jpg", "primary": false, "sortOrder": 1}]""",
                "{\"calories\": 495, \"servingUnit\": \"1 tô\"}",
                "[\"Món Mặn\", \"Đậm Đà\"]",
                v
        );
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tagUpdate))
                .andExpect(status().isOk());
        String etagAfterTags = fetchEtag(adminToken, recipeId);
        assertThat(etagAfterTags).isNotEqualTo(etagAfterNutrition);

        // Existing PUT 409 RECIPE_VERSION_CONFLICT contract remains preserved
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tagUpdate)) // stale v
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_VERSION_CONFLICT"));
        assertThat(fetchEtag(adminToken, recipeId)).isEqualTo(etagAfterTags);

        // 7. Moderation status mutation changes ETag
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, etagAfterTags))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, containsString("\"rcp-")));
        String etagPublished = fetchEtag(adminToken, recipeId);
        assertThat(etagPublished).isNotEqualTo(etagAfterTags);
    }

    @Test
    void shouldEnforcePreconditionSemanticsAtomicitySecurityAndCorsPreflight() throws Exception {
        UserResponse author = createUser("precond.author@cookly.vn", "Author");
        UserResponse admin = createAdmin("precond.admin@cookly.vn", "Admin Mod");
        String authorToken = userJwt(author.id());
        String adminToken = adminJwt(admin.id());

        CategoryResponse category = createCategory("PREC_CAT", "Món Hấp");
        IngredientResponse fish = createIngredient("PREC_FISH", "Cá diêu hồng", "g", List.of("g"));

        UUID recipeId = createCompleteUserRecipe(authorToken, category.id(), fish.id(), "Cá Hấp Xì Dầu");
        createdRecipeIds.add(recipeId);
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken))
                .andExpect(status().isOk());

        String currentEtag = fetchEtag(adminToken, recipeId);
        long initialVersion = fetchVersion(adminToken, recipeId);
        int initialLogs = moderationLogCount(recipeId);

        // CORS preflight allows If-Match and exposes ETag
        mockMvc.perform(options("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PATCH")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, If-Match, Content-Type, X-CSRF-TOKEN"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("If-Match")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, containsString("ETag")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

        // GET detail with browser Origin exposes ETag header
        mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, containsString("ETag")))
                .andExpect(header().string(HttpHeaders.ETAG, currentEtag));

        // Security & CSRF enforcement preserved
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken)
                        .header(HttpHeaders.IF_MATCH, currentEtag))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, currentEtag)
                        .cookie(new Cookie(csrfTokenService.getRefreshCookieName(), "web-session-cookie")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value(CookieCsrfValidationFilter.ERROR_CODE_CSRF_TOKEN_INVALID));

        // 428 PRECONDITION_REQUIRED when If-Match omitted or blank
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, "   ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Thiếu ảnh\"}"))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));

        // 400 INVALID_IF_MATCH for weak, wildcard, unquoted, multiple tags, or duplicate headers
        for (String invalidHeader : List.of("W/\"rcp-1\"", "*", "rcp-unquoted", "\"rcp-a\", \"rcp-b\"", "\"")) {
            mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                            .header(HttpHeaders.IF_MATCH, invalidHeader))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_IF_MATCH"));
        }
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, currentEtag)
                        .header(HttpHeaders.IF_MATCH, "\"rcp-other\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Thiếu ảnh\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_IF_MATCH"));

        // 412 PRECONDITION_FAILED when well-formed strong ETag is stale or empty opaque-tag ""
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, "\"rcp-00000000000000000000000000000000\""))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_FAILED"));
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, "\"\""))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_FAILED"));
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, "\"\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Thiếu ảnh\"}"))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_FAILED"));

        // Atomicity check: zero state change, zero version bump, zero ModerationLog inserted
        assertThat(fetchStatusFromDb(recipeId)).isEqualTo("PENDING_REVIEW");
        assertThat(fetchVersionFromDb(recipeId)).isEqualTo(initialVersion);
        assertThat(moderationLogCount(recipeId)).isEqualTo(initialLogs);

        // Matching strong ETag succeeds (REJECT)
        MvcResult rejectRes = mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, currentEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Bổ sung thêm nước chấm.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andReturn();
        String postRejectEtag = rejectRes.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(postRejectEtag).isNotBlank().isNotEqualTo(currentEtag);
        assertThat(fetchStatusFromDb(recipeId)).isEqualTo("REJECTED");
        assertThat(fetchVersionFromDb(recipeId)).isEqualTo(initialVersion + 1);
        assertThat(moderationLogCount(recipeId)).isEqualTo(initialLogs + 1);

        // Reusing previous pre-reject ETag now fails with 412 PRECONDITION_FAILED
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header(HttpHeaders.IF_MATCH, currentEtag))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_FAILED"));
        assertThat(moderationLogCount(recipeId)).isEqualTo(initialLogs + 1);
    }

    @Test
    void shouldAllowExactlyOneWinnerAndReturn412ToLoserUnderRealConcurrentModeration() throws Exception {
        UserResponse author = createUser("race.author@cookly.vn", "Race Author");
        UserResponse admin1 = createAdmin("race.admin1@cookly.vn", "Moderator One");
        UserResponse admin2 = createAdmin("race.admin2@cookly.vn", "Moderator Two");
        String authorToken = userJwt(author.id());
        String admin1Token = adminJwt(admin1.id());
        String admin2Token = adminJwt(admin2.id());

        CategoryResponse category = createCategory("RACE_CAT", "Món Xào");
        IngredientResponse shrimp = createIngredient("RACE_SHRIMP", "Tôm", "g", List.of("g"));

        // Case 1: Concurrent Publish vs Publish
        UUID recipeId1 = createCompleteUserRecipe(authorToken, category.id(), shrimp.id(), "Tôm Xào Hành Tây");
        createdRecipeIds.add(recipeId1);
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken))
                .andExpect(status().isOk());
        String sharedEtag1 = fetchEtag(admin1Token, recipeId1);
        int logsBefore1 = moderationLogCount(recipeId1);

        // Case 2: Concurrent Publish vs Reject
        UUID recipeId2 = createCompleteUserRecipe(authorToken, category.id(), shrimp.id(), "Tôm Rim Mặn Ngọt");
        createdRecipeIds.add(recipeId2);
        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId2)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken))
                .andExpect(status().isOk());
        String sharedEtag2 = fetchEtag(admin1Token, recipeId2);
        int logsBefore2 = moderationLogCount(recipeId2);

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            // Concurrent Publish vs Publish
            CountDownLatch ready1 = new CountDownLatch(2);
            CountDownLatch go1 = new CountDownLatch(1);
            Future<Integer> pub1 = pool.submit(() -> {
                ready1.countDown();
                go1.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId1)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Token)
                                .header(HttpHeaders.IF_MATCH, sharedEtag1))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> pub2 = pool.submit(() -> {
                ready1.countDown();
                go1.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId1)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin2Token)
                                .header(HttpHeaders.IF_MATCH, sharedEtag1))
                        .andReturn().getResponse().getStatus();
            });
            assertThat(ready1.await(5, TimeUnit.SECONDS)).isTrue();
            go1.countDown();
            List<Integer> statuses1 = List.of(pub1.get(10, TimeUnit.SECONDS), pub2.get(10, TimeUnit.SECONDS));
            assertThat(statuses1).containsExactlyInAnyOrder(200, 412);
            assertThat(fetchStatusFromDb(recipeId1)).isEqualTo("PUBLISHED");
            assertThat(moderationLogCount(recipeId1)).isEqualTo(logsBefore1 + 1);

            // Concurrent Publish vs Reject
            CountDownLatch ready2 = new CountDownLatch(2);
            CountDownLatch go2 = new CountDownLatch(1);
            Future<Integer> pubVs = pool.submit(() -> {
                ready2.countDown();
                go2.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId2)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Token)
                                .header(HttpHeaders.IF_MATCH, sharedEtag2))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> rejVs = pool.submit(() -> {
                ready2.countDown();
                go2.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId2)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin2Token)
                                .header(HttpHeaders.IF_MATCH, sharedEtag2)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"rejectionReason\":\"Chưa đủ gia vị\"}"))
                        .andReturn().getResponse().getStatus();
            });
            assertThat(ready2.await(5, TimeUnit.SECONDS)).isTrue();
            go2.countDown();
            List<Integer> statuses2 = List.of(pubVs.get(10, TimeUnit.SECONDS), rejVs.get(10, TimeUnit.SECONDS));
            assertThat(statuses2).containsExactlyInAnyOrder(200, 412);
            assertThat(fetchStatusFromDb(recipeId2)).isIn("PUBLISHED", "REJECTED");
            assertThat(moderationLogCount(recipeId2)).isEqualTo(logsBefore2 + 1);
        }
    }

    private String fetchEtag(String adminToken, UUID recipeId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        String etag = res.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(etag).isNotBlank();
        return etag;
    }

    private long fetchVersion(String adminToken, UUID recipeId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("version").asLong();
    }

    private String fetchStatusFromDb(UUID recipeId) {
        return jdbcTemplate.queryForObject("SELECT status FROM recipes WHERE id = ?", String.class, recipeId);
    }

    private long fetchVersionFromDb(UUID recipeId) {
        Long version = jdbcTemplate.queryForObject("SELECT version FROM recipes WHERE id = ?", Long.class, recipeId);
        return version == null ? -1L : version;
    }

    private int moderationLogCount(UUID recipeId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM moderation_logs WHERE recipe_id = ?",
                Integer.class,
                recipeId
        );
        return count == null ? 0 : count;
    }

    private UUID createCompleteUserRecipe(String token, UUID categoryId, UUID ingredientId, String title) throws Exception {
        String body = """
                {
                  "title": "%s",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 15,
                  "cookTimeMinutes": 25,
                  "servings": 2,
                  "ingredients": [{"ingredientId": "%s", "quantity": 300.000, "unit": "g", "sortOrder": 0}],
                  "cookingSteps": [{"stepNumber": 1, "instruction": "Sơ chế và nấu chín.", "durationSeconds": 1200}]
                }
                """.formatted(title, categoryId, ingredientId);
        MvcResult res = mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asString());
    }

    private String fullPayload(
            UUID categoryId,
            String title,
            String ingredientsJson,
            String stepsJson,
            String imagesJson,
            String nutritionJson,
            String tagsJson,
            Long version
    ) {
        String versionPart = version == null ? "" : "\"version\": " + version + ",";
        return """
                {
                  "title": "%s",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 15,
                  "cookTimeMinutes": 40,
                  "servings": 4,
                  %s
                  "ingredients": %s,
                  "cookingSteps": %s,
                  "images": %s,
                  "nutrition": %s,
                  "tags": %s
                }
                """.formatted(title, categoryId, versionPart, ingredientsJson, stepsJson, imagesJson, nutritionJson, tagsJson);
    }

    private String userJwt(UUID userId) {
        return jwtService.generateAccessToken(userId, Set.of(RoleName.USER), 0L);
    }

    private String adminJwt(UUID adminId) {
        return jwtService.generateAccessToken(adminId, Set.of(RoleName.USER, RoleName.ADMIN), 0L);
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
