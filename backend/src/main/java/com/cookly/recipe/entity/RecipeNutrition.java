package com.cookly.recipe.entity;

import com.cookly.common.entity.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.Hibernate;
import org.springframework.data.domain.Persistable;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * Unidirectional shared-primary-key 1:1 nutrition profile mapped strictly to PostgreSQL
 * {@code recipe_nutrition} (V3).
 * Extends {@link AuditableEntity} rather than {@code BaseEntity} because {@code recipe_nutrition} uses
 * {@code recipe_id} directly as its primary key and has no standalone {@code id} column.
 * Implements {@link Persistable} so Spring Data JPA performs direct {@code INSERT} when
 * {@link #recipeId} is pre-populated from a persisted {@link Recipe} via {@code @MapsId}.
 */
@Entity
@Table(name = "recipe_nutrition")
public class RecipeNutrition extends AuditableEntity implements Persistable<UUID> {

    @Id
    @Column(name = "recipe_id", nullable = false, updatable = false)
    private UUID recipeId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId
    @JoinColumn(name = "recipe_id")
    private Recipe recipe;

    @Transient
    private boolean isNewEntity = true;

    @Column(name = "calories")
    private Integer calories;

    @Column(name = "protein_g", precision = 8, scale = 2)
    private BigDecimal proteinG;

    @Column(name = "carbs_g", precision = 8, scale = 2)
    private BigDecimal carbsG;

    @Column(name = "fat_g", precision = 8, scale = 2)
    private BigDecimal fatG;

    @Column(name = "fiber_g", precision = 8, scale = 2)
    private BigDecimal fiberG;

    @Column(name = "sugar_g", precision = 8, scale = 2)
    private BigDecimal sugarG;

    @Column(name = "sodium_mg", precision = 8, scale = 2)
    private BigDecimal sodiumMg;

    @Column(name = "serving_unit", length = 50)
    private String servingUnit;

    protected RecipeNutrition() {
    }

    public RecipeNutrition(
            Recipe recipe,
            Integer calories,
            BigDecimal proteinG,
            BigDecimal carbsG,
            BigDecimal fatG,
            BigDecimal fiberG,
            BigDecimal sugarG,
            BigDecimal sodiumMg,
            String servingUnit
    ) {
        setRecipe(recipe);
        setCalories(calories);
        setProteinG(proteinG);
        setCarbsG(carbsG);
        setFatG(fatG);
        setFiberG(fiberG);
        setSugarG(sugarG);
        setSodiumMg(sodiumMg);
        this.servingUnit = servingUnit;
    }

    public UUID getRecipeId() {
        return recipeId;
    }

    @Override
    @Transient
    public UUID getId() {
        return recipeId;
    }

    @Override
    @Transient
    public boolean isNew() {
        return isNewEntity;
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNewEntity = false;
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public void setRecipe(Recipe recipe) {
        this.recipe = Objects.requireNonNull(recipe, "recipe must not be null");
        this.recipeId = recipe.getId();
    }

    public Integer getCalories() {
        return calories;
    }

    public void setCalories(Integer calories) {
        if (calories != null && calories < 0) {
            throw new IllegalArgumentException("calories must not be negative");
        }
        this.calories = calories;
    }

    public BigDecimal getProteinG() {
        return proteinG;
    }

    public void setProteinG(BigDecimal proteinG) {
        this.proteinG = requireNonNegative(proteinG, "proteinG");
    }

    public BigDecimal getCarbsG() {
        return carbsG;
    }

    public void setCarbsG(BigDecimal carbsG) {
        this.carbsG = requireNonNegative(carbsG, "carbsG");
    }

    public BigDecimal getFatG() {
        return fatG;
    }

    public void setFatG(BigDecimal fatG) {
        this.fatG = requireNonNegative(fatG, "fatG");
    }

    public BigDecimal getFiberG() {
        return fiberG;
    }

    public void setFiberG(BigDecimal fiberG) {
        this.fiberG = requireNonNegative(fiberG, "fiberG");
    }

    public BigDecimal getSugarG() {
        return sugarG;
    }

    public void setSugarG(BigDecimal sugarG) {
        this.sugarG = requireNonNegative(sugarG, "sugarG");
    }

    public BigDecimal getSodiumMg() {
        return sodiumMg;
    }

    public void setSodiumMg(BigDecimal sodiumMg) {
        this.sodiumMg = requireNonNegative(sodiumMg, "sodiumMg");
    }

    public String getServingUnit() {
        return servingUnit;
    }

    public void setServingUnit(String servingUnit) {
        this.servingUnit = servingUnit;
    }

    private static BigDecimal requireNonNegative(BigDecimal value, String fieldName) {
        if (value != null && value.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative");
        }
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) {
            return false;
        }
        RecipeNutrition that = (RecipeNutrition) o;
        return recipeId != null && Objects.equals(recipeId, that.recipeId);
    }

    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }

    @Override
    public String toString() {
        return "RecipeNutrition{"
                + "recipeId=" + recipeId
                + ", calories=" + calories
                + ", servingUnit='" + servingUnit + '\''
                + '}';
    }
}
