package com.cookly.category.repository;

import com.cookly.category.entity.Category;
import com.cookly.common.util.NormalizationUtils;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Type-safe JPA Specifications for {@link Category} soft-delete-aware queries without untyped null parameters.
 */
public final class CategorySpecifications {

    private CategorySpecifications() {
    }

    public static Specification<Category> buildFilter(String keyword, Boolean active) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));

            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }

            String trimmedKeyword = NormalizationUtils.collapseWhitespace(keyword);
            if (trimmedKeyword != null) {
                String lowerKeyword = trimmedKeyword.toLowerCase(Locale.ROOT);
                String likePattern = "%" + NormalizationUtils.escapeSqlLike(lowerKeyword) + "%";

                Predicate nameLike = cb.like(cb.lower(root.get("name")), likePattern, '\\');
                Predicate codeLike = cb.like(cb.lower(root.get("code")), likePattern, '\\');
                Predicate slugLike = cb.like(cb.lower(root.get("slug")), likePattern, '\\');

                String slugified = NormalizationUtils.generateSlug(trimmedKeyword);
                if (slugified != null) {
                    String slugPattern = "%" + NormalizationUtils.escapeSqlLike(slugified) + "%";
                    Predicate foldedSlugLike = cb.like(cb.lower(root.get("slug")), slugPattern, '\\');
                    predicates.add(cb.or(nameLike, codeLike, slugLike, foldedSlugLike));
                } else {
                    predicates.add(cb.or(nameLike, codeLike, slugLike));
                }
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
