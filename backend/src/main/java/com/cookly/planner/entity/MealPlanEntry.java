package com.cookly.planner.entity;

import com.cookly.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Planned recipe assignment mapped strictly to PostgreSQL {@code meal_plan_entries} (V18).
 * Preserves {@code planDate} as local calendar {@link LocalDate} and retains historical snapshots.
 */
@Entity
@Table(name = "meal_plan_entries")
public class MealPlanEntry extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meal_plan_id", nullable = false, updatable = false)
    private MealPlan mealPlan;

    @Column(name = "plan_date", nullable = false)
    private LocalDate planDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "meal_slot", nullable = false, length = 20)
    private MealSlot mealSlot;

    @Column(name = "recipe_id", nullable = false)
    private UUID recipeId;

    @Column(name = "recipe_title_snapshot", nullable = false, length = 200)
    private String recipeTitleSnapshot;

    @Column(name = "servings", nullable = false)
    private int servings = 1;

    @Column(name = "notes", length = 500)
    private String notes;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    protected MealPlanEntry() {
    }

    public MealPlanEntry(
            MealPlan mealPlan,
            LocalDate planDate,
            MealSlot mealSlot,
            UUID recipeId,
            String recipeTitleSnapshot,
            int servings,
            String notes
    ) {
        this.mealPlan = Objects.requireNonNull(mealPlan, "mealPlan must not be null");
        this.planDate = Objects.requireNonNull(planDate, "planDate must not be null");
        this.mealSlot = Objects.requireNonNull(mealSlot, "mealSlot must not be null");
        this.recipeId = Objects.requireNonNull(recipeId, "recipeId must not be null");
        this.recipeTitleSnapshot = Objects.requireNonNull(recipeTitleSnapshot, "recipeTitleSnapshot must not be null");
        setServings(servings);
        this.notes = notes;
    }

    public MealPlan getMealPlan() {
        return mealPlan;
    }

    public LocalDate getPlanDate() {
        return planDate;
    }

    public void setPlanDate(LocalDate planDate) {
        this.planDate = Objects.requireNonNull(planDate, "planDate must not be null");
    }

    public MealSlot getMealSlot() {
        return mealSlot;
    }

    public void setMealSlot(MealSlot mealSlot) {
        this.mealSlot = Objects.requireNonNull(mealSlot, "mealSlot must not be null");
    }

    public UUID getRecipeId() {
        return recipeId;
    }

    public void setRecipeId(UUID recipeId) {
        this.recipeId = Objects.requireNonNull(recipeId, "recipeId must not be null");
    }

    public String getRecipeTitleSnapshot() {
        return recipeTitleSnapshot;
    }

    public void setRecipeTitleSnapshot(String recipeTitleSnapshot) {
        this.recipeTitleSnapshot = Objects.requireNonNull(recipeTitleSnapshot, "recipeTitleSnapshot must not be null");
    }

    public int getServings() {
        return servings;
    }

    public void setServings(int servings) {
        if (servings < 1 || servings > 50) {
            throw new IllegalArgumentException("servings must be between 1 and 50");
        }
        this.servings = servings;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public long getVersion() {
        return version;
    }
}
