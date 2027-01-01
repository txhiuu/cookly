package com.cookly.planner;

import com.cookly.auth.security.JwtService;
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
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.service.RecipeService;
import com.cookly.support.TestModerationLogCleanupSupport;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.planner.MealPlannerAndShoppingListIntegrationTest$SqlAuditInspector"
})
class MealPlannerAndShoppingListIntegrationTest {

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
    private UserService userService;
    @Autowired
    private CategoryService categoryService;
    @Autowired
    private IngredientService ingredientService;
    @Autowired
    private RecipeService recipeService;
    @Autowired
    private JwtService jwtService;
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
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM shopping_list_idempotency_records WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM shopping_list_items WHERE shopping_list_id IN (SELECT id FROM shopping_lists WHERE user_id = ?)", userId);
                jdbcTemplate.update("DELETE FROM shopping_lists WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM meal_plan_entries WHERE meal_plan_id IN (SELECT id FROM meal_plans WHERE user_id = ?)", userId);
                jdbcTemplate.update("DELETE FROM meal_plans WHERE user_id = ?", userId);
            }
            TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(jdbcTemplate, createdRecipeIds, createdUserIds);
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
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdIngredientIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldSupportIsoWeeklyPlannerLifecycleValidationReplaceAndConcurrentInitialization() throws Exception {
        UserResponse userA = createUser("wp53a.planner.a@cookly.vn");
        UserResponse userConcurrent = createUser("wp53a.planner.conc@cookly.vn");
        UserResponse admin = createAdmin("wp53a.planner.admin@cookly.vn");
        String tokenA = bearer(userA.id(), RoleName.USER);
        String tokenConcurrent = bearer(userConcurrent.id(), RoleName.USER);

        CategoryResponse category = createCategory("CAT53P1", "Món Chính 53");
        IngredientResponse beef = createIngredient("ING53_BEEF", "Thịt bò 53", "MEAT_SEAFOOD");
        RecipeDetailResponse publishedA = createAndPublish(admin.id(), category.id(), "RCP53_A", "Bò Lúc Lắc", 2, List.of(
                reqIng(beef.id(), null, new BigDecimal("300"), "g", false, 0)
        ));
        RecipeDetailResponse publishedB = createAndPublish(admin.id(), category.id(), "RCP53_B", "Bò Kho", 4, List.of(
                reqIng(beef.id(), null, new BigDecimal("500"), "g", false, 0)
        ));
        RecipeDetailResponse draft = recipeService.createUserRecipe(userA.id(), new CreateRecipeRequest(
                "RCP53_DRAFT", "Món Nháp 53", null, null, null, category.id(), RecipeDifficulty.EASY, 5, 10, 2,
                List.of(reqIng(beef.id(), null, new BigDecimal("100"), "g", false, 0)),
                List.of(new CookingStepRequest(1, null, "Nấu.", 60, null)), null, null, null
        ));
        createdRecipeIds.add(draft.id());
        RecipeDetailResponse pending = recipeService.createUserRecipe(userA.id(), new CreateRecipeRequest(
                "RCP53_PEND", "Món Chờ Duyệt 53", null, null, null, category.id(), RecipeDifficulty.EASY, 5, 10, 2,
                List.of(reqIng(beef.id(), null, new BigDecimal("100"), "g", false, 0)),
                List.of(new CookingStepRequest(1, null, "Nấu.", 60, null)), null, null, null
        ));
        createdRecipeIds.add(pending.id());
        recipeService.submitForReview(pending.id(), userA.id());

        RecipeDetailResponse archived = createAndPublish(admin.id(), category.id(), "RCP53_ARCH", "Món Lưu Trữ", 2, List.of(
                reqIng(beef.id(), null, new BigDecimal("100"), "g", false, 0)
        ));
        recipeService.archiveRecipe(archived.id(), admin.id());

        RecipeDetailResponse deleted = createAndPublish(admin.id(), category.id(), "RCP53_DEL", "Món Đã Xóa", 2, List.of(
                reqIng(beef.id(), null, new BigDecimal("100"), "g", false, 0)
        ));
        recipeService.softDeleteAdminRecipe(deleted.id(), admin.id());

        // Concurrent initial /current for fresh user must yield HTTP 200 and strictly 1 default plan
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch ready = new CountDownLatch(4);
            CountDownLatch start = new CountDownLatch(1);
            List<Callable<String>> callables = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                callables.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    MvcResult res = mockMvc.perform(get("/api/v1/meal-plans/current")
                                    .header(HttpHeaders.AUTHORIZATION, tokenConcurrent))
                            .andExpect(status().isOk())
                            .andReturn();
                    return objectMapper.readTree(res.getResponse().getContentAsString())
                            .path("data").path("plan").path("id").asString();
                });
            }
            List<Future<String>> futures = callables.stream().map(pool::submit).toList();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            Set<String> planIds = new HashSet<>();
            for (Future<String> future : futures) {
                planIds.add(future.get(15, TimeUnit.SECONDS));
            }
            assertThat(planIds).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        Integer concurrentDefaultCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM meal_plans WHERE user_id = ? AND is_default = TRUE AND deleted_at IS NULL",
                Integer.class,
                userConcurrent.id()
        );
        assertThat(concurrentDefaultCount).isEqualTo(1);

        // User A ISO week initialization & bounds check
        MvcResult currentRes = mockMvc.perform(get("/api/v1/meal-plans/current")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plan.defaultPlan").value(true))
                .andExpect(jsonPath("$.data.entries").isArray())
                .andExpect(jsonPath("$.data.entries").isEmpty())
                .andReturn();
        JsonNode currentNode = objectMapper.readTree(currentRes.getResponse().getContentAsString()).path("data");
        String planId = currentNode.path("plan").path("id").asString();
        LocalDate fromDate = LocalDate.parse(currentNode.path("fromDate").asString());
        LocalDate toDate = LocalDate.parse(currentNode.path("toDate").asString());
        assertThat(fromDate.getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(toDate.getDayOfWeek()).isEqualTo(DayOfWeek.SUNDAY);
        assertThat(ChronoUnit.DAYS.between(fromDate, toDate)).isEqualTo(6);

        // Validation guards: invalid range, > 31 days, 31 days OK, invalid slot, HTML XSS
        mockMvc.perform(get("/api/v1/meal-plans/{planId}/entries", planId)
                        .param("fromDate", "2026-12-10")
                        .param("toDate", "2026-12-09")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_DATE_RANGE"));

        mockMvc.perform(get("/api/v1/meal-plans/{planId}/entries", planId)
                        .param("fromDate", "2026-12-01")
                        .param("toDate", "2027-01-01")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MEAL_PLAN_TOO_LONG"));

        mockMvc.perform(get("/api/v1/meal-plans/{planId}/entries", planId)
                        .param("fromDate", "2026-12-01")
                        .param("toDate", "2026-12-31")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "SNACK", "recipeId": "%s"}
                                """.formatted(publishedA.id())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_MEAL_SLOT"));

        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "DINNER", "recipeId": "%s", "notes": "<script>alert(1)</script>"}
                                """.formatted(publishedA.id())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TEXT_INPUT"));

        // Non-public & deleted recipes must never be planned
        for (RecipeDetailResponse ineligible : List.of(draft, pending, archived)) {
            mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                            .header(HttpHeaders.AUTHORIZATION, tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"planDate": "2026-12-28", "mealSlot": "BREAKFAST", "recipeId": "%s"}
                                    """.formatted(ineligible.id())))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_PUBLIC"));
        }
        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "BREAKFAST", "recipeId": "%s"}
                                """.formatted(deleted.id())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_FOUND"));

        // Assign -> 409 conflict without replace -> 200 replace -> PATCH & DELETE
        MvcResult firstSlot = mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "LUNCH", "recipeId": "%s", "servings": 3, "notes": "Ăn trưa"}
                                """.formatted(publishedA.id())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.planDate").value("2026-12-28"))
                .andExpect(jsonPath("$.data.mealSlot").value("LUNCH"))
                .andExpect(jsonPath("$.data.servings").value(3))
                .andExpect(jsonPath("$.data.recipeAvailable").value(true))
                .andReturn();
        String entryId = objectMapper.readTree(firstSlot.getResponse().getContentAsString())
                .path("data").path("id").asString();

        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "LUNCH", "recipeId": "%s"}
                                """.formatted(publishedB.id())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("MEAL_SLOT_ALREADY_OCCUPIED"));

        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "LUNCH", "recipeId": "%s", "replaceIfOccupied": true}
                                """.formatted(publishedB.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recipeId").value(publishedB.id().toString()))
                .andExpect(jsonPath("$.data.servings").value(4));

        // Add DINNER and ensure PATCH move collision returns 409
        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "DINNER", "recipeId": "%s"}
                                """.formatted(publishedA.id())))
                .andExpect(status().isCreated());

        mockMvc.perform(patch("/api/v1/meal-plans/{planId}/entries/{entryId}", planId, entryId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "DINNER"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("MEAL_SLOT_ALREADY_OCCUPIED"));

        mockMvc.perform(patch("/api/v1/meal-plans/{planId}/entries/{entryId}", planId, entryId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"servings": 6, "clearNotes": true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.servings").value(6))
                .andExpect(jsonPath("$.data.notes").doesNotExist());

        mockMvc.perform(delete("/api/v1/meal-plans/{planId}/entries/{entryId}", planId, entryId)
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/meal-plans/{planId}/entries", planId)
                        .param("fromDate", "2026-12-28")
                        .param("toDate", "2026-12-28")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entries.length()").value(1))
                .andExpect(jsonPath("$.data.entries[0].mealSlot").value("DINNER"));
    }

    @Test
    void shouldPreserveHistoricalUnavailableEntriesBlockHardDeleteAndReportSkippedEntries() throws Exception {
        UserResponse user = createUser("wp53a.history.user@cookly.vn");
        UserResponse admin = createAdmin("wp53a.history.admin@cookly.vn");
        String token = bearer(user.id(), RoleName.USER);

        CategoryResponse category = createCategory("CAT53H", "Món Canh 53");
        IngredientResponse pork = createIngredient("ING53_PORK", "Thịt heo 53", "MEAT_SEAFOOD");
        RecipeDetailResponse availableRecipe = createAndPublish(admin.id(), category.id(), "RCP53_KEEP", "Canh Bí Đỏ", 2, List.of(
                reqIng(pork.id(), null, new BigDecimal("250"), "g", false, 0)
        ));
        RecipeDetailResponse laterArchived = createAndPublish(admin.id(), category.id(), "RCP53_GO_ARCH", "Bún Chả Hà Nội", 2, List.of(
                reqIng(pork.id(), null, new BigDecimal("400"), "g", false, 0)
        ));
        RecipeDetailResponse laterDeleted = createAndPublish(admin.id(), category.id(), "RCP53_GO_DEL", "Bún Đậu Mắm Tôm", 2, List.of(
                reqIng(pork.id(), null, new BigDecimal("350"), "g", false, 0)
        ));

        String planId = initCurrentPlanId(token);

        putSlot(token, planId, "2026-12-21", "BREAKFAST", laterArchived.id(), 2);
        putSlot(token, planId, "2026-12-21", "LUNCH", availableRecipe.id(), 2);
        putSlot(token, planId, "2026-12-22", "DINNER", laterDeleted.id(), 2);

        // Archive one and soft-delete another after planning
        recipeService.archiveRecipe(laterArchived.id(), admin.id());
        recipeService.softDeleteAdminRecipe(laterDeleted.id(), admin.id());

        // DB ON DELETE RESTRICT prevents accidental physical hard delete while referenced in meal_plan_entries
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", availableRecipe.id()))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Historical entries MUST remain visible with snapshot title + availability metadata
        MvcResult entriesRes = mockMvc.perform(get("/api/v1/meal-plans/{planId}/entries", planId)
                        .param("fromDate", "2026-12-21")
                        .param("toDate", "2026-12-22")
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entries.length()").value(3))
                .andReturn();
        JsonNode entries = objectMapper.readTree(entriesRes.getResponse().getContentAsString())
                .path("data").path("entries");
        assertThat(entries.get(0).path("recipeTitleSnapshot").asString()).isEqualTo("Bún Chả Hà Nội");
        assertThat(entries.get(0).path("recipeAvailable").asBoolean()).isFalse();
        assertThat(entries.get(0).path("unavailableReason").asString()).isEqualTo("RECIPE_ARCHIVED");
        assertThat(entries.get(1).path("recipeAvailable").asBoolean()).isTrue();
        assertThat(entries.get(2).path("recipeTitleSnapshot").asString()).isEqualTo("Bún Đậu Mắm Tôm");
        assertThat(entries.get(2).path("recipeAvailable").asBoolean()).isFalse();
        assertThat(entries.get(2).path("unavailableReason").asString()).isEqualTo("RECIPE_DELETED");

        // Generating from Dec 21-22 aggregates availableRecipe only and returns skippedEntries for the 2 unavailable entries
        MvcResult generated = mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "mealPlanId": "%s",
                                  "fromDate": "2026-12-21",
                                  "toDate": "2026-12-22",
                                  "idempotencyKey": "hist-partial-key"
                                }
                                """.formatted(planId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].quantity").value(250.0))
                .andExpect(jsonPath("$.data.skippedEntries.length()").value(2))
                .andReturn();
        JsonNode skipped = objectMapper.readTree(generated.getResponse().getContentAsString())
                .path("data").path("skippedEntries");
        assertThat(skipped.get(0).path("recipeTitleSnapshot").asString()).isEqualTo("Bún Chả Hà Nội");
        assertThat(skipped.get(0).path("reason").asString()).isEqualTo("RECIPE_ARCHIVED");
        assertThat(skipped.get(1).path("recipeTitleSnapshot").asString()).isEqualTo("Bún Đậu Mắm Tôm");
        assertThat(skipped.get(1).path("reason").asString()).isEqualTo("RECIPE_DELETED");

        // Date window with ONLY unavailable entries fails with 422 EMPTY_MEAL_PLAN_RANGE
        mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "mealPlanId": "%s",
                                  "fromDate": "2026-12-22",
                                  "toDate": "2026-12-22"
                                }
                                """.formatted(planId)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("EMPTY_MEAL_PLAN_RANGE"));
    }

    @Test
    void shouldAggregateUnitsSafelyPreserveNullAndEnforceIdempotencyUnderConcurrency() throws Exception {
        UserResponse user = createUser("wp53a.agg.user@cookly.vn");
        UserResponse admin = createAdmin("wp53a.agg.admin@cookly.vn");
        String token = bearer(user.id(), RoleName.USER);

        CategoryResponse category = createCategory("CAT53A", "Món Tổng Hợp 53");
        IngredientResponse beef = createIngredient("ING53_A_BEEF", "Thịt bò Úc", "MEAT_SEAFOOD");
        IngredientResponse fishSauce = createIngredient("ING53_A_FS", "Nước mắm", "OIL_SAUCE");
        IngredientResponse egg = createIngredient("ING53_A_EGG", "Trứng gà", "EGG_TOFU");
        IngredientResponse coconut = createIngredient("ING53_A_COCO", "Nước cốt dừa", "BEVERAGE");
        IngredientResponse scallion = createIngredient("ING53_A_SCAL", "Hành lá", "HERB");

        RecipeDetailResponse r1 = createAndPublish(admin.id(), category.id(), "RCP53_AG1", "Phở Bò", 2, List.of(
                reqIng(beef.id(), null, new BigDecimal("200"), "g", false, 0),
                reqIng(fishSauce.id(), null, new BigDecimal("200"), "ml", false, 1),
                reqIng(egg.id(), null, new BigDecimal("2"), "quả", false, 2),
                reqIng(coconut.id(), null, new BigDecimal("100"), "ml", false, 3),
                reqIng(scallion.id(), null, null, "nhánh", false, 4)
        ));
        RecipeDetailResponse r2 = createAndPublish(admin.id(), category.id(), "RCP53_AG2", "Bò Sốt Vang", 2, List.of(
                reqIng(beef.id(), null, new BigDecimal("0.5"), "kg", false, 0),      // x2 servings => 1.0 kg = 1000 g -> total 1200 g
                reqIng(fishSauce.id(), null, new BigDecimal("50"), "ml", false, 1), // x2 servings => 100 ml -> total 300 ml
                reqIng(egg.id(), null, new BigDecimal("1.5"), "quả", false, 2),   // x2 servings => 3 quả -> total 5 quả
                reqIng(coconut.id(), null, new BigDecimal("50"), "g", false, 3),    // incompatible mass -> stays separate!
                reqIng(scallion.id(), null, new BigDecimal("5"), "nhánh", false, 4) // x2 servings => 10 nhánh, must NOT merge with null!
        ));

        String planId = initCurrentPlanId(token);
        putSlot(token, planId, "2026-12-28", "LUNCH", r1.id(), 2);
        putSlot(token, planId, "2026-12-29", "DINNER", r2.id(), 4);

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        SqlAuditInspector.clear();

        String generateBody = """
                {
                  "mealPlanId": "%s",
                  "fromDate": "2026-12-28",
                  "toDate": "2026-12-29",
                  "name": "Chợ Tuần Cuối Năm",
                  "idempotencyKey": "idem-agg-2026-52"
                }
                """.formatted(planId);

        MvcResult createRes = mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(generateBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("Chợ Tuần Cuối Năm"))
                .andExpect(jsonPath("$.data.items.length()").value(7))
                .andReturn();
        List<String> executedSql = SqlAuditInspector.snapshot();
        assertThat(executedSql.size()).isLessThanOrEqualTo(25);

        JsonNode createdList = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data");
        String listId = createdList.path("id").asString();
        JsonNode items = createdList.path("items");

        JsonNode beefItem = findItem(items, "Thịt bò Úc", "MASS:g");
        assertThat(beefItem.path("quantity").decimalValue()).isEqualByComparingTo("1200.000");
        assertThat(beefItem.path("unit").asString()).isEqualTo("g");
        assertThat(beefItem.path("sourceRecipes").size()).isEqualTo(2);

        JsonNode sauceItem = findItem(items, "Nước mắm", "VOLUME:ml");
        assertThat(sauceItem.path("quantity").decimalValue()).isEqualByComparingTo("300.000");
        assertThat(sauceItem.path("unit").asString()).isEqualTo("ml");

        JsonNode eggItem = findItem(items, "Trứng gà", "EXACT:qua");
        assertThat(eggItem.path("quantity").decimalValue()).isEqualByComparingTo("5.000");

        // Incompatible mass vs volume for Nước cốt dừa remain distinct rows
        JsonNode cocoMl = findItem(items, "Nước cốt dừa", "VOLUME:ml");
        JsonNode cocoG = findItem(items, "Nước cốt dừa", "MASS:g");
        assertThat(cocoMl.path("quantity").decimalValue()).isEqualByComparingTo("100.000");
        assertThat(cocoG.path("quantity").decimalValue()).isEqualByComparingTo("100.000");

        // NULL quantity stays NULL and never merges into quantified 10 nhánh
        JsonNode scallionNull = findItem(items, "Hành lá", "UNQUANTIFIED:nhanh");
        JsonNode scallionQuant = findItem(items, "Hành lá", "EXACT:nhanh");
        assertThat(scallionNull.path("quantity").isNull()).isTrue();
        assertThat(scallionQuant.path("quantity").decimalValue()).isEqualByComparingTo("10.000");

        // Same key + same payload replays 200 OK with same listId
        mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(generateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(listId));

        // Same key + altered payload rejected 409 IDEMPOTENCY_KEY_PAYLOAD_MISMATCH
        mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "mealPlanId": "%s",
                                  "fromDate": "2026-12-28",
                                  "toDate": "2026-12-29",
                                  "name": "Tên Bị Đổi",
                                  "idempotencyKey": "idem-agg-2026-52"
                                }
                                """.formatted(planId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_PAYLOAD_MISMATCH"));

        // Concurrent double-submit under the same idempotencyKey creates strictly ONE shopping list
        String raceBody = """
                {
                  "mealPlanId": "%s",
                  "fromDate": "2026-12-28",
                  "toDate": "2026-12-29",
                  "name": "Chợ Race Check",
                  "idempotencyKey": "idem-race-key-53"
                }
                """.formatted(planId);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch ready = new CountDownLatch(4);
            CountDownLatch start = new CountDownLatch(1);
            List<Callable<String>> tasks = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                tasks.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    MvcResult res = mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                                    .header(HttpHeaders.AUTHORIZATION, token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(raceBody))
                            .andReturn();
                    int code = res.getResponse().getStatus();
                    assertThat(code).isIn(200, 201);
                    return objectMapper.readTree(res.getResponse().getContentAsString())
                            .path("data").path("id").asString();
                });
            }
            List<Future<String>> futures = tasks.stream().map(pool::submit).toList();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            Set<String> returnedIds = new HashSet<>();
            for (Future<String> future : futures) {
                returnedIds.add(future.get(15, TimeUnit.SECONDS));
            }
            assertThat(returnedIds).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        Integer raceListCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM shopping_lists WHERE user_id = ? AND name = 'Chợ Race Check' AND deleted_at IS NULL",
                Integer.class,
                user.id()
        );
        assertThat(raceListCount).isEqualTo(1);
    }

    @Test
    void shouldReconcileExplicitRegenerationPreservingManualCheckedHistoryAndStaleItems() throws Exception {
        UserResponse user = createUser("wp53a.regen.user@cookly.vn");
        UserResponse admin = createAdmin("wp53a.regen.admin@cookly.vn");
        String token = bearer(user.id(), RoleName.USER);

        CategoryResponse category = createCategory("CAT53R", "Món Gia Đình 53");
        IngredientResponse beef = createIngredient("ING53_R_BEEF", "Thịt bò thăn", "MEAT_SEAFOOD");
        IngredientResponse carrot = createIngredient("ING53_R_CAR", "Cà rốt", "VEGETABLE");
        IngredientResponse shrimp = createIngredient("ING53_R_SHR", "Tôm sú", "MEAT_SEAFOOD");
        IngredientResponse soySauce = createIngredient("ING53_R_SOY", "Nước tương", "OIL_SAUCE");
        IngredientResponse salmon = createIngredient("ING53_R_SAL", "Cá hồi", "MEAT_SEAFOOD");

        RecipeDetailResponse rKeep = createAndPublish(admin.id(), category.id(), "RCP53_RK", "Bò Hầm Cà Rốt", 2, List.of(
                reqIng(beef.id(), null, new BigDecimal("300"), "g", false, 0),
                reqIng(carrot.id(), null, new BigDecimal("150"), "g", false, 1)
        ));
        RecipeDetailResponse rRemoved = createAndPublish(admin.id(), category.id(), "RCP53_RR", "Tôm Rim Nước Tương", 2, List.of(
                reqIng(shrimp.id(), null, new BigDecimal("250"), "g", false, 0),
                reqIng(soySauce.id(), null, new BigDecimal("30"), "ml", false, 1)
        ));
        RecipeDetailResponse rAdded = createAndPublish(admin.id(), category.id(), "RCP53_RA", "Cá Hồi Áp Chảo", 2, List.of(
                reqIng(salmon.id(), null, new BigDecimal("200"), "g", false, 0)
        ));

        String planId = initCurrentPlanId(token);
        putSlot(token, planId, "2026-12-28", "BREAKFAST", rKeep.id(), 2);
        String removedSlotId = putSlotAndReturnId(token, planId, "2026-12-28", "LUNCH", rRemoved.id(), 2);

        MvcResult genRes = mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mealPlanId": "%s", "fromDate": "2026-12-28", "toDate": "2026-12-29", "name": "Đi Chợ Regen"}
                                """.formatted(planId)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode initialList = objectMapper.readTree(genRes.getResponse().getContentAsString()).path("data");
        String listId = initialList.path("id").asString();
        JsonNode initialItems = initialList.path("items");

        String beefItemId = findItem(initialItems, "Thịt bò thăn", "MASS:g").path("id").asString();
        String shrimpItemId = findItem(initialItems, "Tôm sú", "MASS:g").path("id").asString();
        String soyItemId = findItem(initialItems, "Nước tương", "VOLUME:ml").path("id").asString();

        // Add manual item & toggle/edit
        MvcResult manualRes = mockMvc.perform(post("/api/v1/shopping-lists/{listId}/items", listId)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientName": "Khăn giấy bếp", "ingredientGroup": "OTHER", "quantity": 2, "unit": "cuộn"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.itemSource").value("MANUAL"))
                .andExpect(jsonPath("$.data.isChecked").value(false))
                .andReturn();
        String manualItemId = objectMapper.readTree(manualRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        // Editing GENERATED fields must be rejected 400
        mockMvc.perform(patch("/api/v1/shopping-lists/{listId}/items/{itemId}", listId, beefItemId)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientName": "Đổi tên", "quantity": 999}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Check kept GENERATED (isChecked JSON property verified!), removed GENERATED (via checked alias), and MANUAL item
        mockMvc.perform(patch("/api/v1/shopping-lists/{listId}/items/{itemId}", listId, beefItemId)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"isChecked": true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isChecked").value(true));

        mockMvc.perform(patch("/api/v1/shopping-lists/{listId}/items/{itemId}", listId, shrimpItemId)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"checked": true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isChecked").value(true));

        mockMvc.perform(patch("/api/v1/shopping-lists/{listId}/items/{itemId}", listId, manualItemId)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"isChecked": true, "quantity": 3}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isChecked").value(true))
                .andExpect(jsonPath("$.data.quantity").value(3.0));

        // Update meal plan: remove LUNCH (rRemoved), bump BREAKFAST servings to 4 (double beef/carrot), add DINNER (rAdded)
        mockMvc.perform(delete("/api/v1/meal-plans/{planId}/entries/{entryId}", planId, removedSlotId)
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-28", "mealSlot": "BREAKFAST", "recipeId": "%s", "servings": 4, "replaceIfOccupied": true}
                                """.formatted(rKeep.id())))
                .andExpect(status().isOk());
        putSlot(token, planId, "2026-12-29", "DINNER", rAdded.id(), 2);

        // Explicit regeneration
        MvcResult regenRes = mockMvc.perform(post("/api/v1/shopping-lists/{listId}/regenerate", listId)
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.staleItemsCount").value(1))
                .andReturn();
        JsonNode regenItems = objectMapper.readTree(regenRes.getResponse().getContentAsString())
                .path("data").path("items");

        // Manual item untouched & checked
        JsonNode manualAfter = findItemById(regenItems, manualItemId);
        assertThat(manualAfter.path("itemSource").asString()).isEqualTo("MANUAL");
        assertThat(manualAfter.path("sourceStatus").asString()).isEqualTo("ACTIVE");
        assertThat(manualAfter.path("isChecked").asBoolean()).isTrue();
        assertThat(manualAfter.path("quantity").decimalValue()).isEqualByComparingTo("3.000");

        // Kept checked GENERATED item updated quantity (300 -> 600) while preserving isChecked=true
        JsonNode beefAfter = findItem(regenItems, "Thịt bò thăn", "MASS:g");
        assertThat(beefAfter.path("quantity").decimalValue()).isEqualByComparingTo("600.000");
        assertThat(beefAfter.path("isChecked").asBoolean()).isTrue();
        assertThat(beefAfter.path("sourceStatus").asString()).isEqualTo("ACTIVE");

        // Newly added item appears active & unchecked
        JsonNode salmonAfter = findItem(regenItems, "Cá hồi", "MASS:g");
        assertThat(salmonAfter.path("quantity").decimalValue()).isEqualByComparingTo("200.000");
        assertThat(salmonAfter.path("isChecked").asBoolean()).isFalse();

        // Unchecked orphaned Nước tương removed
        assertThat(findOptionalItemById(regenItems, soyItemId)).isNull();

        // Checked orphaned Tôm sú retained as STALE_FROM_PLAN
        JsonNode shrimpStale = findItemById(regenItems, shrimpItemId);
        assertThat(shrimpStale.path("sourceStatus").asString()).isEqualTo("STALE_FROM_PLAN");
        assertThat(shrimpStale.path("isChecked").asBoolean()).isTrue();

        // Explicit delete of stale item works
        mockMvc.perform(delete("/api/v1/shopping-lists/{listId}/items/{itemId}", listId, shrimpItemId)
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());

        // Regenerating a manual-only shopping list returns 422 MEAL_PLAN_LINK_REQUIRED
        MvcResult manualListRes = mockMvc.perform(post("/api/v1/shopping-lists")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Danh sách tự tạo"}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String manualListId = objectMapper.readTree(manualListRes.getResponse().getContentAsString())
                .path("data").path("id").asString();
        mockMvc.perform(post("/api/v1/shopping-lists/{listId}/regenerate", manualListId)
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("MEAL_PLAN_LINK_REQUIRED"));

        // Soft-delete list removes it from list/detail endpoints
        mockMvc.perform(delete("/api/v1/shopping-lists/{listId}", listId)
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/shopping-lists/{listId}", listId)
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SHOPPING_LIST_NOT_FOUND"));
    }

    @Test
    void shouldRejectUnauthenticatedAndCrossUserIdorAccessOnAllPlannerAndShoppingEndpoints() throws Exception {
        UserResponse owner = createUser("wp53a.idor.owner@cookly.vn");
        UserResponse attacker = createUser("wp53a.idor.attacker@cookly.vn");
        UserResponse admin = createAdmin("wp53a.idor.admin@cookly.vn");
        String ownerToken = bearer(owner.id(), RoleName.USER);
        String attackerToken = bearer(attacker.id(), RoleName.USER);

        CategoryResponse category = createCategory("CAT53I", "Món IDOR 53");
        IngredientResponse ing = createIngredient("ING53_I_FISH", "Cá thu 53", "MEAT_SEAFOOD");
        RecipeDetailResponse recipe = createAndPublish(admin.id(), category.id(), "RCP53_IDOR", "Cá Thu Kho", 2, List.of(
                reqIng(ing.id(), null, new BigDecimal("300"), "g", false, 0)
        ));

        // Unauthenticated
        mockMvc.perform(get("/api/v1/meal-plans/current")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/shopping-lists")).andExpect(status().isUnauthorized());

        String ownerPlanId = initCurrentPlanId(ownerToken);
        String ownerEntryId = putSlotAndReturnId(ownerToken, ownerPlanId, "2026-12-28", "LUNCH", recipe.id(), 2);

        MvcResult listRes = mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mealPlanId": "%s", "fromDate": "2026-12-28", "toDate": "2026-12-28"}
                                """.formatted(ownerPlanId)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode ownerList = objectMapper.readTree(listRes.getResponse().getContentAsString()).path("data");
        String ownerListId = ownerList.path("id").asString();
        String ownerItemId = ownerList.path("items").get(0).path("id").asString();

        // Cross-user IDOR on Meal Planner -> all 403 FORBIDDEN
        mockMvc.perform(get("/api/v1/meal-plans/{planId}/entries", ownerPlanId)
                        .param("fromDate", "2026-12-28").param("toDate", "2026-12-28")
                        .header(HttpHeaders.AUTHORIZATION, attackerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));
        mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", ownerPlanId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "2026-12-29", "mealSlot": "DINNER", "recipeId": "%s"}
                                """.formatted(recipe.id())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));
        mockMvc.perform(patch("/api/v1/meal-plans/{planId}/entries/{entryId}", ownerPlanId, ownerEntryId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"servings": 9}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/meal-plans/{planId}/entries/{entryId}", ownerPlanId, ownerEntryId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken))
                .andExpect(status().isForbidden());

        // Cross-user IDOR on Shopping List -> all 403 FORBIDDEN
        mockMvc.perform(post("/api/v1/shopping-lists/generate-from-meal-plan")
                        .header(HttpHeaders.AUTHORIZATION, attackerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mealPlanId": "%s", "fromDate": "2026-12-28", "toDate": "2026-12-28"}
                                """.formatted(ownerPlanId)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/shopping-lists/{listId}", ownerListId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/shopping-lists/{listId}/regenerate", ownerListId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/shopping-lists/{listId}/items", ownerListId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ingredientName": "Bánh mì", "quantity": 1, "unit": "ổ"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/shopping-lists/{listId}/items/{itemId}", ownerListId, ownerItemId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"isChecked": true}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/shopping-lists/{listId}/items/{itemId}", ownerListId, ownerItemId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/shopping-lists/{listId}", ownerListId)
                        .header(HttpHeaders.AUTHORIZATION, attackerToken))
                .andExpect(status().isForbidden());

        // Owner's data remains untouched
        mockMvc.perform(get("/api/v1/shopping-lists/{listId}", ownerListId)
                        .header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].isChecked").value(false));
    }

    private String initCurrentPlanId(String token) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/meal-plans/current")
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("plan").path("id").asString();
    }

    private void putSlot(String token, String planId, String date, String slot, UUID recipeId, int servings) throws Exception {
        putSlotAndReturnId(token, planId, date, slot, recipeId, servings);
    }

    private String putSlotAndReturnId(String token, String planId, String date, String slot, UUID recipeId, int servings) throws Exception {
        MvcResult res = mockMvc.perform(put("/api/v1/meal-plans/{planId}/slots", planId)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"planDate": "%s", "mealSlot": "%s", "recipeId": "%s", "servings": %d}
                                """.formatted(date, slot, recipeId, servings)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("id").asString();
    }

    private static JsonNode findItem(JsonNode items, String ingredientName, String canonicalUnitKey) {
        for (JsonNode item : items) {
            if (ingredientName.equals(item.path("ingredientName").asString())
                    && canonicalUnitKey.equals(item.path("canonicalUnitKey").asString())) {
                return item;
            }
        }
        throw new AssertionError("Missing item " + ingredientName + " with unit key " + canonicalUnitKey + " in " + items);
    }

    private static JsonNode findItemById(JsonNode items, String id) {
        JsonNode found = findOptionalItemById(items, id);
        if (found == null) {
            throw new AssertionError("Missing item id=" + id + " in " + items);
        }
        return found;
    }

    private static JsonNode findOptionalItemById(JsonNode items, String id) {
        for (JsonNode item : items) {
            if (id.equals(item.path("id").asString())) {
                return item;
            }
        }
        return null;
    }

    private String bearer(UUID userId, RoleName role) {
        return "Bearer " + jwtService.generateAccessToken(userId, Set.of(role));
    }

    private RecipeDetailResponse createAndPublish(
            UUID adminId,
            UUID categoryId,
            String code,
            String title,
            int servings,
            List<RecipeIngredientRequest> ingredients
    ) {
        RecipeDetailResponse created = recipeService.createAdminRecipe(adminId, new CreateRecipeRequest(
                code, title, null, null, null, categoryId, RecipeDifficulty.EASY, 5, 10, servings,
                ingredients,
                List.of(new CookingStepRequest(1, null, "Chế biến đơn giản.", 60, null)),
                null, null, null
        ));
        createdRecipeIds.add(created.id());
        return recipeService.publishRecipe(created.id(), adminId);
    }

    private static RecipeIngredientRequest reqIng(UUID ingId, String name, BigDecimal qty, String unit, boolean optional, int order) {
        return new RecipeIngredientRequest(ingId, name, null, qty, unit, null, optional, order);
    }

    private UserResponse createUser(String email) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, "StrongPass!53", "User " + email));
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

    private IngredientResponse createIngredient(String code, String name, String group) {
        IngredientResponse created = ingredientService.create(new CreateIngredientRequest(
                code, name, group, "g", List.of("g", "kg", "ml", "l", "quả", "nhánh"), null, null, true
        ));
        createdIngredientIds.add(created.id());
        return created;
    }
}
