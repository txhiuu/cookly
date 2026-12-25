package com.cookly.recipe.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.ingredient.entity.Ingredient;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Recipe ingredient line item mapped strictly to PostgreSQL {@code recipe_ingredients} (V3).
 */
@Entity
@Table(name = "recipe_ingredients")
public class RecipeIngredient extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false)
    private Recipe recipe;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ingredient_id")
    private Ingredient ingredient;

    @Column(name = "ingredient_name", nullable = false, length = 150)
    private String ingredientName;

    @Column(name = "group_name", length = 100)
    private String groupName;

    @Column(name = "quantity", precision = 10, scale = 3)
    private BigDecimal quantity;

    @Column(name = "unit", length = 40)
    private String unit;

    @Column(name = "preparation_note", length = 200)
    private String preparationNote;

    @Column(name = "is_optional", nullable = false)
    private boolean optional = false;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    protected RecipeIngredient() {
    }

    public RecipeIngredient(
            Recipe recipe,
            Ingredient ingredient,
            String ingredientName,
            String groupName,
            BigDecimal quantity,
            String unit,
            String preparationNote,
            boolean optional,
            int sortOrder
    ) {
        this.recipe = recipe;
        this.ingredient = ingredient;
        this.ingredientName = Objects.requireNonNull(ingredientName, "ingredientName must not be null");
        this.groupName = groupName;
        setQuantity(quantity);
        this.unit = unit;
        this.preparationNote = preparationNote;
        this.optional = optional;
        setSortOrder(sortOrder);
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public void setRecipe(Recipe recipe) {
        this.recipe = recipe;
    }

    public Ingredient getIngredient() {
        return ingredient;
    }

    public void setIngredient(Ingredient ingredient) {
        this.ingredient = ingredient;
    }

    public String getIngredientName() {
        return ingredientName;
    }

    public void setIngredientName(String ingredientName) {
        this.ingredientName = Objects.requireNonNull(ingredientName, "ingredientName must not be null");
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        if (quantity != null && quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("quantity must be greater than zero when provided");
        }
        this.quantity = quantity;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public String getPreparationNote() {
        return preparationNote;
    }

    public void setPreparationNote(String preparationNote) {
        this.preparationNote = preparationNote;
    }

    public boolean isOptional() {
        return optional;
    }

    public void setOptional(boolean optional) {
        this.optional = optional;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        if (sortOrder < 0) {
            throw new IllegalArgumentException("sortOrder must not be negative");
        }
        this.sortOrder = sortOrder;
    }

    @Override
    public String toString() {
        return "RecipeIngredient{"
                + "id=" + getId()
                + ", ingredientName='" + ingredientName + '\''
                + ", quantity=" + quantity
                + ", unit='" + unit + '\''
                + ", sortOrder=" + sortOrder
                + '}';
    }
}
