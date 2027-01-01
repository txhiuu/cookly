package com.cookly.recipe.service;

import com.cookly.category.entity.Category;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.common.util.PaginationUtils;
import com.cookly.common.util.PostgresConstraintUtils;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.entity.IngredientTerm;
import com.cookly.ingredient.entity.IngredientTermType;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.ingredient.repository.IngredientTermRepository;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.media.service.ClaimedMediaAsset;
import com.cookly.media.service.MediaAssetBindingService;
import com.cookly.recipe.dto.AliasResolutionItem;
import com.cookly.recipe.dto.CookingModeResponse;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.ImportRecipeUpsertCommand;
import com.cookly.recipe.dto.ModerationLogResponse;
import com.cookly.recipe.dto.RecipeDashboardStatistics;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageRequest;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.dto.RecipeNutritionRequest;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.SmartIngredientSearchRequest;
import com.cookly.recipe.dto.SmartIngredientSearchResult;
import com.cookly.recipe.dto.TagResponse;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.CookingStep;
import com.cookly.recipe.entity.ModerationAction;
import com.cookly.recipe.entity.ModerationLog;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeEngagementStats;
import com.cookly.recipe.entity.RecipeImage;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeNutrition;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.entity.RecipeTag;
import com.cookly.recipe.entity.Tag;
import com.cookly.recipe.mapper.RecipeMapper;
import com.cookly.recipe.repository.CookingStepRepository;
import com.cookly.recipe.repository.ModerationLogRepository;
import com.cookly.recipe.repository.RecipeImageRepository;
import com.cookly.recipe.repository.RecipeIngredientRepository;
import com.cookly.recipe.repository.RecipeNutritionRepository;
import com.cookly.recipe.repository.RecipeEngagementStatsRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.repository.RecipeSmartSearchRepository.SmartRecipeScoreRow;
import com.cookly.recipe.repository.RecipeSpecifications;
import com.cookly.recipe.repository.RecipeTagRepository;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.common.event.NotificationEventType;
import com.cookly.common.event.NotificationReferenceType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Core domain service implementing recipe authoring, moderation lifecycle transitions,
 * IDOR-safe access control, batch-hydrated search queries, Smart Ingredient Search, and Cooking Mode.
 */
@Service
public class RecipeServiceImpl implements RecipeService {

    private static final int MAX_RECIPE_CODE_LENGTH = 64;
    private static final int MAX_TITLE_LENGTH = 200;
    private static final int MAX_SLUG_LENGTH = 220;
    private static final int MAX_AUTO_SLUG_BASE_LENGTH = 200;
    private static final int MAX_SUMMARY_LENGTH = 500;
    private static final int MAX_DESCRIPTION_LENGTH = 20000;
    private static final int MAX_INGREDIENT_NAME_LENGTH = 150;
    private static final int MAX_GROUP_NAME_LENGTH = 100;
    private static final int MAX_UNIT_LENGTH = 40;
    private static final int MAX_PREP_NOTE_LENGTH = 200;
    private static final int MAX_STEP_TITLE_LENGTH = 150;
    private static final int MAX_STEP_INSTRUCTION_LENGTH = 10000;
    private static final int MAX_STEP_TIP_LENGTH = 2000;
    private static final int MAX_PUBLIC_ID_LENGTH = 255;
    private static final int MAX_IMAGE_URL_LENGTH = 2048;
    private static final int MAX_ALT_TEXT_LENGTH = 255;
    private static final int MAX_SERVING_UNIT_LENGTH = 50;
    private static final int MAX_REJECTION_REASON_LENGTH = 2000;
    private static final int MAX_SEARCH_QUERY_LENGTH = 120;
    private static final int MAX_FILTER_LENGTH = 120;
    private static final int MAX_INGREDIENTS_PER_RECIPE = 100;
    private static final int MAX_STEPS_PER_RECIPE = 100;
    private static final int MAX_IMAGES_PER_RECIPE = 50;
    private static final int MAX_SMART_INPUT_COUNT = 50;
    private static final int MAX_SMART_SEARCH_PAGE_SIZE = 50;

    private static final BigDecimal MAX_INGREDIENT_QUANTITY = new BigDecimal("9999999.999");
    private static final BigDecimal MAX_NUTRITION_DECIMAL = new BigDecimal("999999.99");

    private static final Pattern RECIPE_CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_-]*$");
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    private static final Sort DEFAULT_PUBLIC_SORT = Sort.by(
            Sort.Order.desc("publishedAt"),
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );

    private static final Sort DEFAULT_ADMIN_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );

    private static final Set<String> PUBLIC_ALLOWED_SORTS = Set.of(
            "publishedAt",
            "createdAt",
            "updatedAt",
            "title",
            "cookTimeMinutes",
            "prepTimeMinutes",
            "servings",
            "difficulty",
            "id"
    );

    private static final Set<String> ADMIN_ALLOWED_SORTS = Set.of(
            "publishedAt",
            "archivedAt",
            "createdAt",
            "updatedAt",
            "title",
            "cookTimeMinutes",
            "prepTimeMinutes",
            "servings",
            "difficulty",
            "status",
            "sourceType",
            "recipeCode",
            "id"
    );

    private static final int MAX_DASHBOARD_QUEUE_LIMIT = 20;

    private final RecipeRepository recipeRepository;
    private final RecipeIngredientRepository recipeIngredientRepository;
    private final CookingStepRepository cookingStepRepository;
    private final RecipeImageRepository recipeImageRepository;
    private final RecipeNutritionRepository recipeNutritionRepository;
    private final RecipeTagRepository recipeTagRepository;
    private final ModerationLogRepository moderationLogRepository;
    private final CategoryService categoryService;
    private final CategoryRepository categoryRepository;
    private final IngredientService ingredientService;
    private final IngredientRepository ingredientRepository;
    private final IngredientTermRepository ingredientTermRepository;
    private final TagService tagService;
    private final UserRepository userRepository;
    private final RecipeMapper recipeMapper;
    private final MediaAssetBindingService mediaAssetBindingService;
    private final EntityManager entityManager;
    private final RecipeEngagementStatsRepository recipeEngagementStatsRepository;
    private final RecipeViewerFavoritePort recipeViewerFavoritePort;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final Clock clock;

    public RecipeServiceImpl(
            RecipeRepository recipeRepository,
            RecipeIngredientRepository recipeIngredientRepository,
            CookingStepRepository cookingStepRepository,
            RecipeImageRepository recipeImageRepository,
            RecipeNutritionRepository recipeNutritionRepository,
            RecipeTagRepository recipeTagRepository,
            CategoryService categoryService,
            CategoryRepository categoryRepository,
            IngredientService ingredientService,
            IngredientRepository ingredientRepository,
            TagService tagService,
            UserRepository userRepository,
            RecipeMapper recipeMapper,
            Clock clock
    ) {
        this(
                recipeRepository,
                recipeIngredientRepository,
                cookingStepRepository,
                recipeImageRepository,
                recipeNutritionRepository,
                recipeTagRepository,
                null,
                categoryService,
                categoryRepository,
                ingredientService,
                ingredientRepository,
                tagService,
                userRepository,
                recipeMapper,
                null,
                null,
                clock
        );
    }

    public RecipeServiceImpl(
            RecipeRepository recipeRepository,
            RecipeIngredientRepository recipeIngredientRepository,
            CookingStepRepository cookingStepRepository,
            RecipeImageRepository recipeImageRepository,
            RecipeNutritionRepository recipeNutritionRepository,
            RecipeTagRepository recipeTagRepository,
            ModerationLogRepository moderationLogRepository,
            CategoryService categoryService,
            CategoryRepository categoryRepository,
            IngredientService ingredientService,
            IngredientRepository ingredientRepository,
            TagService tagService,
            UserRepository userRepository,
            RecipeMapper recipeMapper,
            MediaAssetBindingService mediaAssetBindingService,
            EntityManager entityManager,
            Clock clock
    ) {
        this(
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
                mediaAssetBindingService,
                entityManager,
                null,
                null,
                null,
                clock
        );
    }

    public RecipeServiceImpl(
            RecipeRepository recipeRepository,
            RecipeIngredientRepository recipeIngredientRepository,
            CookingStepRepository cookingStepRepository,
            RecipeImageRepository recipeImageRepository,
            RecipeNutritionRepository recipeNutritionRepository,
            RecipeTagRepository recipeTagRepository,
            ModerationLogRepository moderationLogRepository,
            CategoryService categoryService,
            CategoryRepository categoryRepository,
            IngredientService ingredientService,
            IngredientRepository ingredientRepository,
            TagService tagService,
            UserRepository userRepository,
            RecipeMapper recipeMapper,
            MediaAssetBindingService mediaAssetBindingService,
            EntityManager entityManager,
            ObjectProvider<RecipeEngagementStatsRepository> recipeEngagementStatsRepositoryProvider,
            ObjectProvider<RecipeViewerFavoritePort> recipeViewerFavoritePortProvider,
            ObjectProvider<IngredientTermRepository> ingredientTermRepositoryProvider,
            Clock clock
    ) {
        this(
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
                mediaAssetBindingService,
                entityManager,
                recipeEngagementStatsRepositoryProvider,
                recipeViewerFavoritePortProvider,
                ingredientTermRepositoryProvider,
                null,
                clock
        );
    }

    @Autowired
    public RecipeServiceImpl(
            RecipeRepository recipeRepository,
            RecipeIngredientRepository recipeIngredientRepository,
            CookingStepRepository cookingStepRepository,
            RecipeImageRepository recipeImageRepository,
            RecipeNutritionRepository recipeNutritionRepository,
            RecipeTagRepository recipeTagRepository,
            ModerationLogRepository moderationLogRepository,
            CategoryService categoryService,
            CategoryRepository categoryRepository,
            IngredientService ingredientService,
            IngredientRepository ingredientRepository,
            TagService tagService,
            UserRepository userRepository,
            RecipeMapper recipeMapper,
            MediaAssetBindingService mediaAssetBindingService,
            EntityManager entityManager,
            ObjectProvider<RecipeEngagementStatsRepository> recipeEngagementStatsRepositoryProvider,
            ObjectProvider<RecipeViewerFavoritePort> recipeViewerFavoritePortProvider,
            ObjectProvider<IngredientTermRepository> ingredientTermRepositoryProvider,
            ObjectProvider<ApplicationEventPublisher> applicationEventPublisherProvider,
            Clock clock
    ) {
        this.recipeRepository = recipeRepository;
        this.recipeIngredientRepository = recipeIngredientRepository;
        this.cookingStepRepository = cookingStepRepository;
        this.recipeImageRepository = recipeImageRepository;
        this.recipeNutritionRepository = recipeNutritionRepository;
        this.recipeTagRepository = recipeTagRepository;
        this.moderationLogRepository = moderationLogRepository;
        this.categoryService = categoryService;
        this.categoryRepository = categoryRepository;
        this.ingredientService = ingredientService;
        this.ingredientRepository = ingredientRepository;
        this.ingredientTermRepository = ingredientTermRepositoryProvider != null
                ? ingredientTermRepositoryProvider.getIfAvailable()
                : null;
        this.tagService = tagService;
        this.userRepository = userRepository;
        this.recipeMapper = recipeMapper;
        this.mediaAssetBindingService = mediaAssetBindingService;
        this.entityManager = entityManager;
        this.recipeEngagementStatsRepository = recipeEngagementStatsRepositoryProvider != null
                ? recipeEngagementStatsRepositoryProvider.getIfAvailable()
                : null;
        this.recipeViewerFavoritePort = recipeViewerFavoritePortProvider != null
                ? recipeViewerFavoritePortProvider.getIfAvailable()
                : null;
        this.applicationEventPublisher = applicationEventPublisherProvider != null
                ? applicationEventPublisherProvider.getIfAvailable()
                : null;
        this.clock = clock;
    }

    @Override
    @Transactional
    public RecipeDetailResponse createUserRecipe(UUID currentUserId, CreateRecipeRequest request) {
        return createRecipeInternal(currentUserId, request, RecipeSourceType.USER_SUBMISSION, false);
    }

    @Override
    @Transactional
    public RecipeDetailResponse createAdminRecipe(UUID adminUserId, CreateRecipeRequest request) {
        return createRecipeInternal(adminUserId, request, RecipeSourceType.MANUAL, true);
    }

    @Override
    @Transactional
    public RecipeDetailResponse importCreateRecipe(UUID adminUserId, ImportRecipeUpsertCommand command) {
        if (command == null) {
            throw new BadRequestException("Import recipe command must not be null");
        }
        String rawCode = NormalizationUtils.trimToNull(command.recipeCode());
        if (rawCode == null) {
            throw new BadRequestException("RECIPE_CODE_REQUIRED", "Imported recipe must declare recipe_code");
        }
        RecipeStatus targetStatus = validateImportTargetStatus(command.targetStatus());
        User actor = requireActiveUser(adminUserId);
        RecipePayload payload = normalizeAndValidatePayload(
                command.title(),
                command.summary(),
                command.description(),
                command.categoryId(),
                command.difficulty(),
                command.prepTimeMinutes(),
                command.cookTimeMinutes(),
                command.servings(),
                command.ingredients(),
                command.cookingSteps(),
                command.images(),
                command.nutrition(),
                command.tags()
        );
        requireCompleteRecipeContent(payload.ingredients(), payload.cookingSteps());

        return executeCreateFromPayload(
                actor,
                rawCode,
                command.slug(),
                payload,
                RecipeSourceType.IMPORT,
                true,
                targetStatus,
                ModerationAction.IMPORT_CREATE
        );
    }

    private RecipeDetailResponse createRecipeInternal(
            UUID actorUserId,
            CreateRecipeRequest request,
            RecipeSourceType sourceType,
            boolean isAdmin
    ) {
        if (request == null) {
            throw new BadRequestException("Recipe payload must not be null");
        }
        User author = requireActiveUser(actorUserId);
        RecipePayload payload = normalizeAndValidatePayload(
                request.title(),
                request.summary(),
                request.description(),
                request.categoryId(),
                request.difficulty(),
                request.prepTimeMinutes(),
                request.cookTimeMinutes(),
                request.servings(),
                request.ingredients(),
                request.cookingSteps(),
                request.images(),
                request.nutrition(),
                request.tags()
        );
        return executeCreateFromPayload(
                author,
                request.recipeCode(),
                request.slug(),
                payload,
                sourceType,
                isAdmin,
                RecipeStatus.DRAFT,
                ModerationAction.CREATE
        );
    }

    private RecipeDetailResponse executeCreateFromPayload(
            User author,
            String rawRecipeCode,
            String rawSlug,
            RecipePayload payload,
            RecipeSourceType sourceType,
            boolean isAdmin,
            RecipeStatus initialStatus,
            ModerationAction moderationAction
    ) {
        String recipeCode = resolveRecipeCodeForCreate(rawRecipeCode);
        String slug = resolveSlugForCreate(rawSlug, payload.title());

        // Lock Category FOR SHARE first, then sorted Ingredient UUIDs FOR SHARE to prevent deadlocks.
        Category category = categoryService.requireUsableCategoryForReference(payload.categoryId());
        Map<UUID, Ingredient> availableIngredients = lockNewIngredients(payload.catalogIngredientIds());
        List<Tag> resolvedTags = resolveTags(payload.tags());

        List<PreparedIngredientLine> preparedIngredients = prepareIngredients(payload.ingredients(), availableIngredients);
        List<NormalizedImageInput> resolvedImages = resolveCreateImages(author.getId(), isAdmin, payload.images());

        Recipe recipe = new Recipe(
                recipeCode,
                payload.title(),
                slug,
                category,
                author,
                payload.difficulty(),
                payload.prepTimeMinutes(),
                payload.cookTimeMinutes(),
                payload.servings(),
                sourceType
        );
        recipe.setStatus(initialStatus);
        recipe.setSummary(payload.summary());
        recipe.setDescription(payload.description());

        applyChildrenToRecipe(recipe, preparedIngredients, payload.cookingSteps(), resolvedImages, List.of());

        Recipe savedRecipe = persistRecipe(recipe);
        if (recipeEngagementStatsRepository != null) {
            recipeEngagementStatsRepository.initializeIfAbsent(savedRecipe.getId());
        }
        List<TagResponse> mappedTags = List.of();
        if (!resolvedTags.isEmpty()) {
            List<RecipeTag> attachedTags = resolvedTags.stream()
                    .map(tag -> new RecipeTag(savedRecipe, tag))
                    .toList();
            recipeTagRepository.saveAllAndFlush(attachedTags);
            mappedTags = recipeMapper.toTagResponses(attachedTags);
        }
        RecipeNutrition savedNutrition = persistCreateNutrition(savedRecipe, payload.nutrition());
        recordModerationLog(savedRecipe, author, moderationAction, null, initialStatus, null, clock.instant());

        return recipeMapper.toDetailResponse(
                savedRecipe,
                category,
                author,
                null,
                savedRecipe.getRecipeIngredients(),
                savedRecipe.getCookingSteps(),
                savedRecipe.getRecipeImages(),
                savedNutrition,
                mappedTags,
                true
        );
    }

    @Override
    @Transactional
    public RecipeDetailResponse updateUserRecipe(UUID recipeId, UUID currentUserId, UpdateRecipeRequest request) {
        return updateRecipeInternal(recipeId, currentUserId, request, false);
    }

    @Override
    @Transactional
    public RecipeDetailResponse updateAdminRecipe(UUID recipeId, UUID adminUserId, UpdateRecipeRequest request) {
        return updateRecipeInternal(recipeId, adminUserId, request, true);
    }

    @Override
    @Transactional
    public RecipeDetailResponse importUpdateRecipe(
            UUID recipeId,
            UUID adminUserId,
            Long expectedVersion,
            ImportRecipeUpsertCommand command
    ) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        if (command == null) {
            throw new BadRequestException("Import recipe command must not be null");
        }
        if (expectedVersion == null || expectedVersion < 0) {
            throw new BadRequestException("Recipe expectedVersion must be provided and non-negative");
        }
        RecipeStatus requestedTargetStatus = validateNullableImportTargetStatus(command.targetStatus());
        User actor = requireActiveUser(adminUserId);
        RecipePayload payload = normalizeAndValidatePayload(
                command.title(),
                command.summary(),
                command.description(),
                command.categoryId(),
                command.difficulty(),
                command.prepTimeMinutes(),
                command.cookTimeMinutes(),
                command.servings(),
                command.ingredients(),
                command.cookingSteps(),
                command.images(),
                command.nutrition(),
                command.tags()
        );
        requireCompleteRecipeContent(payload.ingredients(), payload.cookingSteps());

        Recipe recipe = recipeRepository.findByIdForUpdate(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("Recipe not found"));
        if (recipe.getDeletedAt() != null) {
            throw new ConflictException(
                    "RECIPE_SOFT_DELETED",
                    "Cannot update soft-deleted recipe '" + recipe.getRecipeCode() + "' via import; restore it first"
            );
        }
        if (recipe.getStatus() == RecipeStatus.ARCHIVED) {
            throw new UnprocessableEntityException(
                    "RECIPE_ARCHIVED_BLOCKED",
                    "Archived recipe '" + recipe.getRecipeCode() + "' cannot be updated via import; unarchive it first"
            );
        }
        String commandCode = NormalizationUtils.trimToNull(command.recipeCode());
        if (commandCode != null && !recipe.getRecipeCode().equalsIgnoreCase(commandCode)) {
            throw new BadRequestException(
                    "RECIPE_CODE_MISMATCH",
                    "Import command recipe_code does not match target recipe"
            );
        }
        if (!Objects.equals(expectedVersion, recipe.getVersion())) {
            throw new ConflictException(
                    "RECIPE_VERSION_CONFLICT",
                    "Recipe has been modified (expected version " + expectedVersion
                            + ", current version " + recipe.getVersion() + "). Refresh and retry."
            );
        }

        RecipeStatus statusBefore = recipe.getStatus();
        if (statusBefore == RecipeStatus.PUBLISHED && requestedTargetStatus == null) {
            throw new UnprocessableEntityException(
                    "PUBLISHED_UPDATE_REQUIRES_EXPLICIT_IMPORT_STATUS",
                    "Updating a PUBLISHED recipe via import requires explicit targetStatus (DRAFT or PENDING_REVIEW)"
            );
        }
        RecipeStatus targetStatus = requestedTargetStatus != null ? requestedTargetStatus : RecipeStatus.PENDING_REVIEW;
        // Enforce Status Gate: imported updates always land in DRAFT or PENDING_REVIEW and require re-approval.
        // Author, original sourceType, id, recipeCode, and createdAt are strictly preserved.
        recipe.setStatus(targetStatus);
        recipe.setPublishedAt(null);
        recipe.setReviewedBy(null);
        recipe.setReviewedAt(null);
        recipe.setRejectionReason(null);

        return executeUpdateOnLockedRecipe(
                recipe,
                actor,
                true,
                command.slug(),
                payload,
                statusBefore,
                ModerationAction.IMPORT_UPDATE
        );
    }

    private RecipeDetailResponse updateRecipeInternal(
            UUID recipeId,
            UUID actorUserId,
            UpdateRecipeRequest request,
            boolean isAdmin
    ) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        if (request == null) {
            throw new BadRequestException("Recipe payload must not be null");
        }
        User actor = requireActiveUser(actorUserId);
        if (request.version() == null || request.version() < 0) {
            throw new BadRequestException("Recipe version must be provided and non-negative");
        }

        RecipePayload payload = normalizeAndValidatePayload(
                request.title(),
                request.summary(),
                request.description(),
                request.categoryId(),
                request.difficulty(),
                request.prepTimeMinutes(),
                request.cookTimeMinutes(),
                request.servings(),
                request.ingredients(),
                request.cookingSteps(),
                request.images(),
                request.nutrition(),
                request.tags()
        );

        Recipe recipe = lockNonDeletedRecipeForUpdate(recipeId);
        if (!isAdmin) {
            assertOwner(recipe, actorUserId);
            if (recipe.getStatus() != RecipeStatus.DRAFT && recipe.getStatus() != RecipeStatus.REJECTED) {
                throw new UnprocessableEntityException(
                        "RECIPE_NOT_EDITABLE",
                        "Recipe can only be edited by its author in DRAFT or REJECTED status"
                );
            }
        } else if (recipe.getStatus() == RecipeStatus.PUBLISHED || recipe.getStatus() == RecipeStatus.PENDING_REVIEW) {
            requireCompleteRecipeContent(payload.ingredients(), payload.cookingSteps());
        }

        // Verify expected version before acquiring catalog locks or claiming/modifying children & media.
        if (!Objects.equals(request.version(), recipe.getVersion())) {
            throw new ConflictException(
                    "RECIPE_VERSION_CONFLICT",
                    "Recipe has been modified (expected version " + request.version()
                            + ", current version " + recipe.getVersion() + "). Refresh and retry."
            );
        }
        return executeUpdateOnLockedRecipe(
                recipe,
                actor,
                isAdmin,
                request.slug(),
                payload,
                recipe.getStatus(),
                ModerationAction.EDIT
        );
    }

    private RecipeDetailResponse executeUpdateOnLockedRecipe(
            Recipe recipe,
            User actor,
            boolean isAdmin,
            String rawSlug,
            RecipePayload payload,
            RecipeStatus statusBefore,
            ModerationAction moderationAction
    ) {
        long initialVersion = recipe.getVersion();
        UUID actorUserId = actor.getId();

        String updatedSlug = resolveSlugForUpdate(rawSlug, recipe.getSlug(), recipe.getId());

        // Keep an unchanged existing category (even if inactive); lock only newly assigned categories.
        Category targetCategory;
        if (Objects.equals(recipe.getCategory().getId(), payload.categoryId())) {
            targetCategory = recipe.getCategory();
        } else {
            targetCategory = categoryService.requireUsableCategoryForReference(payload.categoryId());
        }

        // Preserve existing inactive catalog ingredients already referenced by this recipe;
        // lock and enforce active status only for newly added catalog ingredient IDs.
        Map<UUID, Ingredient> existingReferenced = new HashMap<>();
        for (RecipeIngredient existingLine : recipe.getRecipeIngredients()) {
            if (existingLine.getIngredient() != null) {
                existingReferenced.putIfAbsent(existingLine.getIngredient().getId(), existingLine.getIngredient());
            }
        }
        Set<UUID> newIngredientIds = new LinkedHashSet<>();
        for (UUID requestedId : payload.catalogIngredientIds()) {
            if (!existingReferenced.containsKey(requestedId)) {
                newIngredientIds.add(requestedId);
            }
        }
        Map<UUID, Ingredient> availableIngredients = new HashMap<>(existingReferenced);
        availableIngredients.putAll(lockNewIngredients(newIngredientIds));

        List<PreparedIngredientLine> preparedIngredients = prepareIngredients(payload.ingredients(), availableIngredients);
        List<Tag> resolvedTags = resolveTags(payload.tags());

        Map<String, String> existingSavedUrlsByPublicId = new LinkedHashMap<>();
        for (RecipeImage existingImg : recipe.getRecipeImages()) {
            if (existingImg.getCloudinaryPublicId() != null) {
                existingSavedUrlsByPublicId.putIfAbsent(existingImg.getCloudinaryPublicId(), existingImg.getImageUrl());
            }
        }
        Set<String> oldPublicIds = existingSavedUrlsByPublicId.keySet();
        Set<String> requestedPublicIds = extractDistinctPublicIds(payload.images());
        List<String> keptPublicIds = requestedPublicIds.stream().filter(oldPublicIds::contains).toList();
        List<String> addedPublicIds = requestedPublicIds.stream().filter(id -> !oldPublicIds.contains(id)).toList();
        List<String> removedPublicIds = oldPublicIds.stream().filter(id -> !requestedPublicIds.contains(id)).toList();

        List<NormalizedImageInput> resolvedImages = resolveUpdateImages(
                actorUserId,
                isAdmin,
                payload.images(),
                keptPublicIds,
                addedPublicIds,
                existingSavedUrlsByPublicId
        );

        recipe.setTitle(payload.title());
        recipe.setSlug(updatedSlug);
        recipe.setSummary(payload.summary());
        recipe.setDescription(payload.description());
        recipe.setCategory(targetCategory);
        recipe.setDifficulty(payload.difficulty());
        recipe.setPrepTimeMinutes(payload.prepTimeMinutes());
        recipe.setCookTimeMinutes(payload.cookTimeMinutes());
        recipe.setServings(payload.servings());

        // Flush image deletions BEFORE cooking step deletions so ON DELETE CASCADE does not cause StaleStateException,
        // and flush all removed orphans BEFORE re-inserting replacements under unique constraints.
        recipe.getRecipeImages().clear();
        recipeRepository.flush();
        recipe.getCookingSteps().clear();
        recipe.getRecipeIngredients().clear();
        recipe.getRecipeTags().clear();
        recipeRepository.flush();

        applyChildrenToRecipe(recipe, preparedIngredients, payload.cookingSteps(), resolvedImages, resolvedTags);

        Recipe savedRecipe = persistRecipe(recipe);
        RecipeNutrition savedNutrition = syncUpdateNutrition(savedRecipe, payload.nutrition());
        if (entityManager != null && savedRecipe.getVersion() == initialVersion) {
            // Ensure optimistic version always increments even when only child collections or nutrition changed,
            // and refresh immediately so the HTTP response reflects the newly committed version.
            int updated = recipeRepository.incrementVersionIfUnchanged(
                    savedRecipe.getId(),
                    initialVersion,
                    clock.instant()
            );
            if (updated == 0) {
                throw new ConflictException(
                        "RECIPE_VERSION_CONFLICT",
                        "Recipe was modified concurrently. Refresh and retry."
                );
            }
            entityManager.refresh(savedRecipe);
        }
        recordModerationLog(savedRecipe, actor, moderationAction, statusBefore, savedRecipe.getStatus(), null, clock.instant());

        // Release unreferenced removed assets ONLY after removed RecipeImage rows are flushed inside this transaction.
        if (mediaAssetBindingService != null && !removedPublicIds.isEmpty()) {
            mediaAssetBindingService.releaseRemovedAssets(removedPublicIds);
        }

        Category loadedCategory = resolveCategory(targetCategory);
        User loadedAuthor = resolveUser(savedRecipe.getAuthor());
        User loadedReviewer = resolveUser(savedRecipe.getReviewedBy());
        return mapDetailFromAttachedRecipe(savedRecipe, loadedCategory, loadedAuthor, loadedReviewer, savedNutrition, true);
    }

    private static RecipeStatus validateImportTargetStatus(RecipeStatus rawTargetStatus) {
        RecipeStatus checked = validateNullableImportTargetStatus(rawTargetStatus);
        return checked == null ? RecipeStatus.PENDING_REVIEW : checked;
    }

    private static RecipeStatus validateNullableImportTargetStatus(RecipeStatus rawTargetStatus) {
        if (rawTargetStatus == null) {
            return null;
        }
        if (rawTargetStatus != RecipeStatus.DRAFT && rawTargetStatus != RecipeStatus.PENDING_REVIEW) {
            throw new UnprocessableEntityException(
                    "IMPORT_STATUS_FORBIDDEN",
                    "Imported recipes may only enter DRAFT or PENDING_REVIEW status"
            );
        }
        return rawTargetStatus;
    }

    @Override
    @Transactional
    public RecipeDetailResponse submitForReview(UUID recipeId, UUID currentUserId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        User actor = requireActiveUser(currentUserId);

        Recipe recipe = lockNonDeletedRecipeForUpdate(recipeId);
        assertOwner(recipe, currentUserId);

        RecipeStatus previousStatus = recipe.getStatus();
        if (previousStatus != RecipeStatus.DRAFT && previousStatus != RecipeStatus.REJECTED) {
            throw new UnprocessableEntityException(
                    "INVALID_RECIPE_STATE_TRANSITION",
                    "Only DRAFT or REJECTED recipes can be submitted for review"
            );
        }
        requireCompleteRecipeContent(recipe.getRecipeIngredients(), recipe.getCookingSteps());

        recipe.setStatus(RecipeStatus.PENDING_REVIEW);
        recipe.setReviewedBy(null);
        recipe.setReviewedAt(null);
        recipe.setRejectionReason(null);

        Recipe savedRecipe = persistRecipe(recipe);
        recordModerationLog(savedRecipe, actor, ModerationAction.SUBMIT_REVIEW, previousStatus, RecipeStatus.PENDING_REVIEW, null, clock.instant());
        return loadAndMapDetail(savedRecipe, true);
    }

    @Override
    @Transactional
    public RecipeDetailResponse publishRecipe(UUID recipeId, UUID adminUserId) {
        return executePublishRecipe(recipeId, adminUserId, null, false);
    }

    @Override
    @Transactional
    public RecipeDetailResponse publishRecipe(UUID recipeId, UUID adminUserId, String ifMatch) {
        return executePublishRecipe(recipeId, adminUserId, ifMatch, true);
    }

    private RecipeDetailResponse executePublishRecipe(
            UUID recipeId,
            UUID adminUserId,
            String rawIfMatch,
            boolean enforceIfMatch
    ) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        String validatedIfMatch = enforceIfMatch ? RecipeEtagSupport.parseSingleStrongEtag(rawIfMatch) : null;
        User admin = requireActiveUser(adminUserId);

        Recipe recipe = lockNonDeletedRecipeForUpdate(recipeId);
        if (enforceIfMatch) {
            RecipeEtagSupport.assertMatchesCurrent(validatedIfMatch, recipe);
        }
        RecipeStatus previousStatus = recipe.getStatus();
        if (previousStatus != RecipeStatus.DRAFT && previousStatus != RecipeStatus.PENDING_REVIEW) {
            throw new UnprocessableEntityException(
                    "INVALID_RECIPE_STATE_TRANSITION",
                    "Only DRAFT or PENDING_REVIEW recipes can be published"
            );
        }
        requireCompleteRecipeContent(recipe.getRecipeIngredients(), recipe.getCookingSteps());

        Instant now = clock.instant();
        recipe.setStatus(RecipeStatus.PUBLISHED);
        recipe.setReviewedBy(admin);
        recipe.setReviewedAt(now);
        recipe.setRejectionReason(null);
        recipe.setPublishedAt(now);
        recipe.setArchivedAt(null);

        Recipe savedRecipe = persistRecipe(recipe);
        recordModerationLog(savedRecipe, admin, ModerationAction.PUBLISH, previousStatus, RecipeStatus.PUBLISHED, null, now);
        publishRecipeModerationNotification(
                savedRecipe,
                admin.getId(),
                NotificationEventType.RECIPE_PUBLISHED,
                "Công thức đã được xuất bản",
                "Công thức \"" + CooklyNotificationEvent.sanitizeSnippet(savedRecipe.getTitle(), 120)
                        + "\" của bạn đã qua kiểm duyệt và hiển thị công khai.",
                savedRecipe.getSlug() != null ? "/recipes/" + savedRecipe.getSlug() : null,
                "recipe:publish:" + savedRecipe.getId() + ":" + savedRecipe.getVersion()
        );
        return loadAndMapDetail(savedRecipe, true);
    }

    @Override
    @Transactional
    public RecipeDetailResponse rejectRecipe(UUID recipeId, UUID adminUserId, RejectRecipeRequest request) {
        return executeRejectRecipe(recipeId, adminUserId, null, request, false);
    }

    @Override
    @Transactional
    public RecipeDetailResponse rejectRecipe(
            UUID recipeId,
            UUID adminUserId,
            String ifMatch,
            RejectRecipeRequest request
    ) {
        return executeRejectRecipe(recipeId, adminUserId, ifMatch, request, true);
    }

    private RecipeDetailResponse executeRejectRecipe(
            UUID recipeId,
            UUID adminUserId,
            String rawIfMatch,
            RejectRecipeRequest request,
            boolean enforceIfMatch
    ) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        if (request == null) {
            throw new BadRequestException("Rejection payload must not be null");
        }
        String reason = NormalizationUtils.trimToNull(
                request.rejectionReason(),
                MAX_REJECTION_REASON_LENGTH,
                "rejectionReason"
        );
        if (reason == null) {
            throw new BadRequestException("Rejection reason must not be blank");
        }
        NormalizationUtils.rejectHtmlMarkup(reason, "rejectionReason");
        String validatedIfMatch = enforceIfMatch ? RecipeEtagSupport.parseSingleStrongEtag(rawIfMatch) : null;
        User admin = requireActiveUser(adminUserId);

        Recipe recipe = lockNonDeletedRecipeForUpdate(recipeId);
        if (enforceIfMatch) {
            RecipeEtagSupport.assertMatchesCurrent(validatedIfMatch, recipe);
        }
        if (recipe.getStatus() != RecipeStatus.PENDING_REVIEW) {
            throw new UnprocessableEntityException(
                    "INVALID_RECIPE_STATE_TRANSITION",
                    "Only PENDING_REVIEW recipes can be rejected"
            );
        }

        Instant now = clock.instant();
        recipe.setStatus(RecipeStatus.REJECTED);
        recipe.setReviewedBy(admin);
        recipe.setReviewedAt(now);
        recipe.setRejectionReason(reason);
        recipe.setPublishedAt(null);

        Recipe savedRecipe = persistRecipe(recipe);
        recordModerationLog(savedRecipe, admin, ModerationAction.REJECT, RecipeStatus.PENDING_REVIEW, RecipeStatus.REJECTED, reason, now);
        publishRecipeModerationNotification(
                savedRecipe,
                admin.getId(),
                NotificationEventType.RECIPE_REJECTED,
                "Công thức cần chỉnh sửa thêm",
                "Công thức \"" + CooklyNotificationEvent.sanitizeSnippet(savedRecipe.getTitle(), 120)
                        + "\" chưa được duyệt xuất bản. Vui lòng kiểm tra lý do từ chối trong hồ sơ tác giả.",
                "/profile",
                "recipe:reject:" + savedRecipe.getId() + ":" + savedRecipe.getVersion()
        );
        return loadAndMapDetail(savedRecipe, true);
    }

    @Override
    @Transactional
    public RecipeDetailResponse archiveRecipe(UUID recipeId, UUID adminUserId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        User admin = requireActiveUser(adminUserId);

        Recipe recipe = lockNonDeletedRecipeForUpdate(recipeId);
        if (recipe.getStatus() != RecipeStatus.PUBLISHED) {
            throw new UnprocessableEntityException(
                    "INVALID_RECIPE_STATE_TRANSITION",
                    "Only PUBLISHED recipes can be archived"
            );
        }

        Instant now = clock.instant();
        recipe.setStatus(RecipeStatus.ARCHIVED);
        recipe.setArchivedAt(now);
        recipe.setPublishedAt(null);
        recipe.setReviewedBy(admin);
        recipe.setReviewedAt(now);

        Recipe savedRecipe = persistRecipe(recipe);
        recordModerationLog(savedRecipe, admin, ModerationAction.ARCHIVE, RecipeStatus.PUBLISHED, RecipeStatus.ARCHIVED, null, now);
        publishRecipeModerationNotification(
                savedRecipe,
                admin.getId(),
                NotificationEventType.RECIPE_ARCHIVED,
                "Công thức đã được lưu trữ",
                "Công thức \"" + CooklyNotificationEvent.sanitizeSnippet(savedRecipe.getTitle(), 120)
                        + "\" của bạn đã được chuyển sang trạng thái lưu trữ.",
                null,
                "recipe:archive:" + savedRecipe.getId() + ":" + savedRecipe.getVersion()
        );
        return loadAndMapDetail(savedRecipe, true);
    }

    private void publishRecipeModerationNotification(
            Recipe recipe,
            UUID actorUserId,
            NotificationEventType eventType,
            String title,
            String message,
            String actionUrl,
            String dedupKey
    ) {
        if (applicationEventPublisher == null || recipe == null || recipe.getAuthor() == null) {
            return;
        }
        UUID authorId = recipe.getAuthor().getId();
        if (authorId == null || Objects.equals(authorId, actorUserId)) {
            return;
        }
        applicationEventPublisher.publishEvent(CooklyNotificationEvent.of(
                authorId,
                actorUserId,
                eventType,
                title,
                message,
                NotificationReferenceType.RECIPE,
                recipe.getId(),
                actionUrl,
                dedupKey
        ));
    }

    @Override
    @Transactional
    public RecipeDetailResponse unarchiveRecipe(UUID recipeId, UUID adminUserId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        User admin = requireActiveUser(adminUserId);

        Recipe recipe = lockNonDeletedRecipeForUpdate(recipeId);
        if (recipe.getStatus() != RecipeStatus.ARCHIVED) {
            throw new UnprocessableEntityException(
                    "INVALID_RECIPE_STATE_TRANSITION",
                    "Only ARCHIVED recipes can be unarchived"
            );
        }

        Instant now = clock.instant();
        recipe.setStatus(RecipeStatus.DRAFT);
        recipe.setArchivedAt(null);
        recipe.setPublishedAt(null);
        recipe.setRejectionReason(null);
        recipe.setReviewedBy(admin);
        recipe.setReviewedAt(now);

        Recipe savedRecipe = persistRecipe(recipe);
        recordModerationLog(savedRecipe, admin, ModerationAction.UNARCHIVE, RecipeStatus.ARCHIVED, RecipeStatus.DRAFT, null, now);
        return loadAndMapDetail(savedRecipe, true);
    }

    @Override
    @Transactional
    public RecipeDetailResponse restoreRecipe(UUID recipeId, UUID adminUserId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        User admin = requireActiveUser(adminUserId);

        Recipe recipe = recipeRepository.findByIdForUpdate(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("Recipe not found"));
        if (!recipe.isDeleted()) {
            throw new UnprocessableEntityException(
                    "INVALID_RECIPE_STATE_TRANSITION",
                    "Only soft-deleted recipes can be restored"
            );
        }

        if (recipeRepository.existsBySlugIgnoreCaseAndDeletedAtIsNullAndIdNot(recipe.getSlug(), recipe.getId())) {
            throw new DuplicateResourceException(
                    "RECIPE_SLUG_ALREADY_EXISTS",
                    "Cannot restore recipe because its slug is already used by another active recipe"
            );
        }
        if (recipeRepository.existsByRecipeCodeIgnoreCaseAndIdNot(recipe.getRecipeCode(), recipe.getId())) {
            throw new DuplicateResourceException(
                    "RECIPE_CODE_ALREADY_EXISTS",
                    "Cannot restore recipe because its recipe code conflicts with another recipe"
            );
        }

        Category category = resolveCategory(recipe.getCategory());
        if (category != null && category.isDeleted()) {
            throw new ConflictException(
                    "CATEGORY_DELETED",
                    "Cannot restore recipe because its referenced category has been soft-deleted"
            );
        }

        List<RecipeIngredient> ingredientLines = recipeIngredientRepository.findAllWithIngredientByRecipeId(recipeId);
        for (RecipeIngredient line : ingredientLines) {
            if (line.getIngredient() != null && line.getIngredient().isDeleted()) {
                throw new ConflictException(
                        "INGREDIENT_DELETED",
                        "Cannot restore recipe because a linked catalog ingredient has been soft-deleted"
                );
            }
        }

        RecipeStatus previousStatus = recipe.getStatus();
        Instant now = clock.instant();
        recipe.restoreFromSoftDelete();

        Recipe savedRecipe = persistRecipe(recipe);
        recordModerationLog(savedRecipe, admin, ModerationAction.RESTORE, previousStatus, RecipeStatus.DRAFT, null, now);
        return loadAndMapDetail(savedRecipe, true);
    }

    @Override
    @Transactional
    public void softDeleteUserRecipe(UUID recipeId, UUID currentUserId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        User actor = requireActiveUser(currentUserId);
        Recipe recipe = lockNonDeletedRecipeForUpdate(recipeId);
        assertOwner(recipe, currentUserId);
        Instant now = clock.instant();
        recipe.softDelete(now);
        Recipe savedRecipe = persistRecipe(recipe);
        recordModerationLog(savedRecipe, actor, ModerationAction.SOFT_DELETE, savedRecipe.getStatus(), savedRecipe.getStatus(), null, now);
    }

    @Override
    @Transactional
    public void softDeleteAdminRecipe(UUID recipeId, UUID adminUserId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        User admin = requireActiveUser(adminUserId);
        Recipe recipe = lockNonDeletedRecipeForUpdate(recipeId);
        Instant now = clock.instant();
        recipe.softDelete(now);
        Recipe savedRecipe = persistRecipe(recipe);
        recordModerationLog(savedRecipe, admin, ModerationAction.SOFT_DELETE, savedRecipe.getStatus(), savedRecipe.getStatus(), null, now);
    }

    @Override
    @Transactional(readOnly = true)
    public RecipeDetailResponse getPublishedRecipeDetail(String slugOrId) {
        return getPublishedRecipeDetail(slugOrId, null);
    }

    @Override
    @Transactional(readOnly = true)
    public RecipeDetailResponse getPublishedRecipeDetail(String slugOrId, UUID viewerUserId) {
        String lookup = NormalizationUtils.collapseWhitespace(slugOrId);
        if (lookup == null) {
            throw new BadRequestException("Recipe identifier must not be blank");
        }
        UUID parsedId = parseUuidOrNull(lookup);
        Recipe recipe;
        if (parsedId != null) {
            recipe = recipeRepository.findWithDetailsByIdAndDeletedAtIsNullAndStatus(parsedId, RecipeStatus.PUBLISHED)
                    .orElseThrow(() -> new ResourceNotFoundException("Recipe not found"));
        } else {
            recipe = recipeRepository.findWithDetailsBySlugIgnoreCaseAndDeletedAtIsNullAndStatus(
                            lookup.toLowerCase(Locale.ROOT),
                            RecipeStatus.PUBLISHED
                    )
                    .orElseThrow(() -> new ResourceNotFoundException("Recipe not found"));
        }
        return loadAndMapDetail(recipe, false, viewerUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public RecipeDetailResponse getUserRecipeDetail(UUID recipeId, UUID currentUserId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        if (currentUserId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        Recipe recipe = recipeRepository.findWithDetailsByIdAndDeletedAtIsNull(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("Recipe not found"));

        boolean isOwner = recipe.getAuthor().getId().equals(currentUserId);
        if (!recipe.isPublished() && !isOwner) {
            throw new ForbiddenException("You do not have permission to view this recipe");
        }
        return loadAndMapDetail(recipe, isOwner, currentUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public RecipeDetailResponse getAdminRecipeDetail(UUID recipeId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        Recipe recipe = recipeRepository.findWithDetailsByIdAndDeletedAtIsNull(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("Recipe not found"));
        return loadAndMapDetail(recipe, true);
    }

    @Override
    @Transactional(readOnly = true)
    public CookingModeResponse getCookingMode(UUID recipeId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        Recipe recipe = recipeRepository.findWithDetailsByIdAndDeletedAtIsNullAndStatus(recipeId, RecipeStatus.PUBLISHED)
                .orElseThrow(() -> new ResourceNotFoundException("Recipe not found"));

        List<RecipeIngredient> ingredients = recipeIngredientRepository.findAllWithIngredientByRecipeId(recipeId);
        List<CookingStep> steps = cookingStepRepository.findAllByRecipeIdOrderByStepNumberAsc(recipeId);
        List<RecipeImage> images = recipeImageRepository.findAllByRecipeIdOrderBySortOrderAsc(recipeId);
        return recipeMapper.toCookingModeResponse(recipe, ingredients, steps, images);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RecipeSummaryResponse> searchPublishedRecipes(RecipeSearchCriteria criteria, Pageable pageable) {
        return searchPublishedRecipes(criteria, pageable, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RecipeSummaryResponse> searchPublishedRecipes(
            RecipeSearchCriteria criteria,
            Pageable pageable,
            UUID viewerUserId
    ) {
        validateSearchCriteria(criteria);
        Pageable normalizedPageable = PaginationUtils.normalizePageable(
                pageable,
                DEFAULT_PUBLIC_SORT,
                PUBLIC_ALLOWED_SORTS,
                "recipe"
        );
        Page<Recipe> page = recipeRepository.findAll(
                RecipeSpecifications.buildPublicFilter(criteria),
                normalizedPageable
        );
        List<RecipeSummaryResponse> summaries = hydrateSummaries(page.getContent(), viewerUserId);
        return new PageImpl<>(summaries, normalizedPageable, page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ModerationLogResponse> getModerationLogs(UUID recipeId, Pageable pageable) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        if (!recipeRepository.existsById(recipeId)) {
            throw new ResourceNotFoundException("Recipe not found");
        }
        Pageable normalizedPageable = PaginationUtils.normalizeUnsortedPageable(pageable);
        Page<ModerationLog> logs = moderationLogRepository.findAllByRecipeIdAndReviewIdIsNullOrderByCreatedAtDescIdDesc(recipeId, normalizedPageable);
        List<ModerationLogResponse> content = logs.getContent().stream()
                .map(entry -> recipeMapper.toModerationLogResponse(entry, resolveUser(entry.getActor())))
                .toList();
        return new PageImpl<>(content, normalizedPageable, logs.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public RecipeDashboardStatistics getAdminRecipeStatistics() {
        RecipeRepository.RecipeAggregateCountsProjection stats = recipeRepository.fetchDashboardAggregateCounts();
        if (stats == null) {
            return new RecipeDashboardStatistics(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L);
        }
        return new RecipeDashboardStatistics(
                stats.getDraftCount(),
                stats.getPendingReviewCount(),
                stats.getPublishedCount(),
                stats.getRejectedCount(),
                stats.getArchivedCount(),
                stats.getDeletedCount(),
                stats.getManualCount(),
                stats.getImportCount(),
                stats.getUserSubmissionCount()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecipeSummaryResponse> getOldestPendingReviewRecipes(int limit) {
        int clamped = Math.min(Math.max(limit, 1), MAX_DASHBOARD_QUEUE_LIMIT);
        Page<Recipe> pending = recipeRepository.findAllByStatusAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(
                RecipeStatus.PENDING_REVIEW,
                PageRequest.of(0, clamped)
        );
        return hydrateSummaries(pending.getContent());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RecipeSummaryResponse> searchAdminRecipes(RecipeSearchCriteria criteria, Pageable pageable) {
        validateSearchCriteria(criteria);
        Pageable normalizedPageable = PaginationUtils.normalizePageable(
                pageable,
                DEFAULT_ADMIN_SORT,
                ADMIN_ALLOWED_SORTS,
                "recipe"
        );
        Page<Recipe> page = recipeRepository.findAll(
                RecipeSpecifications.buildAdminFilter(criteria),
                normalizedPageable
        );
        List<RecipeSummaryResponse> summaries = hydrateSummaries(page.getContent());
        return new PageImpl<>(summaries, normalizedPageable, page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<SmartIngredientSearchResult> smartSearchPublishedRecipes(
            SmartIngredientSearchRequest request,
            Pageable pageable
    ) {
        return smartSearchPublishedRecipes(request, pageable, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<SmartIngredientSearchResult> smartSearchPublishedRecipes(
            SmartIngredientSearchRequest request,
            Pageable pageable,
            UUID viewerUserId
    ) {
        if (request == null) {
            throw new BadRequestException("Smart ingredient search request must not be null");
        }
        List<UUID> rawIds = request.ingredientIds() == null ? List.of() : request.ingredientIds();
        List<String> rawNames = request.ingredientNames() == null ? List.of() : request.ingredientNames();
        if (rawIds.size() > MAX_SMART_INPUT_COUNT) {
            throw new BadRequestException("Maximum " + MAX_SMART_INPUT_COUNT + " ingredient IDs are allowed");
        }
        if (rawNames.size() > MAX_SMART_INPUT_COUNT) {
            throw new BadRequestException("Maximum " + MAX_SMART_INPUT_COUNT + " ingredient names are allowed");
        }

        Set<UUID> requestedIds = new LinkedHashSet<>();
        for (UUID id : rawIds) {
            if (id != null) {
                requestedIds.add(id);
            }
        }

        Map<String, String> normalizedToDisplayInput = new LinkedHashMap<>();
        for (String rawName : rawNames) {
            String collapsed = NormalizationUtils.collapseWhitespace(rawName);
            if (collapsed == null) {
                throw new BadRequestException("Ingredient name in smart search must not be blank");
            }
            NormalizationUtils.rejectHtmlMarkup(collapsed, "ingredientNames");
            String normalized = NormalizationUtils.normalizeSearchText(collapsed);
            if (normalized != null) {
                normalizedToDisplayInput.putIfAbsent(normalized, collapsed);
            }
        }

        if (requestedIds.isEmpty() && normalizedToDisplayInput.isEmpty()) {
            throw new BadRequestException("At least one ingredient ID or ingredient name must be provided");
        }

        Pageable basePageable = PaginationUtils.normalizeUnsortedPageable(pageable);
        Pageable normalizedPageable = PageRequest.of(
                basePageable.getPageNumber(),
                Math.min(basePageable.getPageSize(), MAX_SMART_SEARCH_PAGE_SIZE)
        );

        // Phase 1: Single-query exact B-Tree resolution on active non-deleted ingredients & unified ingredient_terms (zero pg_trgm).
        Set<UUID> matchedMasterIds = new LinkedHashSet<>();
        Set<String> unlinkedFallbackNormalizedNames = new LinkedHashSet<>();
        Map<UUID, AliasResolutionItem> aliasResolutionByIngredientId = new LinkedHashMap<>();
        Map<String, String> unrecognizedNormalizedToRaw = new LinkedHashMap<>();

        if (ingredientTermRepository != null) {
            boolean hasIds = !requestedIds.isEmpty();
            boolean hasTerms = !normalizedToDisplayInput.isEmpty();
            Collection<UUID> queryIds = hasIds ? requestedIds : List.of(new UUID(0L, 0L));
            Collection<String> queryTerms = hasTerms ? normalizedToDisplayInput.keySet() : List.of("__cookly_no_term__");

            List<IngredientTerm> resolvedTerms = ingredientTermRepository
                    .findAllUsableByIngredientIdsOrLowerNormalizedTerms(hasIds, queryIds, hasTerms, queryTerms);
            Set<String> resolvedNormalizedInputs = new HashSet<>();

            for (IngredientTerm term : resolvedTerms) {
                Ingredient master = term.getIngredient();
                matchedMasterIds.add(master.getId());
                String normMasterName = NormalizationUtils.normalizeSearchText(master.getNormalizedName());
                if (normMasterName != null) {
                    unlinkedFallbackNormalizedNames.add(normMasterName);
                }
                if (hasTerms) {
                    String normTerm = term.getNormalizedTerm().toLowerCase(Locale.ROOT);
                    if (normalizedToDisplayInput.containsKey(normTerm)) {
                        resolvedNormalizedInputs.add(normTerm);
                        if (term.getTermType() == IngredientTermType.ALIAS) {
                            String rawInput = normalizedToDisplayInput.getOrDefault(normTerm, term.getDisplayTerm());
                            aliasResolutionByIngredientId.putIfAbsent(
                                    master.getId(),
                                    new AliasResolutionItem(
                                            rawInput,
                                            master.getId(),
                                            master.getName(),
                                            term.getDisplayTerm()
                                    )
                            );
                        }
                    }
                }
            }

            if (hasTerms) {
                for (Map.Entry<String, String> entry : normalizedToDisplayInput.entrySet()) {
                    if (!resolvedNormalizedInputs.contains(entry.getKey())) {
                        unrecognizedNormalizedToRaw.put(entry.getKey(), entry.getValue());
                        unlinkedFallbackNormalizedNames.add(entry.getKey());
                    }
                }
            }
        } else {
            if (!requestedIds.isEmpty()) {
                Map<UUID, Ingredient> usableByIds = ingredientService.findUsableByIds(requestedIds);
                for (Ingredient master : usableByIds.values()) {
                    matchedMasterIds.add(master.getId());
                    String normMasterName = NormalizationUtils.normalizeSearchText(master.getNormalizedName());
                    if (normMasterName != null) {
                        unlinkedFallbackNormalizedNames.add(normMasterName);
                    }
                }
            }
            if (!normalizedToDisplayInput.isEmpty()) {
                Set<String> resolvedNormalizedInputs = new HashSet<>();
                List<Ingredient> usableByNames = ingredientRepository
                        .findAllActiveByLowerNormalizedNameIn(normalizedToDisplayInput.keySet());
                for (Ingredient master : usableByNames) {
                    String normMasterName = NormalizationUtils.normalizeSearchText(master.getNormalizedName());
                    if (normMasterName != null) {
                        resolvedNormalizedInputs.add(normMasterName);
                        unlinkedFallbackNormalizedNames.add(normMasterName);
                    }
                    matchedMasterIds.add(master.getId());
                }
                for (Map.Entry<String, String> entry : normalizedToDisplayInput.entrySet()) {
                    if (!resolvedNormalizedInputs.contains(entry.getKey())) {
                        unrecognizedNormalizedToRaw.put(entry.getKey(), entry.getValue());
                        unlinkedFallbackNormalizedNames.add(entry.getKey());
                    }
                }
            }
        }

        if (matchedMasterIds.isEmpty() && unlinkedFallbackNormalizedNames.isEmpty()) {
            return Page.empty(normalizedPageable);
        }

        // Phase 2: PostgreSQL SQL pushdown scoring, required-only aggregation & bounded LIMIT/OFFSET pagination.
        Page<SmartRecipeScoreRow> scorePage = recipeRepository.findSmartIngredientMatches(
                matchedMasterIds,
                unlinkedFallbackNormalizedNames,
                normalizedPageable
        );
        if (scorePage.isEmpty()) {
            return new PageImpl<>(List.of(), normalizedPageable, scorePage.getTotalElements());
        }

        // Phase 3: Hydrate ONLY the matched page (<= 50 recipes) in bounded O(1) batch queries.
        List<UUID> pageRecipeIds = scorePage.getContent().stream()
                .map(SmartRecipeScoreRow::recipeId)
                .toList();

        Map<UUID, Recipe> loadedRecipesById = new HashMap<>();
        for (Recipe recipe : recipeRepository.findAllPublishedWithDetailsByIdIn(pageRecipeIds)) {
            loadedRecipesById.put(recipe.getId(), recipe);
        }

        List<Recipe> orderedPageRecipes = new ArrayList<>(pageRecipeIds.size());
        for (UUID id : pageRecipeIds) {
            Recipe loaded = loadedRecipesById.get(id);
            if (loaded != null) {
                orderedPageRecipes.add(loaded);
            }
        }

        List<RecipeSummaryResponse> summaries = hydrateSummaries(orderedPageRecipes, viewerUserId);
        Map<UUID, RecipeSummaryResponse> summaryByRecipeId = new HashMap<>(summaries.size());
        for (RecipeSummaryResponse summary : summaries) {
            summaryByRecipeId.put(summary.id(), summary);
        }

        Map<UUID, List<RecipeIngredient>> requiredLinesByRecipeId = new HashMap<>();
        for (RecipeIngredient line : recipeIngredientRepository.findAllRequiredWithIngredientByRecipeIdIn(pageRecipeIds)) {
            requiredLinesByRecipeId.computeIfAbsent(line.getRecipe().getId(), ignored -> new ArrayList<>()).add(line);
        }

        List<SmartIngredientSearchResult> results = new ArrayList<>(scorePage.getContent().size());
        for (SmartRecipeScoreRow row : scorePage.getContent()) {
            RecipeSummaryResponse summary = summaryByRecipeId.get(row.recipeId());
            if (summary == null) {
                continue;
            }
            List<RecipeIngredient> requiredLines = requiredLinesByRecipeId.getOrDefault(row.recipeId(), List.of());
            List<String> matchedNames = new ArrayList<>();
            List<String> missingNames = new ArrayList<>();
            List<AliasResolutionItem> recipeAliases = new ArrayList<>();
            Set<UUID> recordedAliasIngredientIds = new HashSet<>();
            Set<String> fallbackMatchedKeys = new HashSet<>();

            for (RecipeIngredient line : requiredLines) {
                UUID linkedId = line.getIngredient() != null ? line.getIngredient().getId() : null;
                boolean matchedByMasterId = linkedId != null && matchedMasterIds.contains(linkedId);
                String normLineName = NormalizationUtils.normalizeSearchText(line.getIngredientName());
                // Fallback text matching applies exclusively to unlinked free-text rows (linkedId == null).
                boolean matchedByUnlinked = linkedId == null
                        && normLineName != null
                        && unlinkedFallbackNormalizedNames.contains(normLineName);

                if (matchedByMasterId || matchedByUnlinked) {
                    matchedNames.add(line.getIngredientName());
                    if (matchedByMasterId && recordedAliasIngredientIds.add(linkedId)) {
                        AliasResolutionItem aliasItem = aliasResolutionByIngredientId.get(linkedId);
                        if (aliasItem != null) {
                            recipeAliases.add(aliasItem);
                        }
                    }
                    if (matchedByUnlinked && unrecognizedNormalizedToRaw.containsKey(normLineName)) {
                        fallbackMatchedKeys.add(normLineName);
                    }
                } else {
                    missingNames.add(line.getIngredientName());
                }
            }

            List<String> unrecognizedForRecipe = new ArrayList<>();
            for (Map.Entry<String, String> entry : unrecognizedNormalizedToRaw.entrySet()) {
                if (!fallbackMatchedKeys.contains(entry.getKey())) {
                    unrecognizedForRecipe.add(entry.getValue());
                }
            }

            results.add(new SmartIngredientSearchResult(
                    summary,
                    row.matchedCount(),
                    row.totalRequiredIngredients(),
                    row.missingCount(),
                    row.matchRatio(),
                    matchedNames,
                    missingNames,
                    recipeAliases,
                    unrecognizedForRecipe
            ));
        }

        return new PageImpl<>(results, normalizedPageable, scorePage.getTotalElements());
    }

    private List<RecipeSummaryResponse> hydrateSummaries(List<Recipe> recipes) {
        return hydrateSummaries(recipes, null);
    }

    private List<RecipeSummaryResponse> hydrateSummaries(List<Recipe> recipes, UUID viewerUserId) {
        if (recipes.isEmpty()) {
            return List.of();
        }
        List<UUID> recipeIds = new ArrayList<>(recipes.size());
        Set<UUID> categoryIdsToFetch = new LinkedHashSet<>();
        Set<UUID> authorIdsToFetch = new LinkedHashSet<>();
        Map<UUID, Category> categoryMap = new HashMap<>();
        Map<UUID, User> authorMap = new HashMap<>();

        for (Recipe recipe : recipes) {
            recipeIds.add(recipe.getId());
            Category category = recipe.getCategory();
            if (Hibernate.isInitialized(category)) {
                categoryMap.put(category.getId(), category);
            } else {
                categoryIdsToFetch.add(category.getId());
            }

            User author = recipe.getAuthor();
            if (Hibernate.isInitialized(author)) {
                authorMap.put(author.getId(), author);
            } else {
                authorIdsToFetch.add(author.getId());
            }
        }

        if (!categoryIdsToFetch.isEmpty()) {
            for (Category category : categoryRepository.findAllById(categoryIdsToFetch)) {
                categoryMap.put(category.getId(), category);
            }
        }
        if (!authorIdsToFetch.isEmpty()) {
            for (User author : userRepository.findAllById(authorIdsToFetch)) {
                authorMap.put(author.getId(), author);
            }
        }

        Map<UUID, List<RecipeImage>> imagesByRecipeId = new HashMap<>();
        for (RecipeImage image : recipeImageRepository.findAllByRecipeIdInOrderBySortOrderAsc(recipeIds)) {
            imagesByRecipeId.computeIfAbsent(image.getRecipe().getId(), ignored -> new ArrayList<>()).add(image);
        }

        Map<UUID, RecipeNutrition> nutritionByRecipeId = new HashMap<>();
        for (RecipeNutrition nutrition : recipeNutritionRepository.findAllByRecipeIdIn(recipeIds)) {
            nutritionByRecipeId.put(nutrition.getRecipeId(), nutrition);
        }

        Map<UUID, List<TagResponse>> tagsByRecipeId = new HashMap<>();
        for (RecipeTag recipeTag : recipeTagRepository.findAllWithTagByRecipeIdIn(recipeIds)) {
            tagsByRecipeId.computeIfAbsent(recipeTag.getId().getRecipeId(), ignored -> new ArrayList<>())
                    .add(recipeMapper.toTagResponse(recipeTag.getTag()));
        }

        Map<UUID, RecipeEngagementStats> statsByRecipeId = new HashMap<>();
        if (recipeEngagementStatsRepository != null) {
            for (RecipeEngagementStats stats : recipeEngagementStatsRepository.findAllByRecipeIdIn(recipeIds)) {
                statsByRecipeId.put(stats.getRecipeId(), stats);
            }
        }

        Set<UUID> viewerFavoritedIds = viewerUserId != null && recipeViewerFavoritePort != null
                ? recipeViewerFavoritePort.findFavoritedRecipeIds(viewerUserId, recipeIds)
                : Set.of();

        List<RecipeSummaryResponse> summaries = new ArrayList<>(recipes.size());
        for (Recipe recipe : recipes) {
            UUID id = recipe.getId();
            Boolean viewerFavorited = viewerUserId != null ? Boolean.valueOf(viewerFavoritedIds.contains(id)) : null;
            summaries.add(recipeMapper.toSummaryResponse(
                    recipe,
                    categoryMap.get(recipe.getCategory().getId()),
                    authorMap.get(recipe.getAuthor().getId()),
                    imagesByRecipeId.getOrDefault(id, List.of()),
                    nutritionByRecipeId.get(id),
                    tagsByRecipeId.getOrDefault(id, List.of()),
                    statsByRecipeId.get(id),
                    viewerFavorited
            ));
        }
        return summaries;
    }

    private RecipeDetailResponse loadAndMapDetail(Recipe recipe, boolean includeModerationMetadata) {
        return loadAndMapDetail(recipe, includeModerationMetadata, null);
    }

    private RecipeDetailResponse loadAndMapDetail(
            Recipe recipe,
            boolean includeModerationMetadata,
            UUID viewerUserId
    ) {
        UUID recipeId = recipe.getId();
        List<RecipeIngredient> ingredients = recipeIngredientRepository.findAllWithIngredientByRecipeId(recipeId);
        List<CookingStep> steps = cookingStepRepository.findAllByRecipeIdOrderByStepNumberAsc(recipeId);
        List<RecipeImage> images = recipeImageRepository.findAllByRecipeIdOrderBySortOrderAsc(recipeId);
        RecipeNutrition nutrition = recipeNutritionRepository.findByRecipeId(recipeId).orElse(null);
        List<TagResponse> tags = recipeMapper.toTagResponses(recipeTagRepository.findAllWithTagByRecipeId(recipeId));

        RecipeEngagementStats engagementStats = recipeEngagementStatsRepository != null
                ? recipeEngagementStatsRepository.findById(recipeId).orElse(null)
                : null;
        Boolean viewerFavorited = viewerUserId != null && recipeViewerFavoritePort != null
                ? Boolean.valueOf(recipeViewerFavoritePort.findFavoritedRecipeIds(viewerUserId, List.of(recipeId)).contains(recipeId))
                : null;

        Category category = resolveCategory(recipe.getCategory());
        User author = resolveUser(recipe.getAuthor());
        User reviewedBy = includeModerationMetadata ? resolveUser(recipe.getReviewedBy()) : null;

        return recipeMapper.toDetailResponse(
                recipe,
                category,
                author,
                reviewedBy,
                ingredients,
                steps,
                images,
                nutrition,
                tags,
                includeModerationMetadata,
                engagementStats,
                viewerFavorited
        );
    }

    private RecipeDetailResponse mapDetailFromAttachedRecipe(
            Recipe recipe,
            Category category,
            User author,
            User reviewedBy,
            RecipeNutrition nutrition,
            boolean includeModerationMetadata
    ) {
        List<TagResponse> tags = recipeMapper.toTagResponses(recipe.getRecipeTags());
        return recipeMapper.toDetailResponse(
                recipe,
                category,
                author,
                reviewedBy,
                recipe.getRecipeIngredients(),
                recipe.getCookingSteps(),
                recipe.getRecipeImages(),
                nutrition,
                tags,
                includeModerationMetadata
        );
    }

    private RecipePayload normalizeAndValidatePayload(
            String rawTitle,
            String rawSummary,
            String rawDescription,
            UUID categoryId,
            RecipeDifficulty difficulty,
            Integer prepTimeMinutes,
            Integer cookTimeMinutes,
            Integer servings,
            List<RecipeIngredientRequest> rawIngredients,
            List<CookingStepRequest> rawSteps,
            List<RecipeImageRequest> rawImages,
            RecipeNutritionRequest rawNutrition,
            List<String> rawTags
    ) {
        String title = NormalizationUtils.trimToNull(rawTitle, MAX_TITLE_LENGTH, "title");
        if (title == null) {
            throw new BadRequestException("Recipe title must not be blank");
        }
        NormalizationUtils.rejectHtmlMarkup(title, "title");

        String summary = NormalizationUtils.trimToNull(rawSummary, MAX_SUMMARY_LENGTH, "summary");
        NormalizationUtils.rejectHtmlMarkup(summary, "summary");

        String description = NormalizationUtils.trimToNull(rawDescription, MAX_DESCRIPTION_LENGTH, "description");
        NormalizationUtils.rejectHtmlMarkup(description, "description");

        if (categoryId == null) {
            throw new BadRequestException("Category ID is required");
        }
        if (difficulty == null) {
            throw new BadRequestException("Difficulty is required");
        }
        if (prepTimeMinutes == null || prepTimeMinutes < 0) {
            throw new BadRequestException("Prep time must be greater than or equal to 0");
        }
        if (cookTimeMinutes == null || cookTimeMinutes < 0) {
            throw new BadRequestException("Cook time must be greater than or equal to 0");
        }
        if (servings == null || servings <= 0) {
            throw new BadRequestException("Servings must be at least 1");
        }

        List<NormalizedIngredientInput> ingredients = normalizeIngredientRequests(rawIngredients);
        Set<UUID> catalogIds = new LinkedHashSet<>();
        for (NormalizedIngredientInput item : ingredients) {
            if (item.ingredientId() != null) {
                catalogIds.add(item.ingredientId());
            }
        }

        List<NormalizedStepInput> steps = normalizeCookingStepRequests(rawSteps);
        Set<Integer> validStepNumbers = new HashSet<>();
        for (NormalizedStepInput step : steps) {
            validStepNumbers.add(step.stepNumber());
        }

        List<NormalizedImageInput> images = normalizeImageRequests(rawImages, validStepNumbers);
        NormalizedNutritionInput nutrition = normalizeNutritionRequest(rawNutrition);
        List<String> tags = normalizeTagInputs(rawTags);

        return new RecipePayload(
                title,
                summary,
                description,
                categoryId,
                difficulty,
                prepTimeMinutes,
                cookTimeMinutes,
                servings,
                ingredients,
                catalogIds,
                steps,
                images,
                nutrition,
                tags
        );
    }

    private List<NormalizedIngredientInput> normalizeIngredientRequests(List<RecipeIngredientRequest> rawIngredients) {
        if (rawIngredients == null || rawIngredients.isEmpty()) {
            return List.of();
        }
        if (rawIngredients.size() > MAX_INGREDIENTS_PER_RECIPE) {
            throw new BadRequestException("Recipe cannot contain more than " + MAX_INGREDIENTS_PER_RECIPE + " ingredients");
        }

        List<NormalizedIngredientInput> normalized = new ArrayList<>(rawIngredients.size());
        Set<UUID> seenCatalogIds = new HashSet<>();
        Set<String> seenFreeTextNames = new HashSet<>();

        for (int index = 0; index < rawIngredients.size(); index++) {
            RecipeIngredientRequest item = rawIngredients.get(index);
            if (item == null) {
                throw new BadRequestException("Recipe ingredient entry must not be null");
            }

            UUID ingredientId = item.ingredientId();
            String ingredientName = NormalizationUtils.trimToNull(
                    item.ingredientName(),
                    MAX_INGREDIENT_NAME_LENGTH,
                    "ingredientName"
            );
            NormalizationUtils.rejectHtmlMarkup(ingredientName, "ingredientName");

            if (ingredientId != null) {
                if (!seenCatalogIds.add(ingredientId)) {
                    throw new BadRequestException(
                            "DUPLICATE_RECIPE_INGREDIENT",
                            "Duplicate master ingredient ID in recipe: " + ingredientId
                    );
                }
            } else {
                if (ingredientName == null) {
                    throw new BadRequestException(
                            "Ingredient name is required when ingredientId is omitted"
                    );
                }
                String freeTextKey = NormalizationUtils.normalizeSearchText(ingredientName);
                if (freeTextKey != null && !seenFreeTextNames.add(freeTextKey)) {
                    throw new BadRequestException(
                            "DUPLICATE_RECIPE_INGREDIENT",
                            "Duplicate ingredient name in recipe: " + ingredientName
                    );
                }
            }

            String groupName = NormalizationUtils.trimToNull(item.groupName(), MAX_GROUP_NAME_LENGTH, "groupName");
            NormalizationUtils.rejectHtmlMarkup(groupName, "groupName");

            BigDecimal quantity = item.quantity();
            if (quantity != null) {
                if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BadRequestException("Ingredient quantity must be greater than zero");
                }
                if (quantity.scale() > 3 || quantity.compareTo(MAX_INGREDIENT_QUANTITY) > 0) {
                    throw new BadRequestException("Ingredient quantity must fit NUMERIC(10,3)");
                }
            }

            String unit = NormalizationUtils.trimToNull(item.unit(), MAX_UNIT_LENGTH, "unit");
            NormalizationUtils.rejectHtmlMarkup(unit, "unit");

            String preparationNote = NormalizationUtils.trimToNull(
                    item.preparationNote(),
                    MAX_PREP_NOTE_LENGTH,
                    "preparationNote"
            );
            NormalizationUtils.rejectHtmlMarkup(preparationNote, "preparationNote");

            boolean optional = Boolean.TRUE.equals(item.optional());
            int sortOrder = item.sortOrder() == null ? index : item.sortOrder();
            if (sortOrder < 0) {
                throw new BadRequestException("Ingredient sortOrder must be greater than or equal to 0");
            }

            normalized.add(new NormalizedIngredientInput(
                    ingredientId,
                    ingredientName,
                    groupName,
                    quantity,
                    unit,
                    preparationNote,
                    optional,
                    sortOrder
            ));
        }

        return normalized;
    }

    private List<NormalizedStepInput> normalizeCookingStepRequests(List<CookingStepRequest> rawSteps) {
        if (rawSteps == null || rawSteps.isEmpty()) {
            return List.of();
        }
        if (rawSteps.size() > MAX_STEPS_PER_RECIPE) {
            throw new BadRequestException("Recipe cannot contain more than " + MAX_STEPS_PER_RECIPE + " cooking steps");
        }

        Map<Integer, NormalizedStepInput> stepsByNumber = new LinkedHashMap<>();
        for (CookingStepRequest step : rawSteps) {
            if (step == null) {
                throw new BadRequestException("Cooking step entry must not be null");
            }
            if (step.stepNumber() == null || step.stepNumber() < 1) {
                throw new BadRequestException("INVALID_COOKING_STEPS", "Step number must be at least 1");
            }
            String title = NormalizationUtils.trimToNull(step.title(), MAX_STEP_TITLE_LENGTH, "step.title");
            NormalizationUtils.rejectHtmlMarkup(title, "step.title");

            String instruction = NormalizationUtils.trimToNull(
                    step.instruction(),
                    MAX_STEP_INSTRUCTION_LENGTH,
                    "step.instruction"
            );
            if (instruction == null) {
                throw new BadRequestException("Step instruction must not be blank");
            }
            NormalizationUtils.rejectHtmlMarkup(instruction, "step.instruction");

            Integer durationSeconds = step.durationSeconds();
            if (durationSeconds != null && durationSeconds < 0) {
                throw new BadRequestException("Step duration must be greater than or equal to 0");
            }

            String tip = NormalizationUtils.trimToNull(step.tip(), MAX_STEP_TIP_LENGTH, "step.tip");
            NormalizationUtils.rejectHtmlMarkup(tip, "step.tip");

            NormalizedStepInput normalizedStep = new NormalizedStepInput(
                    step.stepNumber(),
                    title,
                    instruction,
                    durationSeconds,
                    tip
            );
            if (stepsByNumber.putIfAbsent(step.stepNumber(), normalizedStep) != null) {
                throw new BadRequestException(
                        "INVALID_COOKING_STEPS",
                        "Duplicate cooking step number: " + step.stepNumber()
                );
            }
        }

        List<NormalizedStepInput> contiguous = new ArrayList<>(stepsByNumber.size());
        for (int expectedNumber = 1; expectedNumber <= stepsByNumber.size(); expectedNumber++) {
            NormalizedStepInput step = stepsByNumber.get(expectedNumber);
            if (step == null) {
                throw new BadRequestException(
                        "INVALID_COOKING_STEPS",
                        "Cooking steps must be sequential from 1 without gaps; missing step " + expectedNumber
                );
            }
            contiguous.add(step);
        }
        return contiguous;
    }

    private List<NormalizedImageInput> normalizeImageRequests(
            List<RecipeImageRequest> rawImages,
            Set<Integer> validStepNumbers
    ) {
        if (rawImages == null || rawImages.isEmpty()) {
            return List.of();
        }
        if (rawImages.size() > MAX_IMAGES_PER_RECIPE) {
            throw new BadRequestException("Recipe cannot contain more than " + MAX_IMAGES_PER_RECIPE + " images");
        }

        List<NormalizedImageInput> normalized = new ArrayList<>(rawImages.size());
        int primaryCount = 0;

        for (int index = 0; index < rawImages.size(); index++) {
            RecipeImageRequest image = rawImages.get(index);
            if (image == null) {
                throw new BadRequestException("Recipe image entry must not be null");
            }
            if (image.imageType() == null) {
                throw new BadRequestException("Recipe image type is required");
            }

            RecipeImageType imageType = image.imageType();
            Integer stepNumber = image.stepNumber();
            if (imageType == RecipeImageType.STEP) {
                if (stepNumber == null || !validStepNumbers.contains(stepNumber)) {
                    throw new BadRequestException(
                            "INVALID_STEP_IMAGE_REFERENCE",
                            "STEP image must reference a valid cooking step number in this recipe"
                    );
                }
            } else if (stepNumber != null) {
                throw new BadRequestException(
                        "INVALID_STEP_IMAGE_REFERENCE",
                        "COVER and GALLERY images must not reference a stepNumber"
                );
            }

            String publicId = NormalizationUtils.trimToNull(
                    image.cloudinaryPublicId(),
                    MAX_PUBLIC_ID_LENGTH,
                    "cloudinaryPublicId"
            );
            if (publicId == null) {
                throw new BadRequestException("Cloudinary public ID must not be blank");
            }
            NormalizationUtils.rejectHtmlMarkup(publicId, "cloudinaryPublicId");

            String rawUrl = NormalizationUtils.trimToNull(image.imageUrl(), MAX_IMAGE_URL_LENGTH, "imageUrl");
            if (rawUrl == null) {
                throw new BadRequestException("Recipe image URL must not be blank");
            }
            String imageUrl = NormalizationUtils.normalizeHttpUrl(rawUrl, "imageUrl");

            String altText = NormalizationUtils.trimToNull(image.altText(), MAX_ALT_TEXT_LENGTH, "altText");
            NormalizationUtils.rejectHtmlMarkup(altText, "altText");

            boolean primary = Boolean.TRUE.equals(image.primary());
            if (primary) {
                primaryCount++;
                if (primaryCount > 1) {
                    throw new BadRequestException(
                            "MULTIPLE_PRIMARY_IMAGES",
                            "Recipe may have at most one primary image"
                    );
                }
            }

            int sortOrder = image.sortOrder() == null ? index : image.sortOrder();
            if (sortOrder < 0) {
                throw new BadRequestException("Image sortOrder must be greater than or equal to 0");
            }

            normalized.add(new NormalizedImageInput(
                    imageType,
                    stepNumber,
                    publicId,
                    imageUrl,
                    altText,
                    primary,
                    sortOrder
            ));
        }

        return normalized;
    }

    private NormalizedNutritionInput normalizeNutritionRequest(RecipeNutritionRequest rawNutrition) {
        if (rawNutrition == null) {
            return null;
        }
        Integer calories = rawNutrition.calories();
        if (calories != null && calories < 0) {
            throw new BadRequestException("Calories must be greater than or equal to 0");
        }

        BigDecimal proteinG = validateNutritionDecimal(rawNutrition.proteinG(), "proteinG");
        BigDecimal carbsG = validateNutritionDecimal(rawNutrition.carbsG(), "carbsG");
        BigDecimal fatG = validateNutritionDecimal(rawNutrition.fatG(), "fatG");
        BigDecimal fiberG = validateNutritionDecimal(rawNutrition.fiberG(), "fiberG");
        BigDecimal sugarG = validateNutritionDecimal(rawNutrition.sugarG(), "sugarG");
        BigDecimal sodiumMg = validateNutritionDecimal(rawNutrition.sodiumMg(), "sodiumMg");

        String servingUnit = NormalizationUtils.trimToNull(
                rawNutrition.servingUnit(),
                MAX_SERVING_UNIT_LENGTH,
                "servingUnit"
        );
        NormalizationUtils.rejectHtmlMarkup(servingUnit, "servingUnit");

        return new NormalizedNutritionInput(
                calories,
                proteinG,
                carbsG,
                fatG,
                fiberG,
                sugarG,
                sodiumMg,
                servingUnit
        );
    }

    private BigDecimal validateNutritionDecimal(BigDecimal value, String fieldName) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException(fieldName + " must be greater than or equal to 0");
        }
        if (value.scale() > 2 || value.compareTo(MAX_NUTRITION_DECIMAL) > 0) {
            throw new BadRequestException(fieldName + " must fit NUMERIC(8,2)");
        }
        return value;
    }

    private List<String> normalizeTagInputs(List<String> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return List.of();
        }
        if (rawTags.size() > 20) {
            throw new BadRequestException("Recipe cannot contain more than 20 tags");
        }
        List<String> cleaned = new ArrayList<>(rawTags.size());
        for (String rawTag : rawTags) {
            String collapsed = NormalizationUtils.collapseWhitespace(rawTag);
            if (collapsed == null) {
                throw new BadRequestException("Tag name must not be blank");
            }
            NormalizationUtils.rejectHtmlMarkup(collapsed, "tags");
            cleaned.add(collapsed);
        }
        return cleaned;
    }

    private List<PreparedIngredientLine> prepareIngredients(
            List<NormalizedIngredientInput> inputs,
            Map<UUID, Ingredient> availableIngredients
    ) {
        if (inputs.isEmpty()) {
            return List.of();
        }
        List<PreparedIngredientLine> prepared = new ArrayList<>(inputs.size());
        for (NormalizedIngredientInput input : inputs) {
            Ingredient master = null;
            String displayName = input.ingredientName();
            String resolvedUnit = input.unit();

            if (input.ingredientId() != null) {
                master = availableIngredients.get(input.ingredientId());
                if (master == null) {
                    if (ingredientRepository.findByIdAndDeletedAtIsNull(input.ingredientId()).isPresent()) {
                        throw new BadRequestException(
                                "INGREDIENT_INACTIVE",
                                "Ingredient is currently inactive: " + input.ingredientId()
                        );
                    }
                    throw new ResourceNotFoundException("Ingredient not found: " + input.ingredientId());
                }
                if (displayName == null) {
                    displayName = master.getName();
                }
                if (resolvedUnit != null) {
                    resolvedUnit = resolveAllowedUnit(master, resolvedUnit);
                }
            }

            prepared.add(new PreparedIngredientLine(
                    master,
                    displayName,
                    input.groupName(),
                    input.quantity(),
                    resolvedUnit,
                    input.preparationNote(),
                    input.optional(),
                    input.sortOrder()
            ));
        }
        return prepared;
    }

    private String resolveAllowedUnit(Ingredient master, String requestedUnit) {
        List<String> allowedUnits = master.getAllowedUnits();
        String defaultUnit = master.getDefaultUnit();
        if ((allowedUnits == null || allowedUnits.isEmpty()) && defaultUnit == null) {
            return requestedUnit;
        }
        if (defaultUnit != null && defaultUnit.equalsIgnoreCase(requestedUnit)) {
            return defaultUnit;
        }
        if (allowedUnits != null) {
            for (String allowed : allowedUnits) {
                if (allowed != null && allowed.equalsIgnoreCase(requestedUnit)) {
                    return allowed;
                }
            }
        }
        throw new BadRequestException(
                "UNSUPPORTED_INGREDIENT_UNIT",
                "Unit '" + requestedUnit + "' is not allowed for ingredient '" + master.getName() + "'"
        );
    }

    private void applyChildrenToRecipe(
            Recipe recipe,
            List<PreparedIngredientLine> ingredients,
            List<NormalizedStepInput> steps,
            List<NormalizedImageInput> images,
            List<Tag> resolvedTags
    ) {
        for (PreparedIngredientLine line : ingredients) {
            recipe.addIngredient(new RecipeIngredient(
                    recipe,
                    line.ingredient(),
                    line.ingredientName(),
                    line.groupName(),
                    line.quantity(),
                    line.unit(),
                    line.preparationNote(),
                    line.optional(),
                    line.sortOrder()
            ));
        }

        Map<Integer, CookingStep> stepByNumber = new HashMap<>(steps.size());
        for (NormalizedStepInput stepInput : steps) {
            CookingStep step = new CookingStep(
                    recipe,
                    stepInput.stepNumber(),
                    stepInput.title(),
                    stepInput.instruction(),
                    stepInput.durationSeconds(),
                    stepInput.tip()
            );
            recipe.addCookingStep(step);
            stepByNumber.put(stepInput.stepNumber(), step);
        }

        for (NormalizedImageInput imageInput : images) {
            CookingStep linkedStep = imageInput.imageType() == RecipeImageType.STEP
                    ? stepByNumber.get(imageInput.stepNumber())
                    : null;
            recipe.addImage(new RecipeImage(
                    recipe,
                    imageInput.imageType(),
                    linkedStep,
                    imageInput.cloudinaryPublicId(),
                    imageInput.imageUrl(),
                    imageInput.altText(),
                    imageInput.primary(),
                    imageInput.sortOrder()
            ));
        }

        for (Tag tag : resolvedTags) {
            recipe.addTag(tag);
        }
    }

    private List<NormalizedImageInput> resolveCreateImages(
            UUID actorUserId,
            boolean isAdmin,
            List<NormalizedImageInput> images
    ) {
        if (mediaAssetBindingService == null || images == null || images.isEmpty()) {
            return images;
        }
        Set<String> distinctIds = extractDistinctPublicIds(images);
        Map<String, ClaimedMediaAsset> claimed = mediaAssetBindingService.claimRecipeImages(actorUserId, isAdmin, distinctIds);
        if (claimed.isEmpty()) {
            return images;
        }
        List<NormalizedImageInput> resolved = new ArrayList<>(images.size());
        for (NormalizedImageInput img : images) {
            ClaimedMediaAsset asset = claimed.get(img.cloudinaryPublicId());
            if (asset != null) {
                resolved.add(new NormalizedImageInput(
                        img.imageType(),
                        img.stepNumber(),
                        asset.publicId(),
                        asset.secureUrl(),
                        img.altText(),
                        img.primary(),
                        img.sortOrder()
                ));
            } else {
                resolved.add(img);
            }
        }
        return resolved;
    }

    private List<NormalizedImageInput> resolveUpdateImages(
            UUID actorUserId,
            boolean isAdmin,
            List<NormalizedImageInput> images,
            Collection<String> keptPublicIds,
            Collection<String> addedPublicIds,
            Map<String, String> existingSavedUrlsByPublicId
    ) {
        if (mediaAssetBindingService == null || images == null || images.isEmpty()) {
            return images;
        }
        Map<String, ClaimedMediaAsset> newlyClaimed = addedPublicIds.isEmpty()
                ? Map.of()
                : mediaAssetBindingService.claimRecipeImages(actorUserId, isAdmin, addedPublicIds);
        Map<String, String> keptTrustedUrls = keptPublicIds.isEmpty()
                ? Map.of()
                : mediaAssetBindingService.resolveExistingRecipeImageUrls(keptPublicIds, existingSavedUrlsByPublicId);

        List<NormalizedImageInput> resolved = new ArrayList<>(images.size());
        for (NormalizedImageInput img : images) {
            String publicId = img.cloudinaryPublicId();
            ClaimedMediaAsset claimed = newlyClaimed.get(publicId);
            String trustedUrl = claimed != null ? claimed.secureUrl() : keptTrustedUrls.get(publicId);
            if (trustedUrl != null) {
                resolved.add(new NormalizedImageInput(
                        img.imageType(),
                        img.stepNumber(),
                        claimed != null ? claimed.publicId() : publicId,
                        trustedUrl,
                        img.altText(),
                        img.primary(),
                        img.sortOrder()
                ));
            } else {
                resolved.add(img);
            }
        }
        return resolved;
    }

    private static Set<String> extractDistinctPublicIds(List<NormalizedImageInput> images) {
        if (images == null || images.isEmpty()) {
            return Set.of();
        }
        Set<String> ids = new LinkedHashSet<>();
        for (NormalizedImageInput img : images) {
            if (img.cloudinaryPublicId() != null) {
                ids.add(img.cloudinaryPublicId());
            }
        }
        return ids;
    }

    private Map<UUID, Ingredient> lockNewIngredients(Collection<UUID> ingredientIds) {
        if (ingredientIds == null || ingredientIds.isEmpty()) {
            return Map.of();
        }
        return ingredientService.findUsableByIdsForReference(ingredientIds);
    }

    private List<Tag> resolveTags(List<String> tagNames) {
        if (tagNames == null || tagNames.isEmpty()) {
            return List.of();
        }
        return tagService.resolveTags(tagNames);
    }

    private String resolveRecipeCodeForCreate(String rawRecipeCode) {
        String trimmed = NormalizationUtils.trimToNull(rawRecipeCode);
        if (trimmed != null) {
            String normalizedCode = trimmed.toUpperCase(Locale.ROOT);
            if (normalizedCode.length() > MAX_RECIPE_CODE_LENGTH
                    || !RECIPE_CODE_PATTERN.matcher(normalizedCode).matches()) {
                throw new BadRequestException(
                        "Recipe code may only contain uppercase letters, digits, underscores, and hyphens"
                );
            }
            if (recipeRepository.existsByRecipeCodeIgnoreCase(normalizedCode)) {
                throw new DuplicateResourceException(
                        "RECIPE_CODE_ALREADY_EXISTS",
                        "Recipe code already exists"
                );
            }
            return normalizedCode;
        }

        for (int attempt = 0; attempt < 5; attempt++) {
            String candidate = "RCP-" + UUID.randomUUID().toString()
                    .replace("-", "")
                    .substring(0, 16)
                    .toUpperCase(Locale.ROOT);
            if (!recipeRepository.existsByRecipeCodeIgnoreCase(candidate)) {
                return candidate;
            }
        }
        throw new ConflictException("RECIPE_CODE_GENERATION_FAILED", "Failed to generate a unique recipe code");
    }

    private String resolveSlugForCreate(String rawSlug, String title) {
        String explicitSlug = NormalizationUtils.trimToNull(rawSlug);
        if (explicitSlug != null) {
            String normalized = normalizeAndValidateExplicitSlug(explicitSlug);
            if (recipeRepository.existsBySlugIgnoreCaseAndDeletedAtIsNull(normalized)) {
                throw new DuplicateResourceException(
                        "RECIPE_SLUG_ALREADY_EXISTS",
                        "Recipe slug already exists"
                );
            }
            return normalized;
        }

        String generatedBase = buildBaseSlugFromTitle(title);
        if (!recipeRepository.existsBySlugIgnoreCaseAndDeletedAtIsNull(generatedBase)) {
            return generatedBase;
        }
        for (int suffix = 2; suffix <= 20; suffix++) {
            String candidate = generatedBase + "-" + suffix;
            if (!recipeRepository.existsBySlugIgnoreCaseAndDeletedAtIsNull(candidate)) {
                return candidate;
            }
        }
        String randomSuffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return generatedBase + "-" + randomSuffix;
    }

    private String resolveSlugForUpdate(String rawSlug, String existingSlug, UUID recipeId) {
        String explicitSlug = NormalizationUtils.trimToNull(rawSlug);
        if (explicitSlug == null) {
            return existingSlug;
        }
        String normalized = normalizeAndValidateExplicitSlug(explicitSlug);
        if (recipeRepository.existsBySlugIgnoreCaseAndDeletedAtIsNullAndIdNot(normalized, recipeId)) {
            throw new DuplicateResourceException(
                    "RECIPE_SLUG_ALREADY_EXISTS",
                    "Recipe slug already exists"
            );
        }
        return normalized;
    }

    private String normalizeAndValidateExplicitSlug(String rawSlug) {
        NormalizationUtils.rejectHtmlMarkup(rawSlug, "slug");
        String normalized = rawSlug.toLowerCase(Locale.ROOT);
        if (normalized.length() > MAX_SLUG_LENGTH || !SLUG_PATTERN.matcher(normalized).matches()) {
            throw new BadRequestException("Recipe slug must be lowercase kebab-case alphanumeric");
        }
        return normalized;
    }

    private String buildBaseSlugFromTitle(String title) {
        String generated = NormalizationUtils.generateSlug(title);
        if (generated == null || generated.isBlank()) {
            return "recipe-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        }
        if (generated.length() <= MAX_AUTO_SLUG_BASE_LENGTH) {
            return generated;
        }
        String truncated = generated.substring(0, MAX_AUTO_SLUG_BASE_LENGTH);
        while (truncated.endsWith("-")) {
            truncated = truncated.substring(0, truncated.length() - 1);
        }
        return truncated.isEmpty()
                ? "recipe-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                : truncated;
    }

    private RecipeNutrition persistCreateNutrition(Recipe savedRecipe, NormalizedNutritionInput input) {
        if (input == null) {
            return null;
        }
        RecipeNutrition nutrition = new RecipeNutrition(
                savedRecipe,
                input.calories(),
                input.proteinG(),
                input.carbsG(),
                input.fatG(),
                input.fiberG(),
                input.sugarG(),
                input.sodiumMg(),
                input.servingUnit()
        );
        return recipeNutritionRepository.saveAndFlush(nutrition);
    }

    private RecipeNutrition syncUpdateNutrition(Recipe savedRecipe, NormalizedNutritionInput input) {
        RecipeNutrition existing = recipeNutritionRepository.findByRecipeId(savedRecipe.getId()).orElse(null);
        if (input == null) {
            if (existing != null) {
                recipeNutritionRepository.delete(existing);
                recipeNutritionRepository.flush();
            }
            return null;
        }

        if (existing != null) {
            // Mutate the managed shared-PK entity in place so Hibernate emits UPDATE rather than duplicate INSERT.
            existing.setCalories(input.calories());
            existing.setProteinG(input.proteinG());
            existing.setCarbsG(input.carbsG());
            existing.setFatG(input.fatG());
            existing.setFiberG(input.fiberG());
            existing.setSugarG(input.sugarG());
            existing.setSodiumMg(input.sodiumMg());
            existing.setServingUnit(input.servingUnit());
            return recipeNutritionRepository.saveAndFlush(existing);
        }

        return persistCreateNutrition(savedRecipe, input);
    }

    private Recipe persistRecipe(Recipe recipe) {
        try {
            return recipeRepository.saveAndFlush(recipe);
        } catch (DataIntegrityViolationException ex) {
            String constraintName = PostgresConstraintUtils.findUniqueConstraintViolationName(ex).orElse(null);
            if ("uq_recipes_recipe_code".equals(constraintName)) {
                throw new DuplicateResourceException("RECIPE_CODE_ALREADY_EXISTS", "Recipe code already exists");
            }
            if ("uq_recipes_slug_active".equals(constraintName)) {
                throw new DuplicateResourceException("RECIPE_SLUG_ALREADY_EXISTS", "Recipe slug already exists");
            }
            if ("uq_cooking_steps_recipe_number".equals(constraintName)) {
                throw new BadRequestException("INVALID_COOKING_STEPS", "Duplicate cooking step number");
            }
            if ("uq_recipe_images_primary_per_recipe".equals(constraintName)) {
                throw new BadRequestException("MULTIPLE_PRIMARY_IMAGES", "Recipe may have at most one primary image");
            }
            throw ex;
        }
    }

    private void recordModerationLog(
            Recipe recipe,
            User actor,
            ModerationAction action,
            RecipeStatus fromStatus,
            RecipeStatus toStatus,
            String reason,
            Instant timestamp
    ) {
        if (moderationLogRepository == null) {
            return;
        }
        moderationLogRepository.saveAndFlush(new ModerationLog(
                recipe,
                actor,
                action,
                fromStatus,
                toStatus,
                reason,
                timestamp
        ));
    }

    private Recipe lockNonDeletedRecipeForUpdate(UUID recipeId) {
        return recipeRepository.findByIdAndDeletedAtIsNullForUpdate(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("Recipe not found"));
    }

    private User requireActiveUser(UUID userId) {
        if (userId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        User user = userRepository.findByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ForbiddenException("ACCOUNT_NOT_ACTIVE", "User account is not active");
        }
        return user;
    }

    private void assertOwner(Recipe recipe, UUID currentUserId) {
        if (!recipe.getAuthor().getId().equals(currentUserId)) {
            throw new ForbiddenException("You do not have permission to modify this recipe");
        }
    }

    private void requireCompleteRecipeContent(Collection<?> ingredients, Collection<?> cookingSteps) {
        if (ingredients == null || ingredients.isEmpty() || cookingSteps == null || cookingSteps.isEmpty()) {
            throw new UnprocessableEntityException(
                    "RECIPE_INCOMPLETE",
                    "Recipe must have at least 1 ingredient and at least 1 cooking step"
            );
        }
    }

    private void validateSearchCriteria(RecipeSearchCriteria criteria) {
        if (criteria == null) {
            return;
        }
        if (criteria.maxCookTime() != null && criteria.maxCookTime() < 0) {
            throw new BadRequestException("maxCookTime must be greater than or equal to 0");
        }
        if (criteria.maxCalories() != null && criteria.maxCalories() < 0) {
            throw new BadRequestException("maxCalories must be greater than or equal to 0");
        }
        if (criteria.minProteinG() != null && criteria.minProteinG().compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("minProteinG must be greater than or equal to 0");
        }
        if (criteria.maxCarbsG() != null && criteria.maxCarbsG().compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("maxCarbsG must be greater than or equal to 0");
        }
        if (criteria.maxFatG() != null && criteria.maxFatG().compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("maxFatG must be greater than or equal to 0");
        }
        String keyword = NormalizationUtils.collapseWhitespace(criteria.q());
        if (keyword != null && keyword.length() > MAX_SEARCH_QUERY_LENGTH) {
            throw new BadRequestException(
                    "SEARCH_KEYWORD_TOO_LONG",
                    "Search keyword must not exceed " + MAX_SEARCH_QUERY_LENGTH + " characters"
            );
        }
        String category = NormalizationUtils.collapseWhitespace(criteria.category());
        if (category != null && category.length() > MAX_FILTER_LENGTH) {
            throw new BadRequestException("Category filter must not exceed " + MAX_FILTER_LENGTH + " characters");
        }
        String tag = NormalizationUtils.collapseWhitespace(criteria.tag());
        if (tag != null && tag.length() > MAX_FILTER_LENGTH) {
            throw new BadRequestException("Tag filter must not exceed " + MAX_FILTER_LENGTH + " characters");
        }
    }

    private Category resolveCategory(Category category) {
        if (category == null) {
            return null;
        }
        return Hibernate.isInitialized(category)
                ? category
                : categoryRepository.findById(category.getId()).orElse(category);
    }

    private User resolveUser(User user) {
        if (user == null) {
            return null;
        }
        return Hibernate.isInitialized(user)
                ? user
                : userRepository.findById(user.getId()).orElse(user);
    }

    private static UUID parseUuidOrNull(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private record RecipePayload(
            String title,
            String summary,
            String description,
            UUID categoryId,
            RecipeDifficulty difficulty,
            int prepTimeMinutes,
            int cookTimeMinutes,
            int servings,
            List<NormalizedIngredientInput> ingredients,
            Set<UUID> catalogIngredientIds,
            List<NormalizedStepInput> cookingSteps,
            List<NormalizedImageInput> images,
            NormalizedNutritionInput nutrition,
            List<String> tags
    ) {
    }

    private record NormalizedIngredientInput(
            UUID ingredientId,
            String ingredientName,
            String groupName,
            BigDecimal quantity,
            String unit,
            String preparationNote,
            boolean optional,
            int sortOrder
    ) {
    }

    private record PreparedIngredientLine(
            Ingredient ingredient,
            String ingredientName,
            String groupName,
            BigDecimal quantity,
            String unit,
            String preparationNote,
            boolean optional,
            int sortOrder
    ) {
    }

    private record NormalizedStepInput(
            int stepNumber,
            String title,
            String instruction,
            Integer durationSeconds,
            String tip
    ) {
    }

    private record NormalizedImageInput(
            RecipeImageType imageType,
            Integer stepNumber,
            String cloudinaryPublicId,
            String imageUrl,
            String altText,
            boolean primary,
            int sortOrder
    ) {
    }

    private record NormalizedNutritionInput(
            Integer calories,
            BigDecimal proteinG,
            BigDecimal carbsG,
            BigDecimal fatG,
            BigDecimal fiberG,
            BigDecimal sugarG,
            BigDecimal sodiumMg,
            String servingUnit
    ) {
    }
}
