package com.cookly.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiProductionSpecIntegrationTest {

    private static final String TEST_JWT_SECRET = "Y29va2x5LXRlc3Qtb25seS1qd3Qtc2lnbmluZy1rZXktMjAyNi0zMmJ5dGVz";
    private static final String TEST_CSRF_SECRET = "Y29va2x5LXRlc3Qtb25seS1jc3JmLWhtYWMta2V5LTIwMjYtMzJieXRlcyE=";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldExposeBearerAuthSchemeWithoutGlobalSecurityOrSecretsOnLiveApiDocs() throws Exception {
        MvcResult apiDocsResult = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();

        String rawJson = apiDocsResult.getResponse().getContentAsString();
        assertThat(rawJson)
                .doesNotContain(TEST_JWT_SECRET)
                .doesNotContain(TEST_CSRF_SECRET)
                .doesNotContain("cookly-test-only")
                .doesNotContain("CooklyUserPrincipal");

        JsonNode root = objectMapper.readTree(rawJson);

        // Global Bearer requirement must NOT be applied blindly across all paths.
        JsonNode globalSecurity = root.get("security");
        assertThat(globalSecurity == null || globalSecurity.isNull() || globalSecurity.isEmpty()).isTrue();

        // Info accurately documents Bearer JWT, ROLE_ADMIN, and Web Cookie + CSRF boundary.
        String infoDescription = root.path("info").path("description").asString("");
        assertThat(infoDescription)
                .contains("bearerAuth")
                .contains("ROLE_ADMIN")
                .contains("X-CSRF-TOKEN");

        // Verify components.securitySchemes.bearerAuth exact attributes
        JsonNode bearerAuth = root.path("components").path("securitySchemes").path("bearerAuth");
        assertThat(bearerAuth.isMissingNode()).isFalse();
        assertThat(bearerAuth.path("type").asString()).isEqualTo("http");
        assertThat(bearerAuth.path("scheme").asString()).isEqualTo("bearer");
        assertThat(bearerAuth.path("bearerFormat").asString()).isEqualTo("JWT");

        // Live paths contain all endpoints implemented through WP04-D, WP05-B public discovery, and WP05-C admin CRUD
        JsonNode paths = root.path("paths");
        assertThat(paths.has("/api/v1/health")).isTrue();
        assertThat(paths.has("/api/v1/categories")).isTrue();
        assertThat(paths.has("/api/v1/categories/{slug}")).isTrue();
        assertThat(paths.has("/api/v1/ingredients")).isTrue();
        assertThat(paths.has("/api/v1/admin/categories")).isTrue();
        assertThat(paths.has("/api/v1/admin/categories/{id}")).isTrue();
        assertThat(paths.has("/api/v1/admin/categories/{id}/status")).isTrue();
        assertThat(paths.has("/api/v1/admin/ingredients")).isTrue();
        assertThat(paths.has("/api/v1/admin/ingredients/{id}")).isTrue();
        assertThat(paths.has("/api/v1/admin/ingredients/{id}/status")).isTrue();
        assertThat(paths.has("/api/v1/auth/csrf")).isTrue();
        assertThat(paths.has("/api/v1/auth/register")).isTrue();
        assertThat(paths.has("/api/v1/auth/login")).isTrue();
        assertThat(paths.has("/api/v1/auth/refresh")).isTrue();
        assertThat(paths.has("/api/v1/auth/logout")).isTrue();
        assertThat(paths.has("/api/v1/auth/logout-all")).isTrue();
        assertThat(paths.has("/api/v1/auth/me")).isTrue();
        assertThat(paths.has("/api/v1/auth/email/verify")).isTrue();
        assertThat(paths.has("/api/v1/auth/email/resend")).isTrue();
        assertThat(paths.has("/api/v1/auth/password/forgot")).isTrue();
        assertThat(paths.has("/api/v1/auth/password/reset")).isTrue();
        assertThat(paths.has("/api/v1/auth/password/change")).isTrue();
        assertThat(paths.has("/api/v1/auth/oauth/google")).isTrue();

        // Public endpoints & public cookie/body auth endpoints must NOT require bearerAuth
        JsonNode healthGet = paths.path("/api/v1/health").path("get");
        assertThat(healthGet.path("security").isMissingNode() || healthGet.path("security").isEmpty()).isTrue();

        for (String publicDiscoveryPath : java.util.List.of(
                "/api/v1/categories",
                "/api/v1/categories/{slug}",
                "/api/v1/ingredients"
        )) {
            JsonNode publicGet = paths.path(publicDiscoveryPath).path("get");
            assertThat(publicGet.path("security").isMissingNode() || publicGet.path("security").isEmpty()).isTrue();
            assertThat(publicGet.path("responses").has("400")).isTrue();
        }
        assertThat(paths.path("/api/v1/categories").path("get").path("parameters").toString())
                .contains("\"page\"")
                .contains("\"size\"")
                .contains("\"sort\"");
        assertThat(paths.path("/api/v1/categories/{slug}").path("get").path("responses").has("404")).isTrue();
        assertThat(paths.path("/api/v1/ingredients").path("get").path("parameters").toString())
                .contains("\"q\"")
                .contains("\"ingredientGroup\"")
                .contains("\"page\"")
                .contains("\"size\"")
                .contains("\"sort\"");

        JsonNode csrfGet = paths.path("/api/v1/auth/csrf").path("get");
        assertThat(csrfGet.path("security").isMissingNode() || csrfGet.path("security").isEmpty()).isTrue();
        assertThat(csrfGet.path("description").asString(""))
                .contains("Signed Double-Submit CSRF")
                .contains("Does NOT require Bearer JWT");

        for (String statelessPublicPost : java.util.List.of(
                "/api/v1/auth/email/verify",
                "/api/v1/auth/email/resend",
                "/api/v1/auth/password/forgot",
                "/api/v1/auth/password/reset"
        )) {
            JsonNode op = paths.path(statelessPublicPost).path("post");
            assertThat(op.path("security").isMissingNode() || op.path("security").isEmpty()).isTrue();
        }

        for (String publicAuthPost : java.util.List.of(
                "/api/v1/auth/register",
                "/api/v1/auth/login",
                "/api/v1/auth/refresh",
                "/api/v1/auth/oauth/google"
        )) {
            JsonNode op = paths.path(publicAuthPost).path("post");
            assertThat(op.path("security").isMissingNode() || op.path("security").isEmpty()).isTrue();
            assertThat(op.path("description").asString("")).contains("X-CSRF-TOKEN");
        }

        JsonNode googleOp = paths.path("/api/v1/auth/oauth/google").path("post");
        assertThat(googleOp.path("description").asString("")).contains("Google ID Token");
        assertThat(googleOp.path("responses").has("401")).isTrue();
        assertThat(googleOp.path("responses").has("403")).isTrue();
        assertThat(googleOp.path("responses").has("409")).isTrue();
        assertThat(googleOp.path("responses").has("503")).isTrue();

        // Protected Bearer endpoints (/me, /logout, /logout-all, /password/change) MUST require bearerAuth
        assertThat(paths.path("/api/v1/auth/me").path("get").path("security").toString()).contains("bearerAuth");
        assertThat(paths.path("/api/v1/auth/logout").path("post").path("security").toString()).contains("bearerAuth");
        assertThat(paths.path("/api/v1/auth/logout-all").path("post").path("security").toString()).contains("bearerAuth");
        assertThat(paths.path("/api/v1/auth/password/change").path("post").path("security").toString()).contains("bearerAuth");

        // All WP05-C Admin Category & Ingredient operations MUST require bearerAuth + ROLE_ADMIN + 401/403 ErrorResponse
        for (String adminCollectionPath : java.util.List.of("/api/v1/admin/categories", "/api/v1/admin/ingredients")) {
            JsonNode getOp = paths.path(adminCollectionPath).path("get");
            assertThat(getOp.path("security").toString()).contains("bearerAuth");
            assertThat(getOp.path("description").asString("")).contains("ROLE_ADMIN");
            assertThat(getOp.path("responses").has("401")).isTrue();
            assertThat(getOp.path("responses").has("403")).isTrue();

            JsonNode postOp = paths.path(adminCollectionPath).path("post");
            assertThat(postOp.path("security").toString()).contains("bearerAuth");
            assertThat(postOp.path("description").asString("")).contains("ROLE_ADMIN");
            assertThat(postOp.path("responses").has("401")).isTrue();
            assertThat(postOp.path("responses").has("403")).isTrue();
            assertThat(postOp.path("responses").has("409")).isTrue();
        }
        for (String adminItemPath : java.util.List.of("/api/v1/admin/categories/{id}", "/api/v1/admin/ingredients/{id}")) {
            for (String method : java.util.List.of("get", "put", "delete")) {
                JsonNode op = paths.path(adminItemPath).path(method);
                assertThat(op.path("security").toString()).contains("bearerAuth");
                assertThat(op.path("responses").has("401")).isTrue();
                assertThat(op.path("responses").has("403")).isTrue();
                assertThat(op.path("responses").has("404")).isTrue();
            }
        }
        for (String statusPath : java.util.List.of(
                "/api/v1/admin/categories/{id}/status",
                "/api/v1/admin/ingredients/{id}/status"
        )) {
            JsonNode patchOp = paths.path(statusPath).path("patch");
            assertThat(patchOp.path("security").toString()).contains("bearerAuth");
            assertThat(patchOp.path("responses").has("401")).isTrue();
            assertThat(patchOp.path("responses").has("403")).isTrue();
            assertThat(patchOp.path("responses").has("404")).isTrue();
        }

        // Public Recipe discovery + Cooking Mode + Smart Ingredient Search MUST NOT require bearerAuth
        for (String publicRecipeGetPath : java.util.List.of(
                "/api/v1/recipes",
                "/api/v1/recipes/{slugOrId}",
                "/api/v1/recipes/{id}/cooking-mode"
        )) {
            JsonNode getOp = paths.path(publicRecipeGetPath).path("get");
            assertThat(getOp.isMissingNode()).isFalse();
            assertThat(getOp.path("security").isMissingNode() || getOp.path("security").isEmpty()).isTrue();
        }
        JsonNode smartSearchPost = paths.path("/api/v1/recipes/search/smart-ingredients").path("post");
        assertThat(smartSearchPost.isMissingNode()).isFalse();
        assertThat(smartSearchPost.path("security").isMissingNode() || smartSearchPost.path("security").isEmpty()).isTrue();
        assertThat(smartSearchPost.path("responses").has("429")).isTrue();
        assertThat(smartSearchPost.path("responses").path("429").path("description").asString("")).contains("Retry-After");

        JsonNode publicListGet = paths.path("/api/v1/recipes").path("get");
        assertThat(publicListGet.path("parameters").toString())
                .contains("maxCalories")
                .contains("minProteinG")
                .contains("maxCarbsG")
                .contains("maxFatG")
                .contains("hasNutrition");
        assertThat(root.path("components").path("schemas").path("IngredientResponse").path("properties").has("aliases")).isTrue();
        assertThat(root.path("components").path("schemas").path("SmartIngredientSearchResult").path("properties").has("resolvedByAliases")).isTrue();
        assertThat(root.path("components").path("schemas").path("SmartIngredientSearchResult").path("properties").has("unrecognizedInputs")).isTrue();

        // Authenticated USER Recipe write endpoints MUST require bearerAuth and document 401/403/429
        JsonNode createUserRecipeOp = paths.path("/api/v1/recipes").path("post");
        assertThat(createUserRecipeOp.path("security").toString()).contains("bearerAuth");
        assertThat(createUserRecipeOp.path("responses").has("401")).isTrue();
        assertThat(createUserRecipeOp.path("responses").has("409")).isTrue();
        assertThat(createUserRecipeOp.path("responses").has("429")).isTrue();

        JsonNode updateUserRecipeOp = paths.path("/api/v1/recipes/{id}").path("put");
        assertThat(updateUserRecipeOp.path("security").toString()).contains("bearerAuth");
        assertThat(updateUserRecipeOp.path("responses").has("401")).isTrue();
        assertThat(updateUserRecipeOp.path("responses").has("403")).isTrue();
        assertThat(updateUserRecipeOp.path("responses").has("422")).isTrue();
        assertThat(updateUserRecipeOp.path("responses").has("429")).isTrue();

        JsonNode submitReviewOp = paths.path("/api/v1/recipes/{id}/submit-review").path("post");
        assertThat(submitReviewOp.path("security").toString()).contains("bearerAuth");
        assertThat(submitReviewOp.path("responses").has("401")).isTrue();
        assertThat(submitReviewOp.path("responses").has("403")).isTrue();
        assertThat(submitReviewOp.path("responses").has("422")).isTrue();
        assertThat(submitReviewOp.path("responses").has("429")).isTrue();

        JsonNode deleteUserRecipeOp = paths.path("/api/v1/recipes/{id}").path("delete");
        assertThat(deleteUserRecipeOp.path("security").toString()).contains("bearerAuth");
        assertThat(deleteUserRecipeOp.path("responses").has("401")).isTrue();
        assertThat(deleteUserRecipeOp.path("responses").has("403")).isTrue();
        assertThat(deleteUserRecipeOp.path("responses").has("404")).isTrue();
        assertThat(deleteUserRecipeOp.path("responses").has("429")).isTrue();

        // Admin Recipe CRUD, moderation, archive/restore, user management & dashboard MUST require bearerAuth + ROLE_ADMIN
        assertThat(paths.has("/api/v1/admin/recipes/{id}/archive")).isTrue();
        assertThat(paths.has("/api/v1/admin/recipes/{id}/unarchive")).isTrue();
        assertThat(paths.has("/api/v1/admin/recipes/{id}/restore")).isTrue();
        assertThat(paths.has("/api/v1/admin/recipes/{id}/moderation-logs")).isTrue();
        assertThat(paths.has("/api/v1/admin/users")).isTrue();
        assertThat(paths.has("/api/v1/admin/users/{id}/status")).isTrue();
        assertThat(paths.has("/api/v1/admin/users/{id}/roles")).isTrue();
        assertThat(paths.has("/api/v1/admin/dashboard/summary")).isTrue();
        assertThat(paths.path("/api/v1/admin/recipes").path("get").path("security").toString()).contains("bearerAuth");
        assertThat(paths.path("/api/v1/admin/recipes").path("get").path("description").asString("")).contains("ROLE_ADMIN");
        assertThat(paths.path("/api/v1/admin/recipes").path("post").path("security").toString()).contains("bearerAuth");
        assertThat(paths.path("/api/v1/admin/recipes").path("post").path("responses").has("409")).isTrue();
        assertThat(paths.path("/api/v1/admin/recipes/{id}").path("put").path("responses").has("409")).isTrue();
        assertThat(paths.path("/api/v1/admin/users").path("get").path("security").toString()).contains("bearerAuth");
        assertThat(paths.path("/api/v1/admin/users/{id}/status").path("patch").path("responses").has("409")).isTrue();
        assertThat(paths.path("/api/v1/admin/users/{id}/roles").path("put").path("responses").has("409")).isTrue();
        assertThat(root.path("components").path("schemas").path("UpdateAdminUserStatusRequest").toString())
                .contains("expectedAdminVersion");
        assertThat(root.path("components").path("schemas").path("UpdateAdminUserRolesRequest").toString())
                .contains("expectedAdminVersion");
        assertThat(root.path("components").path("schemas").path("UserResponse").toString())
                .contains("adminVersion");
        assertThat(paths.path("/api/v1/admin/dashboard/summary").path("get").path("security").toString()).contains("bearerAuth");
        for (String method : java.util.List.of("get", "put", "delete")) {
            JsonNode op = paths.path("/api/v1/admin/recipes/{id}").path(method);
            assertThat(op.path("security").toString()).contains("bearerAuth");
            assertThat(op.path("responses").has("401")).isTrue();
            assertThat(op.path("responses").has("403")).isTrue();
            assertThat(op.path("responses").has("404")).isTrue();
        }
        for (String modPath : java.util.List.of(
                "/api/v1/admin/recipes/{id}/publish",
                "/api/v1/admin/recipes/{id}/reject",
                "/api/v1/admin/recipes/{id}/archive",
                "/api/v1/admin/recipes/{id}/unarchive",
                "/api/v1/admin/recipes/{id}/restore"
        )) {
            JsonNode patchOp = paths.path(modPath).path("patch");
            assertThat(patchOp.path("security").toString()).contains("bearerAuth");
            assertThat(patchOp.path("description").asString("")).contains("ROLE_ADMIN");
            assertThat(patchOp.path("responses").has("401")).isTrue();
            assertThat(patchOp.path("responses").has("403")).isTrue();
            assertThat(patchOp.path("responses").has("404")).isTrue();
            assertThat(patchOp.path("responses").has("422")).isTrue();
        }
        for (String conditionalModPath : java.util.List.of(
                "/api/v1/admin/recipes/{id}/publish",
                "/api/v1/admin/recipes/{id}/reject"
        )) {
            JsonNode patchOp = paths.path(conditionalModPath).path("patch");
            assertThat(patchOp.path("responses").has("400")).isTrue();
            assertThat(patchOp.path("responses").has("412")).isTrue();
            assertThat(patchOp.path("responses").has("428")).isTrue();
            assertThat(patchOp.path("parameters").toString()).contains("If-Match");
        }
        assertThat(paths.path("/api/v1/admin/recipes/{id}").path("get")
                .path("responses").path("200").path("headers").has("ETag")).isTrue();

        // All 11 rate-limited auth endpoints MUST document 429 ErrorResponse with Retry-After semantics
        for (String rateLimitedAuthPath : java.util.List.of(
                "/api/v1/auth/register",
                "/api/v1/auth/login",
                "/api/v1/auth/refresh",
                "/api/v1/auth/email/verify",
                "/api/v1/auth/email/resend",
                "/api/v1/auth/password/forgot",
                "/api/v1/auth/password/reset",
                "/api/v1/auth/password/change",
                "/api/v1/auth/oauth/google",
                "/api/v1/auth/logout",
                "/api/v1/auth/logout-all"
        )) {
            JsonNode op = paths.path(rateLimitedAuthPath).path("post");
            JsonNode tooMany = op.path("responses").path("429");
            assertThat(tooMany.isMissingNode()).isFalse();
            assertThat(tooMany.path("description").asString("")).contains("Retry-After");
            assertThat(tooMany.path("content").path("application/json").path("schema").path("$ref").asString())
                    .isEqualTo("#/components/schemas/ErrorResponse");
        }
        assertThat(healthGet.path("responses").has("429")).isFalse();
        assertThat(csrfGet.path("responses").has("429")).isFalse();
        assertThat(paths.path("/api/v1/auth/me").path("get").path("responses").has("429")).isFalse();

        // Media endpoints (WP07-C) MUST require bearerAuth, document multipart/413/429/503, and never expose secrets
        JsonNode mediaUploadPost = paths.path("/api/v1/media/images").path("post");
        assertThat(mediaUploadPost.isMissingNode()).isFalse();
        assertThat(mediaUploadPost.path("security").toString()).contains("bearerAuth");
        assertThat(mediaUploadPost.path("requestBody").path("content").has("multipart/form-data")).isTrue();
        assertThat(mediaUploadPost.path("responses").has("201")).isTrue();
        assertThat(mediaUploadPost.path("responses").has("400")).isTrue();
        assertThat(mediaUploadPost.path("responses").has("401")).isTrue();
        assertThat(mediaUploadPost.path("responses").has("403")).isTrue();
        assertThat(mediaUploadPost.path("responses").has("413")).isTrue();
        assertThat(mediaUploadPost.path("responses").has("429")).isTrue();
        assertThat(mediaUploadPost.path("responses").path("429").path("description").asString("")).contains("Retry-After");
        assertThat(mediaUploadPost.path("responses").has("503")).isTrue();

        JsonNode mediaDeleteOp = paths.path("/api/v1/media/images/staged/{assetId}").path("delete");
        assertThat(mediaDeleteOp.isMissingNode()).isFalse();
        assertThat(mediaDeleteOp.path("security").toString()).contains("bearerAuth");
        assertThat(mediaDeleteOp.path("responses").has("401")).isTrue();
        assertThat(mediaDeleteOp.path("responses").has("403")).isTrue();
        assertThat(mediaDeleteOp.path("responses").has("404")).isTrue();
        assertThat(mediaDeleteOp.path("responses").has("409")).isTrue();
        assertThat(mediaDeleteOp.path("responses").has("503")).isTrue();

        // Admin Recipe Import endpoints (WP04-C) MUST require bearerAuth + ROLE_ADMIN + 401/403 + 429 on preview/confirm
        JsonNode templateGet = paths.path("/api/v1/admin/imports/template").path("get");
        assertThat(templateGet.isMissingNode()).isFalse();
        assertThat(templateGet.path("security").toString()).contains("bearerAuth");
        assertThat(templateGet.path("description").asString("")).contains("ROLE_ADMIN");
        assertThat(templateGet.path("responses").has("401")).isTrue();
        assertThat(templateGet.path("responses").has("403")).isTrue();

        for (String rateLimitedImportPath : java.util.List.of(
                "/api/v1/admin/imports/preview",
                "/api/v1/admin/imports/{batchId}/confirm"
        )) {
            JsonNode postOp = paths.path(rateLimitedImportPath).path("post");
            assertThat(postOp.isMissingNode()).isFalse();
            assertThat(postOp.path("security").toString()).contains("bearerAuth");
            assertThat(postOp.path("description").asString("")).contains("ROLE_ADMIN");
            assertThat(postOp.path("responses").has("401")).isTrue();
            assertThat(postOp.path("responses").has("403")).isTrue();
            assertThat(postOp.path("responses").has("429")).isTrue();
            assertThat(postOp.path("responses").path("429").path("description").asString("")).contains("Retry-After");
        }

        JsonNode importListGet = paths.path("/api/v1/admin/imports").path("get");
        assertThat(importListGet.isMissingNode()).isFalse();
        assertThat(importListGet.path("security").toString()).contains("bearerAuth");
        assertThat(importListGet.path("responses").has("401")).isTrue();
        assertThat(importListGet.path("responses").has("403")).isTrue();

        for (String method : java.util.List.of("get", "delete")) {
            JsonNode itemOp = paths.path("/api/v1/admin/imports/{batchId}").path(method);
            assertThat(itemOp.isMissingNode()).isFalse();
            assertThat(itemOp.path("security").toString()).contains("bearerAuth");
            assertThat(itemOp.path("responses").has("401")).isTrue();
            assertThat(itemOp.path("responses").has("403")).isTrue();
            assertThat(itemOp.path("responses").has("404")).isTrue();
        }

        // Recipe Reviews & 2-Level Comments (WP05-5.1A): public GETs without bearerAuth; Bearer + 429 on mutations
        for (String publicInteractionGetPath : java.util.List.of(
                "/api/v1/recipes/{recipeId}/reviews",
                "/api/v1/recipes/{recipeId}/comments"
        )) {
            JsonNode getOp = paths.path(publicInteractionGetPath).path("get");
            assertThat(getOp.isMissingNode()).isFalse();
            assertThat(getOp.path("security").isMissingNode() || getOp.path("security").isEmpty()).isTrue();
            assertThat(getOp.path("responses").has("400")).isTrue();
            assertThat(getOp.path("responses").has("404")).isTrue();
        }

        for (java.util.List<String> protectedInteractionMutation : java.util.List.of(
                java.util.List.of("/api/v1/recipes/{recipeId}/reviews", "post"),
                java.util.List.of("/api/v1/recipes/{recipeId}/reviews/me", "put"),
                java.util.List.of("/api/v1/recipes/{recipeId}/reviews/me", "delete"),
                java.util.List.of("/api/v1/recipes/{recipeId}/comments", "post"),
                java.util.List.of("/api/v1/comments/{commentId}", "put"),
                java.util.List.of("/api/v1/comments/{commentId}", "delete")
        )) {
            JsonNode mutOp = paths.path(protectedInteractionMutation.get(0)).path(protectedInteractionMutation.get(1));
            assertThat(mutOp.isMissingNode()).isFalse();
            assertThat(mutOp.path("security").toString()).contains("bearerAuth");
            assertThat(mutOp.path("responses").has("401")).isTrue();
            assertThat(mutOp.path("responses").has("403")).isTrue();
            assertThat(mutOp.path("responses").has("429")).isTrue();
            assertThat(mutOp.path("responses").path("429").path("description").asString("")).contains("Retry-After");
        }

        // Community Showcase, Content Reports & Admin Moderation (WP05-5.1B)
        for (String publicCommunityGetPath : java.util.List.of(
                "/api/v1/community/posts",
                "/api/v1/community/posts/{postId}",
                "/api/v1/community/posts/{postId}/comments"
        )) {
            JsonNode getOp = paths.path(publicCommunityGetPath).path("get");
            assertThat(getOp.isMissingNode()).isFalse();
            assertThat(getOp.path("security").isMissingNode() || getOp.path("security").isEmpty()).isTrue();
        }

        for (java.util.List<String> rateLimitedCommunityOrReportOp : java.util.List.of(
                java.util.List.of("/api/v1/community/posts", "post"),
                java.util.List.of("/api/v1/community/posts/{postId}", "put"),
                java.util.List.of("/api/v1/community/posts/{postId}", "delete"),
                java.util.List.of("/api/v1/community/posts/{postId}/comments", "post"),
                java.util.List.of("/api/v1/community/comments/{commentId}", "put"),
                java.util.List.of("/api/v1/community/comments/{commentId}", "delete"),
                java.util.List.of("/api/v1/reports", "post")
        )) {
            JsonNode op = paths.path(rateLimitedCommunityOrReportOp.get(0)).path(rateLimitedCommunityOrReportOp.get(1));
            assertThat(op.isMissingNode()).isFalse();
            assertThat(op.path("security").toString()).contains("bearerAuth");
            assertThat(op.path("responses").has("401")).isTrue();
            assertThat(op.path("responses").has("403")).isTrue();
            assertThat(op.path("responses").has("429")).isTrue();
        }

        for (java.util.List<String> adminModerationOp : java.util.List.of(
                java.util.List.of("/api/v1/admin/moderation/reports", "get"),
                java.util.List.of("/api/v1/admin/moderation/reports/{id}", "get"),
                java.util.List.of("/api/v1/admin/moderation/reports/{id}", "patch"),
                java.util.List.of("/api/v1/admin/moderation/reviews/{id}", "get"),
                java.util.List.of("/api/v1/admin/moderation/reviews/{id}/restore", "patch"),
                java.util.List.of("/api/v1/admin/moderation/reviews/{id}/moderation-logs", "get")
        )) {
            JsonNode op = paths.path(adminModerationOp.get(0)).path(adminModerationOp.get(1));
            assertThat(op.isMissingNode()).isFalse();
            assertThat(op.path("security").toString()).contains("bearerAuth");
            assertThat(op.path("description").asString("")).contains("ROLE_ADMIN");
            assertThat(op.path("responses").has("401")).isTrue();
            assertThat(op.path("responses").has("403")).isTrue();
        }

        // ISO Weekly Meal Planner & Shopping Lists (WP05-5.3A)
        for (java.util.List<String> plannerProtectedOp : java.util.List.of(
                java.util.List.of("/api/v1/meal-plans", "get"),
                java.util.List.of("/api/v1/meal-plans", "post"),
                java.util.List.of("/api/v1/meal-plans/current", "get"),
                java.util.List.of("/api/v1/meal-plans/{planId}/entries", "get"),
                java.util.List.of("/api/v1/meal-plans/{planId}/entries/{entryId}", "patch"),
                java.util.List.of("/api/v1/meal-plans/{planId}/entries/{entryId}", "delete"),
                java.util.List.of("/api/v1/shopping-lists", "get"),
                java.util.List.of("/api/v1/shopping-lists/{listId}", "get"),
                java.util.List.of("/api/v1/shopping-lists/{listId}", "delete"),
                java.util.List.of("/api/v1/shopping-lists/{listId}/items", "post"),
                java.util.List.of("/api/v1/shopping-lists/{listId}/items/{itemId}", "patch"),
                java.util.List.of("/api/v1/shopping-lists/{listId}/items/{itemId}", "delete")
        )) {
            JsonNode op = paths.path(plannerProtectedOp.get(0)).path(plannerProtectedOp.get(1));
            assertThat(op.isMissingNode()).isFalse();
            assertThat(op.path("security").toString()).contains("bearerAuth");
            assertThat(op.path("responses").has("401")).isTrue();
            assertThat(op.path("responses").has("403")).isTrue();
        }

        for (java.util.List<String> rateLimitedPlannerOp : java.util.List.of(
                java.util.List.of("/api/v1/meal-plans/{planId}/slots", "put"),
                java.util.List.of("/api/v1/shopping-lists", "post"),
                java.util.List.of("/api/v1/shopping-lists/generate-from-meal-plan", "post"),
                java.util.List.of("/api/v1/shopping-lists/{listId}/regenerate", "post")
        )) {
            JsonNode op = paths.path(rateLimitedPlannerOp.get(0)).path(rateLimitedPlannerOp.get(1));
            assertThat(op.isMissingNode()).isFalse();
            assertThat(op.path("security").toString()).contains("bearerAuth");
            assertThat(op.path("responses").has("401")).isTrue();
            assertThat(op.path("responses").has("403")).isTrue();
            assertThat(op.path("responses").has("429")).isTrue();
            assertThat(op.path("responses").path("429").path("description").asString("")).contains("Retry-After");
        }

        // In-App Notifications (WP05-5.4A): all endpoints require bearerAuth and document 401/403 (plus 400/404 where applicable)
        for (java.util.List<String> notificationOpSpec : java.util.List.of(
                java.util.List.of("/api/v1/notifications/unread-count", "get"),
                java.util.List.of("/api/v1/notifications", "get"),
                java.util.List.of("/api/v1/notifications/{id}/read", "patch"),
                java.util.List.of("/api/v1/notifications/read-all", "patch")
        )) {
            JsonNode op = paths.path(notificationOpSpec.get(0)).path(notificationOpSpec.get(1));
            assertThat(op.isMissingNode()).isFalse();
            assertThat(op.path("security").toString()).contains("bearerAuth");
            assertThat(op.path("responses").has("200")).isTrue();
            assertThat(op.path("responses").has("401")).isTrue();
            assertThat(op.path("responses").has("403")).isTrue();
        }
        assertThat(paths.path("/api/v1/notifications").path("get").path("responses").has("400")).isTrue();
        JsonNode markReadPatch = paths.path("/api/v1/notifications/{id}/read").path("patch");
        assertThat(markReadPatch.path("responses").has("400")).isTrue();
        assertThat(markReadPatch.path("responses").has("404")).isTrue();
    }

    @Test
    void shouldServeSwaggerUiAndConfigureAuthorizeFromBearerAuthSpec() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string(HttpHeaders.LOCATION, endsWith("/swagger-ui/index.html")));

        MvcResult uiIndex = mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andReturn();
        String uiHtml = uiIndex.getResponse().getContentAsString();
        assertThat(uiHtml)
                .contains("swagger-ui")
                .contains("swagger-ui-bundle.js")
                .contains("swagger-initializer.js");

        MvcResult initializer = mockMvc.perform(get("/swagger-ui/swagger-initializer.js"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(initializer.getResponse().getContentAsString())
                .contains("/v3/api-docs/swagger-config");

        MvcResult swaggerConfig = mockMvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode configJson = objectMapper.readTree(swaggerConfig.getResponse().getContentAsString());
        assertThat(configJson.path("url").asString()).isEqualTo("/v3/api-docs");

        MvcResult bundleResult = mockMvc.perform(get("/swagger-ui/swagger-ui-bundle.js"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(bundleResult.getResponse().getContentAsString())
                .containsIgnoringCase("Authorize");
    }
}
