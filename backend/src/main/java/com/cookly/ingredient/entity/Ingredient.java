package com.cookly.ingredient.entity;

import com.cookly.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Standardized master ingredient dictionary entity mapped strictly to PostgreSQL {@code ingredients} (V2).
 * Distinct from per-recipe {@code recipe_ingredients} quantities used in WP06.
 */
@Entity
@Table(name = "ingredients")
public class Ingredient extends BaseEntity {

    @Column(name = "code", nullable = false, length = 60)
    private String code;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "normalized_name", nullable = false, length = 120)
    private String normalizedName;

    @Column(name = "ingredient_group", nullable = false, length = 60)
    private String ingredientGroup = IngredientGroup.OTHER.name();

    @Column(name = "default_unit", nullable = false, length = 30)
    private String defaultUnit;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "allowed_units", nullable = false, columnDefinition = "jsonb")
    private List<String> allowedUnits = new ArrayList<>();

    @Column(name = "image_url", columnDefinition = "TEXT")
    private String imageUrl;

    @Column(name = "image_public_id", length = 255)
    private String imagePublicId;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected Ingredient() {
    }

    public Ingredient(
            String code,
            String name,
            String normalizedName,
            String ingredientGroup,
            String defaultUnit,
            List<String> allowedUnits,
            String imageUrl,
            String imagePublicId,
            boolean active
    ) {
        this.code = Objects.requireNonNull(code, "code must not be null");
        this.name = Objects.requireNonNull(name, "name must not be null");
        this.normalizedName = Objects.requireNonNull(normalizedName, "normalizedName must not be null");
        this.ingredientGroup = Objects.requireNonNull(ingredientGroup, "ingredientGroup must not be null");
        this.defaultUnit = Objects.requireNonNull(defaultUnit, "defaultUnit must not be null");
        setAllowedUnits(allowedUnits);
        this.imageUrl = imageUrl;
        this.imagePublicId = imagePublicId;
        this.active = active;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public boolean isUsable() {
        return deletedAt == null && active;
    }

    public void softDelete(Instant deletedAt) {
        if (this.deletedAt == null) {
            this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
            this.active = false;
        }
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = Objects.requireNonNull(code, "code must not be null");
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name must not be null");
    }

    public String getNormalizedName() {
        return normalizedName;
    }

    public void setNormalizedName(String normalizedName) {
        this.normalizedName = Objects.requireNonNull(normalizedName, "normalizedName must not be null");
    }

    public String getIngredientGroup() {
        return ingredientGroup;
    }

    public void setIngredientGroup(String ingredientGroup) {
        this.ingredientGroup = Objects.requireNonNull(ingredientGroup, "ingredientGroup must not be null");
    }

    public String getDefaultUnit() {
        return defaultUnit;
    }

    public void setDefaultUnit(String defaultUnit) {
        this.defaultUnit = Objects.requireNonNull(defaultUnit, "defaultUnit must not be null");
    }

    public List<String> getAllowedUnits() {
        return allowedUnits == null ? List.of() : List.copyOf(allowedUnits);
    }

    public void setAllowedUnits(List<String> allowedUnits) {
        Objects.requireNonNull(allowedUnits, "allowedUnits must not be null");
        this.allowedUnits = new ArrayList<>(allowedUnits);
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public String getImagePublicId() {
        return imagePublicId;
    }

    public void setImagePublicId(String imagePublicId) {
        this.imagePublicId = imagePublicId;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }
}
