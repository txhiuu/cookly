package com.cookly.ingredient.entity;

import com.cookly.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * Unified searchable ingredient term (canonical name or alias) mapped to {@code ingredient_terms} (V17).
 * Global partial uniqueness on {@code LOWER(normalized_term) WHERE deleted_at IS NULL} prevents collisions
 * across both canonical ingredient names and aliases of distinct non-deleted ingredients.
 */
@Entity
@Table(name = "ingredient_terms")
public class IngredientTerm extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ingredient_id", nullable = false)
    private Ingredient ingredient;

    @Enumerated(EnumType.STRING)
    @Column(name = "term_type", nullable = false, length = 20)
    private IngredientTermType termType;

    @Column(name = "display_term", nullable = false, length = 120)
    private String displayTerm;

    @Column(name = "normalized_term", nullable = false, length = 120)
    private String normalizedTerm;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected IngredientTerm() {
    }

    public IngredientTerm(
            Ingredient ingredient,
            IngredientTermType termType,
            String displayTerm,
            String normalizedTerm
    ) {
        this.ingredient = Objects.requireNonNull(ingredient, "ingredient must not be null");
        this.termType = Objects.requireNonNull(termType, "termType must not be null");
        this.displayTerm = Objects.requireNonNull(displayTerm, "displayTerm must not be null");
        this.normalizedTerm = Objects.requireNonNull(normalizedTerm, "normalizedTerm must not be null");
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void softDelete(Instant deletedAt) {
        if (this.deletedAt == null) {
            this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        }
    }

    public Ingredient getIngredient() {
        return ingredient;
    }

    public IngredientTermType getTermType() {
        return termType;
    }

    public String getDisplayTerm() {
        return displayTerm;
    }

    public void setDisplayTerm(String displayTerm) {
        this.displayTerm = Objects.requireNonNull(displayTerm, "displayTerm must not be null");
    }

    public String getNormalizedTerm() {
        return normalizedTerm;
    }

    public void setNormalizedTerm(String normalizedTerm) {
        this.normalizedTerm = Objects.requireNonNull(normalizedTerm, "normalizedTerm must not be null");
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }
}
