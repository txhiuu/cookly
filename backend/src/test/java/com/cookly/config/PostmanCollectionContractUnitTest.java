package com.cookly.config;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PostmanCollectionContractUnitTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldProvideValidPostmanCollectionAndNonSecretDevEnvironmentCoveringAllAuthAndRbacFlows() throws Exception {
        Path postmanDir = resolvePostmanDir();
        Path collectionPath = postmanDir.resolve("Cookly_Auth_API.postman_collection.json");
        Path envPath = postmanDir.resolve("Cookly_Local_Dev.postman_environment.json");
        Path readmePath = postmanDir.resolve("README.md");

        assertThat(collectionPath).exists();
        assertThat(envPath).exists();
        assertThat(readmePath).exists();

        JsonNode collection = objectMapper.readTree(Files.readString(collectionPath));
        assertThat(collection.path("info").path("schema").asString())
                .isEqualTo("https://schema.getpostman.com/json/collection/v2.1.0/collection.json");

        JsonNode folders = collection.path("item");
        List<String> folderNames = new ArrayList<>();
        Set<String> coveredOperations = new HashSet<>();
        int requestCount = 0;

        for (JsonNode folder : folders) {
            folderNames.add(folder.path("name").asString());
            JsonNode requests = folder.path("item");
            assertThat(requests.isArray()).isTrue();
            assertThat(requests.size()).isGreaterThan(0);

            for (JsonNode item : requests) {
                requestCount++;
                String reqName = item.path("name").asString();
                JsonNode req = item.path("request");
                String method = req.path("method").asString();
                String rawUrl = req.path("url").path("raw").asString();

                assertThat(reqName).isNotBlank();
                assertThat(method).isIn("GET", "POST", "PUT", "PATCH", "DELETE");
                assertThat(rawUrl).startsWith("{{baseUrl}}/");
                assertThat(req.path("description").asString()).isNotBlank();

                String normalizedPath = rawUrl.replace("{{baseUrl}}", "");
                coveredOperations.add(method + " " + normalizedPath);

                boolean hasTestScript = false;
                for (JsonNode event : item.path("event")) {
                    if ("test".equals(event.path("listen").asString())) {
                        hasTestScript = true;
                        JsonNode execLines = event.path("script").path("exec");
                        assertThat(execLines.size()).isGreaterThan(0);
                        String joinedScript = execLines.toString();
                        assertThat(joinedScript)
                                .as("Postman request '%s' must assert json.errorCode rather than json.code", reqName)
                                .doesNotContain("json.code");
                    }
                }
                assertThat(hasTestScript)
                        .as("Postman request '%s' must contain automated test script assertions", reqName)
                        .isTrue();
            }
        }

        assertThat(folderNames).containsExactly(
                "01 – Health & CSRF",
                "02 – Registration & Email Verification",
                "03 – Login & Current User",
                "04 – Refresh Token & Logout",
                "05 – Password Management",
                "06 – Google OAuth",
                "07 – Rate Limiting & Security",
                "08 – Admin Access & RBAC",
                "09 – Catalog: Categories & Ingredients",
                "10 – Recipes: User Authoring & Moderation",
                "11 – Recipes: Public Discovery & Smart Search",
                "12 – Recipes & Catalog: RBAC, Admin CRUD & Cleanup",
                "13 – Media Upload & Staged Cleanup",
                "14 – Admin Governance, Moderation Lifecycle & Users",
                "15 – Admin Bulk ZIP/Excel Recipe Import",
                "16 – Meal Planner & Shopping Lists",
                "17 – Notifications",
                "18 – Profile & Favorites",
                "19 – Reviews, Comments & Community Showcase",
                "20 – Content Reports & Admin Moderation (ETag + Review Restore)"
        );
        assertThat(requestCount).isGreaterThanOrEqualTo(146);

        assertThat(coveredOperations).contains(
                "GET /api/v1/health",
                "GET /actuator/health",
                "GET /api/v1/auth/csrf",
                "POST /api/v1/auth/register",
                "POST /api/v1/auth/email/verify",
                "POST /api/v1/auth/email/resend",
                "POST /api/v1/auth/login",
                "GET /api/v1/auth/me",
                "POST /api/v1/auth/refresh",
                "POST /api/v1/auth/logout",
                "POST /api/v1/auth/logout-all",
                "POST /api/v1/auth/password/forgot",
                "POST /api/v1/auth/password/reset",
                "POST /api/v1/auth/password/change",
                "POST /api/v1/auth/oauth/google",
                "GET /actuator/info",
                "GET /api/v1/admin/users"
        );

        // Verify Environment JSON has zero hardcoded secrets or passwords
        Path updatedCollectionPath = envPath.getParent().resolve("Cookly_Auth_API.postman_collection.json");
        JsonNode updatedCollection = objectMapper.readTree(Files.readString(updatedCollectionPath));
        Set<String> allEndpoints = new java.util.HashSet<>();
        for (JsonNode folder : updatedCollection.path("item")) {
            for (JsonNode reqItem : folder.path("item")) {
                String method = reqItem.path("request").path("method").asString();
                String rawUrl = reqItem.path("request").path("url").path("raw").asString();
                String normalizedPath = rawUrl.replace("{{baseUrl}}", "");
                int queryIdx = normalizedPath.indexOf('?');
                if (queryIdx >= 0) {
                    normalizedPath = normalizedPath.substring(0, queryIdx);
                }
                allEndpoints.add(method + " " + normalizedPath);
            }
        }
        assertThat(allEndpoints).contains(
                "GET /api/v1/categories",
                "GET /api/v1/categories/mon-nuoc-postman",
                "GET /api/v1/admin/categories",
                "GET /api/v1/admin/categories/{{categoryId}}",
                "POST /api/v1/admin/categories",
                "PUT /api/v1/admin/categories/{{categoryId}}",
                "PATCH /api/v1/admin/categories/{{categoryId}}/status",
                "DELETE /api/v1/admin/categories/{{categoryId}}",
                "GET /api/v1/ingredients",
                "GET /api/v1/admin/ingredients",
                "GET /api/v1/admin/ingredients/{{ingredientId}}",
                "POST /api/v1/admin/ingredients",
                "PUT /api/v1/admin/ingredients/{{ingredientId}}",
                "PATCH /api/v1/admin/ingredients/{{ingredientId}}/status",
                "DELETE /api/v1/admin/ingredients/{{ingredientId}}",
                "GET /api/v1/recipes",
                "GET /api/v1/recipes/{{recipeSlug}}",
                "GET /api/v1/recipes/{{recipeId}}/cooking-mode",
                "POST /api/v1/recipes/search/smart-ingredients",
                "GET /api/v1/recipes/{{recipeId}}",
                "POST /api/v1/recipes",
                "PUT /api/v1/recipes/{{recipeId}}",
                "POST /api/v1/recipes/{{recipeId}}/submit-review",
                "DELETE /api/v1/recipes/{{recipeId}}",
                "GET /api/v1/admin/recipes",
                "GET /api/v1/admin/recipes/{{recipeId}}",
                "POST /api/v1/admin/recipes",
                "PUT /api/v1/admin/recipes/{{recipeId}}",
                "PATCH /api/v1/admin/recipes/{{recipeId}}/publish",
                "PATCH /api/v1/admin/recipes/{{recipeId}}/reject",
                "DELETE /api/v1/admin/recipes/{{recipeId}}",
                "POST /api/v1/media/images",
                "DELETE /api/v1/media/images/staged/{{mediaAssetId}}",
                "DELETE /api/v1/media/images/staged/{{adminMediaAssetId}}",
                "GET /api/v1/admin/dashboard/summary",
                "PATCH /api/v1/admin/recipes/{{recipeId}}/archive",
                "PATCH /api/v1/admin/recipes/{{recipeId}}/unarchive",
                "PATCH /api/v1/admin/recipes/{{recipeId}}/restore",
                "GET /api/v1/admin/recipes/{{recipeId}}/moderation-logs",
                "GET /api/v1/admin/users/{{targetUserId}}",
                "PATCH /api/v1/admin/users/{{targetUserId}}/status",
                "PUT /api/v1/admin/users/{{targetUserId}}/roles",
                "GET /api/v1/admin/imports/template",
                "POST /api/v1/admin/imports/preview",
                "GET /api/v1/admin/imports",
                "GET /api/v1/admin/imports/{{batchId}}",
                "POST /api/v1/admin/imports/{{batchId}}/confirm",
                "DELETE /api/v1/admin/imports/{{batchId}}",
                "GET /api/v1/meal-plans",
                "GET /api/v1/meal-plans/current",
                "POST /api/v1/meal-plans",
                "GET /api/v1/meal-plans/{{mealPlanId}}/entries",
                "PUT /api/v1/meal-plans/{{mealPlanId}}/slots",
                "PATCH /api/v1/meal-plans/{{mealPlanId}}/entries/{{mealPlanEntryId}}",
                "DELETE /api/v1/meal-plans/{{mealPlanId}}/entries/{{mealPlanEntryId}}",
                "POST /api/v1/shopping-lists",
                "POST /api/v1/shopping-lists/generate-from-meal-plan",
                "GET /api/v1/shopping-lists",
                "GET /api/v1/shopping-lists/{{shoppingListId}}",
                "POST /api/v1/shopping-lists/{{shoppingListId}}/items",
                "PATCH /api/v1/shopping-lists/{{shoppingListId}}/items/{{shoppingListItemId}}",
                "POST /api/v1/shopping-lists/{{shoppingListId}}/regenerate",
                "DELETE /api/v1/shopping-lists/{{shoppingListId}}/items/{{shoppingListItemId}}",
                "DELETE /api/v1/shopping-lists/{{shoppingListId}}",
                "GET /api/v1/notifications/unread-count",
                "GET /api/v1/notifications",
                "PATCH /api/v1/notifications/{{notificationId}}/read",
                "PATCH /api/v1/notifications/read-all",
                "GET /api/v1/profile",
                "PUT /api/v1/profile",
                "POST /api/v1/favorites/{{recipeId}}",
                "GET /api/v1/favorites",
                "DELETE /api/v1/favorites/{{recipeId}}",
                "GET /api/v1/recipes/{{recipeId}}/reviews",
                "POST /api/v1/recipes/{{recipeId}}/reviews",
                "PUT /api/v1/recipes/{{recipeId}}/reviews/me",
                "DELETE /api/v1/recipes/{{recipeId}}/reviews/me",
                "POST /api/v1/recipes/{{recipeId}}/comments",
                "GET /api/v1/recipes/{{recipeId}}/comments",
                "PUT /api/v1/comments/{{commentId}}",
                "DELETE /api/v1/comments/{{commentId}}",
                "POST /api/v1/community/posts",
                "GET /api/v1/community/posts",
                "GET /api/v1/community/posts/{{communityPostId}}",
                "PUT /api/v1/community/posts/{{communityPostId}}",
                "DELETE /api/v1/community/posts/{{communityPostId}}",
                "POST /api/v1/community/posts/{{communityPostId}}/comments",
                "GET /api/v1/community/posts/{{communityPostId}}/comments",
                "PUT /api/v1/community/comments/{{communityCommentId}}",
                "DELETE /api/v1/community/comments/{{communityCommentId}}",
                "POST /api/v1/reports",
                "GET /api/v1/admin/moderation/reports",
                "GET /api/v1/admin/moderation/reports/{{reportId}}",
                "PATCH /api/v1/admin/moderation/reports/{{reportId}}",
                "GET /api/v1/admin/moderation/reviews/{{reviewId}}",
                "PATCH /api/v1/admin/moderation/reviews/{{reviewId}}/restore",
                "GET /api/v1/admin/moderation/reviews/{{reviewId}}/moderation-logs"
        );

        JsonNode mediaFolder = updatedCollection.path("item").get(12);
        assertThat(mediaFolder.path("item").get(0).path("request").path("body").path("mode").asString())
                .isEqualTo("formdata");
        JsonNode importFolder = updatedCollection.path("item").get(14);
        assertThat(importFolder.path("item").get(1).path("request").path("body").path("mode").asString())
                .isEqualTo("formdata");

        JsonNode env = objectMapper.readTree(Files.readString(envPath));
        Set<String> sensitiveBlankKeys = Set.of(
                "userPassword", "newPassword", "webCsrfToken", "webAccessToken",
                "mobileAccessToken", "mobileRefreshToken", "verificationToken",
                "passwordResetToken", "googleIdToken", "adminEmail",
                "adminPassword", "userAccessToken", "adminAccessToken",
                "categoryId", "ingredientId", "recipeId", "recipeSlug",
                "recipeEtag", "recipeVersion", "targetUserId", "adminVersion", "batchId",
                "mediaAssetId", "mediaPublicId", "mediaImageUrl",
                "adminMediaAssetId", "adminMediaPublicId", "adminMediaImageUrl",
                "mealPlanId", "mealPlanEntryId", "shoppingListId", "shoppingListItemId",
                "notificationId", "reviewId", "reviewVersion", "reviewEtag",
                "commentId", "commentVersion", "communityPostId", "communityPostVersion",
                "communityCommentId", "communityCommentVersion", "reportId", "reportEtag"
        );
        Set<String> seenKeys = new HashSet<>();
        for (JsonNode v : env.path("values")) {
            String key = v.path("key").asString();
            String value = v.path("value").asString();
            seenKeys.add(key);
            if (sensitiveBlankKeys.contains(key)) {
                assertThat(value)
                        .as("Sensitive or runtime Postman environment variable '%s' must remain blank", key)
                        .isEmpty();
            }
        }
        assertThat(seenKeys).containsAll(sensitiveBlankKeys);
        assertThat(seenKeys).contains("baseUrl", "webOrigin");
    }

    private static Path resolvePostmanDir() {
        Path fromRepoRoot = Path.of("backend", "docs", "postman").normalize();
        if (Files.isDirectory(fromRepoRoot)) {
            return fromRepoRoot;
        }
        Path fromBackendModule = Path.of("docs", "postman").normalize();
        if (Files.isRegularFile(Path.of("pom.xml")) && Files.isDirectory(fromBackendModule)) {
            return fromBackendModule;
        }
        throw new IllegalStateException("Unable to locate backend/docs/postman directory");
    }
}
