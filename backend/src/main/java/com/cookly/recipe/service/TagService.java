package com.cookly.recipe.service;

import com.cookly.recipe.entity.Tag;

import java.util.Collection;
import java.util.List;

/**
 * Domain service for normalizing, deduplicating, and safely resolving {@link Tag} entities
 * without aliasing distinct tag names that collide on the same slug.
 */
public interface TagService {

    Tag resolveOrCreate(String rawName);

    List<Tag> resolveTags(Collection<String> rawNames);
}
