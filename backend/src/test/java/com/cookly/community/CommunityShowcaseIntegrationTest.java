package com.cookly.community;

import com.cookly.auth.security.JwtService;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.community.service.CommunityMediaAssetReferenceChecker;
import com.cookly.community.service.CommunityModerationService;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.provider.MediaUploadResult;
import com.cookly.media.repository.MediaAssetRepository;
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
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.media.strict-asset-verification=true",
        "app.media.cleanup.trigger-after-commit=true",
        "app.media.cleanup.enabled=false",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.cookly.community.CommunityShowcaseIntegrationTest$SqlCounterInspector"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CommunityShowcaseIntegrationTest {

    public static class SqlCounterInspector implements StatementInspector {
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
    private MediaAssetRepository mediaAssetRepository;
    @Autowired
    private CommunityMediaAssetReferenceChecker communityMediaAssetReferenceChecker;
    @Autowired
    private CommunityModerationService communityModerationService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdPostIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdRecipeIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        reset(mediaStorageProvider);
        SqlCounterInspector.clear();
        transactionTemplate.executeWithoutResult(status -> {
            TestModerationLogCleanupSupport.deleteReportsAndLogsForActors(jdbcTemplate, createdUserIds);
            TestModerationLogCleanupSupport.deleteLogsForRecipesAndActors(jdbcTemplate, createdRecipeIds, createdUserIds);
            for (UUID postId : createdPostIds) {
                jdbcTemplate.update("DELETE FROM community_post_comments WHERE post_id = ?", postId);
                jdbcTemplate.update("DELETE FROM community_post_images WHERE post_id = ?", postId);
                jdbcTemplate.update("DELETE FROM community_posts WHERE id = ?", postId);
            }
            for (UUID recipeId : createdRecipeIds) {
                jdbcTemplate.update("DELETE FROM community_posts WHERE recipe_id = ?", recipeId);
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
                jdbcTemplate.update("DELETE FROM media_assets WHERE uploaded_by = ?", userId);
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
    void shouldExecuteFullCommunityShowcaseMediaLifecycleAndTwoLevelCommentsInO1Queries() throws Exception {
        stubCloudinaryProvider();

        UserResponse recipeAuthor = createUser("wp51b.rec.author@cookly.vn", "rec_author", "Recipe Author");
        UserResponse poster = createUser("wp51b.poster@cookly.vn", "poster_one", "Poster One");
        UserResponse commenter = createUser("wp51b.commenter@cookly.vn", "commenter_two", "Commenter Two");
        UserResponse admin = createAdmin("wp51b.comm.admin@cookly.vn", "Community Admin");

        String posterToken = bearer(poster.id(), Set.of(RoleName.USER));
        String commenterToken = bearer(commenter.id(), Set.of(RoleName.USER));
        String adminToken = bearer(admin.id(), Set.of(RoleName.USER, RoleName.ADMIN));

        CategoryResponse category = createCategory("CAT51BC", "Món Bánh");
        IngredientResponse ingredient = createIngredient("ING51BC", "Bột Mì", "g", List.of("g"));

        RecipeDetailResponse draftRecipe = recipeService.createUserRecipe(
                recipeAuthor.id(),
                new CreateRecipeRequest(
                        null,
                        "Bánh Mì Chảo",
                        null,
                        "Món sáng giòn rụm",
                        "Hướng dẫn làm bánh mì chảo.",
                        category.id(),
                        RecipeDifficulty.EASY,
                        10,
                        15,
                        2,
                        List.of(new RecipeIngredientRequest(ingredient.id(), "Bột mì", null, new BigDecimal("200"), "g", null, false, 0)),
                        List.of(new CookingStepRequest(1, "Áp chảo", "Chiên vàng các nguyên liệu.", 300, null)),
                        List.of(),
                        null,
                        List.of()
                )
        );
        createdRecipeIds.add(draftRecipe.id());

        // USER may upload COMMUNITY_POST_IMAGE via Media REST API, but CATEGORY_IMAGE remains forbidden (403)
        byte[] pngBytes = createPngBytes(48, 36);
        MockMultipartFile illegalCatFile = new MockMultipartFile("file", "cat.png", "image/png", pngBytes);
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(illegalCatFile)
                        .param("scope", "CATEGORY_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, posterToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_SCOPE_FORBIDDEN"));

        // Spoofed MIME / invalid content rejected before storage; EXIF/GPS stripped for COMMUNITY_POST_IMAGE
        MockMultipartFile spoofedPng = new MockMultipartFile(
                "file", "spoof.png", "image/png", "not-real-png-bytes".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(spoofedPng)
                        .param("scope", "COMMUNITY_POST_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, posterToken))
                .andExpect(status().isBadRequest());

        byte[] gpsJpeg = injectExifGpsAndXmpIntoJpeg(createJpegBytes(48, 36));
        MockMultipartFile exifFile = new MockMultipartFile("file", "gps-showcase.jpg", "image/jpeg", gpsJpeg);
        MvcResult strippedRes = mockMvc.perform(multipart("/api/v1/media/images")
                        .file(exifFile)
                        .param("scope", "COMMUNITY_POST_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, posterToken))
                .andExpect(status().isCreated())
                .andReturn();
        ArgumentCaptor<byte[]> uploadedBytesCaptor = ArgumentCaptor.forClass(byte[].class);
        verify(mediaStorageProvider).uploadImage(uploadedBytesCaptor.capture(), anyString(), anyString());
        String uploadedAscii = new String(uploadedBytesCaptor.getValue(), StandardCharsets.ISO_8859_1);
        assertThat(uploadedAscii)
                .doesNotContain("Exif")
                .doesNotContain("GPS_LAT")
                .doesNotContain("ns.adobe.com/xap");
        String exifImgPublicId = objectMapper.readTree(strippedRes.getResponse().getContentAsString())
                .path("data").path("publicId").asString();
        assertThat(exifImgPublicId).contains("/community/");
        reset(mediaStorageProvider);
        stubCloudinaryProvider();

        JsonNode img1Upload = uploadCommunityImage(posterToken, "plate1.png", pngBytes);
        JsonNode img2Upload = uploadCommunityImage(posterToken, "plate2.png", pngBytes);
        JsonNode img3Upload = uploadCommunityImage(posterToken, "plate3.png", pngBytes);
        JsonNode otherUserUpload = uploadCommunityImage(commenterToken, "other.png", pngBytes);
        JsonNode recipeScopedUpload = uploadRecipeImage(posterToken, "wrong-scope.png", pngBytes);

        String img1PublicId = img1Upload.path("publicId").asString();
        String img2PublicId = img2Upload.path("publicId").asString();
        String img3PublicId = img3Upload.path("publicId").asString();
        assertThat(img1PublicId).contains("/community/");

        MediaAsset staged1 = mediaAssetRepository.findByPublicId(img1PublicId).orElseThrow();
        assertThat(staged1.getAssetScope()).isEqualTo(MediaAssetScope.COMMUNITY_POST_IMAGE);
        assertThat(staged1.getStatus()).isEqualTo(MediaAssetStatus.STAGED);

        // Draft recipe rejects community post creation (422 RECIPE_NOT_PUBLIC)
        mockMvc.perform(post("/api/v1/community/posts")
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipeId": "%s",
                                  "title": "Thử bánh",
                                  "content": "Chưa xuất bản không thể gắn bài."
                                }
                                """.formatted(draftRecipe.id())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_PUBLIC"));

        // Publish recipe before creating valid showcase posts
        recipeService.submitForReview(draftRecipe.id(), recipeAuthor.id());
        RecipeDetailResponse publishedRecipe = recipeService.publishRecipe(draftRecipe.id(), admin.id());

        // HTML markup blocked (400 INVALID_TEXT_INPUT)
        mockMvc.perform(post("/api/v1/community/posts")
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipeId": "%s",
                                  "content": "<script>alert(1)</script>"
                                }
                                """.formatted(publishedRecipe.id())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TEXT_INPUT"));

        // Transactional rollback when second image fails claim keeps first STAGED asset unattached and zero post created
        mockMvc.perform(post("/api/v1/community/posts")
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipeId": "%s",
                                  "content": "Should rollback completely",
                                  "images": [
                                    {"publicId": "%s", "displayOrder": 0},
                                    {"publicId": "%s", "displayOrder": 1}
                                  ]
                                }
                                """.formatted(publishedRecipe.id(), img1PublicId, otherUserUpload.path("publicId").asString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_FORBIDDEN"));
        assertThat(mediaAssetRepository.findByPublicId(img1PublicId).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.STAGED);

        // Ownership & scope enforcement during claim
        mockMvc.perform(post("/api/v1/community/posts")
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipeId": "%s",
                                  "content": "Lấy trộm ảnh người khác",
                                  "images": [{"publicId": "%s", "displayOrder": 0}]
                                }
                                """.formatted(publishedRecipe.id(), otherUserUpload.path("publicId").asString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_FORBIDDEN"));

        mockMvc.perform(post("/api/v1/community/posts")
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipeId": "%s",
                                  "content": "Sai scope recipe",
                                  "images": [{"publicId": "%s", "displayOrder": 0}]
                                }
                                """.formatted(publishedRecipe.id(), recipeScopedUpload.path("publicId").asString())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_SCOPE_MISMATCH"));

        // Valid post create claims img1 & img2 (STAGED -> ATTACHED) and enforces trusted server secure_url
        MvcResult createResult = mockMvc.perform(post("/api/v1/community/posts")
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipeId": "%s",
                                  "title": "Thành phẩm lần đầu",
                                  "content": "Vỏ bánh giòn tan cực ngon!",
                                  "images": [
                                    {"publicId": "%s", "imageUrl": "https://untrusted.example/fake1.png", "displayOrder": 0},
                                    {"publicId": "%s", "imageUrl": "https://untrusted.example/fake2.png", "displayOrder": 1}
                                  ]
                                }
                                """.formatted(publishedRecipe.id(), img1PublicId, img2PublicId)))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.data.recipeAvailable").value(true))
                .andExpect(jsonPath("$.data.recipeSlug").value(publishedRecipe.slug()))
                .andExpect(jsonPath("$.data.images.length()").value(2))
                .andExpect(jsonPath("$.data.images[0].imageUrl").value(img1Upload.path("imageUrl").asString()))
                .andExpect(jsonPath("$.data.images[1].imageUrl").value(img2Upload.path("imageUrl").asString()))
                .andReturn();

        UUID postId = UUID.fromString(objectMapper.readTree(createResult.getResponse().getContentAsString())
                .path("data").path("id").asString());
        createdPostIds.add(postId);

        assertThat(mediaAssetRepository.findByPublicId(img1PublicId).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(mediaAssetRepository.findByPublicId(img2PublicId).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.ATTACHED);

        // Non-owner edit -> 403; stale version -> 409; valid edit replaces img2 with img3 and releases img2
        mockMvc.perform(put("/api/v1/community/posts/{postId}", postId)
                        .header(HttpHeaders.AUTHORIZATION, commenterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Hack edit", "version": 0}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/community/posts/{postId}", postId)
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Stale edit", "version": 99}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("COMMUNITY_POST_VERSION_CONFLICT"));

        mockMvc.perform(put("/api/v1/community/posts/{postId}", postId)
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Thành phẩm lần 2",
                                  "content": "Đã cập nhật ảnh góc chụp mới",
                                  "images": [
                                    {"publicId": "%s", "displayOrder": 0},
                                    {"publicId": "%s", "displayOrder": 1}
                                  ],
                                  "version": 0
                                }
                                """.formatted(img1PublicId, img3PublicId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.editedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.images[0].cloudinaryPublicId").value(img1PublicId))
                .andExpect(jsonPath("$.data.images[1].cloudinaryPublicId").value(img3PublicId));

        assertThat(mediaAssetRepository.findByPublicId(img3PublicId).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.ATTACHED);
        verify(mediaStorageProvider).destroyImage(img2PublicId);

        // Two-level comments on community post: root + reply, cross-post/depth guards, O(1) listing, placeholder collapse
        MvcResult rootCommentRes = mockMvc.perform(post("/api/v1/community/posts/{postId}/comments", postId)
                        .header(HttpHeaders.AUTHORIZATION, commenterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Nhìn hấp dẫn quá bạn ơi!"}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID rootCommentId = UUID.fromString(objectMapper.readTree(rootCommentRes.getResponse().getContentAsString())
                .path("data").path("id").asString());

        MvcResult replyCommentRes = mockMvc.perform(post("/api/v1/community/posts/{postId}/comments", postId)
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Cảm ơn bạn nhiều!", "parentId": "%s"}
                                """.formatted(rootCommentId)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID replyCommentId = UUID.fromString(objectMapper.readTree(replyCommentRes.getResponse().getContentAsString())
                .path("data").path("id").asString());

        // Level-2 reply rejected cleanly (400 COMMENT_MAX_DEPTH_EXCEEDED)
        mockMvc.perform(post("/api/v1/community/posts/{postId}/comments", postId)
                        .header(HttpHeaders.AUTHORIZATION, commenterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Replying to reply", "parentId": "%s"}
                                """.formatted(replyCommentId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("COMMENT_MAX_DEPTH_EXCEEDED"));

        // Guest feed & comments read in O(1) SQL queries
        SqlCounterInspector.clear();
        mockMvc.perform(get("/api/v1/community/posts").param("recipeId", publishedRecipe.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].commentCount").value(2));
        assertThat(SqlCounterInspector.snapshot().size()).isLessThanOrEqualTo(5);

        SqlCounterInspector.clear();
        mockMvc.perform(get("/api/v1/community/posts/{postId}/comments", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].replies.length()").value(1));
        assertThat(SqlCounterInspector.snapshot().size()).isLessThanOrEqualTo(4);

        // Delete root with active reply -> DELETED_PLACEHOLDER (content=null, author=null, replies kept)
        mockMvc.perform(delete("/api/v1/community/comments/{commentId}", rootCommentId)
                        .header(HttpHeaders.AUTHORIZATION, commenterToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.placeholder").value(true))
                .andExpect(jsonPath("$.data.lifecycleStatus").value("DELETED_PLACEHOLDER"));

        mockMvc.perform(get("/api/v1/community/posts/{postId}/comments", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].placeholder").value(true))
                .andExpect(jsonPath("$.data[0].content").value(nullValue()))
                .andExpect(jsonPath("$.data[0].author").value(nullValue()))
                .andExpect(jsonPath("$.data[0].replies[0].content").value("Cảm ơn bạn nhiều!"));

        // Non-owner comment edit/delete blocked (403)
        mockMvc.perform(put("/api/v1/community/comments/{commentId}", replyCommentId)
                        .header(HttpHeaders.AUTHORIZATION, commenterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Unauthorized comment edit", "version": 0}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/community/comments/{commentId}", replyCommentId)
                        .header(HttpHeaders.AUTHORIZATION, commenterToken))
                .andExpect(status().isForbidden());

        // Non-owner post soft-delete blocked (403)
        mockMvc.perform(delete("/api/v1/community/posts/{postId}", postId)
                        .header(HttpHeaders.AUTHORIZATION, commenterToken))
                .andExpect(status().isForbidden());

        // Create a second post BEFORE archiving the linked recipe to verify HIDDEN_BY_MODERATION isolation & author 422
        MvcResult hiddenCreateRes = mockMvc.perform(post("/api/v1/community/posts")
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"recipeId": "%s", "content": "Post to moderate cleanly"}
                                """.formatted(publishedRecipe.id())))
                .andExpect(status().isCreated())
                .andReturn();
        UUID hiddenPostId = UUID.fromString(objectMapper.readTree(hiddenCreateRes.getResponse().getContentAsString())
                .path("data").path("id").asString());
        createdPostIds.add(hiddenPostId);
        communityModerationService.hidePostByModerationLocked(
                hiddenPostId,
                userRepository.findById(admin.id()).orElseThrow(),
                "Hidden moderation policy"
        );

        // Archiving linked recipe keeps post visible with recipeAvailable = false
        recipeService.archiveRecipe(publishedRecipe.id(), admin.id());
        mockMvc.perform(get("/api/v1/community/posts/{postId}", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recipeAvailable").value(false))
                .andExpect(jsonPath("$.data.recipeSlug").value(nullValue()))
                .andExpect(jsonPath("$.data.recipeTitle").value("Bánh Mì Chảo"));

        // Soft-deleting post hides it (404) while retaining community_post_images references
        mockMvc.perform(delete("/api/v1/community/posts/{postId}", postId)
                        .header(HttpHeaders.AUTHORIZATION, posterToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/community/posts/{postId}", postId))
                .andExpect(status().isNotFound());

        assertThat(communityMediaAssetReferenceChecker.isPublicIdInUse(img1PublicId)).isTrue();
        assertThat(communityMediaAssetReferenceChecker.isPublicIdInUse(img3PublicId)).isTrue();
        assertThat(mediaAssetRepository.findByPublicId(img1PublicId).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.ATTACHED);

        // Moderated (HIDDEN_BY_MODERATION) post: Guest gets 404 on detail/comments and excluded from feed,
        // author blocked from editing/deleting (422), while Admin soft-delete succeeds (200)
        mockMvc.perform(get("/api/v1/community/posts/{postId}", hiddenPostId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("COMMUNITY_POST_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/community/posts/{postId}/comments", hiddenPostId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("COMMUNITY_POST_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/community/posts").param("recipeId", publishedRecipe.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        mockMvc.perform(put("/api/v1/community/posts/{postId}", hiddenPostId)
                        .header(HttpHeaders.AUTHORIZATION, posterToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Cannot edit moderated post", "version": 0}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("COMMUNITY_POST_NOT_EDITABLE"));

        mockMvc.perform(delete("/api/v1/community/posts/{postId}", hiddenPostId)
                        .header(HttpHeaders.AUTHORIZATION, posterToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("COMMUNITY_POST_NOT_DELETABLE"));

        mockMvc.perform(delete("/api/v1/community/posts/{postId}", hiddenPostId)
                        .header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk());
    }

    private void stubCloudinaryProvider() {
        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    byte[] bytes = inv.getArgument(0);
                    String fullPublicId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    return new MediaUploadResult(
                            fullPublicId,
                            "https://res.cloudinary.com/demo/image/upload/v1/" + fullPublicId + ".png",
                            "png",
                            48,
                            36,
                            bytes.length
                    );
                });
        when(mediaStorageProvider.destroyImage(anyString()))
                .thenAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"));
    }

    private JsonNode uploadCommunityImage(String bearer, String filename, byte[] pngBytes) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, "image/png", pngBytes);
        MvcResult res = mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file)
                        .param("scope", "COMMUNITY_POST_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
    }

    private JsonNode uploadRecipeImage(String bearer, String filename, byte[] pngBytes) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, "image/png", pngBytes);
        MvcResult res = mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file)
                        .param("scope", "RECIPE_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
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

    private static byte[] createPngBytes(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(217, 130, 91));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static byte[] createJpegBytes(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(217, 130, 91));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    private static byte[] injectExifGpsAndXmpIntoJpeg(byte[] jpeg) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + 256);
        out.write(jpeg, 0, 2);
        byte[] exif = "Exif\0\0GPS_LAT=10.76".getBytes(StandardCharsets.US_ASCII);
        out.write(0xFF);
        out.write(0xE1);
        out.write(((exif.length + 2) >>> 8) & 0xFF);
        out.write((exif.length + 2) & 0xFF);
        out.write(exif);
        byte[] xmp = "http://ns.adobe.com/xap/1.0/\0<x:xmpmeta/>".getBytes(StandardCharsets.UTF_8);
        out.write(0xFF);
        out.write(0xE1);
        out.write(((xmp.length + 2) >>> 8) & 0xFF);
        out.write((xmp.length + 2) & 0xFF);
        out.write(xmp);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }
}
