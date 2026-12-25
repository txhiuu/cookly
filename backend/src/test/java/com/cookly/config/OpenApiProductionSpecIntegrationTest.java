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
                .doesNotContain("cookly-test-only");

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

        // Live paths contain all endpoints implemented through WP04-D
        JsonNode paths = root.path("paths");
        assertThat(paths.has("/api/v1/health")).isTrue();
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
