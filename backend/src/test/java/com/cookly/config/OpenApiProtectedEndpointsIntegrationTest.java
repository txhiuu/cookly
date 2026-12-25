package com.cookly.config;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(OpenApiProtectedEndpointsIntegrationTest.OpenApiOperationProbeController.class)
class OpenApiProtectedEndpointsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldDistinguishPublicCookieAuthAndBearerProtectedOperationsAccurately() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        JsonNode paths = root.path("paths");

        // ErrorResponse schema referenced by 401/403 responses must exist in components.schemas
        assertThat(root.path("components").path("schemas").has("ErrorResponse")).isTrue();

        // Public endpoints & explicitly public controller probes must NOT have bearerAuth
        for (List<String> publicOp : List.of(
                List.of("/api/v1/health", "get"),
                List.of("/api/v1/auth/csrf", "get"),
                List.of("/api/v1/auth/email/verify", "post"),
                List.of("/api/v1/recipes/public-probe", "get")
        )) {
            JsonNode op = paths.path(publicOp.get(0)).path(publicOp.get(1));
            assertThat(op.isMissingNode()).isFalse();
            assertThat(hasBearerSecurity(op))
                    .as("Public endpoint %s %s must NOT declare bearerAuth", publicOp.get(1), publicOp.get(0))
                    .isFalse();
        }

        // Public cookie/body auth endpoints must NOT require bearerAuth and must describe Web Cookie + CSRF boundary
        for (String publicCookieAuthPath : List.of(
                "/api/v1/auth/login",
                "/api/v1/auth/register",
                "/api/v1/auth/refresh"
        )) {
            JsonNode op = paths.path(publicCookieAuthPath).path("post");
            assertThat(op.isMissingNode()).isFalse();
            assertThat(hasBearerSecurity(op))
                    .as("Cookie/body public auth endpoint %s must NOT require bearerAuth", publicCookieAuthPath)
                    .isFalse();
            assertThat(op.path("description").asString(""))
                    .contains("X-CSRF-TOKEN")
                    .contains("does not cover Web Cookie + CSRF");
        }

        // Protected Bearer JWT endpoints MUST declare bearerAuth and 401 ErrorResponse
        for (List<String> protectedOp : List.of(
                List.of("/api/v1/auth/me", "get"),
                List.of("/api/v1/auth/logout", "post"),
                List.of("/api/v1/auth/logout-all", "post"),
                List.of("/api/v1/auth/password/change", "post"),
                List.of("/api/v1/recipes/probe", "post")
        )) {
            JsonNode op = paths.path(protectedOp.get(0)).path(protectedOp.get(1));
            assertThat(op.isMissingNode()).isFalse();
            assertThat(hasBearerSecurity(op))
                    .as("Protected endpoint %s %s MUST require bearerAuth", protectedOp.get(1), protectedOp.get(0))
                    .isTrue();
            assertThat(op.path("responses").has("401")).isTrue();
            assertThat(op.path("responses").path("401").path("content").path("application/json")
                    .path("schema").path("$ref").asString())
                    .isEqualTo("#/components/schemas/ErrorResponse");
        }

        // Hybrid Bearer + optional Web Cookie endpoints also document Web Cookie + CSRF & 403
        for (String hybridPath : List.of("/api/v1/auth/logout", "/api/v1/auth/logout-all", "/api/v1/auth/password/change")) {
            JsonNode op = paths.path(hybridPath).path("post");
            assertThat(op.path("description").asString("")).contains("X-CSRF-TOKEN");
            assertThat(op.path("responses").has("403")).isTrue();
        }

        // Admin endpoints must require bearerAuth, mention ROLE_ADMIN, and document 401 + 403
        for (String adminPath : List.of("/api/v1/admin/probe", "/api/v1/admin/moderation/probe")) {
            JsonNode adminGet = paths.path(adminPath).path("get");
            assertThat(adminGet.isMissingNode()).isFalse();
            assertThat(hasBearerSecurity(adminGet)).isTrue();
            assertThat(adminGet.path("description").asString("")).contains("ROLE_ADMIN");
            assertThat(adminGet.path("responses").has("401")).isTrue();
            assertThat(adminGet.path("responses").has("403")).isTrue();
        }
    }

    private static boolean hasBearerSecurity(JsonNode operation) {
        JsonNode security = operation.path("security");
        if (!security.isArray()) {
            return false;
        }
        for (JsonNode item : security) {
            if (item.has("bearerAuth")) {
                return true;
            }
        }
        return false;
    }

    @RestController
    static class OpenApiOperationProbeController {

        @GetMapping("/api/v1/admin/probe")
        public ResponseEntity<Map<String, String>> adminPathProbe() {
            return ResponseEntity.ok(Map.of("status", "OK"));
        }

        @GetMapping("/api/v1/admin/moderation/probe")
        @PreAuthorize("hasRole('ADMIN')")
        public ResponseEntity<Map<String, String>> adminAnnotatedProbe() {
            return ResponseEntity.ok(Map.of("status", "OK"));
        }

        @GetMapping("/api/v1/recipes/public-probe")
        @SecurityRequirements
        public ResponseEntity<Map<String, String>> publicAnnotatedProbe() {
            return ResponseEntity.ok(Map.of("status", "OK"));
        }

        @PostMapping("/api/v1/recipes/probe")
        public ResponseEntity<Map<String, String>> protectedRecipeProbe() {
            return ResponseEntity.ok(Map.of("status", "OK"));
        }
    }
}
