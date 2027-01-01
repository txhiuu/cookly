package com.cookly.notification.integration;

import com.cookly.auth.security.JwtService;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.common.event.NotificationEventType;
import com.cookly.common.event.NotificationReferenceType;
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
import com.cookly.interaction.service.CommentService;
import com.cookly.interaction.service.ReviewService;
import com.cookly.notification.repository.NotificationRepository;
import com.cookly.notification.service.NotificationCleanupScheduler;
import com.cookly.notification.service.NotificationCleanupService;
import com.cookly.notification.service.NotificationPersistenceService;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.dto.RejectRecipeRequest;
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
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SameTransactionNotificationsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private ApplicationContext applicationContext;
    @Autowired
    private ApplicationEventPublisher eventPublisher;
    @Autowired
    private NotificationPersistenceService notificationPersistenceService;
    @Autowired
    private NotificationCleanupService notificationCleanupService;
    @Autowired
    private NotificationRepository notificationRepository;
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
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM notifications WHERE user_id = ? OR actor_id = ?", userId, userId);
            }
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
        createdCategoryIds.clear();
        createdIngredientIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldPublishAndPersistAllTenNotificationEventsThroughRealDomainFlowsWithoutLeakingInternalNotes() throws Exception {
        UserResponse author = createUser("wp54a.author@cookly.vn", "author_54a", "Tác giả An");
        UserResponse reviewer = createUser("wp54a.reviewer@cookly.vn", "reviewer_54a", "Bếp trưởng Bình");
        UserResponse commenter = createUser("wp54a.commenter@cookly.vn", "commenter_54a", "Độc giả Chi");
        UserResponse replier = createUser("wp54a.replier@cookly.vn", "replier_54a", "Độc giả Dũng");
        UserResponse reporter = createUser("wp54a.reporter@cookly.vn", "reporter_54a", "Người báo cáo Em");
        UserResponse admin = createAdmin("wp54a.admin@cookly.vn", "Admin Phúc");

        String authorToken = bearer(author.id(), Set.of(RoleName.USER));
        String commenterToken = bearer(commenter.id(), Set.of(RoleName.USER));
        String reporterToken = bearer(reporter.id(), Set.of(RoleName.USER));
        String adminToken = bearer(admin.id(), Set.of(RoleName.USER, RoleName.ADMIN));

        CategoryResponse category = createCategory("CAT54A", "Món Nước");
        IngredientResponse ingredient = createIngredient("ING54A", "Thịt Bò", "g", List.of("bò"));

        // 1. RECIPE_PUBLISHED
        RecipeDetailResponse publishedRecipe = createUserDraft(author, category, ingredient, "REC-54A-1", "Phở Bò Gia Truyền");
        recipeService.submitForReview(publishedRecipe.id(), author.id());
        publishedRecipe = recipeService.publishRecipe(publishedRecipe.id(), admin.id());

        // 2. RECIPE_REJECTED
        RecipeDetailResponse rejectedRecipe = createUserDraft(author, category, ingredient, "REC-54A-2", "Bún Bò Huế Thử Nghiệm");
        recipeService.submitForReview(rejectedRecipe.id(), author.id());
        recipeService.rejectRecipe(rejectedRecipe.id(), admin.id(), new RejectRecipeRequest("Vui lòng bổ sung định lượng chi tiết cho phần nước dùng."));

        // 3. RECIPE_ARCHIVED
        RecipeDetailResponse archivedRecipe = createUserDraft(author, category, ingredient, "REC-54A-3", "Lẩu Bò Sa Tế");
        recipeService.submitForReview(archivedRecipe.id(), author.id());
        recipeService.publishRecipe(archivedRecipe.id(), admin.id());
        recipeService.archiveRecipe(archivedRecipe.id(), admin.id());

        // 4. REVIEW_CREATED
        reviewService.createReview(publishedRecipe.id(), reviewer.id(), new CreateRecipeReviewRequest(5, "Nước dùng ngọt thanh rất ngon!"));

        // 5 & 6. COMMENT_CREATED and COMMENT_REPLIED (Recipe comments)
        RecipeCommentResponse rootComment = commentService.createComment(
                publishedRecipe.id(),
                commenter.id(),
                new CreateRecipeCommentRequest("Mình ninh xương 4 tiếng có bị đục nước không?", null)
        );
        commentService.createComment(
                publishedRecipe.id(),
                replier.id(),
                new CreateRecipeCommentRequest("Hớt bọt liên tục thì nước rất trong bạn nhé!", rootComment.id())
        );

        // Self-reply / author reply should never generate self notification for the author
        RecipeDetailResponse selfActionRecipe = createUserDraft(commenter, category, ingredient, "REC-54A-4", "Chả Cá Lã Vọng");
        recipeService.submitForReview(selfActionRecipe.id(), commenter.id());
        // Promote commenter temporarily? No, admin publishes, then commenter comments on own recipe -> 0 self comment notifications
        selfActionRecipe = recipeService.publishRecipe(selfActionRecipe.id(), admin.id());
        commentService.createComment(selfActionRecipe.id(), commenter.id(), new CreateRecipeCommentRequest("Tự ghi chú thêm cho món ăn.", null));

        // 7 & 6 (community reply). COMMUNITY_POST_COMMENTED & COMMENT_REPLIED
        CommunityPostResponse post = communityService.createPost(
                author.id(),
                false,
                new CreateCommunityPostRequest(publishedRecipe.id(), "Nấu phở cuối tuần", "Thành phẩm rất thơm!", List.of())
        );
        createdPostIds.add(post.id());

        CommunityCommentResponse postRootComment = communityService.createPostComment(
                post.id(),
                commenter.id(),
                new CreateCommunityCommentRequest("Tô phở nhìn hấp dẫn quá!", null)
        );
        communityService.createPostComment(
                post.id(),
                replier.id(),
                new CreateCommunityCommentRequest("Mình cũng vừa nấu theo công thức này!", postRootComment.id())
        );

        // 8, 9, 10. CONTENT_HIDDEN_BY_MODERATION, REPORT_RESOLVED, REPORT_DISMISSED (Moderation privacy preserved)
        RecipeCommentResponse offensiveComment = commentService.createComment(
                publishedRecipe.id(),
                commenter.id(),
                new CreateRecipeCommentRequest("SECRET_OFFENSIVE_PHRASE_NEVER_NOTIFY", null)
        );
        UUID hideReportId = createReport(reporterToken, "COMMENT", offensiveComment.id(), "OFFENSIVE_LANGUAGE", "Không phù hợp");
        String hideEtag = fetchReportEtag(adminToken, hideReportId);
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", hideReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, hideEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "HIDE_TARGET", "note": "INTERNAL_MOD_NOTE_DO_NOT_LEAK"}
                                """))
                .andExpect(status().isOk());

        UUID dismissReportId = createReport(reporterToken, "RECIPE", publishedRecipe.id(), "OTHER", "Kiểm tra giúp");
        String dismissEtag = fetchReportEtag(adminToken, dismissReportId);
        mockMvc.perform(patch("/api/v1/admin/moderation/reports/{id}", dismissReportId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .header(HttpHeaders.IF_MATCH, dismissEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action": "DISMISS", "note": "INTERNAL_DISMISS_NOTE_SECRET"}
                                """))
                .andExpect(status().isOk());

        // Assert Author received: RECIPE_PUBLISHED, RECIPE_REJECTED, RECIPE_ARCHIVED, REVIEW_CREATED,
        // COMMENT_CREATED (x3: rootComment, replier comment, offensiveComment), COMMUNITY_POST_COMMENTED (x2)
        JsonNode authorItems = listAllNotifications(authorToken);
        assertThat(extractEventTypes(authorItems)).contains(
                "RECIPE_PUBLISHED",
                "RECIPE_REJECTED",
                "RECIPE_ARCHIVED",
                "REVIEW_CREATED",
                "COMMENT_CREATED",
                "COMMUNITY_POST_COMMENTED"
        );
        for (JsonNode item : authorItems) {
            assertThat(item.path("actionUrl").asString("")).doesNotStartWith("/admin");
        }

        // Assert Commenter received: RECIPE_PUBLISHED (from selfActionRecipe), COMMENT_REPLIED (x2: recipe + community),
        // CONTENT_HIDDEN_BY_MODERATION — and NO self COMMENT_CREATED on selfActionRecipe!
        JsonNode commenterItems = listAllNotifications(commenterToken);
        assertThat(extractEventTypes(commenterItems)).containsExactlyInAnyOrder(
                "RECIPE_PUBLISHED",
                "COMMENT_REPLIED",
                "COMMENT_REPLIED",
                "CONTENT_HIDDEN_BY_MODERATION"
        );
        for (JsonNode item : commenterItems) {
            String titleAndBody = item.path("title").asString("") + " " + item.path("message").asString("");
            assertThat(titleAndBody)
                    .doesNotContain("INTERNAL_MOD_NOTE_DO_NOT_LEAK")
                    .doesNotContain("SECRET_OFFENSIVE_PHRASE_NEVER_NOTIFY");
            assertThat(item.path("actionUrl").asString("")).doesNotStartWith("/admin");
        }

        // Assert Reporter received: REPORT_RESOLVED & REPORT_DISMISSED without internal moderator notes
        JsonNode reporterItems = listAllNotifications(reporterToken);
        assertThat(extractEventTypes(reporterItems)).containsExactlyInAnyOrder("REPORT_RESOLVED", "REPORT_DISMISSED");
        for (JsonNode item : reporterItems) {
            String type = item.path("eventType").asString();
            String body = item.path("message").asString("");
            assertThat(body)
                    .doesNotContain("INTERNAL_MOD_NOTE_DO_NOT_LEAK")
                    .doesNotContain("INTERNAL_DISMISS_NOTE_SECRET")
                    .doesNotContain("SECRET_OFFENSIVE_PHRASE_NEVER_NOTIFY");
            assertThat(item.path("actionUrl").asString("")).doesNotStartWith("/admin");
            if ("REPORT_DISMISSED".equals(type)) {
                assertThat(item.path("actionUrl").asString()).isEqualTo("/recipes/" + publishedRecipe.slug());
            } else {
                assertThat(item.path("actionUrl").isNull()).isTrue();
            }
        }
    }

    @Test
    void shouldGuaranteeSameTransactionRollbackAtomicityMandatoryTxDedupAndNoSelfConstraint() {
        UserResponse recipient = createUser("wp54a.tx.user@cookly.vn", "tx_user_54a", "TX Recipient");
        UserResponse actor = createUser("wp54a.tx.actor@cookly.vn", "tx_actor_54a", "TX Actor");
        UUID refId = UUID.randomUUID();

        // 1. Propagation.MANDATORY fails outside active transaction
        CooklyNotificationEvent outsideTxEvent = CooklyNotificationEvent.of(
                recipient.id(), actor.id(), NotificationEventType.REVIEW_CREATED,
                "Đánh giá mới", "Nội dung thử",
                NotificationReferenceType.RECIPE, refId, "/recipes/test", "tx:outside:" + refId
        );
        assertThatThrownBy(() -> notificationPersistenceService.onNotificationEvent(outsideTxEvent))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(notificationRepository.countByUserIdAndReadFalse(recipient.id())).isZero();

        // 2. Rollback removes any notification published in the failing transaction (0 orphan rows)
        CooklyNotificationEvent rollbackEvent = CooklyNotificationEvent.of(
                recipient.id(), actor.id(), NotificationEventType.COMMENT_CREATED,
                "Bình luận mới", "Sẽ bị rollback",
                NotificationReferenceType.RECIPE, refId, "/recipes/test", "tx:rollback:" + refId
        );
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            eventPublisher.publishEvent(rollbackEvent);
            throw new IllegalStateException("Simulated business failure after publishing event");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(notificationRepository.countByUserIdAndReadFalse(recipient.id())).isZero();

        // 3. Duplicate (userId, dedupKey) inside committed tx suppresses duplicate without aborting Postgres tx
        String sharedDedupKey = "tx:dedup:" + refId;
        transactionTemplate.executeWithoutResult(status -> {
            CooklyNotificationEvent first = CooklyNotificationEvent.of(
                    recipient.id(), actor.id(), NotificationEventType.RECIPE_PUBLISHED,
                    "Xuất bản", "Món ăn đã được duyệt",
                    NotificationReferenceType.RECIPE, refId, "/recipes/test", sharedDedupKey
            );
            CooklyNotificationEvent duplicate = CooklyNotificationEvent.of(
                    recipient.id(), actor.id(), NotificationEventType.RECIPE_PUBLISHED,
                    "Xuất bản (trùng)", "Bị bỏ qua an toàn",
                    NotificationReferenceType.RECIPE, refId, "/recipes/test", sharedDedupKey
            );
            eventPublisher.publishEvent(first);
            eventPublisher.publishEvent(duplicate);
            // Subsequent query in the SAME transaction confirms transaction did NOT enter 25P02 aborted state
            Integer aliveCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND dedup_key = ?",
                    Integer.class,
                    recipient.id(),
                    sharedDedupKey
            );
            assertThat(aliveCount).isEqualTo(1);
        });
        assertThat(notificationRepository.countByUserIdAndReadFalse(recipient.id())).isEqualTo(1);

        // 4. Self-event gracefully skipped + PostgreSQL CHECK (actor_id <> user_id) enforces DB defense in depth
        transactionTemplate.executeWithoutResult(status -> eventPublisher.publishEvent(CooklyNotificationEvent.of(
                recipient.id(), recipient.id(), NotificationEventType.COMMENT_CREATED,
                "Tự bình luận", "Không lưu",
                NotificationReferenceType.RECIPE, refId, "/recipes/test", "tx:self:" + refId
        )));
        assertThat(notificationRepository.countByUserIdAndReadFalse(recipient.id())).isEqualTo(1);

        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                INSERT INTO notifications (id, user_id, actor_id, event_type, title, message, reference_type, reference_id, is_read, created_at)
                VALUES (?, ?, ?, 'COMMENT_CREATED', 'Self', 'Blocked', 'RECIPE', ?, FALSE, NOW())
                """,
                UUID.randomUUID(), recipient.id(), recipient.id(), refId
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldEnforceAuthIsolationNoStoreHeadersPaginationIdempotencyAndCleanupRetention() throws Exception {
        // Confirm scheduled bean is intentionally inactive in test profile when app.notifications.cleanup.enabled=false
        assertThat(applicationContext.getBeansOfType(NotificationCleanupScheduler.class)).isEmpty();

        UserResponse userA = createUser("wp54a.iso.a@cookly.vn", "iso_a_54a", "User A");
        UserResponse userB = createUser("wp54a.iso.b@cookly.vn", "iso_b_54a", "User B");
        UserResponse actor = createUser("wp54a.iso.actor@cookly.vn", "iso_actor_54a", "Actor");

        String tokenA = bearer(userA.id(), Set.of(RoleName.USER));
        String tokenB = bearer(userB.id(), Set.of(RoleName.USER));

        // 1. Unauthenticated access rejected with 401
        mockMvc.perform(get("/api/v1/notifications/unread-count")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", UUID.randomUUID())).andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/notifications/read-all")).andExpect(status().isUnauthorized());

        // Seed 3 unread items for User A (with distinct created_at timestamps) and 1 for User B
        Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        UUID a1 = UUID.randomUUID();
        UUID a2 = UUID.randomUUID();
        UUID a3 = UUID.randomUUID();
        UUID b1 = UUID.randomUUID();
        UUID refId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            notificationRepository.insertIgnoreDuplicate(a1, userA.id(), actor.id(), "REVIEW_CREATED", "Cuối 1", "Msg 1", "RECIPE", refId, "/recipes/1", null, base.minusSeconds(300));
            notificationRepository.insertIgnoreDuplicate(a2, userA.id(), actor.id(), "COMMENT_CREATED", "Giữa 2", "Msg 2", "RECIPE", refId, "/recipes/2", null, base.minusSeconds(200));
            notificationRepository.insertIgnoreDuplicate(a3, userA.id(), actor.id(), "COMMENT_REPLIED", "Mới 3", "Msg 3", "RECIPE", refId, "/recipes/3", null, base.minusSeconds(100));
            notificationRepository.insertIgnoreDuplicate(b1, userB.id(), actor.id(), "RECIPE_PUBLISHED", "Của B", "Msg B", "RECIPE", refId, "/recipes/b", null, base.minusSeconds(50));
        });

        // 2. Polling unread-count returns Cache-Control: no-store
        mockMvc.perform(get("/api/v1/notifications/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data.unreadCount").value(3));

        // 3. Newest-first pagination & bounds validation
        mockMvc.perform(get("/api/v1/notifications")
                        .param("page", "0")
                        .param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data.unreadCount").value(3))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].id").value(a3.toString()))
                .andExpect(jsonPath("$.data.items[1].id").value(a2.toString()))
                .andExpect(jsonPath("$.data.meta.totalElements").value(3))
                .andExpect(jsonPath("$.data.meta.hasNext").value(true));

        mockMvc.perform(get("/api/v1/notifications").param("page", "-1").header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/notifications").param("size", "0").header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/notifications").param("size", "51").header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/v1/notifications/not-a-uuid/read").header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isBadRequest());

        // 4. Cross-user IDOR returns 404 NOTIFICATION_NOT_FOUND without mutating User A
        mockMvc.perform(patch("/api/v1/notifications/{id}/read", a3)
                        .header(HttpHeaders.AUTHORIZATION, tokenB))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOTIFICATION_NOT_FOUND"));
        assertThat(notificationRepository.countByUserIdAndReadFalse(userA.id())).isEqualTo(3);

        // 5. Idempotent single mark-as-read preserves original readAt timestamp
        MvcResult firstReadRes = mockMvc.perform(patch("/api/v1/notifications/{id}/read", a3)
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isRead").value(true))
                .andReturn();
        String firstReadAt = objectMapper.readTree(firstReadRes.getResponse().getContentAsString())
                .path("data").path("readAt").asString();
        assertThat(firstReadAt).isNotBlank();

        Thread.sleep(25L);
        MvcResult secondReadRes = mockMvc.perform(patch("/api/v1/notifications/{id}/read", a3)
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isRead").value(true))
                .andReturn();
        String secondReadAt = objectMapper.readTree(secondReadRes.getResponse().getContentAsString())
                .path("data").path("readAt").asString();
        assertThat(secondReadAt).isEqualTo(firstReadAt);

        // unreadOnly filter reflects updated state (2 remaining: a2, a1)
        mockMvc.perform(get("/api/v1/notifications")
                        .param("unreadOnly", "true")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2));

        // 6. Bulk markAllAsRead marks only remaining caller rows (updatedCount=2), leaving User B untouched
        mockMvc.perform(patch("/api/v1/notifications/read-all")
                        .header(HttpHeaders.AUTHORIZATION, tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updatedCount").value(2))
                .andExpect(jsonPath("$.data.unreadCount").value(0));
        assertThat(notificationRepository.countByUserIdAndReadFalse(userB.id())).isEqualTo(1);

        // 7. Retention cleanup (> 90 days AND is_read = TRUE deleted; unread old or recent read retained)
        UUID expiredRead1 = UUID.randomUUID();
        UUID expiredRead2 = UUID.randomUUID();
        UUID recentRead = UUID.randomUUID();
        UUID expiredUnread = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            Timestamp ts120d = Timestamp.from(Instant.now().minus(120, ChronoUnit.DAYS));
            Timestamp ts95d = Timestamp.from(Instant.now().minus(95, ChronoUnit.DAYS));
            Timestamp ts30d = Timestamp.from(Instant.now().minus(30, ChronoUnit.DAYS));
            Timestamp ts180d = Timestamp.from(Instant.now().minus(180, ChronoUnit.DAYS));
            jdbcTemplate.update(
                    "INSERT INTO notifications (id, user_id, actor_id, event_type, title, message, reference_type, reference_id, is_read, read_at, created_at) VALUES (?, ?, ?, 'REVIEW_CREATED', 'Old 1', 'Del', 'RECIPE', ?, TRUE, ?, ?)",
                    expiredRead1, userA.id(), actor.id(), refId, ts120d, ts120d
            );
            jdbcTemplate.update(
                    "INSERT INTO notifications (id, user_id, actor_id, event_type, title, message, reference_type, reference_id, is_read, read_at, created_at) VALUES (?, ?, ?, 'REVIEW_CREATED', 'Old 2', 'Del', 'RECIPE', ?, TRUE, ?, ?)",
                    expiredRead2, userA.id(), actor.id(), refId, ts95d, ts95d
            );
            jdbcTemplate.update(
                    "INSERT INTO notifications (id, user_id, actor_id, event_type, title, message, reference_type, reference_id, is_read, read_at, created_at) VALUES (?, ?, ?, 'REVIEW_CREATED', 'Recent Read', 'Keep', 'RECIPE', ?, TRUE, ?, ?)",
                    recentRead, userA.id(), actor.id(), refId, ts30d, ts30d
            );
            jdbcTemplate.update(
                    "INSERT INTO notifications (id, user_id, actor_id, event_type, title, message, reference_type, reference_id, is_read, read_at, created_at) VALUES (?, ?, ?, 'REVIEW_CREATED', 'Old Unread', 'Keep', 'RECIPE', ?, FALSE, NULL, ?)",
                    expiredUnread, userA.id(), actor.id(), refId, ts180d
            );
        });

        int cleanedCount = notificationCleanupService.cleanExpiredReadNotifications();
        assertThat(cleanedCount).isGreaterThanOrEqualTo(2);
        assertThat(notificationRepository.findById(expiredRead1)).isEmpty();
        assertThat(notificationRepository.findById(expiredRead2)).isEmpty();
        assertThat(notificationRepository.findById(recentRead)).isPresent();
        assertThat(notificationRepository.findById(expiredUnread)).isPresent();
    }

    private JsonNode listAllNotifications(String bearerToken) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/notifications")
                        .param("page", "0")
                        .param("size", "50")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("items");
    }

    private static List<String> extractEventTypes(JsonNode items) {
        return java.util.stream.StreamSupport.stream(items.spliterator(), false)
                .map(n -> n.path("eventType").asString())
                .toList();
    }

    private UUID createReport(String bearerToken, String targetType, UUID targetId, String reasonType, String reasonDetail) throws Exception {
        String body = """
                {"targetType": "%s", "targetId": "%s", "reasonType": "%s", "reasonDetail": "%s"}
                """.formatted(targetType, targetId, reasonType, reasonDetail);
        MvcResult res = mockMvc.perform(post("/api/v1/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken)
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

    private RecipeDetailResponse createUserDraft(
            UserResponse author,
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
        return draft;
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
