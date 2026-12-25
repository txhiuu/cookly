package com.cookly.recipe.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.recipe.entity.Tag;
import com.cookly.recipe.repository.TagRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Concurrent-safe Tag resolver following ADR-022 / ADR-028:
 * delegates creation to {@link TagCreationService} ({@code REQUIRES_NEW}) so PostgreSQL unique
 * violations roll back cleanly in the inner transaction before bounded re-query.
 * <p>
 * Note: Because tag creation commits inside {@code REQUIRES_NEW}, newly inserted tags remain
 * committed even if an outer recipe transaction subsequently rolls back (orphan cleanup is deferred).
 */
@Service
public class TagServiceImpl implements TagService {

    private static final int MAX_TAG_NAME_LENGTH = 60;
    private static final int MAX_TAG_SLUG_LENGTH = 80;
    private static final int MAX_CONCURRENT_RESOLUTION_ATTEMPTS = 2;

    private final TagRepository tagRepository;
    private final TagCreationService tagCreationService;

    public TagServiceImpl(TagRepository tagRepository, TagCreationService tagCreationService) {
        this.tagRepository = Objects.requireNonNull(tagRepository, "tagRepository must not be null");
        this.tagCreationService = Objects.requireNonNull(tagCreationService, "tagCreationService must not be null");
    }

    @Override
    public Tag resolveOrCreate(String rawName) {
        NormalizedTagInput input = normalizeAndValidate(rawName);
        return resolveSingleWithLookup(input.name(), input.slug());
    }

    @Override
    public List<Tag> resolveTags(Collection<String> rawNames) {
        if (rawNames == null || rawNames.isEmpty()) {
            return List.of();
        }

        Map<String, NormalizedTagInput> uniqueByLowerName = new LinkedHashMap<>();
        Map<String, String> slugToLowerName = new LinkedHashMap<>();

        for (String rawName : rawNames) {
            NormalizedTagInput input = normalizeAndValidate(rawName);
            String lowerName = input.name().toLowerCase(Locale.ROOT);
            if (uniqueByLowerName.containsKey(lowerName)) {
                continue;
            }
            String existingOwnerLowerName = slugToLowerName.get(input.slug());
            if (existingOwnerLowerName != null) {
                throw new ConflictException(
                        "TAG_SLUG_CONFLICT",
                        "Distinct tag names resolve to the same slug: " + input.slug()
                );
            }
            uniqueByLowerName.put(lowerName, input);
            slugToLowerName.put(input.slug(), lowerName);
        }

        Map<String, Tag> byLowerName = new LinkedHashMap<>();
        for (Tag existing : tagRepository.findAllByLowerNameIn(uniqueByLowerName.keySet())) {
            byLowerName.put(existing.getName().toLowerCase(Locale.ROOT), existing);
        }

        Map<String, Tag> byLowerSlug = new LinkedHashMap<>();
        for (Tag existing : tagRepository.findAllByLowerSlugIn(slugToLowerName.keySet())) {
            byLowerSlug.put(existing.getSlug().toLowerCase(Locale.ROOT), existing);
        }

        List<Tag> resolved = new ArrayList<>(uniqueByLowerName.size());
        for (Map.Entry<String, NormalizedTagInput> entry : uniqueByLowerName.entrySet()) {
            String lowerName = entry.getKey();
            NormalizedTagInput input = entry.getValue();

            Tag existingByName = byLowerName.get(lowerName);
            if (existingByName != null) {
                resolved.add(existingByName);
                continue;
            }

            Tag existingBySlug = byLowerSlug.get(input.slug());
            if (existingBySlug != null) {
                throw new ConflictException(
                        "TAG_SLUG_CONFLICT",
                        "Tag slug already exists for a different tag name: " + input.slug()
                );
            }

            resolved.add(createWithConcurrentRetry(input.name(), input.slug()));
        }

        return List.copyOf(resolved);
    }

    private Tag resolveSingleWithLookup(String name, String slug) {
        Optional<Tag> existingByName = tagRepository.findByNameIgnoreCase(name);
        if (existingByName.isPresent()) {
            return existingByName.get();
        }
        Optional<Tag> existingBySlug = tagRepository.findBySlugIgnoreCase(slug);
        if (existingBySlug.isPresent()) {
            throw new ConflictException(
                    "TAG_SLUG_CONFLICT",
                    "Tag slug already exists for a different tag name: " + slug
            );
        }
        return createWithConcurrentRetry(name, slug);
    }

    private Tag createWithConcurrentRetry(String name, String slug) {
        DataIntegrityViolationException lastFailure = null;
        for (int attempt = 1; attempt <= MAX_CONCURRENT_RESOLUTION_ATTEMPTS; attempt++) {
            try {
                return tagCreationService.createTag(name, slug);
            } catch (DataIntegrityViolationException ex) {
                lastFailure = ex;
                Optional<Tag> winnerByName = tagRepository.findByNameIgnoreCase(name);
                if (winnerByName.isPresent()) {
                    return winnerByName.get();
                }
                Optional<Tag> collisionBySlug = tagRepository.findBySlugIgnoreCase(slug);
                if (collisionBySlug.isPresent()) {
                    throw new ConflictException(
                            "TAG_SLUG_CONFLICT",
                            "Tag slug already exists for a different tag name: " + slug
                    );
                }
            }
        }
        throw lastFailure;
    }

    private NormalizedTagInput normalizeAndValidate(String rawName) {
        String collapsed = NormalizationUtils.collapseWhitespace(rawName);
        if (collapsed == null) {
            throw new BadRequestException("TAG_NAME_BLANK", "Tag name must not be blank");
        }
        NormalizationUtils.rejectHtmlMarkup(collapsed, "tagName");
        if (collapsed.length() > MAX_TAG_NAME_LENGTH) {
            throw new BadRequestException(
                    "TAG_NAME_TOO_LONG",
                    "Tag name must not exceed " + MAX_TAG_NAME_LENGTH + " characters"
            );
        }
        String slug = NormalizationUtils.generateSlug(collapsed);
        if (slug == null || slug.isBlank()) {
            throw new BadRequestException(
                    "TAG_SLUG_INVALID",
                    "Tag name must contain valid alphanumeric characters"
            );
        }
        if (slug.length() > MAX_TAG_SLUG_LENGTH) {
            throw new BadRequestException(
                    "TAG_SLUG_TOO_LONG",
                    "Tag slug must not exceed " + MAX_TAG_SLUG_LENGTH + " characters"
            );
        }
        return new NormalizedTagInput(collapsed, slug);
    }

    private record NormalizedTagInput(String name, String slug) {
    }
}
