package com.cookly.catalog.controller;

import com.cookly.auth.security.JwtService;
import com.cookly.category.entity.Category;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PublicCatalogIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private IngredientRepository ingredientRepository;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void seedCatalogFixtures() {
        Category pho = new Category(
                "MON_NUOC",
                "Món Nước",
                "mon-nuoc",
                "Phở và bún truyền thống",
                "https://res.cloudinary.com/demo/mon-nuoc.jpg",
                "internal/public-id-cat",
                1,
                true
        );
        Category main = new Category(
                "MON_CHINH",
                "Món Chính",
                "mon-chinh",
                "Các món cơm mặn",
                "javascript:alert(1)",
                null,
                2,
                true
        );
        Category desert = new Category(
                "TRANG_MIENG",
                "Tráng Miệng",
                "trang-mieng",
                "Chè và bánh",
                null,
                null,
                3,
                true
        );
        Category inactiveCat = new Category(
                "SEASONAL",
                "Mùa Lễ",
                "mua-le",
                null,
                null,
                null,
                0,
                false
        );
        Category deletedCat = new Category(
                "DELETED_CAT",
                "Đã Xóa",
                "da-xoa",
                null,
                null,
                null,
                0,
                true
        );
        deletedCat.softDelete(Instant.now());
        categoryRepository.saveAllAndFlush(List.of(desert, main, pho, inactiveCat, deletedCat));

        Ingredient beef = new Ingredient(
                "THIT_BO", "Thịt bò thăn", "thit bo than", "MEAT_SEAFOOD",
                "g", List.of("g", "kg"), "https://res.cloudinary.com/demo/beef.jpg", "internal/ing-beef", true
        );
        Ingredient mincedBeef = new Ingredient(
                "THIT_BO_BAM", "Thịt bò băm", "thit bo bam", "MEAT_SEAFOOD",
                "g", List.of("g"), null, null, true
        );
        Ingredient chicken = new Ingredient(
                "THIT_GA", "Thịt gà ta", "thit ga ta", "MEAT_SEAFOOD",
                "g", List.of("g", "kg"), null, null, true
        );
        Ingredient onion = new Ingredient(
                "HANH_TAY", "Hành tây", "hanh tay", "VEGETABLE",
                "củ", List.of("củ", "g"), null, null, true
        );
        Ingredient scallion = new Ingredient(
                "HANH_LA", "Hành lá", "hanh la", "HERB",
                "g", List.of("g", "nhánh"), null, null, true
        );
        Ingredient sugar = new Ingredient(
                "DUONG_PHEN", "Đường phèn", "duong phen", "SPICE",
                "g", List.of("g"), "javascript:alert(1)", null, true
        );
        Ingredient inactiveIng = new Ingredient(
                "HANH_TIM_OLD", "Hành tím cũ", "hanh tim cu", "VEGETABLE",
                "củ", List.of("củ"), null, null, false
        );
        Ingredient deletedIng = new Ingredient(
                "HANH_PHI_DEL", "Hành phi đã xóa", "hanh phi da xoa", "SPICE",
                "g", List.of("g"), null, null, true
        );
        deletedIng.softDelete(Instant.now());

        ingredientRepository.saveAllAndFlush(List.of(
                beef, mincedBeef, chicken, onion, scallion, sugar, inactiveIng, deletedIng
        ));
    }

    @Test
    void shouldDiscoverActiveCategoriesPaginatedSortedAndSafeBySlugForGuest() throws Exception {
        MvcResult listResult = mockMvc.perform(get("/api/v1/categories")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].slug").value("mon-nuoc"))
                .andExpect(jsonPath("$.data[1].slug").value("mon-chinh"))
                .andExpect(jsonPath("$.data[1].imageUrl").doesNotExist())
                .andExpect(jsonPath("$.meta.totalElements").value(3))
                .andExpect(jsonPath("$.meta.totalPages").value(2))
                .andExpect(jsonPath("$.meta.hasNext").value(true))
                .andReturn();

        String rawListJson = listResult.getResponse().getContentAsString();
        assertThat(rawListJson)
                .doesNotContain("deletedAt")
                .doesNotContain("imagePublicId")
                .doesNotContain("mua-le")
                .doesNotContain("da-xoa")
                .doesNotContain("javascript:");

        // Verify custom sort direction descending by name
        mockMvc.perform(get("/api/v1/categories")
                        .param("sort", "name,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].slug").value("trang-mieng"));

        // Slug lookup (case-insensitive) succeeds for active category
        MvcResult slugResult = mockMvc.perform(get("/api/v1/categories/MON-NUOC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("MON_NUOC"))
                .andExpect(jsonPath("$.data.imageUrl").value("https://res.cloudinary.com/demo/mon-nuoc.jpg"))
                .andReturn();
        assertThat(slugResult.getResponse().getContentAsString())
                .doesNotContain("deletedAt")
                .doesNotContain("imagePublicId")
                .doesNotContain("internal/public-id-cat");

        // Inactive, soft-deleted, and missing slugs must return 404 consistently
        mockMvc.perform(get("/api/v1/categories/mua-le")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/categories/da-xoa")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/categories/unknown-slug")).andExpect(status().isNotFound());

        // Boundary / validation rejections -> 400
        mockMvc.perform(get("/api/v1/categories").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/categories").param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/categories").param("sort", "deletedAt,asc")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/categories/   ")).andExpect(status().isBadRequest());
    }

    @Test
    void shouldSearchIngredientsWithVietnameseNormalizationTrgmGroupFilterAndSafetyBounds() throws Exception {
        // Accented and unaccented Vietnamese search rank exact/prefix Beef cuts above looser partial word matches
        MvcResult beefSearch = mockMvc.perform(get("/api/v1/ingredients").param("q", "Thịt bò"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.size").value(10))
                .andReturn();
        JsonNode beefData = objectMapper.readTree(beefSearch.getResponse().getContentAsString()).path("data");
        assertThat(beefData.size()).isGreaterThanOrEqualTo(2);
        assertThat(List.of(beefData.get(0).path("code").asString(), beefData.get(1).path("code").asString()))
                .containsExactlyInAnyOrder("THIT_BO", "THIT_BO_BAM");
        assertThat(beefData.toString()).doesNotContain("HANH_TIM_OLD").doesNotContain("HANH_PHI_DEL");

        mockMvc.perform(get("/api/v1/ingredients").param("q", "thit bo than"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].code").value("THIT_BO"));

        MvcResult unaccented = mockMvc.perform(get("/api/v1/ingredients")
                        .param("q", "  duong   phen  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].code").value("DUONG_PHEN"))
                .andExpect(jsonPath("$.data[0].imageUrl").doesNotExist())
                .andReturn();
        assertThat(unaccented.getResponse().getContentAsString())
                .doesNotContain("deletedAt")
                .doesNotContain("imagePublicId")
                .doesNotContain("normalizedName")
                .doesNotContain("javascript:");

        // 2-character Vietnamese search matches "Thịt gà ta" cleanly
        mockMvc.perform(get("/api/v1/ingredients").param("q", "gà"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].code").value("THIT_GA"));

        // Fuzzy typo (3+ chars) via PostgreSQL pg_trgm + group filtering + exclude inactive/deleted
        mockMvc.perform(get("/api/v1/ingredients")
                        .param("q", "hanh tyy")
                        .param("ingredientGroup", "vegetable"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].code").value("HANH_TAY"));

        // No keyword returns bounded active catalog sorted by name ASC
        mockMvc.perform(get("/api/v1/ingredients")
                        .param("page", "0")
                        .param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.meta.totalElements").value(6))
                .andExpect(jsonPath("$.meta.hasNext").value(true));

        // Escaped wildcard characters must return empty list cleanly without matching everything
        mockMvc.perform(get("/api/v1/ingredients").param("q", "%_\\"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty())
                .andExpect(jsonPath("$.meta.totalElements").value(0));

        // No match -> empty 200
        mockMvc.perform(get("/api/v1/ingredients").param("q", "khongtontaimon"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        // Validation bounds -> 400
        mockMvc.perform(get("/api/v1/ingredients").param("q", "a"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SEARCH_KEYWORD_TOO_SHORT"));
        mockMvc.perform(get("/api/v1/ingredients").param("q", "k".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SEARCH_KEYWORD_TOO_LONG"));
        mockMvc.perform(get("/api/v1/ingredients").param("size", "51"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/ingredients").param("sort", "deletedAt,asc"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/ingredients").param("ingredientGroup", "bad!group"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_INGREDIENT_GROUP"));
    }

    @Test
    void shouldVerifyPostgresCatalogIndexesPgTrgmExtensionAndExplainPlan() {
        String pgTrgmVersion = (String) entityManager.createNativeQuery(
                "SELECT extversion FROM pg_extension WHERE extname = 'pg_trgm'"
        ).getSingleResult();
        assertThat(pgTrgmVersion).isNotBlank();

        @SuppressWarnings("unchecked")
        List<String> validIndexes = entityManager.createNativeQuery(
                """
                SELECT c.relname
                FROM pg_index ix
                JOIN pg_class c ON c.oid = ix.indexrelid
                WHERE ix.indisvalid = TRUE
                  AND c.relname IN (
                      'idx_categories_active_sort',
                      'uq_categories_slug_active',
                      'idx_ingredients_group_active',
                      'idx_ingredients_normalized_name_trgm'
                  )
                """
        ).getResultList();
        assertThat(validIndexes).containsExactlyInAnyOrder(
                "idx_categories_active_sort",
                "uq_categories_slug_active",
                "idx_ingredients_group_active",
                "idx_ingredients_normalized_name_trgm"
        );

        entityManager.createNativeQuery("SET LOCAL enable_seqscan = off").executeUpdate();
        @SuppressWarnings("unchecked")
        List<String> planLines = entityManager.createNativeQuery(
                """
                EXPLAIN (COSTS OFF)
                SELECT *
                FROM ingredients i
                WHERE i.deleted_at IS NULL
                  AND i.is_active = TRUE
                  AND LOWER(i.normalized_name) LIKE '%thit bo%'
                """
        ).getResultList();

        assertThat(String.join("\n", planLines)).contains("Index");
    }

    @Test
    void shouldEnforceGuestUserAdminPermissionsAndKeepAdminAndWriteRoutesLocked() throws Exception {
        UserResponse regularUser = userService.createUser(
                new CreateUserRequest("catalog.user@cookly.vn", null, "StrongPass!99", "Catalog User")
        );
        String userToken = jwtService.generateAccessToken(regularUser.id(), Set.of(RoleName.USER), 0L);

        UserResponse adminBase = userService.createUser(
                new CreateUserRequest("catalog.admin@cookly.vn", null, "StrongPass!99", "Catalog Admin")
        );
        userService.assignRole(adminBase.id(), RoleName.ADMIN);
        String adminToken = jwtService.generateAccessToken(adminBase.id(), Set.of(RoleName.USER, RoleName.ADMIN), 0L);

        // GUEST, USER, and ADMIN can all read the 3 public endpoints
        mockMvc.perform(get("/api/v1/categories")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/categories/mon-nuoc")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/ingredients")
                        .param("q", "thit bo")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Sub-paths, unpermitted methods, and admin routes MUST remain protected
        mockMvc.perform(get("/api/v1/categories/mon-nuoc/extra")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/ingredients/extra")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/categories")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/categories/mon-nuoc")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/ingredients")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/categories")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/ingredients")).andExpect(status().isUnauthorized());

        // Regular USER cannot access admin routes -> 403 FORBIDDEN
        mockMvc.perform(get("/api/v1/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/ingredients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // CORS preflight succeeds for allowlisted origin and denies untrusted origin
        mockMvc.perform(options("/api/v1/ingredients")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"));

        mockMvc.perform(options("/api/v1/categories")
                        .header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ORIGIN_NOT_ALLOWED"));
    }
}
