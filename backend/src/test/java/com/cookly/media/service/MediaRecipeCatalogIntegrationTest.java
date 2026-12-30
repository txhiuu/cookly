package com.cookly.media.service;

import com.cookly.auth.security.JwtProperties;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaStorageErrorKind;
import com.cookly.media.provider.MediaStorageException;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.media.strict-asset-verification=true",
        "app.media.cleanup.trigger-after-commit=true",
        "app.media.cleanup.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MediaRecipeCatalogIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdMediaIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanupTestData() {
        reset(mediaStorageProvider);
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
            for (UUID catId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", catId);
            }
            for (UUID ingId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingId);
            }
            for (UUID mediaId : createdMediaIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE id = ?", mediaId);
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
        createdMediaIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldIntegrateRecipeClaimKeepReplaceRollbackSoftDeleteAndStepImages() throws Exception {
        UserResponse userA = createUser("wp07d.rec.a@cookly.vn", "Author A");
        UserResponse userB = createUser("wp07d.rec.b@cookly.vn", "Author B");
        String tokenA = issueAccessToken(userA.id(), List.of("USER"));

        CategoryResponse category = categoryService.create(
                new CreateCategoryRequest("WP07D_CAT", "Pho Category", null, null, null, null, 0, true)
        );
        createdCategoryIds.add(category.id());

        String coverPub = "cookly/test/recipes/2026/12/rcp-cover";
        String galleryPub = "cookly/test/recipes/2026/12/rcp-gallery";
        String stepPub = "cookly/test/recipes/2026/12/rcp-step";
        String replacePub = "cookly/test/recipes/2026/12/rcp-replace";
        String transientFailPub = "cookly/test/recipes/2026/12/rcp-fail-release";
        String userBOwnedPub = "cookly/test/recipes/2026/12/rcp-other-user";
        String wrongScopePub = "cookly/test/categories/2026/12/rcp-wrong-scope";

        String coverTrustedUrl = "https://res.cloudinary.com/demo/image/upload/v101/" + coverPub + ".jpg";
        String galleryTrustedUrl = "https://res.cloudinary.com/demo/image/upload/v102/" + galleryPub + ".jpg";
        String stepTrustedUrl = "https://res.cloudinary.com/demo/image/upload/v103/" + stepPub + ".jpg";
        String replaceTrustedUrl = "https://res.cloudinary.com/demo/image/upload/v104/" + replacePub + ".jpg";
        String transientFailTrustedUrl = "https://res.cloudinary.com/demo/image/upload/v105/" + transientFailPub + ".jpg";

        seedStagedAsset(coverPub, coverTrustedUrl, MediaAssetScope.RECIPE_IMAGE, userA.id());
        seedStagedAsset(galleryPub, galleryTrustedUrl, MediaAssetScope.RECIPE_IMAGE, userA.id());
        seedStagedAsset(stepPub, stepTrustedUrl, MediaAssetScope.RECIPE_IMAGE, userA.id());
        seedStagedAsset(replacePub, replaceTrustedUrl, MediaAssetScope.RECIPE_IMAGE, userA.id());
        seedStagedAsset(transientFailPub, transientFailTrustedUrl, MediaAssetScope.RECIPE_IMAGE, userA.id());
        seedStagedAsset(userBOwnedPub, "https://res.cloudinary.com/demo/image/upload/v106/" + userBOwnedPub + ".jpg", MediaAssetScope.RECIPE_IMAGE, userB.id());
        seedStagedAsset(wrongScopePub, "https://res.cloudinary.com/demo/image/upload/v107/" + wrongScopePub + ".jpg", MediaAssetScope.CATEGORY_IMAGE, userA.id());

        doAnswer(inv -> {
            String pub = inv.getArgument(0);
            if (transientFailPub.equals(pub)) {
                throw new MediaStorageException(
                        MediaStorageErrorKind.UPSTREAM_SERVER_ERROR,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "MEDIA_STORAGE_UNAVAILABLE",
                        "Simulated transient outage for " + pub
                );
            }
            return new MediaDeleteResult(pub, true, false, "ok");
        }).when(mediaStorageProvider).destroyImage(anyString());

        // 1. Wrong owner rejected atomically -> no recipe created, asset stays STAGED
        mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipeBody(category.id(), "Blocked Owner Recipe",
                                List.of(stepJson(1, "Step 1", "Prepare")),
                                List.of(imgJson("COVER", null, userBOwnedPub, "https://evil.example/a.jpg", true, 0)))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_FORBIDDEN"));
        assertThat(findAssetStatus(userBOwnedPub)).isEqualTo(MediaAssetStatus.STAGED);

        // 2. Wrong scope rejected atomically -> asset stays STAGED
        mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipeBody(category.id(), "Blocked Scope Recipe",
                                List.of(stepJson(1, "Step 1", "Prepare")),
                                List.of(imgJson("COVER", null, wrongScopePub, "https://evil.example/b.jpg", true, 0)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_SCOPE_MISMATCH"));
        assertThat(findAssetStatus(wrongScopePub)).isEqualTo(MediaAssetStatus.STAGED);
        verify(mediaStorageProvider, never()).destroyImage(anyString());

        // 3. Create recipe with forged client URLs -> overridden with trusted MediaAsset.secureUrl + STEP binding
        MvcResult createResult = mockMvc.perform(post("/api/v1/recipes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipeBody(category.id(), "Bun Bo Hue",
                                List.of(stepJson(1, "Simmer Broth", "Simmer bones thoroughly")),
                                List.of(
                                        imgJson("COVER", null, coverPub, "https://evil.example/forged-cover.jpg", true, 0),
                                        imgJson("GALLERY", null, galleryPub, "https://evil.example/forged-gallery.jpg", false, 1),
                                        imgJson("STEP", 1, stepPub, "https://evil.example/forged-step.jpg", false, 2),
                                        imgJson("GALLERY", null, transientFailPub, "https://evil.example/forged-tfail.jpg", false, 3)
                                ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.images[0].imageUrl").value(coverTrustedUrl))
                .andExpect(jsonPath("$.data.images[1].imageUrl").value(galleryTrustedUrl))
                .andExpect(jsonPath("$.data.images[2].imageUrl").value(stepTrustedUrl))
                .andExpect(jsonPath("$.data.images[2].stepNumber").value(1))
                .andReturn();

        UUID recipeId = UUID.fromString(objectMapper.readTree(createResult.getResponse().getContentAsString())
                .path("data").path("id").asString());
        createdRecipeIds.add(recipeId);

        MediaAsset coverBeforeUpdate = mediaAssetRepository.findByPublicId(coverPub).orElseThrow();
        MediaAsset stepBeforeUpdate = mediaAssetRepository.findByPublicId(stepPub).orElseThrow();
        assertThat(coverBeforeUpdate.getStatus()).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(coverBeforeUpdate.getStagedExpiresAt()).isNull();
        assertThat(coverBeforeUpdate.getAttachedAt()).isNotNull();
        assertThat(findAssetStatus(galleryPub)).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(stepBeforeUpdate.getStatus()).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(findAssetStatus(transientFailPub)).isEqualTo(MediaAssetStatus.ATTACHED);

        // 4. Failed recipe update rollback MUST NOT release galleryPub or trigger destroyImage!
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipeUpdateBody(category.id(), "Bun Bo Hue Rollback", 0L,
                                List.of(stepJson(1, "Simmer Broth", "Simmer bones thoroughly")),
                                List.of(
                                        imgJson("COVER", null, coverPub, "https://evil.example/ignore.jpg", true, 0),
                                        imgJson("GALLERY", null, userBOwnedPub, "https://evil.example/illegal.jpg", false, 1)
                                ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_FORBIDDEN"));
        assertThat(findAssetStatus(galleryPub)).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(findAssetStatus(userBOwnedPub)).isEqualTo(MediaAssetStatus.STAGED);
        verify(mediaStorageProvider, never()).destroyImage(anyString());

        // 5. Successful recipe update: keep coverPub & stepPub, remove galleryPub & transientFailPub, claim replacePub
        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recipeUpdateBody(category.id(), "Bun Bo Hue Updated", 0L,
                                List.of(stepJson(1, "Simmer Broth", "Simmer longer")),
                                List.of(
                                        imgJson("COVER", null, coverPub, "https://evil.example/still-forged.jpg", true, 0),
                                        imgJson("STEP", 1, stepPub, "https://evil.example/still-forged-step.jpg", false, 1),
                                        imgJson("GALLERY", null, replacePub, "https://evil.example/forged-replace.jpg", false, 2)
                                ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.images[0].imageUrl").value(coverTrustedUrl))
                .andExpect(jsonPath("$.data.images[1].imageUrl").value(stepTrustedUrl))
                .andExpect(jsonPath("$.data.images[2].imageUrl").value(replaceTrustedUrl));

        // Kept assets retain original attachedAt without re-claim
        MediaAsset coverAfterUpdate = mediaAssetRepository.findByPublicId(coverPub).orElseThrow();
        MediaAsset stepAfterUpdate = mediaAssetRepository.findByPublicId(stepPub).orElseThrow();
        assertThat(coverAfterUpdate.getAttachedAt()).isEqualTo(coverBeforeUpdate.getAttachedAt());
        assertThat(stepAfterUpdate.getAttachedAt()).isEqualTo(stepBeforeUpdate.getAttachedAt());
        assertThat(findAssetStatus(replacePub)).isEqualTo(MediaAssetStatus.ATTACHED);

        // galleryPub released -> AFTER_COMMIT destroyed -> DELETED
        verify(mediaStorageProvider, times(1)).destroyImage(galleryPub);
        assertThat(findAssetStatus(galleryPub)).isEqualTo(MediaAssetStatus.DELETED);

        // transientFailPub released -> AFTER_COMMIT upstream error caught -> commit stays 200 OK, asset durable DELETE_PENDING
        verify(mediaStorageProvider, times(1)).destroyImage(transientFailPub);
        MediaAsset transientFailAfter = mediaAssetRepository.findByPublicId(transientFailPub).orElseThrow();
        assertThat(transientFailAfter.getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
        assertThat(transientFailAfter.getDeleteAttempts()).isEqualTo(1);
        assertThat(transientFailAfter.getNextDeleteAttemptAt()).isNotNull();

        // 6. Soft-delete recipe -> attached media preserved intact, never destroyed
        mockMvc.perform(delete("/api/v1/recipes/{id}", recipeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk());

        assertThat(findAssetStatus(coverPub)).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(findAssetStatus(stepPub)).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(findAssetStatus(replacePub)).isEqualTo(MediaAssetStatus.ATTACHED);
        verify(mediaStorageProvider, never()).destroyImage(coverPub);
        verify(mediaStorageProvider, never()).destroyImage(stepPub);
        verify(mediaStorageProvider, never()).destroyImage(replacePub);
    }

    @Test
    void shouldIntegrateCategoryAndIngredientBindingSharedReferenceProtectionAndAdminRbac() throws Exception {
        UserResponse normalUser = createUser("wp07d.cat.user@cookly.vn", "Normal User");
        UserResponse adminA = createAdmin("wp07d.cat.admina@cookly.vn", "Admin A");
        UserResponse adminB = createAdmin("wp07d.cat.adminb@cookly.vn", "Admin B");

        String userToken = issueAccessToken(normalUser.id(), List.of("USER"));
        String adminAToken = issueAccessToken(adminA.id(), List.of("USER", "ADMIN"));
        String adminBToken = issueAccessToken(adminB.id(), List.of("USER", "ADMIN"));

        String catImg1 = "cookly/test/categories/2026/12/cat-1";
        String catImg2 = "cookly/test/categories/2026/12/cat-2";
        String ingImg1 = "cookly/test/ingredients/2026/12/ing-1";
        String ingImg2 = "cookly/test/ingredients/2026/12/ing-2";

        String catUrl1 = "https://res.cloudinary.com/demo/image/upload/v201/" + catImg1 + ".jpg";
        String catUrl2 = "https://res.cloudinary.com/demo/image/upload/v202/" + catImg2 + ".jpg";
        String ingUrl1 = "https://res.cloudinary.com/demo/image/upload/v203/" + ingImg1 + ".jpg";
        String ingUrl2 = "https://res.cloudinary.com/demo/image/upload/v204/" + ingImg2 + ".jpg";

        seedStagedAsset(catImg1, catUrl1, MediaAssetScope.CATEGORY_IMAGE, adminA.id());
        seedStagedAsset(catImg2, catUrl2, MediaAssetScope.CATEGORY_IMAGE, adminB.id());
        seedStagedAsset(ingImg1, ingUrl1, MediaAssetScope.INGREDIENT_IMAGE, adminA.id());
        seedStagedAsset(ingImg2, ingUrl2, MediaAssetScope.INGREDIENT_IMAGE, adminB.id());

        doAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"))
                .when(mediaStorageProvider).destroyImage(anyString());

        // 1. RBAC: Unauthenticated 401, Normal USER 403 on Category & Ingredient admin APIs
        mockMvc.perform(post("/api/v1/admin/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"NOAUTH\",\"name\":\"No Auth\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"FORBID_CAT\",\"name\":\"Forbid Cat\",\"imagePublicId\":\"" + catImg1 + "\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/admin/ingredients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"FORBID_ING\",\"name\":\"Forbid Ing\",\"defaultUnit\":\"g\",\"imagePublicId\":\"" + ingImg1 + "\"}"))
                .andExpect(status().isForbidden());

        // 2. Admin A creates Category claiming catImg1 with forged URL -> trusted URL stored + ATTACHED
        MvcResult catRes = mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "WP07D_NOODLE",
                                  "name": "Noodles",
                                  "imageUrl": "https://evil.example/forged-cat.jpg",
                                  "imagePublicId": "%s",
                                  "sortOrder": 1,
                                  "active": true
                                }
                                """.formatted(catImg1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.imageUrl").value(catUrl1))
                .andExpect(jsonPath("$.data.imagePublicId").value(catImg1))
                .andReturn();
        UUID categoryId = UUID.fromString(objectMapper.readTree(catRes.getResponse().getContentAsString())
                .path("data").path("id").asString());
        createdCategoryIds.add(categoryId);
        assertThat(findAssetStatus(catImg1)).isEqualTo(MediaAssetStatus.ATTACHED);

        // 3. Admin B keeps catImg1 without re-claiming (owned by adminA) and swaps in second step
        mockMvc.perform(put("/api/v1/admin/categories/{id}", categoryId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "WP07D_NOODLE",
                                  "name": "Noodles Updated",
                                  "imageUrl": "https://evil.example/ignored-on-keep.jpg",
                                  "imagePublicId": "%s",
                                  "sortOrder": 2,
                                  "active": true
                                }
                                """.formatted(catImg1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imageUrl").value(catUrl1));
        assertThat(findAssetStatus(catImg1)).isEqualTo(MediaAssetStatus.ATTACHED);
        verify(mediaStorageProvider, never()).destroyImage(anyString());

        // Admin B replaces catImg1 -> catImg2 => catImg1 destroyed via AFTER_COMMIT
        mockMvc.perform(put("/api/v1/admin/categories/{id}", categoryId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "WP07D_NOODLE",
                                  "name": "Noodles Updated",
                                  "imageUrl": "https://evil.example/forged-cat2.jpg",
                                  "imagePublicId": "%s",
                                  "sortOrder": 2,
                                  "active": true
                                }
                                """.formatted(catImg2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imageUrl").value(catUrl2));
        assertThat(findAssetStatus(catImg2)).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(findAssetStatus(catImg1)).isEqualTo(MediaAssetStatus.DELETED);
        verify(mediaStorageProvider, times(1)).destroyImage(catImg1);

        // 4. Create Ingredient with ingImg1, plus a second shared Ingredient also referencing catImg2
        MvcResult ingRes = mockMvc.perform(post("/api/v1/admin/ingredients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "WP07D_CHILI",
                                  "name": "Ớt hiểm",
                                  "ingredientGroup": "SPICE",
                                  "defaultUnit": "g",
                                  "allowedUnits": ["g", "kg"],
                                  "imageUrl": "https://evil.example/forged-ing.jpg",
                                  "imagePublicId": "%s",
                                  "active": true
                                }
                                """.formatted(ingImg1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.imageUrl").value(ingUrl1))
                .andReturn();
        UUID ingredientId = UUID.fromString(objectMapper.readTree(ingRes.getResponse().getContentAsString())
                .path("data").path("id").asString());
        createdIngredientIds.add(ingredientId);
        assertThat(findAssetStatus(ingImg1)).isEqualTo(MediaAssetStatus.ATTACHED);

        // Second category temporarily shares ingImg1 in DB (via SQL to simulate legacy shared reference)
        CategoryResponse sharingCategory = categoryService.create(
                new CreateCategoryRequest("WP07D_SHARER", "Sharer Cat", null, null, null, null, 3, true)
        );
        createdCategoryIds.add(sharingCategory.id());
        jdbcTemplate.update(
                "UPDATE categories SET image_public_id = ?, image_url = ? WHERE id = ?",
                ingImg1, ingUrl1, sharingCategory.id()
        );

        // Admin B updates Ingredient to ingImg2 while sharingCategory STILL references ingImg1 -> ingImg1 MUST NOT be released/deleted!
        mockMvc.perform(put("/api/v1/admin/ingredients/{id}", ingredientId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "WP07D_CHILI",
                                  "name": "Ớt hiểm",
                                  "ingredientGroup": "SPICE",
                                  "defaultUnit": "g",
                                  "allowedUnits": ["g"],
                                  "imageUrl": "https://evil.example/forged-ing2.jpg",
                                  "imagePublicId": "%s",
                                  "active": true
                                }
                                """.formatted(ingImg2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imageUrl").value(ingUrl2));
        assertThat(findAssetStatus(ingImg2)).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(findAssetStatus(ingImg1)).isEqualTo(MediaAssetStatus.ATTACHED);
        verify(mediaStorageProvider, never()).destroyImage(ingImg1);

        // Clear Category image (set null) -> catImg2 unreferenced -> destroyed via AFTER_COMMIT
        mockMvc.perform(put("/api/v1/admin/categories/{id}", categoryId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "WP07D_NOODLE",
                                  "name": "Noodles No Image",
                                  "imageUrl": null,
                                  "imagePublicId": null,
                                  "sortOrder": 2,
                                  "active": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imagePublicId").doesNotExist());
        assertThat(findAssetStatus(catImg2)).isEqualTo(MediaAssetStatus.DELETED);
        verify(mediaStorageProvider, times(1)).destroyImage(catImg2);

        // Soft-delete Ingredient keeps ingImg2 ATTACHED and does not destroy it
        mockMvc.perform(delete("/api/v1/admin/ingredients/{id}", ingredientId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken))
                .andExpect(status().isOk());
        assertThat(findAssetStatus(ingImg2)).isEqualTo(MediaAssetStatus.ATTACHED);
        verify(mediaStorageProvider, never()).destroyImage(ingImg2);

        // Soft-delete sharingCategory leaves ingImg1 intact
        mockMvc.perform(delete("/api/v1/admin/categories/{id}", sharingCategory.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken))
                .andExpect(status().isOk());
        assertThat(findAssetStatus(ingImg1)).isEqualTo(MediaAssetStatus.ATTACHED);
        verify(mediaStorageProvider, never()).destroyImage(ingImg1);
    }

    private MediaAssetStatus findAssetStatus(String publicId) {
        return mediaAssetRepository.findByPublicId(publicId).orElseThrow().getStatus();
    }

    private MediaAsset seedStagedAsset(String publicId, String secureUrl, MediaAssetScope scope, UUID ownerId) {
        MediaAsset asset = MediaAsset.createUploadPending(
                publicId, scope, ownerId, Instant.now().plusSeconds(120)
        );
        asset.markStaged(secureUrl, "jpg", 800, 600, 45000L, Instant.now().plusSeconds(3600));
        MediaAsset saved = mediaAssetRepository.saveAndFlush(asset);
        createdMediaIds.add(saved.getId());
        return saved;
    }

    private UserResponse createUser(String email, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, "StrongPass!2026", fullName));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String fullName) {
        UserResponse created = createUser(email, fullName);
        userService.assignRole(created.id(), RoleName.ADMIN);
        return created;
    }

    private String issueAccessToken(UUID userId, List<String> roles) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(jwtProperties.getIssuer())
                .audience().add(jwtProperties.getAudience()).and()
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .claim("auth_version", 0L)
                .claim("roles", roles)
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.getSecret())), Jwts.SIG.HS256)
                .compact();
    }

    private String recipeBody(UUID categoryId, String title, List<String> steps, List<String> images) {
        return """
                {
                  "title": "%s",
                  "summary": "Integration test summary",
                  "description": "Integration test description",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 10,
                  "cookTimeMinutes": 20,
                  "servings": 2,
                  "cookingSteps": [%s],
                  "images": [%s]
                }
                """.formatted(title, categoryId, String.join(",", steps), String.join(",", images));
    }

    private String recipeUpdateBody(
            UUID categoryId,
            String title,
            long version,
            List<String> steps,
            List<String> images
    ) {
        return """
                {
                  "title": "%s",
                  "summary": "Integration test summary",
                  "description": "Integration test description",
                  "categoryId": "%s",
                  "difficulty": "MEDIUM",
                  "prepTimeMinutes": 10,
                  "cookTimeMinutes": 20,
                  "servings": 2,
                  "version": %d,
                  "cookingSteps": [%s],
                  "images": [%s]
                }
                """.formatted(title, categoryId, version, String.join(",", steps), String.join(",", images));
    }

    private String stepJson(int stepNumber, String title, String instruction) {
        return """
                {
                  "stepNumber": %d,
                  "title": "%s",
                  "instruction": "%s",
                  "durationSeconds": 60
                }
                """.formatted(stepNumber, title, instruction);
    }

    private String imgJson(String type, Integer stepNumber, String publicId, String imageUrl, boolean primary, int sortOrder) {
        return """
                {
                  "imageType": "%s",
                  "stepNumber": %s,
                  "cloudinaryPublicId": "%s",
                  "imageUrl": "%s",
                  "altText": "alt",
                  "primary": %s,
                  "sortOrder": %d
                }
                """.formatted(type, stepNumber == null ? "null" : stepNumber.toString(), publicId, imageUrl, primary, sortOrder);
    }
}
