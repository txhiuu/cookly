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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Aggregated or manual shopping list line item mapped strictly to PostgreSQL {@code shopping_list_items} (V18).
 */
@Entity
@Table(name = "shopping_list_items")
public class ShoppingListItem extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shopping_list_id", nullable = false, updatable = false)
    private ShoppingList shoppingList;

    @Column(name = "ingredient_id")
    private UUID ingredientId;

    @Column(name = "ingredient_name", nullable = false, length = 150)
    private String ingredientName;

    @Column(name = "normalized_ingredient_key", nullable = false, length = 150)
    private String normalizedIngredientKey;

    @Column(name = "ingredient_group", nullable = false, length = 60)
    private String ingredientGroup = "OTHER";

    @Column(name = "quantity", precision = 12, scale = 3)
    private BigDecimal quantity;

    @Column(name = "unit", length = 40)
    private String unit;

    @Column(name = "canonical_unit_key", nullable = false, length = 80)
    private String canonicalUnitKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_source", nullable = false, length = 20)
    private ShoppingListItemSource itemSource;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_status", nullable = false, length = 25)
    private ShoppingListItemSourceStatus sourceStatus = ShoppingListItemSourceStatus.ACTIVE;

    @Column(name = "is_checked", nullable = false)
    private boolean checked = false;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "source_recipes_json", columnDefinition = "jsonb")
    private List<ShoppingListItemSourceRecipe> sourceRecipes = new ArrayList<>();

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    protected ShoppingListItem() {
    }

    public ShoppingListItem(
            ShoppingList shoppingList,
            UUID ingredientId,
            String ingredientName,
            String normalizedIngredientKey,
            String ingredientGroup,
            BigDecimal quantity,
            String unit,
            String canonicalUnitKey,
            ShoppingListItemSource itemSource,
            ShoppingListItemSourceStatus sourceStatus,
            boolean checked,
            List<ShoppingListItemSourceRecipe> sourceRecipes,
            int sortOrder
    ) {
        this.shoppingList = Objects.requireNonNull(shoppingList, "shoppingList must not be null");
        this.ingredientId = ingredientId;
        this.ingredientName = Objects.requireNonNull(ingredientName, "ingredientName must not be null");
        this.normalizedIngredientKey = Objects.requireNonNull(normalizedIngredientKey, "normalizedIngredientKey must not be null");
        this.ingredientGroup = Objects.requireNonNull(ingredientGroup, "ingredientGroup must not be null");
        setQuantity(quantity);
        this.unit = unit;
        this.canonicalUnitKey = Objects.requireNonNull(canonicalUnitKey, "canonicalUnitKey must not be null");
        this.itemSource = Objects.requireNonNull(itemSource, "itemSource must not be null");
        this.sourceStatus = Objects.requireNonNull(sourceStatus, "sourceStatus must not be null");
        this.checked = checked;
        setSourceRecipes(sourceRecipes);
        this.sortOrder = sortOrder;
    }

    public ShoppingList getShoppingList() {
        return shoppingList;
    }

    public UUID getIngredientId() {
        return ingredientId;
    }

    public void setIngredientId(UUID ingredientId) {
        this.ingredientId = ingredientId;
    }

    public String getIngredientName() {
        return ingredientName;
    }

    public void setIngredientName(String ingredientName) {
        this.ingredientName = Objects.requireNonNull(ingredientName, "ingredientName must not be null");
    }

    public String getNormalizedIngredientKey() {
        return normalizedIngredientKey;
    }

    public void setNormalizedIngredientKey(String normalizedIngredientKey) {
        this.normalizedIngredientKey = Objects.requireNonNull(normalizedIngredientKey, "normalizedIngredientKey must not be null");
    }

    public String getIngredientGroup() {
        return ingredientGroup;
    }

    public void setIngredientGroup(String ingredientGroup) {
        this.ingredientGroup = Objects.requireNonNull(ingredientGroup, "ingredientGroup must not be null");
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

    public String getCanonicalUnitKey() {
        return canonicalUnitKey;
    }

    public void setCanonicalUnitKey(String canonicalUnitKey) {
        this.canonicalUnitKey = Objects.requireNonNull(canonicalUnitKey, "canonicalUnitKey must not be null");
    }

    public ShoppingListItemSource getItemSource() {
        return itemSource;
    }

    public ShoppingListItemSourceStatus getSourceStatus() {
        return sourceStatus;
    }

    public void setSourceStatus(ShoppingListItemSourceStatus sourceStatus) {
        this.sourceStatus = Objects.requireNonNull(sourceStatus, "sourceStatus must not be null");
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean checked) {
        this.checked = checked;
    }

    public List<ShoppingListItemSourceRecipe> getSourceRecipes() {
        return sourceRecipes == null ? List.of() : List.copyOf(sourceRecipes);
    }

    public void setSourceRecipes(List<ShoppingListItemSourceRecipe> sourceRecipes) {
        this.sourceRecipes = sourceRecipes == null ? null : new ArrayList<>(sourceRecipes);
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

    public long getVersion() {
        return version;
    }
}
