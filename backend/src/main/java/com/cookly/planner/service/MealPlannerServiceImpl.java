package com.cookly.planner.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.util.PostgresConstraintUtils;
import com.cookly.planner.dto.MealPlannerDtos;
import com.cookly.planner.entity.MealPlan;
import com.cookly.planner.entity.MealPlanEntry;
import com.cookly.planner.entity.MealSlot;
import com.cookly.planner.repository.MealPlanEntryRepository;
import com.cookly.planner.repository.MealPlanRepository;
import com.cookly.planner.service.PlannerValidationSupport.DateRange;
import com.cookly.recipe.service.PlannerRecipeReadPort;
import com.cookly.recipe.service.PlannerRecipeReadPort.PlannerRecipeSnapshot;
import jakarta.persistence.EntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Transactional ISO Weekly Meal Planner domain service enforcing {@code LocalDate} bounds,
 * {@code PUBLISHED}-only assignment, slot uniqueness, and historical recipe preservation.
 */
@Service
public class MealPlannerServiceImpl implements MealPlannerService {

    private static final String DEFAULT_PLAN_TITLE = "Thực đơn của tôi";
    private static final int MAX_PLAN_TITLE_LENGTH = 150;
    private static final int MAX_ENTRY_NOTES_LENGTH = 500;
    private static final int MIN_SERVINGS = 1;
    private static final int MAX_SERVINGS = 50;

    private final MealPlanRepository mealPlanRepository;
    private final MealPlanEntryRepository mealPlanEntryRepository;
    private final PlannerRecipeReadPort recipeReadPort;
    private final PlannerValidationSupport validationSupport;
    private final EntityManager entityManager;
    private final Clock clock;

    public MealPlannerServiceImpl(
            MealPlanRepository mealPlanRepository,
            MealPlanEntryRepository mealPlanEntryRepository,
            PlannerRecipeReadPort recipeReadPort,
            PlannerValidationSupport validationSupport,
            EntityManager entityManager,
            Clock clock
    ) {
        this.mealPlanRepository = mealPlanRepository;
        this.mealPlanEntryRepository = mealPlanEntryRepository;
        this.recipeReadPort = recipeReadPort;
        this.validationSupport = validationSupport;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MealPlannerDtos.MealPlanSummaryResponse> listMealPlans(UUID userId) {
        validationSupport.requireActiveUser(userId);
        return mealPlanRepository.findAllByUserIdAndDeletedAtIsNullOrderByDefaultPlanDescCreatedAtAscIdAsc(userId)
                .stream()
                .map(MealPlannerServiceImpl::toPlanSummary)
                .toList();
    }

    @Override
    @Transactional
    public MealPlannerDtos.MealPlanCurrentResponse getCurrentMealPlan(
            UUID userId,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        validationSupport.requireActiveUser(userId);
        DateRange range = validationSupport.resolveIsoWeekOrValidateRange(fromDate, toDate, clock);
        MealPlan defaultPlan = getOrCreateDefaultMealPlan(userId);
        List<MealPlannerDtos.MealPlanEntryResponse> entries = loadAndHydrateEntries(defaultPlan.getId(), range, userId);
        return new MealPlannerDtos.MealPlanCurrentResponse(
                toPlanSummary(defaultPlan),
                range.fromDate(),
                range.toDate(),
                entries
        );
    }

    @Override
    @Transactional
    public MealPlannerDtos.MealPlanSummaryResponse createMealPlan(
            UUID userId,
            MealPlannerDtos.CreateMealPlanRequest request
    ) {
        validationSupport.requireActiveUser(userId);
        if (request == null) {
            throw new BadRequestException("Request body is required");
        }
        String title = validationSupport.sanitizeRequiredPlainText(request.title(), "title", MAX_PLAN_TITLE_LENGTH);
        LocalDate startDate = request.startDate();
        LocalDate endDate = request.endDate();
        if (startDate != null || endDate != null) {
            validationSupport.validateRequiredDateRange(startDate, endDate);
        }

        MealPlan plan = mealPlanRepository.saveAndFlush(new MealPlan(userId, title, false, startDate, endDate));
        return toPlanSummary(plan);
    }

    @Override
    @Transactional(readOnly = true)
    public MealPlannerDtos.MealPlanEntriesResponse getEntriesInRange(
            UUID userId,
            UUID planId,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        validationSupport.requireActiveUser(userId);
        MealPlan plan = requireOwnedMealPlan(planId, userId);
        DateRange range = validationSupport.validateRequiredDateRange(fromDate, toDate);
        List<MealPlannerDtos.MealPlanEntryResponse> entries = loadAndHydrateEntries(plan.getId(), range, userId);
        return new MealPlannerDtos.MealPlanEntriesResponse(plan.getId(), range.fromDate(), range.toDate(), entries);
    }

    @Override
    @Transactional
    public MealPlannerDtos.MealSlotMutationResult upsertSlot(
            UUID userId,
            UUID planId,
            MealPlannerDtos.UpsertMealSlotRequest request
    ) {
        validationSupport.requireActiveUser(userId);
        if (request == null) {
            throw new BadRequestException("Request body is required");
        }
        if (request.planDate() == null) {
            throw new BadRequestException("VALIDATION_ERROR", "planDate is required");
        }
        if (request.recipeId() == null) {
            throw new BadRequestException("VALIDATION_ERROR", "recipeId is required");
        }
        MealSlot slot = MealSlot.parseStrict(request.mealSlot());
        String notes = validationSupport.sanitizeOptionalPlainText(request.notes(), "notes", MAX_ENTRY_NOTES_LENGTH);
        boolean replaceIfOccupied = Boolean.TRUE.equals(request.replaceIfOccupied());

        MealPlan plan = requireOwnedMealPlanForUpdate(planId, userId);
        PlannerRecipeSnapshot recipe = recipeReadPort.requirePublishedRecipeForPlanning(request.recipeId());
        int resolvedServings = resolveServings(request.servings(), recipe.servings());

        Optional<MealPlanEntry> existingOpt = mealPlanEntryRepository.findByMealPlanIdAndPlanDateAndMealSlot(
                plan.getId(),
                request.planDate(),
                slot
        );

        if (existingOpt.isPresent()) {
            if (!replaceIfOccupied) {
                throw new ConflictException(
                        "MEAL_SLOT_ALREADY_OCCUPIED",
                        "Selected date and meal slot already contain a planned recipe"
                );
            }
            MealPlanEntry existing = existingOpt.get();
            existing.setRecipeId(recipe.id());
            existing.setRecipeTitleSnapshot(recipe.title());
            existing.setServings(resolvedServings);
            existing.setNotes(notes);
            MealPlanEntry saved = mealPlanEntryRepository.saveAndFlush(existing);
            return new MealPlannerDtos.MealSlotMutationResult(toEntryResponse(saved, recipe), false);
        }

        try {
            MealPlanEntry createdEntry = mealPlanEntryRepository.saveAndFlush(new MealPlanEntry(
                    plan,
                    request.planDate(),
                    slot,
                    recipe.id(),
                    recipe.title(),
                    resolvedServings,
                    notes
            ));
            return new MealPlannerDtos.MealSlotMutationResult(toEntryResponse(createdEntry, recipe), true);
        } catch (DataIntegrityViolationException ex) {
            if (isSlotUniqueViolation(ex)) {
                throw new ConflictException(
                        "MEAL_SLOT_ALREADY_OCCUPIED",
                        "Selected date and meal slot already contain a planned recipe"
                );
            }
            throw ex;
        }
    }

    @Override
    @Transactional
    public MealPlannerDtos.MealPlanEntryResponse updateEntry(
            UUID userId,
            UUID planId,
            UUID entryId,
            MealPlannerDtos.UpdateMealPlanEntryRequest request
    ) {
        validationSupport.requireActiveUser(userId);
        if (request == null) {
            throw new BadRequestException("Request body is required");
        }
        MealPlan plan = requireOwnedMealPlanForUpdate(planId, userId);
        MealPlanEntry entry = mealPlanEntryRepository.findByIdAndMealPlanIdForUpdate(entryId, plan.getId())
                .orElseThrow(() -> new ResourceNotFoundException("MEAL_PLAN_ENTRY_NOT_FOUND", "Meal plan entry not found"));

        LocalDate nextDate = request.planDate() != null ? request.planDate() : entry.getPlanDate();
        MealSlot nextSlot = request.mealSlot() != null ? MealSlot.parseStrict(request.mealSlot()) : entry.getMealSlot();
        boolean slotMoved = !Objects.equals(nextDate, entry.getPlanDate()) || nextSlot != entry.getMealSlot();

        if (slotMoved) {
            Optional<MealPlanEntry> occupant = mealPlanEntryRepository.findByMealPlanIdAndPlanDateAndMealSlot(
                    plan.getId(),
                    nextDate,
                    nextSlot
            );
            if (occupant.isPresent() && !Objects.equals(occupant.get().getId(), entry.getId())) {
                throw new ConflictException(
                        "MEAL_SLOT_ALREADY_OCCUPIED",
                        "Target date and meal slot already contain another planned recipe"
                );
            }
            entry.setPlanDate(nextDate);
            entry.setMealSlot(nextSlot);
        }

        PlannerRecipeSnapshot snapshot;
        if (request.recipeId() != null && !Objects.equals(request.recipeId(), entry.getRecipeId())) {
            snapshot = recipeReadPort.requirePublishedRecipeForPlanning(request.recipeId());
            entry.setRecipeId(snapshot.id());
            entry.setRecipeTitleSnapshot(snapshot.title());
        } else {
            if (request.recipeId() != null) {
                // Re-replacing with same recipe ID still enforces PUBLISHED status if caller supplies recipeId explicitly.
                snapshot = recipeReadPort.requirePublishedRecipeForPlanning(request.recipeId());
                entry.setRecipeTitleSnapshot(snapshot.title());
            } else {
                snapshot = recipeReadPort.loadHistoricalRecipeSnapshots(List.of(entry.getRecipeId()), userId)
                        .get(entry.getRecipeId());
            }
        }

        if (request.servings() != null) {
            entry.setServings(validateServingsBounds(request.servings()));
        }

        if (Boolean.TRUE.equals(request.clearNotes())) {
            entry.setNotes(null);
        } else if (request.notes() != null) {
            entry.setNotes(validationSupport.sanitizeOptionalPlainText(request.notes(), "notes", MAX_ENTRY_NOTES_LENGTH));
        }

        try {
            MealPlanEntry saved = mealPlanEntryRepository.saveAndFlush(entry);
            return toEntryResponse(saved, snapshot);
        } catch (DataIntegrityViolationException ex) {
            if (isSlotUniqueViolation(ex)) {
                throw new ConflictException(
                        "MEAL_SLOT_ALREADY_OCCUPIED",
                        "Target date and meal slot already contain another planned recipe"
                );
            }
            throw ex;
        }
    }

    @Override
    @Transactional
    public void deleteEntry(UUID userId, UUID planId, UUID entryId) {
        validationSupport.requireActiveUser(userId);
        MealPlan plan = requireOwnedMealPlanForUpdate(planId, userId);
        MealPlanEntry entry = mealPlanEntryRepository.findByIdAndMealPlanIdForUpdate(entryId, plan.getId())
                .orElseThrow(() -> new ResourceNotFoundException("MEAL_PLAN_ENTRY_NOT_FOUND", "Meal plan entry not found"));
        mealPlanEntryRepository.delete(entry);
        entityManager.flush();
    }

    private MealPlan getOrCreateDefaultMealPlan(UUID userId) {
        Optional<MealPlan> existing = mealPlanRepository.findFirstByUserIdAndDefaultPlanTrueAndDeletedAtIsNull(userId);
        if (existing.isPresent()) {
            return existing.get();
        }
        validationSupport.acquireDefaultPlanLock(userId);
        return mealPlanRepository.findFirstByUserIdAndDefaultPlanTrueAndDeletedAtIsNull(userId)
                .orElseGet(() -> mealPlanRepository.saveAndFlush(
                        new MealPlan(userId, DEFAULT_PLAN_TITLE, true, null, null)
                ));
    }

    private MealPlan requireOwnedMealPlan(UUID planId, UUID userId) {
        MealPlan plan = mealPlanRepository.findByIdAndDeletedAtIsNull(planId)
                .orElseThrow(() -> new ResourceNotFoundException("MEAL_PLAN_NOT_FOUND", "Meal plan not found"));
        validationSupport.requireOwner(plan.getUserId(), userId, "meal plan");
        return plan;
    }

    private MealPlan requireOwnedMealPlanForUpdate(UUID planId, UUID userId) {
        MealPlan plan = mealPlanRepository.findByIdAndDeletedAtIsNullForUpdate(planId)
                .orElseThrow(() -> new ResourceNotFoundException("MEAL_PLAN_NOT_FOUND", "Meal plan not found"));
        validationSupport.requireOwner(plan.getUserId(), userId, "meal plan");
        return plan;
    }

    private List<MealPlannerDtos.MealPlanEntryResponse> loadAndHydrateEntries(
            UUID planId,
            DateRange range,
            UUID viewerUserId
    ) {
        List<MealPlanEntry> rawEntries = mealPlanEntryRepository.findAllInDateRangeOrdered(
                planId,
                range.fromDate(),
                range.toDate()
        );
        if (rawEntries.isEmpty()) {
            return List.of();
        }
        List<UUID> recipeIds = rawEntries.stream().map(MealPlanEntry::getRecipeId).distinct().toList();
        Map<UUID, PlannerRecipeSnapshot> snapshots = recipeReadPort.loadHistoricalRecipeSnapshots(recipeIds, viewerUserId);

        List<MealPlannerDtos.MealPlanEntryResponse> responses = new ArrayList<>(rawEntries.size());
        for (MealPlanEntry entry : rawEntries) {
            responses.add(toEntryResponse(entry, snapshots.get(entry.getRecipeId())));
        }
        return responses;
    }

    private static int resolveServings(Integer requestedServings, int recipeDefaultServings) {
        if (requestedServings != null) {
            return validateServingsBounds(requestedServings);
        }
        return Math.max(MIN_SERVINGS, Math.min(MAX_SERVINGS, recipeDefaultServings));
    }

    private static int validateServingsBounds(int servings) {
        if (servings < MIN_SERVINGS || servings > MAX_SERVINGS) {
            throw new BadRequestException(
                    "VALIDATION_ERROR",
                    "servings must be between " + MIN_SERVINGS + " and " + MAX_SERVINGS
            );
        }
        return servings;
    }

    private static boolean isSlotUniqueViolation(DataIntegrityViolationException ex) {
        return PostgresConstraintUtils.findUniqueConstraintViolationName(ex)
                .map(name -> name.contains("uq_meal_plan_entries_plan_date_slot"))
                .orElse(false);
    }

    private static MealPlannerDtos.MealPlanSummaryResponse toPlanSummary(MealPlan plan) {
        return new MealPlannerDtos.MealPlanSummaryResponse(
                plan.getId(),
                plan.getTitle(),
                plan.isDefaultPlan(),
                plan.getStartDate(),
                plan.getEndDate(),
                plan.getVersion(),
                plan.getCreatedAt(),
                plan.getUpdatedAt()
        );
    }

    private static MealPlannerDtos.MealPlanEntryResponse toEntryResponse(
            MealPlanEntry entry,
            PlannerRecipeSnapshot snapshot
    ) {
        boolean available = snapshot != null && snapshot.available();
        String unavailableReason = snapshot != null ? snapshot.unavailableReason() : "RECIPE_NOT_FOUND";
        return new MealPlannerDtos.MealPlanEntryResponse(
                entry.getId(),
                entry.getMealPlan().getId(),
                entry.getPlanDate(),
                entry.getMealSlot().name(),
                entry.getRecipeId(),
                entry.getRecipeTitleSnapshot(),
                entry.getServings(),
                entry.getNotes(),
                available,
                unavailableReason,
                snapshot != null ? snapshot.summary() : null,
                entry.getVersion(),
                entry.getCreatedAt(),
                entry.getUpdatedAt()
        );
    }
}
