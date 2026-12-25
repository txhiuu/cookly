package com.cookly.catalog.controller;

import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.JwtService;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
@Transactional
class AdminCatalogIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID regularUserId;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUpUsers() {
        UserResponse user = userService.createUser(
                new CreateUserRequest("wp05c.user@cookly.vn", null, "StrongPass!99", "Regular User")
        );
        regularUserId = user.id();
        userToken = jwtService.generateAccessToken(regularUserId, Set.of(RoleName.USER), 0L);

        UserResponse admin = userService.createUser(
                new CreateUserRequest("wp05c.admin@cookly.vn", null, "StrongPass!99", "Catalog Admin")
        );
        userService.assignRole(admin.id(), RoleName.ADMIN);
        adminToken = jwtService.generateAccessToken(admin.id(), Set.of(RoleName.USER, RoleName.ADMIN), 0L);
    }

    @Test
    void shouldEnforceAdminOnlyRbacAcrossAllEndpointsAndIgnoreForgedJwtRoleClaims() throws Exception {
        UUID anyId = UUID.randomUUID();
        String createCategoryJson = """
                {"code":"RBAC_CAT","name":"RBAC Category","sortOrder":1,"roles":["ADMIN"]}
                """;
        String createIngredientJson = """
                {"code":"RBAC_ING","name":"RBAC Ingredient","defaultUnit":"g"}
                """;

        // 1. GUEST -> 401 across all 12 Admin endpoints
        mockMvc.perform(get("/api/v1/admin/categories")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/categories/{id}", anyId)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/admin/categories").contentType(MediaType.APPLICATION_JSON).content(createCategoryJson))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/admin/categories/{id}", anyId).contentType(MediaType.APPLICATION_JSON).content(createCategoryJson))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/admin/categories/{id}/status", anyId).contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/admin/categories/{id}", anyId)).andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/admin/ingredients")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/ingredients/{id}", anyId)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/admin/ingredients").contentType(MediaType.APPLICATION_JSON).content(createIngredientJson))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/v1/admin/ingredients/{id}", anyId).contentType(MediaType.APPLICATION_JSON).content(createIngredientJson))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/admin/ingredients/{id}/status", anyId).contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/admin/ingredients/{id}", anyId)).andExpect(status().isUnauthorized());

        // 2. USER (PostgreSQL ROLE_USER only) -> 403 across all 12 Admin endpoints
        mockMvc.perform(get("/api/v1/admin/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(createCategoryJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/admin/categories/{id}", anyId).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(createCategoryJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/admin/categories/{id}/status", anyId).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/admin/categories/{id}", anyId).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/ingredients").header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/ingredients").header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(createIngredientJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/admin/ingredients/{id}", anyId).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(createIngredientJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/admin/ingredients/{id}/status", anyId).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/admin/ingredients/{id}", anyId).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // 3. Forged JWT claiming ROLE_ADMIN for a PostgreSQL ROLE_USER user MUST still be denied 403
        Instant now = Instant.now();
        String forgedToken = Jwts.builder()
                .issuer(jwtProperties.getIssuer())
                .audience().add(jwtProperties.getAudience()).and()
                .subject(regularUserId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .claim("auth_version", 0L)
                .claim("roles", List.of("USER", "ADMIN"))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.getSecret())), Jwts.SIG.HS256)
                .compact();

        mockMvc.perform(get("/api/v1/admin/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + forgedToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/ingredients").header(HttpHeaders.AUTHORIZATION, "Bearer " + forgedToken)
                        .contentType(MediaType.APPLICATION_JSON).content(createIngredientJson))
                .andExpect(status().isForbidden());

        // 4. Public WP05-B GET endpoints remain accessible to GUEST
        mockMvc.perform(get("/api/v1/categories")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/ingredients")).andExpect(status().isOk());
    }

    @Test
    void shouldExecuteFullAdminCategoryLifecycleWithDuplicatesValidationAndSoftDeleteReuse() throws Exception {
        String fakeAttemptedId = UUID.randomUUID().toString();
        MvcResult createResult = mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "id": "%s",
                                  "createdAt": "2020-01-01T00:00:00Z",
                                  "deletedAt": "2020-01-01T00:00:00Z",
                                  "code": "do_an_vat",
                                  "name": "Đồ Ăn Vặt",
                                  "description": "Các món ăn nhẹ buổi chiều",
                                  "imageUrl": "https://res.cloudinary.com/demo/snacks.jpg",
                                  "imagePublicId": "cookly/categories/snacks",
                                  "sortOrder": 4
                                }
                                """.formatted(fakeAttemptedId)))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.code").value("DO_AN_VAT"))
                .andExpect(jsonPath("$.data.slug").value("do-an-vat"))
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.imagePublicId").value("cookly/categories/snacks"))
                .andReturn();

        JsonNode createdData = objectMapper.readTree(createResult.getResponse().getContentAsString()).path("data");
        String createdId = createdData.path("id").asString();
        assertThat(createdId).isNotEqualTo(fakeAttemptedId);
        assertThat(createResult.getResponse().getContentAsString()).doesNotContain("deletedAt");

        // Create second category and verify duplicate code/name/slug -> 409
        mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"DO_AN_VAT","name":"Món Khác","slug":"mon-khac"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CATEGORY_CODE_ALREADY_EXISTS"));

        mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"MON_KHAC","name":"đồ ăn vặt","slug":"mon-khac"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CATEGORY_NAME_ALREADY_EXISTS"));

        mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"MON_KHAC","name":"Món Khác","slug":"do-an-vat"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CATEGORY_SLUG_ALREADY_EXISTS"));

        // Deactivate -> hidden from public /api/v1/categories/{slug}, still visible to Admin!
        mockMvc.perform(patch("/api/v1/admin/categories/{id}/status", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(get("/api/v1/categories/do-an-vat")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/admin/categories/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));
        mockMvc.perform(get("/api/v1/admin/categories")
                        .param("active", "false")
                        .param("q", "vặt")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(createdId));

        // Reactivate and update
        mockMvc.perform(patch("/api/v1/admin/categories/{id}/status", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":true}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/admin/categories/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"AN_VAT_VN","name":"Ăn Vặt Việt","description":"Món ngon đường phố < 30 phút","sortOrder":2,"active":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("AN_VAT_VN"))
                .andExpect(jsonPath("$.data.slug").value("an-vat-viet"));

        // Validation / XSS / unsafe URL / invalid sort -> 400
        mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"XSS_CAT","name":"<script>alert(1)</script>"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TEXT_INPUT"));

        mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"URL_CAT","name":"URL Cat","imageUrl":"javascript:alert(1)"}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/admin/categories")
                        .param("sort", "deletedAt,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        // Soft delete -> 404 on admin & public, allows reuse of code/name/slug
        mockMvc.perform(delete("/api/v1/admin/categories/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/categories/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"AN_VAT_VN","name":"Ăn Vặt Việt","slug":"an-vat-viet"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("AN_VAT_VN"));
    }

    @Test
    void shouldExecuteFullAdminIngredientLifecycleWithNormalizationUnitsAndSoftDeleteReuse() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/v1/admin/ingredients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "duong_phen_vang",
                                  "name": "Đường Phèn Vàng",
                                  "normalizedName": "client-cannot-override-this",
                                  "ingredientGroup": "spice",
                                  "defaultUnit": "g",
                                  "allowedUnits": ["kg", "G", "muỗng   cà phê"],
                                  "imageUrl": "https://res.cloudinary.com/demo/sugar.jpg",
                                  "imagePublicId": "cookly/ingredients/sugar"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.code").value("DUONG_PHEN_VANG"))
                .andExpect(jsonPath("$.data.normalizedName").value("duong phen vang"))
                .andExpect(jsonPath("$.data.ingredientGroup").value("SPICE"))
                .andExpect(jsonPath("$.data.allowedUnits[0]").value("g"))
                .andExpect(jsonPath("$.data.allowedUnits[1]").value("kg"))
                .andExpect(jsonPath("$.data.allowedUnits[2]").value("muỗng cà phê"))
                .andReturn();

        String createdId = objectMapper.readTree(createResult.getResponse().getContentAsString())
                .path("data").path("id").asString();
        assertThat(createResult.getResponse().getContentAsString()).doesNotContain("deletedAt");

        // Accent-folded duplicate & code duplicate -> 409
        mockMvc.perform(post("/api/v1/admin/ingredients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"DUONG_KHAC","name":"duong phen (vang)","defaultUnit":"g"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INGREDIENT_NAME_ALREADY_EXISTS"));

        mockMvc.perform(post("/api/v1/admin/ingredients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"DUONG_PHEN_VANG","name":"Tên Mới","defaultUnit":"g"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INGREDIENT_CODE_ALREADY_EXISTS"));

        // Deactivate -> excluded from public autocomplete, queryable by Admin with active=false
        mockMvc.perform(patch("/api/v1/admin/ingredients/{id}/status", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(get("/api/v1/ingredients").param("q", "duong phen"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        mockMvc.perform(get("/api/v1/admin/ingredients")
                        .param("q", "duong phen")
                        .param("ingredientGroup", "SPICE")
                        .param("active", "false")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(createdId));

        // Wildcard injection query returns empty safely
        mockMvc.perform(get("/api/v1/admin/ingredients")
                        .param("q", "%_\\")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        // Update + validation/XSS rejection -> 400
        mockMvc.perform(put("/api/v1/admin/ingredients/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"DUONG_PHEN_VN","name":"Đường Phèn","ingredientGroup":"SPICE","defaultUnit":"kg","allowedUnits":["g"],"active":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.normalizedName").value("duong phen"))
                .andExpect(jsonPath("$.data.allowedUnits[0]").value("kg"))
                .andExpect(jsonPath("$.data.allowedUnits[1]").value("g"));

        mockMvc.perform(post("/api/v1/admin/ingredients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"BAD_XSS","name":"<script>alert(1)</script>","defaultUnit":"g"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TEXT_INPUT"));

        mockMvc.perform(get("/api/v1/admin/ingredients")
                        .param("sort", "deletedAt,asc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        // Soft delete -> 404, allows recreation with same code & normalizedName
        mockMvc.perform(delete("/api/v1/admin/ingredients/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/ingredients/{id}", createdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/admin/ingredients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"DUONG_PHEN_VN","name":"Đường Phèn","ingredientGroup":"SPICE","defaultUnit":"g"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("DUONG_PHEN_VN"));
    }
}
