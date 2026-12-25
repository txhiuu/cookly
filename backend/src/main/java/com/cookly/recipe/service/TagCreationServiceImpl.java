package com.cookly.recipe.service;

import com.cookly.recipe.entity.Tag;
import com.cookly.recipe.repository.TagRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * Persists a single {@link Tag} inside an independent {@link Propagation#REQUIRES_NEW} transaction
 * and flushes immediately to surface unique-index violations inside the inner transaction boundary.
 */
@Service
public class TagCreationServiceImpl implements TagCreationService {

    private final TagRepository tagRepository;

    public TagCreationServiceImpl(TagRepository tagRepository) {
        this.tagRepository = Objects.requireNonNull(tagRepository, "tagRepository must not be null");
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Tag createTag(String name, String slug) {
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(slug, "slug must not be null");
        return tagRepository.saveAndFlush(new Tag(name, slug));
    }
}
