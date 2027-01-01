package com.cookly.planner.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.common.util.PaginationUtils;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.entity.IngredientGroup;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.planner.dto.ShoppingListDtos;
import com.cookly.planner.entity.MealPlan;
import com.cookly.planner.entity.MealPlanEntry;
import com.cookly.planner.entity.ShoppingList;
import com.cookly.planner.entity.ShoppingListIdempotencyRecord;
import com.cookly.planner.entity.ShoppingListItem;
import com.cookly.planner.entity.ShoppingListItemSource;
import com.cookly.planner.entity.ShoppingListItemSourceStatus;
import com.cookly.planner.repository.MealPlanEntryRepository;
import com.cookly.planner.repository.MealPlanRepository;
import com.cookly.planner.repository.ShoppingListIdempotencyRecordRepository;
import com.cookly.planner.repository.ShoppingListItemRepository;
import com.cookly.planner.repository.ShoppingListItemRepository.ShoppingListCountsProjection;
import com.cookly.planner.repository.ShoppingListRepository;
import com.cookly.planner.service.PlannerValidationSupport.DateRange;
import com.cookly.planner.service.ShoppingListAggregationService.AggregatedIngredientLine;
import com.cookly.planner.service.ShoppingListAggregationService.AggregationKey;
import com.cookly.planner.service.ShoppingListAggregationService.AggregationResult;
import com.cookly.planner.service.ShoppingUnitNormalizer.NormalizedMeasurement;
import com.cookly.recipe.service.PlannerRecipeReadPort;
import com.cookly.recipe.service.PlannerRecipeReadPort.PlannerRecipeIngredientLine;
import com.cookly.recipe.service.PlannerRecipeReadPort.PlannerRecipeSnapshot;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional Shopping List service separating request-level idempotency ({@code generate-from-meal-plan})
 * from explicit plan reconciliation ({@code regenerate}) while preserving manual items and purchased history.
 */
@Service
public class ShoppingListServiceImpl implements ShoppingListService {

    private static final int MAX_LIST_NAME_LENGTH = 150;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 100;
    private static final int MAX_ITEM_NAME_LENGTH = 150;
    private static final int MAX_GROUP_LENGTH = 60;
    private static final int MAX_UNIT_LENGTH = 40;
    private static final BigDecimal MAX_ITEM_QUANTITY = new BigDecimal("999999999.999");
    private static final Duration IDEMPOTENCY_RETENTION = Duration.ofHours(24);

    private static final Sort DEFAULT_LIST_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.desc("id")
    );
    private static final Set<String> ALLOWED_LIST_SORTS = Set.of("createdAt", "updatedAt", "name", "id");

    private final ShoppingListRepository shoppingListRepository;
    private final ShoppingListItemRepository shoppingListItemRepository;
    private final ShoppingListIdempotencyRecordRepository idempotencyRecordRepository;
    private final MealPlanRepository mealPlanRepository;
    private final MealPlanEntryRepository mealPlanEntryRepository;
    private final PlannerRecipeReadPort recipeReadPort;
    private final IngredientRepository ingredientRepository;
    private final ShoppingListAggregationService aggregationService;
    private final ShoppingUnitNormalizer unitNormalizer;
    private final PlannerValidationSupport validationSupport;
    private final EntityManager entityManager;
    private final Clock clock;

    public ShoppingListServiceImpl(
            ShoppingListRepository shoppingListRepository,
            ShoppingListItemRepository shoppingListItemRepository,
            ShoppingListIdempotencyRecordRepository idempotencyRecordRepository,
            MealPlanRepository mealPlanRepository,
            MealPlanEntryRepository mealPlanEntryRepository,
            PlannerRecipeReadPort recipeReadPort,
            IngredientRepository ingredientRepository,
            ShoppingListAggregationService aggregationService,
            ShoppingUnitNormalizer unitNormalizer,
            PlannerValidationSupport validationSupport,
            EntityManager entityManager,
            Clock clock
    ) {
        this.shoppingListRepository = shoppingListRepository;
        this.shoppingListItemRepository = shoppingListItemRepository;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.mealPlanRepository = mealPlanRepository;
        this.mealPlanEntryRepository = mealPlanEntryRepository;
        this.recipeReadPort = recipeReadPort;
        this.ingredientRepository = ingredientRepository;
        this.aggregationService = aggregationService;
        this.unitNormalizer = unitNormalizer;
        this.validationSupport = validationSupport;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ShoppingListDtos.ShoppingListSummaryResponse> listShoppingLists(UUID userId, Pageable pageable) {
        validationSupport.requireActiveUser(userId);
        Pageable normalizedPageable = PaginationUtils.normalizePageable(
                pageable,
                DEFAULT_LIST_SORT,
                ALLOWED_LIST_SORTS,
                "shoppingList"
        );
        Page<ShoppingList> listPage = shoppingListRepository.findAllByUserIdAndDeletedAtIsNull(userId, normalizedPageable);
        if (listPage.isEmpty()) {
            return new PageImpl<>(List.of(), normalizedPageable, listPage.getTotalElements());
        }

        List<UUID> listIds = listPage.getContent().stream().map(ShoppingList::getId).toList();
        Map<UUID, ShoppingListCountsProjection> countsByListId = new HashMap<>();
        for (ShoppingListCountsProjection projection : shoppingListItemRepository.summarizeCountsByShoppingListIdIn(listIds)) {
            countsByListId.put(projection.getShoppingListId(), projection);
        }

        List<ShoppingListDtos.ShoppingListSummaryResponse> summaries = listPage.getContent().stream()
                .map(list -> {
                    ShoppingListCountsProjection counts = countsByListId.get(list.getId());
                    return new ShoppingListDtos.ShoppingListSummaryResponse(
                            list.getId(),
                            list.getMealPlanId(),
                            list.getName(),
                            list.getPlanFromDate(),
                            list.getPlanToDate(),
                            counts != null ? counts.getTotalItemsCount() : 0L,
                            counts != null ? counts.getCheckedItemsCount() : 0L,
                            counts != null ? counts.getStaleItemsCount() : 0L,
                            list.getVersion(),
                            list.getCreatedAt(),
                            list.getUpdatedAt()
                    );
                })
                .toList();

        return new PageImpl<>(summaries, normalizedPageable, listPage.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public ShoppingListDtos.ShoppingListDetailResponse getShoppingList(UUID userId, UUID listId) {
        validationSupport.requireActiveUser(userId);
        ShoppingList list = requireOwnedShoppingList(listId, userId);
        List<ShoppingListDtos.SkippedMealEntryResponse> skipped = resolveSkippedEntriesForList(list, userId);
        return buildDetailResponse(list, skipped);
    }

    @Override
    @Transactional
    public ShoppingListDtos.ShoppingListDetailResponse createManualShoppingList(
            UUID userId,
            ShoppingListDtos.CreateShoppingListRequest request
    ) {
        validationSupport.requireActiveUser(userId);
        if (request == null) {
            throw new BadRequestException("Request body is required");
        }
        String name = validationSupport.sanitizeRequiredPlainText(request.name(), "name", MAX_LIST_NAME_LENGTH);
        ShoppingList saved = shoppingListRepository.saveAndFlush(new ShoppingList(userId, null, name, null, null));
        return buildDetailResponse(saved, List.of());
    }

    @Override
    @Transactional
    public ShoppingListDtos.GenerateShoppingListResult generateFromMealPlan(
            UUID userId,
            ShoppingListDtos.GenerateShoppingListFromMealPlanRequest request
    ) {
        validationSupport.requireActiveUser(userId);
        if (request == null) {
            throw new BadRequestException("Request body is required");
        }
        if (request.mealPlanId() == null) {
            throw new BadRequestException("VALIDATION_ERROR", "mealPlanId is required");
        }
        DateRange range = validationSupport.validateRequiredDateRange(request.fromDate(), request.toDate());
        String explicitName = validationSupport.sanitizeOptionalPlainText(request.name(), "name", MAX_LIST_NAME_LENGTH);
        String idempotencyKey = validationSupport.sanitizeOptionalPlainText(
                request.idempotencyKey(),
                "idempotencyKey",
                MAX_IDEMPOTENCY_KEY_LENGTH
        );

        MealPlan plan = mealPlanRepository.findByIdAndDeletedAtIsNull(request.mealPlanId())
                .orElseThrow(() -> new ResourceNotFoundException("MEAL_PLAN_NOT_FOUND", "Meal plan not found"));
        validationSupport.requireOwner(plan.getUserId(), userId, "meal plan");

        Instant now = Instant.now(clock);
        String payloadHash = computeGeneratePayloadHash(plan.getId(), range.fromDate(), range.toDate(), explicitName);

        if (idempotencyKey != null) {
            validationSupport.acquireShoppingIdempotencyLock(userId, idempotencyKey);
            Optional<ShoppingListIdempotencyRecord> existingRecordOpt =
                    idempotencyRecordRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);

            if (existingRecordOpt.isPresent()) {
                ShoppingListIdempotencyRecord existingRecord = existingRecordOpt.get();
                if (existingRecord.getExpiresAt().isAfter(now)) {
                    if (!payloadHash.equals(existingRecord.getRequestPayloadHash())) {
                        throw new ConflictException(
                                "IDEMPOTENCY_KEY_PAYLOAD_MISMATCH",
                                "Idempotency key was already used with a different request payload"
                        );
                    }
                    Optional<ShoppingList> existingListOpt =
                            shoppingListRepository.findByIdAndDeletedAtIsNull(existingRecord.getShoppingListId());
                    if (existingListOpt.isPresent()) {
                        ShoppingList existingList = existingListOpt.get();
                        List<ShoppingListDtos.SkippedMealEntryResponse> skipped =
                                resolveSkippedEntriesForList(existingList, userId);
                        return new ShoppingListDtos.GenerateShoppingListResult(
                                buildDetailResponse(existingList, skipped),
                                true
                        );
                    }
                }
                idempotencyRecordRepository.deleteByUserIdAndIdempotencyKey(userId, idempotencyKey);
                entityManager.flush();
            }
        }

        AggregationResult aggregated = aggregateMealPlanRange(plan.getId(), range, userId);
        if (aggregated.availableEntryCount() == 0) {
            throw new UnprocessableEntityException(
                    "EMPTY_MEAL_PLAN_RANGE",
                    "No available published recipes found in the selected meal plan date range"
            );
        }

        String listName = explicitName != null
                ? explicitName
                : formatDefaultGeneratedListName(range.fromDate(), range.toDate());

        ShoppingList savedList = shoppingListRepository.saveAndFlush(new ShoppingList(
                userId,
                plan.getId(),
                listName,
                range.fromDate(),
                range.toDate()
        ));

        List<ShoppingListItem> items = new ArrayList<>(aggregated.lines().size());
        int sortOrder = 0;
        for (AggregatedIngredientLine line : aggregated.lines()) {
            items.add(new ShoppingListItem(
                    savedList,
                    line.ingredientId(),
                    line.ingredientName(),
                    line.normalizedIngredientKey(),
                    line.ingredientGroup(),
                    line.quantity(),
                    line.unit(),
                    line.canonicalUnitKey(),
                    ShoppingListItemSource.GENERATED,
                    ShoppingListItemSourceStatus.ACTIVE,
                    false,
                    line.sourceRecipes(),
                    sortOrder++
            ));
        }
        shoppingListItemRepository.saveAll(items);
        entityManager.flush();

        if (idempotencyKey != null) {
            idempotencyRecordRepository.saveAndFlush(new ShoppingListIdempotencyRecord(
                    userId,
                    idempotencyKey,
                    payloadHash,
                    savedList.getId(),
                    now.plus(IDEMPOTENCY_RETENTION),
                    now
            ));
        }

        return new ShoppingListDtos.GenerateShoppingListResult(
                buildDetailResponse(savedList, aggregated.skippedEntries()),
                false
        );
    }

    @Override
    @Transactional
    public ShoppingListDtos.ShoppingListDetailResponse regenerateShoppingList(
            UUID userId,
            UUID listId,
            ShoppingListDtos.RegenerateShoppingListRequest request
    ) {
        validationSupport.requireActiveUser(userId);
        ShoppingList list = requireOwnedShoppingListForUpdate(listId, userId);
        if (list.getMealPlanId() == null) {
            throw new UnprocessableEntityException(
                    "MEAL_PLAN_LINK_REQUIRED",
                    "Only shopping lists generated from a meal plan can be regenerated"
            );
        }

        MealPlan plan = mealPlanRepository.findByIdAndDeletedAtIsNull(list.getMealPlanId())
                .orElseThrow(() -> new ResourceNotFoundException("MEAL_PLAN_NOT_FOUND", "Linked meal plan not found"));
        validationSupport.requireOwner(plan.getUserId(), userId, "meal plan");

        LocalDate rawFrom = request != null && (request.fromDate() != null || request.toDate() != null)
                ? request.fromDate()
                : list.getPlanFromDate();
        LocalDate rawTo = request != null && (request.fromDate() != null || request.toDate() != null)
                ? request.toDate()
                : list.getPlanToDate();
        DateRange targetRange = validationSupport.validateRequiredDateRange(rawFrom, rawTo);

        AggregationResult aggregated = aggregateMealPlanRange(plan.getId(), targetRange, userId);
        List<ShoppingListItem> currentItems = shoppingListItemRepository
                .findAllByShoppingListIdOrderByIngredientGroupAscSortOrderAscCreatedAtAscIdAsc(list.getId());

        Map<AggregationKey, ShoppingListItem> existingGeneratedByKey = new LinkedHashMap<>();
        for (ShoppingListItem item : currentItems) {
            if (item.getItemSource() == ShoppingListItemSource.GENERATED) {
                existingGeneratedByKey.put(
                        new AggregationKey(item.getNormalizedIngredientKey(), item.getCanonicalUnitKey()),
                        item
                );
            }
        }

        Map<AggregationKey, AggregatedIngredientLine> incomingByKey = new LinkedHashMap<>();
        for (AggregatedIngredientLine line : aggregated.lines()) {
            incomingByKey.put(line.key(), line);
        }

        // Phase 1: remove unchecked orphaned GENERATED items first (avoids unique-key contention on flush),
        // and transition checked orphaned GENERATED items to STALE_FROM_PLAN to preserve purchased history.
        List<ShoppingListItem> toDelete = new ArrayList<>();
        for (Map.Entry<AggregationKey, ShoppingListItem> entry : existingGeneratedByKey.entrySet()) {
            if (!incomingByKey.containsKey(entry.getKey())) {
                ShoppingListItem orphan = entry.getValue();
                if (orphan.isChecked()) {
                    orphan.setSourceStatus(ShoppingListItemSourceStatus.STALE_FROM_PLAN);
                } else {
                    toDelete.add(orphan);
                }
            }
        }
        if (!toDelete.isEmpty()) {
            shoppingListItemRepository.deleteAllInBatch(toDelete);
            entityManager.flush();
        }

        // Phase 2: update matching GENERATED items (preserving isChecked!) and insert newly added ones.
        int sortOrder = 0;
        List<ShoppingListItem> itemsToInsert = new ArrayList<>();
        for (AggregatedIngredientLine nextLine : aggregated.lines()) {
            ShoppingListItem existing = existingGeneratedByKey.get(nextLine.key());
            if (existing != null) {
                existing.setIngredientId(nextLine.ingredientId());
                existing.setIngredientName(nextLine.ingredientName());
                existing.setIngredientGroup(nextLine.ingredientGroup());
                existing.setQuantity(nextLine.quantity());
                existing.setUnit(nextLine.unit());
                existing.setSourceRecipes(nextLine.sourceRecipes());
                existing.setSourceStatus(ShoppingListItemSourceStatus.ACTIVE);
                existing.setSortOrder(sortOrder++);
            } else {
                itemsToInsert.add(new ShoppingListItem(
                        list,
                        nextLine.ingredientId(),
                        nextLine.ingredientName(),
                        nextLine.normalizedIngredientKey(),
                        nextLine.ingredientGroup(),
                        nextLine.quantity(),
                        nextLine.unit(),
                        nextLine.canonicalUnitKey(),
                        ShoppingListItemSource.GENERATED,
                        ShoppingListItemSourceStatus.ACTIVE,
                        false,
                        nextLine.sourceRecipes(),
                        sortOrder++
                ));
            }
        }
        if (!itemsToInsert.isEmpty()) {
            shoppingListItemRepository.saveAll(itemsToInsert);
        }

        list.setPlanFromDate(targetRange.fromDate());
        list.setPlanToDate(targetRange.toDate());
        ShoppingList updatedList = shoppingListRepository.saveAndFlush(list);

        return buildDetailResponse(updatedList, aggregated.skippedEntries());
    }

    @Override
    @Transactional
    public ShoppingListDtos.ShoppingListItemResponse addManualItem(
            UUID userId,
            UUID listId,
            ShoppingListDtos.CreateManualShoppingListItemRequest request
    ) {
        validationSupport.requireActiveUser(userId);
        if (request == null) {
            throw new BadRequestException("Request body is required");
        }
        ShoppingList list = requireOwnedShoppingListForUpdate(listId, userId);

        String ingredientName = validationSupport.sanitizeRequiredPlainText(
                request.ingredientName(),
                "ingredientName",
                MAX_ITEM_NAME_LENGTH
        );
        String explicitGroup = validationSupport.sanitizeOptionalPlainText(
                request.ingredientGroup(),
                "ingredientGroup",
                MAX_GROUP_LENGTH
        );
        String rawUnit = validationSupport.sanitizeOptionalPlainText(request.unit(), "unit", MAX_UNIT_LENGTH);
        BigDecimal quantity = normalizeValidatedPositiveQuantity(request.quantity());

        UUID ingredientId = null;
        String resolvedGroup = explicitGroup != null ? explicitGroup : IngredientGroup.OTHER.name();
        String masterNorm = null;

        if (request.ingredientId() != null) {
            Optional<Ingredient> masterOpt = ingredientRepository.findByIdAndDeletedAtIsNull(request.ingredientId());
            if (masterOpt.isPresent()) {
                Ingredient master = masterOpt.get();
                ingredientId = master.getId();
                masterNorm = master.getNormalizedName();
                if (explicitGroup == null && master.getIngredientGroup() != null) {
                    resolvedGroup = master.getIngredientGroup();
                }
            }
        }

        String normalizedIngredientKey = unitNormalizer.normalizeIngredientKey(ingredientId, masterNorm, ingredientName);
        NormalizedMeasurement unitMeta = unitNormalizer.normalize(quantity, rawUnit);

        ShoppingListItem item = shoppingListItemRepository.saveAndFlush(new ShoppingListItem(
                list,
                ingredientId,
                ingredientName,
                normalizedIngredientKey,
                resolvedGroup,
                quantity,
                rawUnit,
                unitMeta.canonicalUnitKey(),
                ShoppingListItemSource.MANUAL,
                ShoppingListItemSourceStatus.ACTIVE,
                false,
                null,
                0
        ));

        return toItemResponse(item);
    }

    @Override
    @Transactional
    public ShoppingListDtos.ShoppingListItemResponse updateItem(
            UUID userId,
            UUID listId,
            UUID itemId,
            ShoppingListDtos.UpdateShoppingListItemRequest request
    ) {
        validationSupport.requireActiveUser(userId);
        if (request == null) {
            throw new BadRequestException("Request body is required");
        }
        ShoppingList list = requireOwnedShoppingListForUpdate(listId, userId);
        ShoppingListItem item = shoppingListItemRepository.findByIdAndShoppingListIdForUpdate(itemId, list.getId())
                .orElseThrow(() -> new ResourceNotFoundException("SHOPPING_LIST_ITEM_NOT_FOUND", "Shopping list item not found"));

        boolean requestsFieldEdit = request.ingredientName() != null
                || request.ingredientGroup() != null
                || request.quantity() != null
                || request.unit() != null
                || Boolean.TRUE.equals(request.clearQuantity())
                || Boolean.TRUE.equals(request.clearUnit());

        if (requestsFieldEdit && item.getItemSource() != ShoppingListItemSource.MANUAL) {
            throw new BadRequestException(
                    "VALIDATION_ERROR",
                    "Only manual shopping list items support editing ingredient name, group, quantity, or unit"
            );
        }

        if (request.isChecked() != null) {
            item.setChecked(request.isChecked());
        }

        if (requestsFieldEdit) {
            if (request.ingredientName() != null) {
                String nextName = validationSupport.sanitizeRequiredPlainText(
                        request.ingredientName(),
                        "ingredientName",
                        MAX_ITEM_NAME_LENGTH
                );
                item.setIngredientName(nextName);
                item.setNormalizedIngredientKey(
                        unitNormalizer.normalizeIngredientKey(item.getIngredientId(), null, nextName)
                );
            }
            if (request.ingredientGroup() != null) {
                String nextGroup = validationSupport.sanitizeRequiredPlainText(
                        request.ingredientGroup(),
                        "ingredientGroup",
                        MAX_GROUP_LENGTH
                );
                item.setIngredientGroup(nextGroup);
            }
            BigDecimal nextQuantity = Boolean.TRUE.equals(request.clearQuantity())
                    ? null
                    : (request.quantity() != null
                            ? normalizeValidatedPositiveQuantity(request.quantity())
                            : item.getQuantity());
            String nextUnit = Boolean.TRUE.equals(request.clearUnit())
                    ? null
                    : (request.unit() != null
                            ? validationSupport.sanitizeOptionalPlainText(request.unit(), "unit", MAX_UNIT_LENGTH)
                            : item.getUnit());

            item.setQuantity(nextQuantity);
            item.setUnit(nextUnit);
            NormalizedMeasurement nextUnitMeta = unitNormalizer.normalize(nextQuantity, nextUnit);
            item.setCanonicalUnitKey(nextUnitMeta.canonicalUnitKey());
        }

        ShoppingListItem saved = shoppingListItemRepository.saveAndFlush(item);
        return toItemResponse(saved);
    }

    @Override
    @Transactional
    public void deleteItem(UUID userId, UUID listId, UUID itemId) {
        validationSupport.requireActiveUser(userId);
        ShoppingList list = requireOwnedShoppingListForUpdate(listId, userId);
        ShoppingListItem item = shoppingListItemRepository.findByIdAndShoppingListIdForUpdate(itemId, list.getId())
                .orElseThrow(() -> new ResourceNotFoundException("SHOPPING_LIST_ITEM_NOT_FOUND", "Shopping list item not found"));
        shoppingListItemRepository.delete(item);
        entityManager.flush();
    }

    @Override
    @Transactional
    public void deleteShoppingList(UUID userId, UUID listId) {
        validationSupport.requireActiveUser(userId);
        ShoppingList list = requireOwnedShoppingListForUpdate(listId, userId);
        list.softDelete(Instant.now(clock));
        shoppingListRepository.saveAndFlush(list);
    }

    private ShoppingList requireOwnedShoppingList(UUID listId, UUID userId) {
        ShoppingList list = shoppingListRepository.findByIdAndDeletedAtIsNull(listId)
                .orElseThrow(() -> new ResourceNotFoundException("SHOPPING_LIST_NOT_FOUND", "Shopping list not found"));
        validationSupport.requireOwner(list.getUserId(), userId, "shopping list");
        return list;
    }

    private ShoppingList requireOwnedShoppingListForUpdate(UUID listId, UUID userId) {
        ShoppingList list = shoppingListRepository.findByIdAndDeletedAtIsNullForUpdate(listId)
                .orElseThrow(() -> new ResourceNotFoundException("SHOPPING_LIST_NOT_FOUND", "Shopping list not found"));
        validationSupport.requireOwner(list.getUserId(), userId, "shopping list");
        return list;
    }

    private AggregationResult aggregateMealPlanRange(UUID planId, DateRange range, UUID userId) {
        List<MealPlanEntry> entries = mealPlanEntryRepository.findAllInDateRangeOrdered(
                planId,
                range.fromDate(),
                range.toDate()
        );
        if (entries.isEmpty()) {
            return new AggregationResult(0, List.of(), List.of());
        }
        List<UUID> recipeIds = entries.stream().map(MealPlanEntry::getRecipeId).distinct().toList();
        Map<UUID, PlannerRecipeSnapshot> snapshots = recipeReadPort.loadHistoricalRecipeSnapshots(recipeIds, userId);
        List<UUID> availableRecipeIds = snapshots.values().stream()
                .filter(PlannerRecipeSnapshot::available)
                .map(PlannerRecipeSnapshot::id)
                .toList();
        Map<UUID, List<PlannerRecipeIngredientLine>> ingredientLines =
                recipeReadPort.loadIngredientLinesByRecipeId(availableRecipeIds);
        return aggregationService.aggregate(entries, snapshots, ingredientLines);
    }

    private List<ShoppingListDtos.SkippedMealEntryResponse> resolveSkippedEntriesForList(ShoppingList list, UUID userId) {
        if (list.getMealPlanId() == null || list.getPlanFromDate() == null || list.getPlanToDate() == null) {
            return List.of();
        }
        Optional<MealPlan> planOpt = mealPlanRepository.findByIdAndDeletedAtIsNull(list.getMealPlanId());
        if (planOpt.isEmpty()) {
            return List.of();
        }
        List<MealPlanEntry> entries = mealPlanEntryRepository.findAllInDateRangeOrdered(
                list.getMealPlanId(),
                list.getPlanFromDate(),
                list.getPlanToDate()
        );
        if (entries.isEmpty()) {
            return List.of();
        }
        List<UUID> recipeIds = entries.stream().map(MealPlanEntry::getRecipeId).distinct().toList();
        Map<UUID, PlannerRecipeSnapshot> snapshots = recipeReadPort.loadHistoricalRecipeSnapshots(recipeIds, userId);

        List<ShoppingListDtos.SkippedMealEntryResponse> skipped = new ArrayList<>();
        for (MealPlanEntry entry : entries) {
            PlannerRecipeSnapshot snap = snapshots.get(entry.getRecipeId());
            if (snap == null || !snap.available()) {
                skipped.add(new ShoppingListDtos.SkippedMealEntryResponse(
                        entry.getId(),
                        entry.getPlanDate(),
                        entry.getMealSlot().name(),
                        entry.getRecipeId(),
                        entry.getRecipeTitleSnapshot(),
                        snap != null && snap.unavailableReason() != null
                                ? snap.unavailableReason()
                                : "RECIPE_NOT_FOUND"
                ));
            }
        }
        return List.copyOf(skipped);
    }

    private ShoppingListDtos.ShoppingListDetailResponse buildDetailResponse(
            ShoppingList list,
            List<ShoppingListDtos.SkippedMealEntryResponse> skippedEntries
    ) {
        List<ShoppingListItem> rawItems = shoppingListItemRepository
                .findAllByShoppingListIdOrderByIngredientGroupAscSortOrderAscCreatedAtAscIdAsc(list.getId());

        List<ShoppingListDtos.ShoppingListItemResponse> flatItems = new ArrayList<>(rawItems.size());
        Map<String, List<ShoppingListDtos.ShoppingListItemResponse>> byGroup = new LinkedHashMap<>();
        long checkedCount = 0L;
        long staleCount = 0L;

        for (ShoppingListItem item : rawItems) {
            if (item.isChecked()) {
                checkedCount++;
            }
            if (item.getSourceStatus() == ShoppingListItemSourceStatus.STALE_FROM_PLAN) {
                staleCount++;
            }
            ShoppingListDtos.ShoppingListItemResponse dto = toItemResponse(item);
            flatItems.add(dto);
            byGroup.computeIfAbsent(dto.ingredientGroup(), ignored -> new ArrayList<>()).add(dto);
        }

        List<ShoppingListDtos.ShoppingListGroupResponse> groups = byGroup.entrySet().stream()
                .map(entry -> new ShoppingListDtos.ShoppingListGroupResponse(entry.getKey(), List.copyOf(entry.getValue())))
                .toList();

        return new ShoppingListDtos.ShoppingListDetailResponse(
                list.getId(),
                list.getMealPlanId(),
                list.getName(),
                list.getPlanFromDate(),
                list.getPlanToDate(),
                rawItems.size(),
                checkedCount,
                staleCount,
                groups,
                List.copyOf(flatItems),
                skippedEntries == null ? List.of() : List.copyOf(skippedEntries),
                list.getVersion(),
                list.getCreatedAt(),
                list.getUpdatedAt()
        );
    }

    private String computeGeneratePayloadHash(
            UUID mealPlanId,
            LocalDate fromDate,
            LocalDate toDate,
            String explicitName
    ) {
        String normalizedName = explicitName != null ? explicitName.toLowerCase(Locale.ROOT) : "";
        String canonical = mealPlanId + "|" + fromDate + "|" + toDate + "|" + normalizedName;
        return validationSupport.sha256Hex(canonical);
    }

    private static String formatDefaultGeneratedListName(LocalDate fromDate, LocalDate toDate) {
        String name = "Danh sách mua sắm (" + fromDate + " – " + toDate + ")";
        return name.length() <= MAX_LIST_NAME_LENGTH ? name : name.substring(0, MAX_LIST_NAME_LENGTH);
    }

    private static BigDecimal normalizeValidatedPositiveQuantity(BigDecimal rawQuantity) {
        if (rawQuantity == null) {
            return null;
        }
        if (rawQuantity.compareTo(BigDecimal.ZERO) <= 0 || rawQuantity.compareTo(MAX_ITEM_QUANTITY) > 0) {
            throw new BadRequestException(
                    "VALIDATION_ERROR",
                    "quantity must be greater than 0 and at most 999999999.999"
            );
        }
        BigDecimal scaled = rawQuantity.setScale(3, RoundingMode.HALF_UP);
        return scaled.compareTo(ShoppingUnitNormalizer.MIN_POSITIVE_QUANTITY) < 0
                ? ShoppingUnitNormalizer.MIN_POSITIVE_QUANTITY
                : scaled;
    }

    private static ShoppingListDtos.ShoppingListItemResponse toItemResponse(ShoppingListItem item) {
        return new ShoppingListDtos.ShoppingListItemResponse(
                item.getId(),
                item.getIngredientId(),
                item.getIngredientName(),
                item.getNormalizedIngredientKey(),
                item.getIngredientGroup(),
                item.getQuantity(),
                item.getUnit(),
                item.getCanonicalUnitKey(),
                item.getItemSource().name(),
                item.getSourceStatus().name(),
                item.isChecked(),
                item.getSourceRecipes(),
                item.getSortOrder(),
                item.getVersion(),
                item.getCreatedAt(),
                item.getUpdatedAt()
        );
    }
}
