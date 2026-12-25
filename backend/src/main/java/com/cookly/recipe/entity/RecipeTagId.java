package com.cookly.recipe.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite primary key for {@code recipe_tags} ({@code recipe_id}, {@code tag_id}).
 */
@Embeddable
public class RecipeTagId implements Serializable {

    @Column(name = "recipe_id", nullable = false)
    private UUID recipeId;

    @Column(name = "tag_id", nullable = false)
    private UUID tagId;

    protected RecipeTagId() {
    }

    public RecipeTagId(UUID recipeId, UUID tagId) {
        this.recipeId = recipeId;
        this.tagId = tagId;
    }

    public UUID getRecipeId() {
        return recipeId;
    }

    public UUID getTagId() {
        return tagId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RecipeTagId that)) {
            return false;
        }
        return Objects.equals(recipeId, that.recipeId) && Objects.equals(tagId, that.tagId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(recipeId, tagId);
    }
}
