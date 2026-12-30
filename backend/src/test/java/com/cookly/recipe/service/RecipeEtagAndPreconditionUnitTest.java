package com.cookly.recipe.service;

import com.cookly.category.entity.Category;
import com.cookly.category.mapper.CategoryMapper;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.PreconditionFailedException;
import com.cookly.common.exception.PreconditionRequiredException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.entity.CookingStep;
import com.cookly.recipe.entity.ModerationLog;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.mapper.RecipeMapper;
import com.cookly.recipe.repository.CookingStepRepository;
import com.cookly.recipe.repository.ModerationLogRepository;
import com.cookly.recipe.repository.RecipeImageRepository;
import com.cookly.recipe.repository.RecipeIngredientRepository;
import com.cookly.recipe.repository.RecipeNutritionRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.repository.RecipeTagRepository;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecipeEtagAndPreconditionUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-29T12:00:00Z");

    @Mock
    private RecipeRepository recipeRepository;
    @Mock
    private RecipeIngredientRepository recipeIngredientRepository;
    @Mock
    private CookingStepRepository cookingStepRepository;
    @Mock
    private RecipeImageRepository recipeImageRepository;
    @Mock
    private RecipeNutritionRepository recipeNutritionRepository;
    @Mock
    private RecipeTagRepository recipeTagRepository;
    @Mock
    private ModerationLogRepository moderationLogRepository;
    @Mock
    private CategoryService categoryService;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private IngredientService ingredientService;
    @Mock
    private IngredientRepository ingredientRepository;
    @Mock
    private TagService tagService;
    @Mock
    private UserRepository userRepository;

    private RecipeServiceImpl recipeService;

    @BeforeEach
    void setUp() {
        RecipeMapper recipeMapper = new RecipeMapper(new CategoryMapper(), new UserMapper());
        recipeService = new RecipeServiceImpl(
                recipeRepository,
                recipeIngredientRepository,
                cookingStepRepository,
                recipeImageRepository,
                recipeNutritionRepository,
                recipeTagRepository,
                moderationLogRepository,
                categoryService,
                categoryRepository,
                ingredientService,
                ingredientRepository,
                tagService,
                userRepository,
                recipeMapper,
                null,
                null,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldGenerateOpaqueStrongEtagThatMatchesAcrossEntityAndDtoAndChangesOnMutation() {
        UUID recipeId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        String etagV0Draft = RecipeEtagSupport.computeStrongEtag(recipeId, 0L, RecipeStatus.DRAFT);
        String etagV0DraftAgain = RecipeEtagSupport.computeStrongEtag(recipeId, 0L, RecipeStatus.DRAFT);
        String etagV1Pending = RecipeEtagSupport.computeStrongEtag(recipeId, 1L, RecipeStatus.PENDING_REVIEW);
        String etagV2Published = RecipeEtagSupport.computeStrongEtag(recipeId, 2L, RecipeStatus.PUBLISHED);

        assertThat(etagV0Draft)
                .startsWith("\"rcp-")
                .endsWith("\"")
                .doesNotStartWith("W/")
                .doesNotStartWith("w/")
                .isNotEqualTo("\"0\"")
                .isNotEqualTo("\"v0\"")
                .isEqualTo(etagV0DraftAgain);
        assertThat(etagV1Pending).isNotEqualTo(etagV0Draft);
        assertThat(etagV2Published).isNotEqualTo(etagV1Pending);

        RecipeDetailResponse detail = new RecipeDetailResponse(
                recipeId, "RCP-1", "Phở Bò", "pho-bo", null, null, null, null,
                RecipeDifficulty.EASY, 10, 20, 30, 2, RecipeStatus.PENDING_REVIEW,
                RecipeSourceType.MANUAL, null, null, null, null, null, FIXED_NOW, FIXED_NOW,
                1L, List.of(), List.of(), List.of(), null, List.of()
        );
        assertThat(RecipeEtagSupport.fromDetailResponse(detail)).isEqualTo(etagV1Pending);
    }

    @Test
    void shouldEnforceStrictSingleStrongEtagParsingRules() {
        assertThatThrownBy(() -> RecipeEtagSupport.parseSingleStrongEtag(null))
                .isInstanceOf(PreconditionRequiredException.class)
                .extracting(ex -> ((PreconditionRequiredException) ex).getErrorCode())
                .isEqualTo("PRECONDITION_REQUIRED");
        assertThatThrownBy(() -> RecipeEtagSupport.parseSingleStrongEtag("   "))
                .isInstanceOf(PreconditionRequiredException.class)
                .extracting(ex -> ((PreconditionRequiredException) ex).getErrorCode())
                .isEqualTo("PRECONDITION_REQUIRED");

        for (String invalid : List.of(
                "*",
                "W/\"rcp-1234\"",
                "w/\"rcp-1234\"",
                "rcp-1234",
                "\"",
                "\"rcp-1234",
                "rcp-1234\"",
                "\"rcp-1\", \"rcp-2\"",
                "\"rcp-1\",\"rcp-2\"",
                "\"rcp-1\" trailing",
                "\"rcp-1\nX-Injected: true\""
        )) {
            assertThatThrownBy(() -> RecipeEtagSupport.parseSingleStrongEtag(invalid))
                    .as("Expected 400 INVALID_IF_MATCH for input: %s", invalid)
                    .isInstanceOf(BadRequestException.class)
                    .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                    .isEqualTo("INVALID_IF_MATCH");
        }

        // RFC 9110 opaque-tag = DQUOTE *etagc DQUOTE allows an empty opaque-tag ""
        assertThat(RecipeEtagSupport.parseSingleStrongEtag("\"\"")).isEqualTo("\"\"");
        assertThat(RecipeEtagSupport.parseSingleStrongEtag("  \"\"  ")).isEqualTo("\"\"");
        assertThat(RecipeEtagSupport.parseSingleStrongEtag("  \"rcp-deadbeef\"  "))
                .isEqualTo("\"rcp-deadbeef\"");
    }

    @Test
    void shouldRejectEmptyOpaqueEtagWith412PreconditionFailedWithoutSideEffects() {
        UUID recipeId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        User admin = new User("mod-empty@cookly.vn", "mod_empty", "$2a$10$hash", "Moderator");
        ReflectionTestUtils.setField(admin, "id", adminId);
        admin.setStatus(UserStatus.ACTIVE);

        User author = new User("author-empty@cookly.vn", "author_empty", "$2a$10$hash", "Author");
        ReflectionTestUtils.setField(author, "id", UUID.randomUUID());
        Category category = new Category("CAT_E", "Món Nước", "mon-nuoc-e", null, null, null, 1, true);
        ReflectionTestUtils.setField(category, "id", UUID.randomUUID());

        Recipe pending = new Recipe(
                "RCP-101", "Phở Gà", "pho-ga", category, author,
                RecipeDifficulty.EASY, 10, 20, 2, RecipeSourceType.USER_SUBMISSION
        );
        ReflectionTestUtils.setField(pending, "id", recipeId);
        ReflectionTestUtils.setField(pending, "version", 2L);
        pending.setStatus(RecipeStatus.PENDING_REVIEW);

        when(userRepository.findByIdAndDeletedAtIsNull(adminId)).thenReturn(Optional.of(admin));
        when(recipeRepository.findByIdAndDeletedAtIsNullForUpdate(recipeId)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> recipeService.publishRecipe(recipeId, adminId, "\"\""))
                .isInstanceOf(PreconditionFailedException.class)
                .extracting(ex -> ((PreconditionFailedException) ex).getErrorCode())
                .isEqualTo("PRECONDITION_FAILED");
        assertThatThrownBy(() -> recipeService.rejectRecipe(recipeId, adminId, "\"\"", new RejectRecipeRequest("Thiếu bước")))
                .isInstanceOf(PreconditionFailedException.class)
                .extracting(ex -> ((PreconditionFailedException) ex).getErrorCode())
                .isEqualTo("PRECONDITION_FAILED");

        verify(recipeRepository, never()).saveAndFlush(any());
        verifyNoInteractions(moderationLogRepository);
    }

    @Test
    void shouldEnforceIfMatchOrderAndZeroSideEffectsInPublishAndRejectServiceMethods() {
        UUID recipeId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        User admin = new User("mod@cookly.vn", "mod_admin", "$2a$10$hash", "Moderator");
        ReflectionTestUtils.setField(admin, "id", adminId);
        admin.setStatus(UserStatus.ACTIVE);

        User author = new User("author@cookly.vn", "author_chef", "$2a$10$hash", "Author");
        ReflectionTestUtils.setField(author, "id", UUID.randomUUID());

        Category category = new Category("CAT", "Món Nước", "mon-nuoc", null, null, null, 1, true);
        ReflectionTestUtils.setField(category, "id", UUID.randomUUID());

        Recipe pending = new Recipe(
                "RCP-100", "Bún Chả", "bun-cha", category, author,
                RecipeDifficulty.MEDIUM, 15, 25, 2, RecipeSourceType.USER_SUBMISSION
        );
        ReflectionTestUtils.setField(pending, "id", recipeId);
        ReflectionTestUtils.setField(pending, "version", 4L);
        pending.setStatus(RecipeStatus.PENDING_REVIEW);
        pending.addIngredient(new RecipeIngredient(pending, null, "Thịt ba chỉ", null, new BigDecimal("300"), "g", null, false, 0));
        pending.addCookingStep(new CookingStep(pending, 1, "Nướng", "Nướng trên than hoa.", 600, null));

        // 428 / 400 must fail BEFORE locking DB row
        assertThatThrownBy(() -> recipeService.publishRecipe(recipeId, adminId, null))
                .isInstanceOf(PreconditionRequiredException.class);
        assertThatThrownBy(() -> recipeService.rejectRecipe(recipeId, adminId, "  ", new RejectRecipeRequest("Thiếu ảnh")))
                .isInstanceOf(PreconditionRequiredException.class);
        assertThatThrownBy(() -> recipeService.publishRecipe(recipeId, adminId, "W/\"rcp-weak\""))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INVALID_IF_MATCH");
        verifyNoInteractions(recipeRepository, moderationLogRepository);

        // Stale ETag -> 412 PRECONDITION_FAILED with ZERO persistence or moderation log writes
        when(userRepository.findByIdAndDeletedAtIsNull(adminId)).thenReturn(Optional.of(admin));
        when(recipeRepository.findByIdAndDeletedAtIsNullForUpdate(recipeId)).thenReturn(Optional.of(pending));
        String staleEtag = RecipeEtagSupport.computeStrongEtag(recipeId, 3L, RecipeStatus.PENDING_REVIEW);
        assertThatThrownBy(() -> recipeService.publishRecipe(recipeId, adminId, staleEtag))
                .isInstanceOf(PreconditionFailedException.class)
                .extracting(ex -> ((PreconditionFailedException) ex).getErrorCode())
                .isEqualTo("PRECONDITION_FAILED");
        assertThatThrownBy(() -> recipeService.rejectRecipe(recipeId, adminId, staleEtag, new RejectRecipeRequest("Thiếu bước")))
                .isInstanceOf(PreconditionFailedException.class);
        verify(recipeRepository, never()).saveAndFlush(any());
        verifyNoInteractions(moderationLogRepository);

        // Valid current ETag succeeds and writes one moderation log atomically
        String currentEtag = RecipeEtagSupport.fromRecipe(pending);
        when(recipeRepository.saveAndFlush(pending)).thenReturn(pending);
        when(moderationLogRepository.saveAndFlush(any(ModerationLog.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(recipeNutritionRepository.findByRecipeId(recipeId)).thenReturn(Optional.empty());
        when(recipeTagRepository.findAllWithTagByRecipeId(recipeId)).thenReturn(List.of());

        RecipeDetailResponse published = recipeService.publishRecipe(recipeId, adminId, currentEtag);
        assertThat(published.status()).isEqualTo(RecipeStatus.PUBLISHED);
        verify(recipeRepository).saveAndFlush(pending);
        verify(moderationLogRepository).saveAndFlush(any(ModerationLog.class));

        // Re-publishing with matching ETag (now PUBLISHED) fails 422 without saving another log
        String publishedEtag = RecipeEtagSupport.fromRecipe(pending);
        assertThatThrownBy(() -> recipeService.publishRecipe(recipeId, adminId, publishedEtag))
                .isInstanceOf(UnprocessableEntityException.class);
    }
}
