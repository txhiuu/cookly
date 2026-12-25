package com.cookly.ingredient.repository;

import com.cookly.ingredient.entity.Ingredient;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/**
 * Type-safe JPA Specifications for {@link Ingredient} soft-delete-aware catalog queries.
 */
public final class IngredientSpecifications {

    private IngredientSpecifications() {
    }

    public static Specification<Ingredient> buildFilter(String normalizedGroup, Boolean active) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));

            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }
            if (normalizedGroup != null && !normalizedGroup.isBlank()) {
                predicates.add(cb.equal(root.get("ingredientGroup"), normalizedGroup));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
