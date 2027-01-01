package com.cookly.planner.entity;

import com.cookly.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * User-owned shopping list aggregate root mapped strictly to PostgreSQL {@code shopping_lists} (V18).
 */
@Entity
@Table(name = "shopping_lists")
public class ShoppingList extends BaseEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "meal_plan_id")
    private UUID mealPlanId;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "plan_from_date")
    private LocalDate planFromDate;

    @Column(name = "plan_to_date")
    private LocalDate planToDate;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected ShoppingList() {
    }

    public ShoppingList(
            UUID userId,
            UUID mealPlanId,
            String name,
            LocalDate planFromDate,
            LocalDate planToDate
    ) {
        this.userId = Objects.requireNonNull(userId, "userId must not be null");
        this.mealPlanId = mealPlanId;
        this.name = Objects.requireNonNull(name, "name must not be null");
        this.planFromDate = planFromDate;
        this.planToDate = planToDate;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getMealPlanId() {
        return mealPlanId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name must not be null");
    }

    public LocalDate getPlanFromDate() {
        return planFromDate;
    }

    public void setPlanFromDate(LocalDate planFromDate) {
        this.planFromDate = planFromDate;
    }

    public LocalDate getPlanToDate() {
        return planToDate;
    }

    public void setPlanToDate(LocalDate planToDate) {
        this.planToDate = planToDate;
    }

    public long getVersion() {
        return version;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void softDelete(Instant deletedAt) {
        if (this.deletedAt == null) {
            this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        }
    }
}
