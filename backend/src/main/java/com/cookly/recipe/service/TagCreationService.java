package com.cookly.recipe.service;

import com.cookly.recipe.entity.Tag;

/**
 * Isolated transactional bean boundary ({@code REQUIRES_NEW}) for persisting new {@link Tag} rows
 * so PostgreSQL {@code SQLState 23505} rollbacks never poison outer transactions.
 */
public interface TagCreationService {

    Tag createTag(String name, String slug);
}
