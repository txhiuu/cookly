package com.cookly.recipe.entity;

import com.cookly.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;

/**
 * Recipe tag entity mapped strictly to PostgreSQL {@code tags} table (V2).
 * Uses global case-insensitive unique indexes on {@code LOWER(name)} and {@code LOWER(slug)}
 * with no soft-delete or {@code is_active} columns per V2 schema.
 */
@Entity
@Table(name = "tags")
public class Tag extends BaseEntity {

    @Column(name = "name", nullable = false, length = 60)
    private String name;

    @Column(name = "slug", nullable = false, length = 80)
    private String slug;

    protected Tag() {
    }

    public Tag(String name, String slug) {
        this.name = Objects.requireNonNull(name, "name must not be null");
        this.slug = Objects.requireNonNull(slug, "slug must not be null");
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name must not be null");
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = Objects.requireNonNull(slug, "slug must not be null");
    }

    @Override
    public String toString() {
        return "Tag{"
                + "id=" + getId()
                + ", name='" + name + '\''
                + ", slug='" + slug + '\''
                + '}';
    }
}
