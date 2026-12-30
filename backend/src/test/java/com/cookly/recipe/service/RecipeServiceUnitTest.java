package com.cookly.recipe.service;

import com.cookly.category.entity.Category;
import com.cookly.category.mapper.CategoryMapper;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageRequest;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.CookingStep;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.mapper.RecipeMapper;
import com.cookly.recipe.repository.CookingStepRepository;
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
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecipeServiceUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-25T10:00:00Z");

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
                categoryService,
                categoryRepository,
                ingredientService,
                ingredientRepository,
                tagService,
                userRepository,
                recipeMapper,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldLockCategoryBeforeIngredientsAndGenerateCodeAndSlugOnCreate() {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        UUID ingredientId = UUID.randomUUID();

        User author = createUser(userId, "user@cookly.vn", "chef_user", UserStatus.ACTIVE);
        Category category = createCategory(categoryId, "MAIN", "Món Chính", "mon-chinh", true);
        Ingredient ingredient = createIngredient(ingredientId, "BEEF", "Thịt bò", "g", List.of("g", "kg"), true);

        when(userRepository.findByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(author));
        when(recipeRepository.existsByRecipeCodeIgnoreCase(any())).thenReturn(false);
        when(recipeRepository.existsBySlugIgnoreCaseAndDeletedAtIsNull("bo-luc-lac")).thenReturn(false);
        when(categoryService.requireUsableCategoryForReference(categoryId)).thenReturn(category);
        when(ingredientService.findUsableByIdsForReference(Set.of(ingredientId)))
                .thenReturn(Map.of(ingredientId, ingredient));
        when(recipeRepository.saveAndFlush(any(Recipe.class))).thenAnswer(inv -> {
            Recipe r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", UUID.randomUUID());
            return r;
        });

        CreateRecipeRequest request = new CreateRecipeRequest(
                null,
                "  Bò   Lúc Lắc  ",
                null,
                "Thịt bò xào mềm thơm",
                null,
                categoryId,
                RecipeDifficulty.EASY,
                10,
                15,
                2,
                List.of(new RecipeIngredientRequest(
                        ingredientId, null, null, new BigDecimal("300.000"), "G", null, false, 0
                )),
                List.of(new CookingStepRequest(1, null, "Xào lửa lớn.", 120, null)),
                null,
                null,
                null
        );

        RecipeDetailResponse response = recipeService.createUserRecipe(userId, request);

        assertThat(response.recipeCode()).startsWith("RCP-");
        assertThat(response.slug()).isEqualTo("bo-luc-lac");
        assertThat(response.status()).isEqualTo(RecipeStatus.DRAFT);
        assertThat(response.sourceType()).isEqualTo(RecipeSourceType.USER_SUBMISSION);
        assertThat(response.ingredients()).hasSize(1);
        assertThat(response.ingredients().get(0).ingredientName()).isEqualTo("Thịt bò");
        assertThat(response.ingredients().get(0).unit()).isEqualTo("g");

        InOrder lockOrder = inOrder(categoryService, ingredientService);
        lockOrder.verify(categoryService).requireUsableCategoryForReference(categoryId);
        lockOrder.verify(ingredientService).findUsableByIdsForReference(Set.of(ingredientId));
    }

    @Test
    void shouldRejectLockedUserAndDuplicateCodesOrSlugs() {
        UUID lockedUserId = UUID.randomUUID();
        User lockedUser = createUser(lockedUserId, "locked@cookly.vn", "locked_u", UserStatus.LOCKED);
        when(userRepository.findByIdAndDeletedAtIsNull(lockedUserId)).thenReturn(Optional.of(lockedUser));

        assertThatThrownBy(() -> recipeService.createUserRecipe(lockedUserId, minimalValidCreateRequest(UUID.randomUUID())))
                .isInstanceOf(ForbiddenException.class)
                .extracting(ex -> ((ForbiddenException) ex).getErrorCode())
                .isEqualTo("ACCOUNT_NOT_ACTIVE");

        UUID activeUserId = UUID.randomUUID();
        User activeUser = createUser(activeUserId, "ok@cookly.vn", "ok_u", UserStatus.ACTIVE);
        when(userRepository.findByIdAndDeletedAtIsNull(activeUserId)).thenReturn(Optional.of(activeUser));
        when(recipeRepository.existsByRecipeCodeIgnoreCase("RCP_EXIST")).thenReturn(true);

        CreateRecipeRequest dupCodeReq = new CreateRecipeRequest(
                "rcp_exist", "Món Ngon", null, null, null, UUID.randomUUID(), RecipeDifficulty.EASY, 5, 10, 2,
                null, null, null, null, null
        );
        assertThatThrownBy(() -> recipeService.createAdminRecipe(activeUserId, dupCodeReq))
                .isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("RECIPE_CODE_ALREADY_EXISTS");

        when(recipeRepository.existsByRecipeCodeIgnoreCase("RCP_NEW")).thenReturn(false);
        when(recipeRepository.existsBySlugIgnoreCaseAndDeletedAtIsNull("taken-slug")).thenReturn(true);
        CreateRecipeRequest dupSlugReq = new CreateRecipeRequest(
                "RCP_NEW", "Món Ngon", "taken-slug", null, null, UUID.randomUUID(), RecipeDifficulty.EASY, 5, 10, 2,
                null, null, null, null, null
        );
        assertThatThrownBy(() -> recipeService.createAdminRecipe(activeUserId, dupSlugReq))
                .isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("RECIPE_SLUG_ALREADY_EXISTS");
    }

    @Test
    void shouldRejectHtmlMarkupNonContiguousStepsInvalidImagesAndUnsupportedUnits() {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        UUID ingredientId = UUID.randomUUID();
        User author = createUser(userId, "author@cookly.vn", "author", UserStatus.ACTIVE);
        when(userRepository.findByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(author));

        // 1. XSS/HTML in title
        CreateRecipeRequest htmlReq = new CreateRecipeRequest(
                null, "<script>alert(1)</script>", null, null, null, categoryId, RecipeDifficulty.EASY, 5, 5, 1,
                null, null, null, null, null
        );
        assertThatThrownBy(() -> recipeService.createUserRecipe(userId, htmlReq))
                .isInstanceOf(BadRequestException.class);

        // 2. Non-contiguous step numbers (1, 3)
        CreateRecipeRequest gapStepReq = new CreateRecipeRequest(
                null, "Canh Chua", null, null, null, categoryId, RecipeDifficulty.EASY, 5, 10, 2,
                List.of(new RecipeIngredientRequest(null, "Cà chua", null, new BigDecimal("2.000"), "quả", null, false, 0)),
                List.of(
                        new CookingStepRequest(1, null, "Bước 1", null, null),
                        new CookingStepRequest(3, null, "Bước 3", null, null)
                ),
                null, null, null
        );
        assertThatThrownBy(() -> recipeService.createUserRecipe(userId, gapStepReq))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INVALID_COOKING_STEPS");

        // 3. STEP image pointing to missing step
        CreateRecipeRequest badStepImageReq = new CreateRecipeRequest(
                null, "Canh Chua", null, null, null, categoryId, RecipeDifficulty.EASY, 5, 10, 2,
                null,
                List.of(new CookingStepRequest(1, null, "Bước 1", null, null)),
                List.of(new RecipeImageRequest(RecipeImageType.STEP, 2, "pub-1", "https://cdn.example/1.jpg", null, false, 0)),
                null, null
        );
        assertThatThrownBy(() -> recipeService.createUserRecipe(userId, badStepImageReq))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INVALID_STEP_IMAGE_REFERENCE");

        // 4. Multiple primary images
        CreateRecipeRequest multiPrimaryReq = new CreateRecipeRequest(
                null, "Canh Chua", null, null, null, categoryId, RecipeDifficulty.EASY, 5, 10, 2,
                null,
                null,
                List.of(
                        new RecipeImageRequest(RecipeImageType.COVER, null, "pub-1", "https://cdn.example/1.jpg", null, true, 0),
                        new RecipeImageRequest(RecipeImageType.GALLERY, null, "pub-2", "https://cdn.example/2.jpg", null, true, 1)
                ),
                null, null
        );
        assertThatThrownBy(() -> recipeService.createUserRecipe(userId, multiPrimaryReq))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("MULTIPLE_PRIMARY_IMAGES");

        // 5. Unsupported unit for master catalog ingredient
        Category category = createCategory(categoryId, "SOUP", "Canh", "canh", true);
        Ingredient sugar = createIngredient(ingredientId, "SUGAR", "Đường", "g", List.of("g", "tsp"), true);
        when(recipeRepository.existsByRecipeCodeIgnoreCase(any())).thenReturn(false);
        when(recipeRepository.existsBySlugIgnoreCaseAndDeletedAtIsNull(any())).thenReturn(false);
        when(categoryService.requireUsableCategoryForReference(categoryId)).thenReturn(category);
        when(ingredientService.findUsableByIdsForReference(Set.of(ingredientId))).thenReturn(Map.of(ingredientId, sugar));

        CreateRecipeRequest badUnitReq = new CreateRecipeRequest(
                null, "Canh Chua", null, null, null, categoryId, RecipeDifficulty.EASY, 5, 10, 2,
                List.of(new RecipeIngredientRequest(ingredientId, "Đường", null, new BigDecimal("10.000"), "lít", null, false, 0)),
                List.of(new CookingStepRequest(1, null, "Nấu canh", null, null)),
                null, null, null
        );
        assertThatThrownBy(() -> recipeService.createUserRecipe(userId, badUnitReq))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("UNSUPPORTED_INGREDIENT_UNIT");
    }

    @Test
    void shouldEnforceOwnershipLifecycleTransitionsAndSortAllowlist() {
        UUID ownerId = UUID.randomUUID();
        UUID strangerId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID recipeId = UUID.randomUUID();

        User owner = createUser(ownerId, "owner@cookly.vn", "owner", UserStatus.ACTIVE);
        User stranger = createUser(strangerId, "stranger@cookly.vn", "stranger", UserStatus.ACTIVE);
        User admin = createUser(adminId, "admin@cookly.vn", "admin", UserStatus.ACTIVE);
        Category category = createCategory(UUID.randomUUID(), "MAIN", "Món Chính", "mon-chinh", true);

        Recipe draftEmpty = new Recipe(
                "RCP-1", "Gà Luộc", "ga-luoc", category, owner, RecipeDifficulty.EASY, 10, 30, 3, RecipeSourceType.USER_SUBMISSION
        );
        ReflectionTestUtils.setField(draftEmpty, "id", recipeId);

        // Stranger IDOR on private DRAFT detail
        when(recipeRepository.findWithDetailsByIdAndDeletedAtIsNull(recipeId)).thenReturn(Optional.of(draftEmpty));
        assertThatThrownBy(() -> recipeService.getUserRecipeDetail(recipeId, strangerId))
                .isInstanceOf(ForbiddenException.class);

        // Stranger IDOR on update / submit / delete
        when(userRepository.findByIdAndDeletedAtIsNull(strangerId)).thenReturn(Optional.of(stranger));
        when(recipeRepository.findByIdAndDeletedAtIsNullForUpdate(recipeId)).thenReturn(Optional.of(draftEmpty));
        UpdateRecipeRequest updateReq = new UpdateRecipeRequest(
                "Hack", null, null, null, category.getId(), RecipeDifficulty.EASY, 5, 5, 1, null, null, null, null, null, 0L
        );
        assertThatThrownBy(() -> recipeService.updateUserRecipe(recipeId, strangerId, updateReq))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> recipeService.submitForReview(recipeId, strangerId))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> recipeService.softDeleteUserRecipe(recipeId, strangerId))
                .isInstanceOf(ForbiddenException.class);

        // Owner submit incomplete draft -> 422 RECIPE_INCOMPLETE
        when(userRepository.findByIdAndDeletedAtIsNull(ownerId)).thenReturn(Optional.of(owner));
        assertThatThrownBy(() -> recipeService.submitForReview(recipeId, ownerId))
                .isInstanceOf(UnprocessableEntityException.class)
                .extracting(ex -> ((UnprocessableEntityException) ex).getErrorCode())
                .isEqualTo("RECIPE_INCOMPLETE");

        // Admin cannot reject a DRAFT recipe (only PENDING_REVIEW)
        when(userRepository.findByIdAndDeletedAtIsNull(adminId)).thenReturn(Optional.of(admin));
        assertThatThrownBy(() -> recipeService.rejectRecipe(recipeId, adminId, new RejectRecipeRequest("Chưa đủ bước")))
                .isInstanceOf(UnprocessableEntityException.class)
                .extracting(ex -> ((UnprocessableEntityException) ex).getErrorCode())
                .isEqualTo("INVALID_RECIPE_STATE_TRANSITION");

        // Owner cannot edit a PENDING_REVIEW or PUBLISHED recipe
        draftEmpty.addIngredient(new RecipeIngredient(draftEmpty, null, "Gà ta", null, BigDecimal.ONE, "con", null, false, 0));
        draftEmpty.addCookingStep(new CookingStep(draftEmpty, 1, null, "Luộc gà vừa chín.", null, null));
        draftEmpty.setStatus(RecipeStatus.PENDING_REVIEW);
        assertThatThrownBy(() -> recipeService.updateUserRecipe(recipeId, ownerId, updateReq))
                .isInstanceOf(UnprocessableEntityException.class)
                .extracting(ex -> ((UnprocessableEntityException) ex).getErrorCode())
                .isEqualTo("RECIPE_NOT_EDITABLE");

        // Unsupported sort field rejected
        assertThatThrownBy(() -> recipeService.searchPublishedRecipes(
                RecipeSearchCriteria.forPublic(null, null, null, null, null, null),
                PageRequest.of(0, 10, Sort.by("author.email"))
        )).isInstanceOf(BadRequestException.class);
        verify(recipeRepository, never()).findAll(
                org.mockito.ArgumentMatchers.<org.springframework.data.jpa.domain.Specification<Recipe>>any(),
                any(org.springframework.data.domain.Pageable.class)
        );
    }

    private CreateRecipeRequest minimalValidCreateRequest(UUID categoryId) {
        return new CreateRecipeRequest(
                null, "Món Mới", null, null, null, categoryId, RecipeDifficulty.EASY, 5, 10, 2, null, null, null, null, null
        );
    }

    private User createUser(UUID id, String email, String username, UserStatus status) {
        User user = new User(email, username, "$2a$10$hash", "User " + username);
        ReflectionTestUtils.setField(user, "id", id);
        ReflectionTestUtils.setField(user, "status", status);
        return user;
    }

    private Category createCategory(UUID id, String code, String name, String slug, boolean active) {
        Category category = new Category(code, name, slug, null, null, null, 0, active);
        ReflectionTestUtils.setField(category, "id", id);
        return category;
    }

    private Ingredient createIngredient(UUID id, String code, String name, String defaultUnit, List<String> allowedUnits, boolean active) {
        Ingredient ingredient = new Ingredient(code, name, name.toLowerCase(), "OTHER", defaultUnit, allowedUnits, null, null, active);
        ReflectionTestUtils.setField(ingredient, "id", id);
        return ingredient;
    }
}
