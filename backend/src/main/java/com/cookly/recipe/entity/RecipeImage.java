package com.cookly.recipe.entity;

import com.cookly.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.Objects;

/**
 * Recipe image metadata mapped strictly to PostgreSQL {@code recipe_images} (V3).
 * Maps {@code cooking_step_id} via {@link #cookingStep} while PostgreSQL enforces the
 * composite FK {@code (cooking_step_id, recipe_id) -> cooking_steps(id, recipe_id)}
 * alongside {@link #recipe}.
 */
@Entity
@Table(name = "recipe_images")
public class RecipeImage extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false)
    private Recipe recipe;

    @Enumerated(EnumType.STRING)
    @Column(name = "image_type", nullable = false, length = 20)
    private RecipeImageType imageType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cooking_step_id")
    private CookingStep cookingStep;

    @Column(name = "cloudinary_public_id", nullable = false, length = 255)
    private String cloudinaryPublicId;

    @Column(name = "image_url", nullable = false, columnDefinition = "TEXT")
    private String imageUrl;

    @Column(name = "alt_text", length = 255)
    private String altText;

    @Column(name = "is_primary", nullable = false)
    private boolean primary = false;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    protected RecipeImage() {
    }

    public RecipeImage(
            Recipe recipe,
            RecipeImageType imageType,
            CookingStep cookingStep,
            String cloudinaryPublicId,
            String imageUrl,
            String altText,
            boolean primary,
            int sortOrder
    ) {
        this.recipe = recipe;
        this.imageType = Objects.requireNonNull(imageType, "imageType must not be null");
        this.cookingStep = cookingStep;
        this.cloudinaryPublicId = Objects.requireNonNull(cloudinaryPublicId, "cloudinaryPublicId must not be null");
        this.imageUrl = Objects.requireNonNull(imageUrl, "imageUrl must not be null");
        this.altText = altText;
        this.primary = primary;
        setSortOrder(sortOrder);
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public void setRecipe(Recipe recipe) {
        this.recipe = recipe;
    }

    public RecipeImageType getImageType() {
        return imageType;
    }

    public void setImageType(RecipeImageType imageType) {
        this.imageType = Objects.requireNonNull(imageType, "imageType must not be null");
    }

    public CookingStep getCookingStep() {
        return cookingStep;
    }

    public void setCookingStep(CookingStep cookingStep) {
        this.cookingStep = cookingStep;
    }

    public String getCloudinaryPublicId() {
        return cloudinaryPublicId;
    }

    public void setCloudinaryPublicId(String cloudinaryPublicId) {
        this.cloudinaryPublicId = Objects.requireNonNull(cloudinaryPublicId, "cloudinaryPublicId must not be null");
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = Objects.requireNonNull(imageUrl, "imageUrl must not be null");
    }

    public String getAltText() {
        return altText;
    }

    public void setAltText(String altText) {
        this.altText = altText;
    }

    public boolean isPrimary() {
        return primary;
    }

    public void setPrimary(boolean primary) {
        this.primary = primary;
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
        return "RecipeImage{"
                + "id=" + getId()
                + ", imageType=" + imageType
                + ", primary=" + primary
                + ", sortOrder=" + sortOrder
                + '}';
    }
}
