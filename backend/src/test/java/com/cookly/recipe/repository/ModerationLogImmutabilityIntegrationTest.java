package com.cookly.recipe.repository;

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
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.ModerationAction;
import com.cookly.recipe.entity.ModerationLog;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.service.RecipeService;
import com.cookly.support.TestModerationLogCleanupSupport;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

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
class ModerationLogImmutabilityIntegrationTest {

    private static final String TEST_PASSWORD = "StrongPass!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RecipeService recipeService;

    @Autowired
    private ModerationLogRepository moderationLogRepository;

    @Autowired
    private RecipeRepository recipeRepository;

    @Autowired
    private UserService userService;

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

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(
                    jdbcTemplate,
                    createdRecipeIds,
                    createdUserIds
            );
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", recipeId);
            }
            for (UUID categoryId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", categoryId);
            }
            for (UUID ingredientId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingredientId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdRecipeIds.clear();
        createdCategoryIds.clear();
        createdIngredientIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldEnforceDatabaseLevelImmutabilityFkRetentionChecksumsAndFullLifecycleRetention() throws Exception {
        // 1. Verify Flyway V1-V7 checksums unchanged and V8 applied cleanly
        List<Map<String, Object>> flywayRows = jdbcTemplate.queryForList(
                "SELECT version, checksum, success FROM flyway_schema_history ORDER BY installed_rank"
        );
        Map<String, Integer> checksumByVersion = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : flywayRows) {
            assertThat(row.get("success")).isEqualTo(true);
            checksumByVersion.put((String) row.get("version"), ((Number) row.get("checksum")).intValue());
        }
        assertThat(checksumByVersion).containsEntry("1", -156351858);
        assertThat(checksumByVersion).containsEntry("2", 390837688);
        assertThat(checksumByVersion).containsEntry("3", 1245563956);
        assertThat(checksumByVersion).containsEntry("4", 1657035196);
        assertThat(checksumByVersion).containsEntry("5", -513256197);
        assertThat(checksumByVersion).containsEntry("6", -2124284205);
        assertThat(checksumByVersion).containsEntry("7", -167999580);
        assertThat(checksumByVersion).containsKey("8");

        // 2. Verify pg_constraint ON DELETE RESTRICT ('r') and enabled SECURITY INVOKER safe search_path trigger
        Map<String, String> fkDeleteTypes = new java.util.HashMap<>();
        jdbcTemplate.query(
                """
                SELECT conname, confdeltype::text AS del_type
                FROM pg_constraint
                WHERE conrelid = 'moderation_logs'::regclass AND contype = 'f'
                """,
                rs -> {
                    fkDeleteTypes.put(rs.getString("conname"), rs.getString("del_type"));
                }
        );
        assertThat(fkDeleteTypes)
                .containsEntry("fk_moderation_logs_recipe", "r")
                .containsEntry("fk_moderation_logs_actor", "r");

        Map<String, Object> triggerMeta = jdbcTemplate.queryForMap(
                """
                SELECT t.tgenabled::text AS enabled, p.prosecdef AS secdef, array_to_string(p.proconfig, ',') AS cfg
                FROM pg_trigger t
                JOIN pg_proc p ON p.oid = t.tgfoid
                WHERE t.tgrelid = 'moderation_logs'::regclass
                  AND t.tgname = 'trg_moderation_logs_immutable'
                  AND NOT t.tgisinternal
                """
        );
        assertThat(triggerMeta.get("enabled")).isEqualTo("O");
        assertThat(triggerMeta.get("secdef")).isEqualTo(false);
        assertThat(String.valueOf(triggerMeta.get("cfg"))).contains("search_path=pg_catalog");

        // 3. Seed actor, author, catalog & recipe lifecycle generating all 9 business moderation actions
        UserResponse admin = createAdmin("imm.admin@cookly.vn", "Immutable Admin");
        UserResponse author = createUser("imm.author@cookly.vn", "Immutable Author");
        UserResponse logOnlyActor = createUser("imm.logactor@cookly.vn", "Log Actor");
        CategoryResponse category = createCategory("IMM_CAT", "Món Hấp");
        IngredientResponse fish = createIngredient("IMM_FISH", "Cá lóc");
        String adminToken = login(admin.email());

        RecipeDetailResponse created = recipeService.createUserRecipe(
                author.id(),
                new CreateRecipeRequest(
                        "RCP-IMM-001",
                        "Cá Hấp Bầu",
                        null,
                        "Thanh đạm",
                        "Món truyền thống",
                        category.id(),
                        RecipeDifficulty.EASY,
                        15,
                        25,
                        2,
                        List.of(new RecipeIngredientRequest(fish.id(), null, null, new BigDecimal("500.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Hấp cá", "Hấp chín trong 25 phút.", 1500, null)),
                        null,
                        null,
                        null
                )
        );
        createdRecipeIds.add(created.id());

        RecipeDetailResponse edited = recipeService.updateUserRecipe(
                created.id(),
                author.id(),
                new UpdateRecipeRequest(
                        "Cá Hấp Bầu Truyền Thống",
                        null,
                        "Thanh đạm chuẩn vị",
                        "Món truyền thống gia đình",
                        category.id(),
                        RecipeDifficulty.EASY,
                        15,
                        25,
                        2,
                        List.of(new RecipeIngredientRequest(fish.id(), null, null, new BigDecimal("550.000"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Hấp cá", "Hấp cá với bầu non trong 25 phút.", 1500, null)),
                        null,
                        null,
                        null,
                        created.version()
                )
        );
        recipeService.submitForReview(created.id(), author.id());
        recipeService.rejectRecipe(created.id(), admin.id(), new RejectRecipeRequest("Bổ sung bước sơ chế gừng"));
        recipeService.submitForReview(created.id(), author.id());
        recipeService.publishRecipe(created.id(), admin.id());

        // Archive -> preserves history + appends ARCHIVE
        recipeService.archiveRecipe(created.id(), admin.id());
        // Unarchive -> preserves history + appends UNARCHIVE
        recipeService.unarchiveRecipe(created.id(), admin.id());
        // Soft-delete -> preserves history + appends SOFT_DELETE
        recipeService.softDeleteAdminRecipe(created.id(), admin.id());

        // Moderation history endpoint MUST stay readable while recipe is soft-deleted
        mockMvc.perform(get("/api/v1/admin/recipes/{id}/moderation-logs", created.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.totalElements").value(9));

        // Restore -> preserves history (including SOFT_DELETE & REJECT) + appends RESTORE
        recipeService.restoreRecipe(created.id(), admin.id());

        // 4. Direct SQL INSERT into moderation_logs succeeds normally (referencing logOnlyActor who is not author/reviewer on recipe)
        UUID directLogId = UUID.randomUUID();
        int insertedRows = jdbcTemplate.update(
                """
                INSERT INTO moderation_logs (id, recipe_id, actor_id, action, from_status, to_status, reason, created_at)
                VALUES (?, ?, ?, 'EDIT', 'DRAFT', 'DRAFT', 'Direct SQL append verification', ?)
                """,
                directLogId,
                created.id(),
                logOnlyActor.id(),
                Timestamp.from(Instant.now())
        );
        assertThat(insertedRows).isEqualTo(1);

        Page<ModerationLog> allLogs = moderationLogRepository.findAllByRecipeIdOrderByCreatedAtDescIdDesc(
                created.id(),
                PageRequest.of(0, 50)
        );
        assertThat(allLogs.getTotalElements()).isEqualTo(11L);
        assertThat(allLogs.getContent())
                .extracting(ModerationLog::getAction)
                .contains(
                        ModerationAction.CREATE,
                        ModerationAction.EDIT,
                        ModerationAction.SUBMIT_REVIEW,
                        ModerationAction.REJECT,
                        ModerationAction.PUBLISH,
                        ModerationAction.ARCHIVE,
                        ModerationAction.UNARCHIVE,
                        ModerationAction.SOFT_DELETE,
                        ModerationAction.RESTORE
                );

        // 5. UPDATE on moderation_logs MUST be rejected by trigger; row MUST remain untouched
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE moderation_logs SET reason = 'Tampered', to_status = 'REJECTED' WHERE id = ?",
                directLogId
        ))
                .isInstanceOf(DataAccessException.class)
                .satisfies(ex -> assertThat(rootMessage(ex)).contains("append-only and immutable"));

        Map<String, Object> unchangedRow = jdbcTemplate.queryForMap(
                "SELECT action, to_status, reason FROM moderation_logs WHERE id = ?",
                directLogId
        );
        assertThat(unchangedRow.get("action")).isEqualTo("EDIT");
        assertThat(unchangedRow.get("to_status")).isEqualTo("DRAFT");
        assertThat(unchangedRow.get("reason")).isEqualTo("Direct SQL append verification");

        // 6. DELETE on moderation_logs MUST be rejected by trigger; total count MUST remain intact
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM moderation_logs WHERE id = ?", directLogId))
                .isInstanceOf(DataAccessException.class)
                .satisfies(ex -> assertThat(rootMessage(ex)).contains("append-only and immutable"));

        Integer logCountAfterDeleteAttempt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM moderation_logs WHERE recipe_id = ?",
                Integer.class,
                created.id()
        );
        assertThat(logCountAfterDeleteAttempt).isEqualTo(11);

        // 7. Physical DELETE of Recipe with moderation_logs MUST be rejected by fk_moderation_logs_recipe ON DELETE RESTRICT
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", created.id()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(ex -> assertThat(rootMessage(ex)).contains("fk_moderation_logs_recipe"));
        assertThat(recipeRepository.existsById(created.id())).isTrue();

        // 8. Physical DELETE of Actor user with moderation_logs MUST be rejected specifically by fk_moderation_logs_actor ON DELETE RESTRICT
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM users WHERE id = ?", logOnlyActor.id()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(ex -> assertThat(rootMessage(ex)).contains("fk_moderation_logs_actor"));

        // 9. Confirm no REST endpoint permits UPDATE or DELETE on moderation history
        mockMvc.perform(delete("/api/v1/admin/recipes/{id}/moderation-logs", created.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(put("/api/v1/admin/recipes/{id}/moderation-logs", created.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/moderation-logs", created.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isMethodNotAllowed());

        assertThat(edited.id()).isEqualTo(created.id());
        assertThat(RecipeStatus.ARCHIVED).isNotNull();
    }

    private static String rootMessage(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor.getCause() != null) {
            cursor = cursor.getCause();
        }
        return cursor.getMessage() == null ? "" : cursor.getMessage();
    }

    private String login(String email) throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Client-Platform", "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + TEST_PASSWORD + "\",\"devicePlatform\":\"IOS\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .path("data")
                .path("accessToken")
                .asString();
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

    private IngredientResponse createIngredient(String code, String name) {
        IngredientResponse created = ingredientService.create(
                new CreateIngredientRequest(code, name, "MEAT_SEAFOOD", "g", List.of("g"), null, null, true)
        );
        createdIngredientIds.add(created.id());
        return created;
    }
}
