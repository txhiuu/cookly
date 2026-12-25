package com.cookly.recipe.repository;

import com.cookly.recipe.entity.Tag;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence repository for {@link Tag} aligned with {@code uq_tags_name_lower}
 * and {@code uq_tags_slug_lower} (V2).
 */
public interface TagRepository extends JpaRepository<Tag, UUID> {

    Optional<Tag> findByNameIgnoreCase(String name);

    Optional<Tag> findBySlugIgnoreCase(String slug);

    @Query("SELECT t FROM Tag t WHERE LOWER(t.name) IN :lowerNames")
    List<Tag> findAllByLowerNameIn(@Param("lowerNames") Collection<String> lowerNames);

    @Query("SELECT t FROM Tag t WHERE LOWER(t.slug) IN :lowerSlugs")
    List<Tag> findAllByLowerSlugIn(@Param("lowerSlugs") Collection<String> lowerSlugs);
}
