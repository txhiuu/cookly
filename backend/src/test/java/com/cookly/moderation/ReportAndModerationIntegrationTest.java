package com.cookly.moderation;

import com.cookly.auth.security.JwtService;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.community.dto.CommunityCommentResponse;
import com.cookly.community.dto.CommunityPostResponse;
import com.cookly.community.dto.CreateCommunityCommentRequest;
import com.cookly.community.dto.CreateCommunityPostRequest;
import com.cookly.community.service.CommunityService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.interaction.dto.CreateRecipeCommentRequest;
import com.cookly.interaction.dto.CreateRecipeReviewRequest;
import com.cookly.interaction.dto.RecipeCommentResponse;
import com.cookly.interaction.dto.RecipeReviewResponse;
import com.cookly.interaction.service.CommentService;
import com.cookly.interaction.service.ReviewService;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.hikari.maximum-pool-size=10"
})
class ReportAndModerationIntegrationTest {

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
    private ReviewService reviewService;
    @Autowired
    private CommentService commentService;
    @Autowired
    private CommunityService communityService;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdPostIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            TestModerationLogCleanupSupport.deleteReportsAndLogsForActors(jdbcTemplate, createdUserIds);
            TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(jdbcTemplate, createdRecipeIds, createdUserIds);
            for (UUID postId : createdPostIds) {
                jdbcTemplate.update("DELETE FROM community_post_comments WHERE post_id = ?", postId);
                jdbcTemplate.update("DELETE FROM community_post_images WHERE post_id = ?", postId);
                jdbcTemplate.update("DELETE FROM community_posts WHERE id = ?", postId);
            }
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM community_post_comments WHERE post_id IN (SELECT id FROM community_posts WHERE recipe_id = ?)", recipeId);
                jdbcTemplate.update("DELETE FROM community_posts WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM comments WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM reviews WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM favorites WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipe_engagement_stats WHERE recipe_id = ?", recipeId);
                jdbcTemplate.update("DELETE FROM recipes WHERE id = ?", recipeId);
            }
            for (UUID ingredientId : createdIngredientIds) {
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
        createdPostIds.clear();
        createdRecipeIds.clear();
        createdIngredientIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldHandleAllFiveReportTargetsEvidencePreservationNoCooldownAdminTriageAndReviewRestore() throws Exception {
        UserResponse author = createUser("wp51b.mod.author@cookly.vn", "mod_author", "Author M");
        UserResponse reviewer = createUser("wp51b.mod.rev@cookly.vn", "mod_reviewer", "Reviewer M");
        UserResponse commenter = createUser("wp51b.mod.cmt@cookly.vn", "mod_cmt", "Commenter M");
        UserResponse reporter = createUser("wp51b.mod.rep@cookly.vn", "mod_reporter", "Reporter M");
        UserResponse admin = createAdmin("wp51b.mod.admin@cookly.vn", "Admin M");

        String authorToken = bearer(author.id(), Set.of(RoleName.USER));
        String reviewerToken = bearer(reviewer.id(), Set.of(RoleName.USER));
        String reporterToken = bearer(reporter.id(), Set.of(RoleName.USER));
        String adminToken = bearer(admin.id(), Set.of(RoleName.USER, RoleName.ADMIN));

        CategoryResponse category = createCategory("CAT51RM", "Món Nướng");
        IngredientResponse ingredient = createIngredient("ING51RM", "Sườn Heo", "g", List.of("g"));

        RecipeDetailResponse recipe1 = publishRecipe(author, admin, category, ingredient, "REC-51RM-1", "Sườn Nướng Mật Ong");
        RecipeDetailResponse recipe2 = publishRecipe(author, admin, category, ingredient, "REC-51RM-2", "Cơm Tấm Sườn");
        long recipe1VersionBefore = recipe1.version();

        RecipeReviewResponse review = reviewService.createReview(
                recipe1.id(),
                reviewer.id(),
                new CreateRecipeReviewRequest(2, "Thịt bị mặn quá, khó ăn!")
        );
        RecipeReviewResponse reviewToDelete = reviewService.createReview(
                recipe1.id(),
                commenter.id(),
                new CreateRecipeReviewRequest(4, "Khá ổn")
        );
        RecipeCommentResponse rootComment = commentService.createComment(
                recipe1.id(),
                commenter.id(),
                new CreateRecipeCommentRequest("Bình luận gốc gây tranh cãi", null)
        );
        commentService.createComment(
                recipe1.id(),
                author.id(),
                new CreateRecipeCommentRequest("Trả lời lịch sự bên dưới", rootComment.id())
        );

        CommunityPostResponse post = communityService.createPost(
                commenter.id(),
                false,
                new CreateCommunityPostRequest(recipe1.id(), "Mẻ sườn tối qua", "Nướng hơi quá tay", List.of())
        );
        createdPostIds.add(post.id());

        CommunityCommentResponse commComment = communityService.createPostComment(
                post.id(),
                reviewer.id(),
                new CreateCommunityCommentRequest("Bình luận cộng đồng vi phạm", null)
        );

        // 1. RBAC & Evidence Isolation: GUEST (401) and USER (403) cannot access admin moderation/evidence endpoints
        mockMvc.perform(get("/api/v1/admin/moderation/reports"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/moderation/reports")
                        .header(HttpHeaders.AUTHORIZATION, reporterToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/moderation/reviews/{id}", review.id()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/moderation/reviews/{id}", review.id())
                        .header(HttpHeaders.AUTHORIZATION, reporterToken))
                .andExpect(status().isForbidden());

        // 2. Self-report blocked (422 SELF_REPORT_NOT_ALLOWED)
        mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, reviewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"targetType": "REVIEW", "targetId": "%s", "reasonType": "SPAM"}
                                """.formatted(review.id())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("SELF_REPORT_NOT_ALLOWED"));

        // 3. Report REVIEW -> succeeds (201) and DOES NOT auto-hide review or subtract rating (BR-51-04)
        MvcResult revRepRes = mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, reporterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "REVIEW",
                                  "targetId": "%s",
                                  "reasonType": "OFFENSIVE_LANGUAGE",
                                  "reasonDetail": "Ngôn từ xúc phạm"
                                }
                                """.formatted(review.id())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andReturn();
        UUID reviewReportId = UUID.fromString(objectMapper.readTree(revRepRes.getResponse().getContentAsString())
                .path("data").path("id").asString());

        // Duplicate open report rejected (409 REPORT_ALREADY_OPEN)
        mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, reporterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"targetType": "REVIEW", "targetId": "%s", "reasonType": "SPAM"}
                                """.formatted(review.id())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("REPORT_ALREADY_OPEN"));

        // Verify review STILL visible and engagement stats STILL avg=(2+4)/2=3.00, count=2
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", recipe1.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.reviewCount").value(2))
                .andExpect(jsonPath("$.data.summary.averageRating").value(3.0));

        // 4. Report RECIPE (recipe2), COMMENT, COMMUNITY_COMMENT, COMMUNITY_POST
        UUID commentReportId = createReport(reporterToken, "COMMENT", rootComment.id(), "ABUSE_HARASSMENT", "Chụp snapshot trước khi xóa");
        UUID commCommentReportId = createReport(reporterToken, "COMMUNITY_COMMENT", commComment.id(), "SPAM", null);
        UUID postReportId = createReport(reporterToken, "COMMUNITY_POST", post.id(), "INAPPROPRIATE_IMAGE", null);
        UUID recipeReportId = createReport(reporterToken, "RECIPE", recipe2.id(), "INCORRECT_RECIPE_INFO", "Sai công thức");

        // Evidence Preservation Check: User deletes reported rootComment -> becomes DELETED_PLACEHOLDER (DB content NULL),
        // Guest GET /comments hides text/author, YET Admin GET /admin/moderation/reports/{commentReportId} STILL preserves original evidence!
        commentService.deleteComment(rootComment.id(), commenter.id());
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/comments", recipe1.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].placeholder").value(true))
                .andExpect(jsonPath("$.data[0].content").value(nullValue()))
                .andExpect(jsonPath("$.data[0].author").value(nullValue()))
                .andExpect(jsonPath("$.data[0].replies[0].content").value("Trả lời lịch sự bên dưới"));

        mockMvc.perform(get("/api/v1/admin/moderation/reports/{id}", commentReportId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/moderation/reports/{id}", commentReportId)
                        .header(HttpHeaders.AUTHORIZATION, reporterToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/moderation/reports/{id}", commentReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targetContentSnapshot").value("Bình luận gốc gây tranh cãi"))
                .andExpect(jsonPath("$.data.targetAuthor.id").value(commenter.id().toString()))
                .andExpect(jsonPath("$.data.currentTargetState").value("DELETED_PLACEHOLDER"));

        // Evidence Preservation across post-report target EDIT:
        // Author edits commComment AFTER commCommentReportId was submitted -> report preserves original snapshot!
        communityService.updatePostComment(
                commComment.id(),
                reviewer.id(),
                new com.cookly.community.dto.UpdateCommunityCommentRequest("Bình luận đã tự sửa sau khi bị tố cáo", 0L)
        );
        mockMvc.perform(get("/api/v1/admin/moderation/reports/{id}", commCommentReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targetContentSnapshot").value("Bình luận cộng đồng vi phạm"))
                .andExpect(jsonPath("$.data.currentTargetContent").value("Bình luận đã tự sửa sau khi bị tố cáo"))
                .andExpect(jsonPath("$.data.targetAuthor.id").value(reviewer.id().toString()));

        // 5. FIFO Queue ordering check
        mockMvc.perform(get("/api/v1/admin/moderation/reports")
                        .param("status", "OPEN")
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(reviewReportId.toString()))
                .andExpect(jsonPath("$.data[1].id").value(commentReportId.toString()));

        // 6. Strong ETag / If-Match checks + DISMISS + R1-OPEN-02 DEFERRED immediate re-report
        MvcResult detailRes = mockMvc.perform(get("/api/v1/admin/moderation/reports/{id}", reviewReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG))
                .andReturn();
        String rptEtag1 = detailRes.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(rptEtag1).startsWith("\"rpt-").endsWith("\"");

        // Missing If-Match -> 428
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reviewReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "START_REVIEW"}
                                """))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));

        // Malformed / Weak / Wildcard -> 400; empty opaque "" -> 412
        for (String badEtag : List.of("W/\"rpt-123\"", "*", "invalid")) {
            mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reviewReportId)
                            .header(HttpHeaders.AUTHORIZATION, adminToken)
                            .header(HttpHeaders.IF_MATCH, badEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"action": "START_REVIEW"}
                                    """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_IF_MATCH"));
        }

        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reviewReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, "\"\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "START_REVIEW"}
                                """))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_FAILED"));

        // START_REVIEW transitions OPEN -> IN_REVIEW and issues new ETag
        MvcResult startRes = mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reviewReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, rptEtag1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "START_REVIEW", "note": "Đang xem xét đánh giá"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_REVIEW"))
                .andReturn();
        String rptEtag2 = startRes.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(rptEtag2).isNotEqualTo(rptEtag1);

        // Stale ETag rejected (412)
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reviewReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, rptEtag1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "DISMISS"}
                                """))
                .andExpect(status().isPreconditionFailed());

        // REVIEW + ARCHIVE_RECIPE -> 422 INVALID_REPORT_ACTION
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reviewReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, rptEtag2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "ARCHIVE_RECIPE"}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REPORT_ACTION"));

        // DISMISS review report
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reviewReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, rptEtag2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "DISMISS", "note": "Không đủ căn cứ"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED_DISMISSED"))
                .andExpect(jsonPath("$.data.resolutionAction").value("DISMISS"));

        // R1-OPEN-02 DEFERRED: Same reporter IMMEDIATELY re-reports SAME unmodified review without 24h cooldown!
        MvcResult reReportRes = mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, reporterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"targetType": "REVIEW", "targetId": "%s", "reasonType": "ABUSE_HARASSMENT", "reasonDetail": "Bổ sung bằng chứng"}
                                """.formatted(review.id())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andReturn();
        UUID reReportId = UUID.fromString(objectMapper.readTree(reReportRes.getResponse().getContentAsString())
                .path("data").path("id").asString());

        // 7. HIDE_TARGET on re-reported REVIEW: hides review & recalculates stats (count=1, avg=4.00) without bumping recipes.version
        String reReportEtag = fetchReportEtag(adminToken, reReportId);
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, reReportEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "HIDE_TARGET", "note": "Ẩn review công kích cá nhân"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED_HIDDEN"))
                .andExpect(jsonPath("$.data.resolutionAction").value("HIDE_TARGET"))
                .andExpect(jsonPath("$.data.logs[0].targetSnapshotAtAction").value("Rating 2/5: Thịt bị mặn quá, khó ăn!"));

        // Stats recomputed excluding hidden review; recipe1 version unchanged!
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", recipe1.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.reviewCount").value(1))
                .andExpect(jsonPath("$.data.summary.averageRating").value(4.0));
        Long recipe1VersionAfterHide = jdbcTemplate.queryForObject(
                "SELECT version FROM recipes WHERE id = ?", Long.class, recipe1.id()
        );
        assertThat(recipe1VersionAfterHide).isEqualTo(recipe1VersionBefore);

        // 8. R1-OPEN-01 Admin Review Restore (`GET / PATCH /api/v1/admin/moderation/reviews/{id}/restore`)
        MvcResult revAdminGet = mockMvc.perform(get("/api/v1/admin/moderation/reviews/{id}", review.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.data.moderationStatus").value("HIDDEN_BY_MODERATION"))
                .andReturn();
        String revEtag1 = revAdminGet.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(revEtag1).startsWith("\"rev-");

        // Missing / Malformed (400) / Empty opaque / Stale (412) If-Match on restore
        mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", review.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Khôi phục hợp lệ"}
                                """))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));

        for (String badEtag : List.of("W/\"rev-123\"", "*", "invalid")) {
            mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", review.id())
                            .header(HttpHeaders.AUTHORIZATION, adminToken)
                            .header(HttpHeaders.IF_MATCH, badEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"reason": "Invalid syntax"}
                                    """))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_IF_MATCH"));
        }

        mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", review.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, "\"\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Empty opaque"}
                                """))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_FAILED"));

        mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", review.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, "\"rev-00000000000000000000000000000000\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Stale ETag"}
                                """))
                .andExpect(status().isPreconditionFailed());

        // Restore valid hidden review -> VISIBLE, stats restored to (2, 3.0), RESTORE_REVIEW logged in V14
        MvcResult restoredRes = mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", review.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, revEtag1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Đánh giá hợp lệ sau khi đối chiếu"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.data.moderationStatus").value("VISIBLE"))
                .andExpect(jsonPath("$.data.recipeSummary.reviewCount").value(2))
                .andExpect(jsonPath("$.data.recipeSummary.averageRating").value(3.0))
                .andReturn();
        assertThat(restoredRes.getResponse().getHeader(HttpHeaders.ETAG)).isNotEqualTo(revEtag1);

        // Second restore on now-VISIBLE review -> 422 REVIEW_NOT_HIDDEN
        mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", review.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, restoredRes.getResponse().getHeader(HttpHeaders.ETAG))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("REVIEW_NOT_HIDDEN"));

        // Soft-delete reviewToDelete by user -> Admin CANNOT restore user-deleted review (422 REVIEW_DELETED_CANNOT_BE_RESTORED)
        reviewService.deleteMyReview(recipe1.id(), commenter.id());
        String deletedRevEtag = fetchReviewEtag(adminToken, reviewToDelete.id());
        mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", reviewToDelete.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, deletedRevEtag))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("REVIEW_DELETED_CANNOT_BE_RESTORED"));

        // V14 RESTORE_REVIEW appears ONLY in review moderation logs and NOT in recipe moderation logs
        mockMvc.perform(get("/api/v1/admin/moderation/reviews/{id}/moderation-logs", review.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].action").value("RESTORE_REVIEW"))
                .andExpect(jsonPath("$.data[0].fromStatus").value("HIDDEN_BY_MODERATION"))
                .andExpect(jsonPath("$.data[0].toStatus").value("VISIBLE"));

        MvcResult recipeLogsRes = mockMvc.perform(get("/api/v1/admin/recipes/{id}/moderation-logs", recipe1.id())
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(recipeLogsRes.getResponse().getContentAsString()).doesNotContain("RESTORE_REVIEW");

        // 9. Moderate COMMUNITY_COMMENT (HIDE_TARGET), COMMUNITY_POST (HIDE_TARGET), and RECIPE (ARCHIVE_RECIPE)
        String ccEtag = fetchReportEtag(adminToken, commCommentReportId);
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", commCommentReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, ccEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "HIDE_TARGET", "note": "Ẩn bình luận cộng đồng"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED_HIDDEN"))
                .andExpect(jsonPath("$.data.targetContentSnapshot").value("Bình luận cộng đồng vi phạm"))
                .andExpect(jsonPath("$.data.logs[0].targetSnapshotAtAction").value("Bình luận đã tự sửa sau khi bị tố cáo"));

        MvcResult guestHiddenCommentRes = mockMvc.perform(get("/api/v1/community/posts/{postId}/comments", post.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].placeholder").value(true))
                .andExpect(jsonPath("$.data[0].lifecycleStatus").value("HIDDEN_BY_MODERATION"))
                .andExpect(jsonPath("$.data[0].content").value(nullValue()))
                .andExpect(jsonPath("$.data[0].author").value(nullValue()))
                .andReturn();
        assertThat(guestHiddenCommentRes.getResponse().getContentAsString())
                .doesNotContain("Bình luận cộng đồng vi phạm")
                .doesNotContain("Bình luận đã tự sửa sau khi bị tố cáo")
                .doesNotContain("Ẩn bình luận cộng đồng");

        // HIDE_TARGET on RECIPE blocked -> 422 INVALID_REPORT_ACTION; ARCHIVE_RECIPE succeeds and writes BOTH logs
        String recRepEtag = fetchReportEtag(adminToken, recipeReportId);
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", recipeReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, recRepEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "HIDE_TARGET"}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REPORT_ACTION"));

        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", recipeReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, recRepEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "ARCHIVE_RECIPE", "note": "Lưu trữ công thức sai định lượng"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED_HIDDEN"))
                .andExpect(jsonPath("$.data.resolutionAction").value("ARCHIVE_RECIPE"))
                .andExpect(jsonPath("$.data.currentTargetState").value("ARCHIVED"));

        Integer v8ArchiveCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM moderation_logs WHERE recipe_id = ? AND action = 'ARCHIVE'",
                Integer.class,
                recipe2.id()
        );
        Integer v15ArchiveCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM report_moderation_logs WHERE moderation_report_id = ? AND action = 'ARCHIVE_RECIPE'",
                Integer.class,
                recipeReportId
        );
        assertThat(v8ArchiveCount).isEqualTo(1);
        assertThat(v15ArchiveCount).isEqualTo(1);

        // HIDE_TARGET on COMMUNITY_POST
        String postRepEtag = fetchReportEtag(adminToken, postReportId);
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", postReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, postRepEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "HIDE_TARGET", "note": "Ảnh bài viết không phù hợp"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED_HIDDEN"));

        mockMvc.perform(get("/api/v1/community/posts/{postId}", post.id()))
                .andExpect(status().isNotFound());

        // 10. Trigger immutability on report_moderation_logs & V14 dual-branch CHECK constraints on moderation_logs
        UUID sampleReportLogId = jdbcTemplate.queryForObject(
                "SELECT id FROM report_moderation_logs WHERE moderation_report_id = ? LIMIT 1",
                UUID.class,
                reReportId
        );
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE report_moderation_logs SET note = 'Tampered' WHERE id = ?",
                sampleReportLogId
        )).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM report_moderation_logs WHERE id = ?",
                sampleReportLogId
        )).isInstanceOf(DataAccessException.class);

        // V16 DB trigger immutability on moderation_reports evidence & row deletion (while status transitions still allowed)
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE moderation_reports SET target_content_snapshot = 'Tampered snapshot' WHERE id = ?",
                commCommentReportId
        )).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE moderation_reports SET target_author_id = ? WHERE id = ?",
                reporter.id(), commCommentReportId
        )).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM moderation_reports WHERE id = ?",
                commCommentReportId
        )).isInstanceOf(DataAccessException.class);

        // Dual-branch V14 constraint rejects mismatched review_id / action combinations at SQL layer
        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                INSERT INTO moderation_logs (id, recipe_id, review_id, actor_id, action, from_status, to_status, created_at)
                VALUES (?, ?, NULL, ?, 'RESTORE_REVIEW', 'HIDDEN_BY_MODERATION', 'VISIBLE', ?)
                """,
                UUID.randomUUID(), recipe1.id(), admin.id(), Timestamp.from(Instant.now())
        )).isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldEnforceConcurrencySafeDuplicateReportingReportModerationEtagAndReviewRestoreEtag() throws Exception {
        UserResponse author = createUser("wp51b.conc.author@cookly.vn", "c51b_author", "Author C");
        UserResponse reviewer = createUser("wp51b.conc.rev@cookly.vn", "c51b_rev", "Reviewer C");
        UserResponse reporter = createUser("wp51b.conc.rep@cookly.vn", "c51b_rep", "Reporter C");
        UserResponse admin1 = createAdmin("wp51b.conc.adm1@cookly.vn", "Admin C1");
        UserResponse admin2 = createAdmin("wp51b.conc.adm2@cookly.vn", "Admin C2");

        String reporterToken = bearer(reporter.id(), Set.of(RoleName.USER));
        String admin1Token = bearer(admin1.id(), Set.of(RoleName.USER, RoleName.ADMIN));
        String admin2Token = bearer(admin2.id(), Set.of(RoleName.USER, RoleName.ADMIN));

        CategoryResponse category = createCategory("CAT51RC", "Món Lẩu");
        IngredientResponse ingredient = createIngredient("ING51RC", "Tôm Sú", "g", List.of("g"));
        RecipeDetailResponse recipe = publishRecipe(author, admin1, category, ingredient, "REC-51RC-1", "Lẩu Thái Hải Sản");

        RecipeReviewResponse review = reviewService.createReview(
                recipe.id(),
                reviewer.id(),
                new CreateRecipeReviewRequest(1, "Nội dung cần kiểm duyệt đồng thời")
        );

        // Concurrency 1: 6 identical parallel POST /api/v1/reports -> strictly 1 created (201), 5 conflict (409)
        int reportThreads = 6;
        ExecutorService reportPool = Executors.newFixedThreadPool(reportThreads);
        CountDownLatch repReady = new CountDownLatch(reportThreads);
        CountDownLatch repGo = new CountDownLatch(1);
        List<Future<Integer>> repFutures = new ArrayList<>();
        for (int i = 0; i < reportThreads; i++) {
            repFutures.add(reportPool.submit(() -> {
                repReady.countDown();
                repGo.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/reports")
                                .header(HttpHeaders.AUTHORIZATION, reporterToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"targetType": "REVIEW", "targetId": "%s", "reasonType": "SPAM"}
                                        """.formatted(review.id())))
                        .andReturn().getResponse().getStatus();
            }));
        }
        repReady.await(5, TimeUnit.SECONDS);
        repGo.countDown();
        List<Integer> repStatuses = new ArrayList<>();
        for (Future<Integer> future : repFutures) {
            repStatuses.add(future.get(15, TimeUnit.SECONDS));
        }
        reportPool.shutdown();
        assertThat(repStatuses.stream().filter(s -> s == 201).count()).isEqualTo(1L);
        assertThat(repStatuses.stream().filter(s -> s == 409).count()).isEqualTo(5L);

        UUID reportId = jdbcTemplate.queryForObject(
                "SELECT id FROM moderation_reports WHERE target_review_id = ? LIMIT 1",
                UUID.class,
                review.id()
        );
        String reportEtag = fetchReportEtag(admin1Token, reportId);

        // Concurrency 2: 2 Admins race PATCH /api/v1/admin/moderation/reports/{id} with same ETag -> 1 x 200, 1 x 412
        ExecutorService modPool = Executors.newFixedThreadPool(2);
        CountDownLatch modReady = new CountDownLatch(2);
        CountDownLatch modGo = new CountDownLatch(1);
        Future<Integer> adm1Future = modPool.submit(() -> {
            modReady.countDown();
            modGo.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reportId)
                            .header(HttpHeaders.AUTHORIZATION, admin1Token)
                            .header(HttpHeaders.IF_MATCH, reportEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"action": "HIDE_TARGET", "note": "Admin 1 hides review"}
                                    """))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> adm2Future = modPool.submit(() -> {
            modReady.countDown();
            modGo.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", reportId)
                            .header(HttpHeaders.AUTHORIZATION, admin2Token)
                            .header(HttpHeaders.IF_MATCH, reportEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"action": "DISMISS", "note": "Admin 2 dismisses"}
                                    """))
                    .andReturn().getResponse().getStatus();
        });
        modReady.await(5, TimeUnit.SECONDS);
        modGo.countDown();
        List<Integer> modStatuses = List.of(adm1Future.get(15, TimeUnit.SECONDS), adm2Future.get(15, TimeUnit.SECONDS));
        modPool.shutdown();
        assertThat(modStatuses).containsExactlyInAnyOrder(200, 412);

        // Verify review is HIDDEN_BY_MODERATION (only wait: if admin2 won DISMISS, re-open?Wait: HIDE vs DISMISS — ensure deterministic state for restore race!)
        String currentModStatus = jdbcTemplate.queryForObject(
                "SELECT moderation_status FROM reviews WHERE id = ?", String.class, review.id()
        );
        if ("VISIBLE".equals(currentModStatus)) {
            UUID rep2 = createReport(reporterToken, "REVIEW", review.id(), "SPAM", null);
            mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", rep2)
                            .header(HttpHeaders.AUTHORIZATION, admin1Token)
                            .header(HttpHeaders.IF_MATCH, fetchReportEtag(admin1Token, rep2))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"action": "HIDE_TARGET", "note": "Hide cleanly"}
                                    """))
                    .andExpect(status().isOk());
        }

        // Concurrency 3: 2 Admins race PATCH /api/v1/admin/moderation/reviews/{id}/restore with same ETag -> 1 x 200, 1 x 412
        String reviewEtag = fetchReviewEtag(admin1Token, review.id());
        ExecutorService restorePool = Executors.newFixedThreadPool(2);
        CountDownLatch resReady = new CountDownLatch(2);
        CountDownLatch resGo = new CountDownLatch(1);
        Future<Integer> res1 = restorePool.submit(() -> {
            resReady.countDown();
            resGo.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", review.id())
                            .header(HttpHeaders.AUTHORIZATION, admin1Token)
                            .header(HttpHeaders.IF_MATCH, reviewEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"reason": "Admin 1 restore"}
                                    """))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> res2 = restorePool.submit(() -> {
            resReady.countDown();
            resGo.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(patch("/api/v1/admin/moderation/reviews/{id}/restore", review.id())
                            .header(HttpHeaders.AUTHORIZATION, admin2Token)
                            .header(HttpHeaders.IF_MATCH, reviewEtag)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"reason": "Admin 2 restore"}
                                    """))
                    .andReturn().getResponse().getStatus();
        });
        resReady.await(5, TimeUnit.SECONDS);
        resGo.countDown();
        List<Integer> resStatuses = List.of(res1.get(15, TimeUnit.SECONDS), res2.get(15, TimeUnit.SECONDS));
        restorePool.shutdown();
        assertThat(resStatuses).containsExactlyInAnyOrder(200, 412);

        // Stats and RESTORE_REVIEW audit count must reflect exactly ONE restore!
        Integer restoreLogsCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM moderation_logs WHERE review_id = ? AND action = 'RESTORE_REVIEW'",
                Integer.class,
                review.id()
        );
        assertThat(restoreLogsCount).isEqualTo(1);
        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", recipe.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.reviewCount").value(1))
                .andExpect(jsonPath("$.data.summary.averageRating").value(1.0));
    }

    private UUID createReport(String bearer, String targetType, UUID targetId, String reasonType, String reasonDetail) throws Exception {
        String body = reasonDetail == null
                ? """
                  {"targetType": "%s", "targetId": "%s", "reasonType": "%s"}
                  """.formatted(targetType, targetId, reasonType)
                : """
                  {"targetType": "%s", "targetId": "%s", "reasonType": "%s", "reasonDetail": "%s"}
                  """.formatted(targetType, targetId, reasonType, reasonDetail);
        MvcResult res = mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asString());
    }

    private String fetchReportEtag(String adminBearer, UUID reportId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/moderation/reports/{id}", reportId)
                        .header(HttpHeaders.AUTHORIZATION, adminBearer))
                .andExpect(status().isOk())
                .andReturn();
        return res.getResponse().getHeader(HttpHeaders.ETAG);
    }

    private String fetchReviewEtag(String adminBearer, UUID reviewId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/admin/moderation/reviews/{id}", reviewId)
                        .header(HttpHeaders.AUTHORIZATION, adminBearer))
                .andExpect(status().isOk())
                .andReturn();
        return res.getResponse().getHeader(HttpHeaders.ETAG);
    }

    private RecipeDetailResponse publishRecipe(
            UserResponse author,
            UserResponse admin,
            CategoryResponse category,
            IngredientResponse ingredient,
            String code,
            String title
    ) {
        RecipeDetailResponse draft = recipeService.createUserRecipe(
                author.id(),
                new CreateRecipeRequest(
                        code, title, null, "Tóm tắt " + title, "Mô tả " + title,
                        category.id(), RecipeDifficulty.MEDIUM, 15, 25, 4,
                        List.of(new RecipeIngredientRequest(ingredient.id(), ingredient.name(), null, new BigDecimal("300"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Chế biến", "Thực hiện từng bước.", 600, null)),
                        List.of(), null, List.of()
                )
        );
        createdRecipeIds.add(draft.id());
        recipeService.submitForReview(draft.id(), author.id());
        return recipeService.publishRecipe(draft.id(), admin.id());
    }

    private UserResponse createUser(String email, String username, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(
                email, username, "StrongPass!2026", fullName
        ));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String fullName) {
        UserResponse created = createUser(email, null, fullName);
        userService.assignRole(created.id(), RoleName.ADMIN);
        return created;
    }

    private CategoryResponse createCategory(String code, String name) {
        CategoryResponse created = categoryService.create(new CreateCategoryRequest(
                code, name, null, "Desc", null, null, 1, true
        ));
        createdCategoryIds.add(created.id());
        return created;
    }

    private IngredientResponse createIngredient(String code, String name, String unit, List<String> aliases) {
        IngredientResponse created = ingredientService.create(new CreateIngredientRequest(
                code, name, "MEAT_SEAFOOD", unit, aliases, null, null, true
        ));
        createdIngredientIds.add(created.id());
        return created;
    }

    private String bearer(UUID userId, Set<RoleName> roles) {
        return "Bearer " + jwtService.generateAccessToken(userId, roles);
    }
}
