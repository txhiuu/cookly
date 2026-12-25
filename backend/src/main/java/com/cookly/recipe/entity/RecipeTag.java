package com.cookly.recipe.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.Hibernate;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.domain.Persistable;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.Objects;

/**
 * Join entity mapped strictly to PostgreSQL {@code recipe_tags} (V3) preserving composite key
 * {@code (recipe_id, tag_id)} and {@code created_at} without {@code updated_at} or standalone UUID PK.
 */
@Entity
@Table(name = "recipe_tags")
@EntityListeners(AuditingEntityListener.class)
public class RecipeTag implements Persistable<RecipeTagId> {

    @EmbeddedId
    private RecipeTagId id = new RecipeTagId();

    @Transient
    private boolean isNewEntity = true;

    @MapsId("recipeId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false)
    private Recipe recipe;

    @MapsId("tagId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tag_id", nullable = false)
    private Tag tag;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected RecipeTag() {
    }

    public RecipeTag(Recipe recipe, Tag tag) {
        Objects.requireNonNull(recipe, "recipe must not be null");
        Objects.requireNonNull(tag, "tag must not be null");
        this.id = new RecipeTagId(recipe.getId(), tag.getId());
        this.recipe = recipe;
        this.tag = tag;
    }

    @Override
    public RecipeTagId getId() {
        return id;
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

    public Tag getTag() {
        return tag;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) {
            return false;
        }
        RecipeTag that = (RecipeTag) o;
        if (id == null || id.getRecipeId() == null || id.getTagId() == null) {
            return false;
        }
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }
}
