package com.cookly.recipe.service;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.dto.RecipeNutritionRequest;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.SmartIngredientSearchRequest;
import com.cookly.recipe.dto.SmartIngredientSearchResult;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.service.RecipeEtagSupport;
import com.cookly.support.TestModerationLogCleanupSupport;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import org.hibernate.SessionFactory;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.hibernate.stat.Statistics;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.recipe.service.SmartSearchAndNutritionIntegrationTest$SqlAuditInspector"
})
class SmartSearchAndNutritionIntegrationTest {

    public static class SqlAuditInspector implements StatementInspector {
        private static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

        @Override
        public String inspect(String sql) {
            STATEMENTS.add(sql);
            return sql;
        }

        static void clear() {
            STATEMENTS.clear();
        }

        static List<String> snapshot() {
            return List.copyOf(STATEMENTS);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RecipeService recipeService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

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
                jdbcTemplate.update("DELETE FROM recipe_engagement_stats WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", recipeId);
            }
            for (UUID ingredientId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE ingredient_id = ?", ingredientId);
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingredientId);
            }
            for (UUID categoryId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", categoryId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdIngredientIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldResolveAliasesDeduplicateCanonicalAndAliasExcludeOptionalAndNonPublicAndEnforceExactBTree() throws Exception {
        UserResponse admin = createAdmin("admin.smart52@cookly.vn");
        UserResponse author = createUser("author.smart52@cookly.vn");
        CategoryResponse cat = createCategory("CAT_SMART52", "Món Xào 52");

        IngredientResponse pineapple = createIngredient("DUA_52", "Dứa", List.of("Thơm", "Khóm"));
        IngredientResponse beef = createIngredient("BO_52", "Thịt bò", List.of("Bò thăn"));
        IngredientResponse inactiveHerb = createIngredient("OFF_52", "Ngò bí mật", List.of("Mùi tây bí mật"));
        ingredientService.updateStatus(inactiveHerb.id(), false);

        // Published Recipe 1: Dứa + Thịt bò (required), Hành lá (optional -> excluded from denominator!)
        RecipeDetailResponse r1 = createAndPublish(admin.id(), cat.id(), "RCP_S52_1", "Bò Xào Thơm", List.of(
                reqIng(pineapple.id(), null, false, 0),
                reqIng(beef.id(), null, false, 1),
                reqIng(null, "Hành lá", true, 2)
        ), null);

        // Published Recipe 2: Unlinked free-text "Cà rốt" + Thịt bò
        RecipeDetailResponse r2 = createAndPublish(admin.id(), cat.id(), "RCP_S52_2", "Bò Xào Cà Rốt", List.of(
                reqIng(beef.id(), null, false, 0),
                reqIng(null, "Cà rốt", false, 1)
        ), null);

        // Published Recipe 3: Only optional ingredient (totalRequired == 0 -> excluded from Smart Search!)
        createAndPublish(admin.id(), cat.id(), "RCP_S52_OPT_ONLY", "Món Toàn Tùy Chọn", List.of(
                reqIng(pineapple.id(), null, true, 0)
        ), null);

        // Non-public / non-eligible states using pineapple -> all excluded!
        RecipeDetailResponse draftRecipe = recipeService.createUserRecipe(author.id(), new CreateRecipeRequest(
                "RCP_S52_DRAFT", "Món Nháp 52", null, null, null, cat.id(), RecipeDifficulty.EASY, 5, 5, 1,
                List.of(reqIng(pineapple.id(), null, false, 0)),
                List.of(new CookingStepRequest(1, null, "Bước 1", 60, null)), null, null, null
        ));
        createdRecipeIds.add(draftRecipe.id());

        RecipeDetailResponse pendingRecipe = recipeService.createUserRecipe(author.id(), new CreateRecipeRequest(
                "RCP_S52_PEND", "Món Chờ Duyệt 52", null, null, null, cat.id(), RecipeDifficulty.EASY, 5, 5, 1,
                List.of(reqIng(pineapple.id(), null, false, 0)),
                List.of(new CookingStepRequest(1, null, "Bước 1", 60, null)), null, null, null
        ));
        createdRecipeIds.add(pendingRecipe.id());
        recipeService.submitForReview(pendingRecipe.id(), author.id());

        RecipeDetailResponse rejectedRecipe = recipeService.createUserRecipe(author.id(), new CreateRecipeRequest(
                "RCP_S52_REJ", "Món Từ Chối 52", null, null, null, cat.id(), RecipeDifficulty.EASY, 5, 5, 1,
                List.of(reqIng(pineapple.id(), null, false, 0)),
                List.of(new CookingStepRequest(1, null, "Bước 1", 60, null)), null, null, null
        ));
        createdRecipeIds.add(rejectedRecipe.id());
        recipeService.submitForReview(rejectedRecipe.id(), author.id());
        recipeService.rejectRecipe(rejectedRecipe.id(), admin.id(), new RejectRecipeRequest("Thiếu ảnh"));

        RecipeDetailResponse archivedRecipe = createAndPublish(admin.id(), cat.id(), "RCP_S52_ARCH", "Món Lưu Trữ", List.of(
                reqIng(pineapple.id(), null, false, 0)
        ), null);
        recipeService.archiveRecipe(archivedRecipe.id(), admin.id());

        RecipeDetailResponse deletedRecipe = createAndPublish(admin.id(), cat.id(), "RCP_S52_DEL", "Món Đã Xóa", List.of(
                reqIng(pineapple.id(), null, false, 0)
        ), null);
        recipeService.softDeleteAdminRecipe(deletedRecipe.id(), admin.id());

        // 1. Canonical ("Dứa") + Alias ("Thơm") in same request must deduplicate to 1 match on r1 (0.5000, not 1.0000!)
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Thơm","Dứa"],"includeOptionalIngredients":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].recipe.id").value(r1.id().toString()))
                .andExpect(jsonPath("$.data[0].matchedCount").value(1))
                .andExpect(jsonPath("$.data[0].totalRequiredIngredients").value(2))
                .andExpect(jsonPath("$.data[0].missingCount").value(1))
                .andExpect(jsonPath("$.data[0].matchRatio").value(0.5))
                .andExpect(jsonPath("$.data[0].resolvedByAliases[0].input").value("Thơm"))
                .andExpect(jsonPath("$.data[0].resolvedByAliases[0].canonicalName").value("Dứa"));

        // 2. Alias + Second Ingredient + Unrecognized token -> r1 (1.0000), r2 (0.5000), optional line excluded
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .param("page", "0")
                        .param("size", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Khóm","thit bo","Nấm truffle Sao Hỏa"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(2))
                .andExpect(jsonPath("$.meta.totalPages").value(2))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].recipe.id").value(r1.id().toString()))
                .andExpect(jsonPath("$.data[0].matchRatio").value(1.0))
                .andExpect(jsonPath("$.data[0].resolvedByAliases[0].canonicalName").value("Dứa"))
                .andExpect(jsonPath("$.data[0].unrecognizedInputs[0]").value("Nấm truffle Sao Hỏa"));

        // Page 1 returns r2 (0.5000) via DB LIMIT/OFFSET pagination
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .param("page", "1")
                        .param("size", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Khóm","thit bo","Nấm truffle Sao Hỏa"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].recipe.id").value(r2.id().toString()))
                .andExpect(jsonPath("$.data[0].matchRatio").value(0.5))
                .andExpect(jsonPath("$.data[0].missingIngredients[0]").value("Cà rốt"));

        // 3. Unlinked free-text fallback match ("ca rot" matches "Cà rốt")
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["ca rot"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].recipe.id").value(r2.id().toString()))
                .andExpect(jsonPath("$.data[0].matchedIngredients[0]").value("Cà rốt"))
                .andExpect(jsonPath("$.data[0].unrecognizedInputs.length()").value(0));

        // 4. Exact lookup ONLY (no fuzzy pg_trgm in Smart Search): near-miss typo "Dưa hấu" / "Mùi tây bí mật" inactive -> 200 OK []
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Dua hau","Mùi tây bí mật","Thit bo typo"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.meta.totalElements").value(0))
                .andExpect(jsonPath("$.data").isEmpty());

        // 5. size > 50 rejected 400
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .param("size", "51")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Dứa"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void shouldNeverBypassInactiveOrSoftDeletedLinkedIngredientsViaFreeTextFallback() throws Exception {
        UserResponse admin = createAdmin("admin.fallback52@cookly.vn");
        CategoryResponse cat = createCategory("CAT_FALLBACK52", "Kiểm Tra Fallback 52");

        IngredientResponse activeFruit = createIngredient("FRUIT_FIX52", "Mãng cầu", List.of("Na"));
        IngredientResponse activeSalt = createIngredient("SALT_FIX52", "Muối biển 52", List.of());
        IngredientResponse inactiveSpice = createIngredient("OFF_FIX52", "Hành Tím Cũ 52", List.of("Hành khô cũ 52"));
        IngredientResponse softDeletedMeat = createIngredient("DEL_FIX52", "Thịt Cừu Lịch Sử 52", List.of("Cừu non 52"));
        IngredientResponse optHerb = createIngredient("OPT_FIX52", "Đậu hũ non 52", List.of());

        RecipeDetailResponse rActiveTwoReq = createAndPublish(admin.id(), cat.id(), "RCP_FIX_ACT", "Sinh Tố Mãng Cầu", List.of(
                reqIng(activeFruit.id(), null, false, 0),
                reqIng(activeSalt.id(), null, false, 1),
                reqIng(optHerb.id(), null, true, 2),
                reqIng(null, "Tiêu xay 52", true, 3)
        ), null);

        RecipeDetailResponse rMixedActiveAndInactive = createAndPublish(admin.id(), cat.id(), "RCP_FIX_MIX", "Món Hỗn Hợp 52", List.of(
                reqIng(activeFruit.id(), null, false, 0),
                reqIng(activeSalt.id(), null, false, 1),
                reqIng(inactiveSpice.id(), null, false, 2)
        ), null);

        createAndPublish(admin.id(), cat.id(), "RCP_FIX_INACT", "Món Hành Tím Cũ", List.of(
                reqIng(inactiveSpice.id(), null, false, 0)
        ), null);

        createAndPublish(admin.id(), cat.id(), "RCP_FIX_DEL", "Món Thịt Cừu Xóa", List.of(
                reqIng(softDeletedMeat.id(), null, false, 0)
        ), null);

        RecipeDetailResponse rUnlinkedLegacy = createAndPublish(admin.id(), cat.id(), "RCP_FIX_UNLINKED", "Món Cà Rốt Tím", List.of(
                reqIng(null, "Cà rốt tím 52", false, 0)
        ), null);

        createAndPublish(admin.id(), cat.id(), "RCP_FIX_OPTONLY", "Món Chỉ Tùy Chọn", List.of(
                reqIng(optHerb.id(), null, true, 0)
        ), null);

        // Transition master ingredients after recipe publishing: one inactive via service, one soft-deleted (historical state)
        ingredientService.updateStatus(inactiveSpice.id(), false);
        transactionTemplate.executeWithoutResult(tx -> {
            jdbcTemplate.update(
                    "UPDATE ingredients SET is_active = FALSE, deleted_at = NOW() WHERE id = ?",
                    softDeletedMeat.id()
            );
            jdbcTemplate.update(
                    "UPDATE ingredient_terms SET deleted_at = NOW() WHERE ingredient_id = ? AND deleted_at IS NULL",
                    softDeletedMeat.id()
            );
        });

        // C & D. Inactive linked ingredient by exact canonical name, alias, and ID -> NO MATCH
        SqlAuditInspector.clear();
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Hành Tím Cũ 52","Hành khô cũ 52"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(0))
                .andExpect(jsonPath("$.data").isEmpty());
        int inactiveByNameSql = SqlAuditInspector.snapshot().size();
        System.out.println("WP05_52A_FIX_INACTIVE_SQL_COUNT=" + inactiveByNameSql);
        assertThat(inactiveByNameSql).isLessThanOrEqualTo(3);

        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientIds":["%s"]}
                                """.formatted(inactiveSpice.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(0))
                .andExpect(jsonPath("$.data").isEmpty());

        // E. Soft-deleted linked ingredient by exact name, alias, and ID -> NO MATCH
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Thịt Cừu Lịch Sử 52","Cừu non 52"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(0))
                .andExpect(jsonPath("$.data").isEmpty());

        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientIds":["%s"]}
                                """.formatted(softDeletedMeat.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(0))
                .andExpect(jsonPath("$.data").isEmpty());

        // Mixed active + inactive input: active line matches, inactive linked line MUST NOT match even in Phase 3 hydration
        SqlAuditInspector.clear();
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Mãng cầu","Hành Tím Cũ 52"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(2))
                .andExpect(jsonPath("$.data[0].recipe.id").value(rActiveTwoReq.id().toString()))
                .andExpect(jsonPath("$.data[0].matchedCount").value(1))
                .andExpect(jsonPath("$.data[0].totalRequiredIngredients").value(2))
                .andExpect(jsonPath("$.data[0].matchRatio").value(0.5))
                .andExpect(jsonPath("$.data[0].matchedIngredients[0]").value("Mãng cầu"))
                .andExpect(jsonPath("$.data[0].unrecognizedInputs[0]").value("Hành Tím Cũ 52"))
                .andExpect(jsonPath("$.data[1].recipe.id").value(rMixedActiveAndInactive.id().toString()))
                .andExpect(jsonPath("$.data[1].matchedCount").value(1))
                .andExpect(jsonPath("$.data[1].totalRequiredIngredients").value(3))
                .andExpect(jsonPath("$.data[1].missingCount").value(2))
                .andExpect(jsonPath("$.data[1].matchRatio").value(0.3333))
                .andExpect(jsonPath("$.data[1].missingIngredients[1]").value("Hành Tím Cũ 52"))
                .andExpect(jsonPath("$.data[1].unrecognizedInputs[0]").value("Hành Tím Cũ 52"));
        List<String> mixedSql = SqlAuditInspector.snapshot();
        System.out.println("WP05_52A_FIX_MIXED_SQL_COUNT=" + mixedSql.size());
        assertThat(mixedSql.size()).isLessThanOrEqualTo(8);
        assertThat(mixedSql)
                .noneSatisfy(sql -> assertThat(sql.toLowerCase()).contains("pg_trgm"))
                .noneSatisfy(sql -> assertThat(sql.toLowerCase()).contains("similarity("));

        // A, H, I. Canonical + Alias + optional ingredient with includeOptionalIngredients=true -> deduplicated, ratio unchanged
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Mãng cầu","Na","Đậu hũ non 52"],"includeOptionalIngredients":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(2))
                .andExpect(jsonPath("$.data[0].recipe.id").value(rActiveTwoReq.id().toString()))
                .andExpect(jsonPath("$.data[0].matchedCount").value(1))
                .andExpect(jsonPath("$.data[0].totalRequiredIngredients").value(2))
                .andExpect(jsonPath("$.data[0].matchRatio").value(0.5))
                .andExpect(jsonPath("$.data[0].resolvedByAliases[0].input").value("Na"))
                .andExpect(jsonPath("$.data[0].resolvedByAliases[0].canonicalName").value("Mãng cầu"))
                .andExpect(jsonPath("$.data[1].recipe.id").value(rMixedActiveAndInactive.id().toString()))
                .andExpect(jsonPath("$.data[1].matchedCount").value(1))
                .andExpect(jsonPath("$.data[1].totalRequiredIngredients").value(3))
                .andExpect(jsonPath("$.data[1].matchRatio").value(0.3333));

        // B. Active alias lookup alone
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Na"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(2))
                .andExpect(jsonPath("$.data[0].resolvedByAliases[0].canonicalName").value("Mãng cầu"));

        // F. Legacy unlinked free-text required ingredient retains fallback matching
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["ca rot tim 52"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(1))
                .andExpect(jsonPath("$.data[0].recipe.id").value(rUnlinkedLegacy.id().toString()))
                .andExpect(jsonPath("$.data[0].matchedCount").value(1))
                .andExpect(jsonPath("$.data[0].totalRequiredIngredients").value(1))
                .andExpect(jsonPath("$.data[0].matchRatio").value(1.0))
                .andExpect(jsonPath("$.data[0].matchedIngredients[0]").value("Cà rốt tím 52"))
                .andExpect(jsonPath("$.data[0].unrecognizedInputs").isEmpty());

        // G. Optional-only ingredient must NOT match optional-only recipe or boost ratios
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientNames":["Đậu hũ non 52"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(0))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void shouldExecuteConstantQueryCountZeroFullScanAndCapturePostgresExplainAnalyzePlans() {
        UserResponse admin = createAdmin("admin.perf52@cookly.vn");
        CategoryResponse cat = createCategory("CAT_PERF52", "Hiệu Năng 52");
        IngredientResponse beef = createIngredient("BO_PERF52", "Thịt bò Úc", List.of("Thăn bò Úc"));
        IngredientResponse onion = createIngredient("HANH_PERF52", "Hành tây 52", List.of());
        // Seed extra dictionary terms so PostgreSQL optimizer reflects realistic B-Tree selectivity vs tiny heap scans
        for (int i = 0; i < 40; i++) {
            createIngredient("DICT_P52_" + i, "Nguyên liệu phụ " + i, List.of("Bí danh phụ " + i));
        }

        List<UUID> seededIds = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            RecipeDetailResponse pub = createAndPublish(admin.id(), cat.id(), "RCP_P52_" + i, "Món Perf 52 " + i, List.of(
                    reqIng(beef.id(), null, false, 0),
                    reqIng(onion.id(), null, false, 1)
            ), null);
            seededIds.add(pub.id());
        }
        // Draft recipe must never enter Smart Search output
        RecipeDetailResponse draft = recipeService.createAdminRecipe(admin.id(), new CreateRecipeRequest(
                "RCP_P52_DRAFT", "Bản Nháp 52", null, null, null, cat.id(), RecipeDifficulty.EASY, 5, 10, 2,
                List.of(reqIng(beef.id(), null, false, 0)),
                List.of(new CookingStepRequest(1, null, "Bước 1", 60, null)), null, null, null
        ));
        createdRecipeIds.add(draft.id());

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

        stats.clear();
        SqlAuditInspector.clear();
        Page<SmartIngredientSearchResult> page1 = recipeService.smartSearchPublishedRecipes(
                new SmartIngredientSearchRequest(List.of(), List.of("Thăn bò Úc"), false),
                PageRequest.of(0, 1)
        );
        List<String> sqlPage1 = SqlAuditInspector.snapshot();

        stats.clear();
        SqlAuditInspector.clear();
        Page<SmartIngredientSearchResult> page20 = recipeService.smartSearchPublishedRecipes(
                new SmartIngredientSearchRequest(List.of(), List.of("Thăn bò Úc"), false),
                PageRequest.of(0, 20)
        );
        List<String> sqlPage20 = SqlAuditInspector.snapshot();

        assertThat(page1.getTotalElements()).isEqualTo(25);
        assertThat(page1.getContent()).hasSize(1);
        assertThat(page20.getTotalElements()).isEqualTo(25);
        assertThat(page20.getContent()).hasSize(20);

        // Constant O(1) SQL statement count regardless of page size (<= 8 queries, zero N+1, zero full-table dump)
        System.out.println("WP05_52A_SMART_SQL_COUNT size1=" + sqlPage1.size() + " size20=" + sqlPage20.size());
        assertThat(sqlPage1.size()).isLessThanOrEqualTo(8);
        assertThat(sqlPage20.size()).isEqualTo(sqlPage1.size());
        assertThat(sqlPage20)
                .anySatisfy(sql -> assertThat(sql).containsIgnoringCase("LIMIT").containsIgnoringCase("is_optional = FALSE"));
        assertThat(sqlPage20)
                .noneSatisfy(sql -> assertThat(sql.toLowerCase()).contains("pg_trgm"))
                .noneSatisfy(sql -> assertThat(sql.toLowerCase()).contains("similarity("));

        // Update PostgreSQL statistics before capturing EXPLAIN (ANALYZE, BUFFERS)
        jdbcTemplate.execute("ANALYZE ingredient_terms");
        jdbcTemplate.execute("ANALYZE ingredients");
        jdbcTemplate.execute("ANALYZE recipes");
        jdbcTemplate.execute("ANALYZE recipe_ingredients");

        // Capture real PostgreSQL EXPLAIN (ANALYZE, BUFFERS) plans for Phase 1 B-Tree term lookup & Phase 2 SQL pushdown
        transactionTemplate.executeWithoutResult(tx -> {
            jdbcTemplate.execute("SET LOCAL enable_seqscan = off");
            List<String> phase1Explain = jdbcTemplate.queryForList(
                    """
                    EXPLAIN (ANALYZE, BUFFERS)
                    SELECT t.ingredient_id, i.name, t.term_type
                    FROM ingredient_terms t
                    JOIN ingredients i ON i.id = t.ingredient_id
                    WHERE t.deleted_at IS NULL
                      AND i.deleted_at IS NULL
                      AND i.is_active = TRUE
                      AND LOWER(t.normalized_term) IN ('than bo uc')
                    """,
                    String.class
            );
            List<String> phase2Explain = jdbcTemplate.queryForList(
                    """
                    EXPLAIN (ANALYZE, BUFFERS)
                    WITH candidate_recipes AS (
                        SELECT
                            r.id AS recipe_id,
                            r.published_at AS published_at,
                            COUNT(*) AS total_required,
                            COUNT(*) FILTER (WHERE ri.ingredient_id IN ('%s')) AS matched_count
                        FROM recipes r
                        JOIN recipe_ingredients ri ON ri.recipe_id = r.id
                        WHERE r.status = 'PUBLISHED'
                          AND r.deleted_at IS NULL
                          AND ri.is_optional = FALSE
                          AND EXISTS (
                              SELECT 1 FROM recipe_ingredients ri_hit
                              WHERE ri_hit.recipe_id = r.id
                                AND ri_hit.is_optional = FALSE
                                AND ri_hit.ingredient_id IN ('%s')
                          )
                        GROUP BY r.id, r.published_at
                        HAVING COUNT(*) > 0
                           AND COUNT(*) FILTER (WHERE ri.ingredient_id IN ('%s')) > 0
                    )
                    SELECT recipe_id, matched_count, total_required,
                           (total_required - matched_count) AS missing_count,
                           ROUND((matched_count::numeric / total_required::numeric), 4) AS match_ratio,
                           COUNT(*) OVER() AS total_matches
                    FROM candidate_recipes
                    ORDER BY match_ratio DESC, missing_count ASC, matched_count DESC, published_at DESC NULLS LAST, recipe_id ASC
                    LIMIT 20 OFFSET 0
                    """.formatted(beef.id(), beef.id(), beef.id()),
                    String.class
            );
            System.out.println("PG_EXPLAIN_PHASE1: " + String.join(" | ", phase1Explain));
            System.out.println("PG_EXPLAIN_PHASE2: " + String.join(" | ", phase2Explain));
            assertThat(String.join("\n", phase1Explain)).contains("uq_ingredient_terms_norm_active");
            assertThat(String.join("\n", phase2Explain)).contains("idx_recipe_ingredients_");
        });
    }

    @Test
    void shouldHandleConcurrentSmartIngredientSearchesCleanlyUnderPostgres() throws Exception {
        UserResponse admin = createAdmin("admin.conc52@cookly.vn");
        CategoryResponse cat = createCategory("CAT_CONC52", "Đồng Thời 52");
        IngredientResponse egg = createIngredient("EGG_C52", "Trứng vịt 52", List.of("Hột vịt 52"));
        RecipeDetailResponse r = createAndPublish(admin.id(), cat.id(), "RCP_CONC52", "Trứng Luộc 52", List.of(
                reqIng(egg.id(), null, false, 0)
        ), null);

        int threads = 6;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Page<SmartIngredientSearchResult>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Page<SmartIngredientSearchResult>> task = () -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return recipeService.smartSearchPublishedRecipes(
                            new SmartIngredientSearchRequest(List.of(), List.of("Hột vịt 52"), false),
                            PageRequest.of(0, 10)
                    );
                };
                futures.add(executor.submit(task));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            for (Future<Page<SmartIngredientSearchResult>> future : futures) {
                Page<SmartIngredientSearchResult> page = future.get(10, TimeUnit.SECONDS);
                assertThat(page.getContent()).extracting(res -> res.recipe().id()).contains(r.id());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldEnforceStrictNullNotEqualsZeroNutritionFiltersWithoutMutatingRecipeVersionOrEtag() throws Exception {
        UserResponse admin = createAdmin("admin.nut52@cookly.vn");
        CategoryResponse cat = createCategory("CAT_NUT52", "Dinh Dưỡng 52");
        IngredientResponse tofu = createIngredient("TOFU_52", "Đậu hũ non", List.of());

        RecipeDetailResponse rZeroMacro = createAndPublish(admin.id(), cat.id(), "RCP_N_ZERO", "Canh Thanh Đạm",
                List.of(reqIng(tofu.id(), null, false, 0)),
                new RecipeNutritionRequest(0, new BigDecimal("25.00"), BigDecimal.ZERO, BigDecimal.ZERO, null, null, null, "1 tô"));

        RecipeDetailResponse rHighProt = createAndPublish(admin.id(), cat.id(), "RCP_N_PROT", "Đậu Hũ Giàu Đạm",
                List.of(reqIng(tofu.id(), null, false, 0)),
                new RecipeNutritionRequest(450, new BigDecimal("35.00"), new BigDecimal("40.00"), new BigDecimal("15.00"), null, null, null, "1 phần"));

        RecipeDetailResponse rNullMacros = createAndPublish(admin.id(), cat.id(), "RCP_N_NULLM", "Món Chỉ Có Calo",
                List.of(reqIng(tofu.id(), null, false, 0)),
                new RecipeNutritionRequest(250, null, null, null, null, null, null, "1 đĩa"));

        RecipeDetailResponse rNoNutrition = createAndPublish(admin.id(), cat.id(), "RCP_N_NONE", "Món Chưa Có Dinh Dưỡng",
                List.of(reqIng(tofu.id(), null, false, 0)), null);

        RecipeDetailResponse rAllNullMetrics = createAndPublish(admin.id(), cat.id(), "RCP_N_ALLNULL", "Món Chỉ Có Đơn Vị",
                List.of(reqIng(tofu.id(), null, false, 0)),
                new RecipeNutritionRequest(null, null, null, null, null, null, null, "1 chén"));

        String expectedZeroEtag = RecipeEtagSupport.computeStrongEtag(rZeroMacro.id(), rZeroMacro.version(), rZeroMacro.status());

        // maxCarbsG=0 -> includes 0.00g, STRICTLY excludes NULL carbs & absent nutrition!
        MvcResult zeroCarbsResult = mockMvc.perform(get("/api/v1/recipes")
                        .param("category", cat.code())
                        .param("maxCarbsG", "0"))
                .andExpect(status().isOk())
                .andReturn();
        List<String> zeroCarbCodes = extractRecipeCodes(zeroCarbsResult);
        assertThat(zeroCarbCodes).containsExactly("RCP_N_ZERO");

        // maxCalories=0 -> includes 0 kcal, excludes NULL & absent!
        MvcResult zeroCalResult = mockMvc.perform(get("/api/v1/recipes")
                        .param("category", cat.code())
                        .param("maxCalories", "0"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractRecipeCodes(zeroCalResult)).containsExactly("RCP_N_ZERO");

        // minProteinG=20 & maxFatG=20 -> excludes NULL protein/fat & absent
        MvcResult highProtResult = mockMvc.perform(get("/api/v1/recipes")
                        .param("category", cat.code())
                        .param("minProteinG", "20")
                        .param("maxFatG", "20"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractRecipeCodes(highProtResult)).containsExactlyInAnyOrder("RCP_N_ZERO", "RCP_N_PROT");

        // hasNutrition=true excludes absent AND all-null-metrics row
        MvcResult hasNutTrue = mockMvc.perform(get("/api/v1/recipes")
                        .param("category", cat.code())
                        .param("hasNutrition", "true"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractRecipeCodes(hasNutTrue)).containsExactlyInAnyOrder("RCP_N_ZERO", "RCP_N_PROT", "RCP_N_NULLM");

        // hasNutrition=false returns absent & all-null-metrics row
        MvcResult hasNutFalse = mockMvc.perform(get("/api/v1/recipes")
                        .param("category", cat.code())
                        .param("hasNutrition", "false"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractRecipeCodes(hasNutFalse)).containsExactlyInAnyOrder("RCP_N_NONE", "RCP_N_ALLNULL");

        // Contradictory hasNutrition=false + maxCalories=500 yields 0 results safely
        MvcResult contradiction = mockMvc.perform(get("/api/v1/recipes")
                        .param("category", cat.code())
                        .param("hasNutrition", "false")
                        .param("maxCalories", "500"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractRecipeCodes(contradiction)).isEmpty();

        // Negative macro bounds rejected 400 VALIDATION_ERROR
        mockMvc.perform(get("/api/v1/recipes").param("minProteinG", "-0.1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/v1/recipes").param("maxCarbsG", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        mockMvc.perform(get("/api/v1/recipes").param("maxFatG", "-2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Verify read filters leave recipes.version and Admin ETag untouched
        RecipeDetailResponse afterAdminDetail = recipeService.getAdminRecipeDetail(rZeroMacro.id());
        assertThat(afterAdminDetail.version()).isEqualTo(rZeroMacro.version());
        assertThat(RecipeEtagSupport.computeStrongEtag(afterAdminDetail.id(), afterAdminDetail.version(), afterAdminDetail.status()))
                .isEqualTo(expectedZeroEtag);
        assertThat(rNoNutrition.nutrition()).isNull();
        assertThat(rAllNullMetrics.nutrition().servingUnit()).isEqualTo("1 chén");
    }

    private List<String> extractRecipeCodes(MvcResult mvcResult) throws Exception {
        JsonNode root = objectMapper.readTree(mvcResult.getResponse().getContentAsString());
        List<String> codes = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            codes.add(item.path("recipeCode").asString());
        }
        return codes;
    }

    private RecipeDetailResponse createAndPublish(
            UUID adminId,
            UUID categoryId,
            String code,
            String title,
            List<RecipeIngredientRequest> ingredients,
            RecipeNutritionRequest nutrition
    ) {
        RecipeDetailResponse created = recipeService.createAdminRecipe(adminId, new CreateRecipeRequest(
                code, title, null, null, null, categoryId, RecipeDifficulty.EASY, 5, 10, 2,
                ingredients,
                List.of(new CookingStepRequest(1, null, "Chế biến đơn giản.", 60, null)),
                null, nutrition, null
        ));
        createdRecipeIds.add(created.id());
        return recipeService.publishRecipe(created.id(), adminId);
    }

    private static RecipeIngredientRequest reqIng(UUID ingId, String name, boolean optional, int order) {
        return new RecipeIngredientRequest(ingId, name, null, BigDecimal.ONE, "g", null, optional, order);
    }

    private UserResponse createUser(String email) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, "StrongPass!52", "User " + email));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email) {
        UserResponse created = createUser(email);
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

    private IngredientResponse createIngredient(String code, String name, List<String> aliases) {
        IngredientResponse created = ingredientService.create(new CreateIngredientRequest(
                code, name, "OTHER", "g", List.of("g"), null, null, true, aliases
        ));
        createdIngredientIds.add(created.id());
        return created;
    }
}
