package com.cookly.recipe.repository;

import com.cookly.category.entity.Category;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeNutrition;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.entity.RecipeTag;
import com.cookly.recipe.entity.Tag;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Type-safe JPA Specifications for public and administrative {@link Recipe} search and filtering.
 * Uses correlated {@code EXISTS} subqueries for collection/nutrition filters to avoid duplicate rows
 * and preserve accurate pagination counts.
 */
public final class RecipeSpecifications {

    private static final int MIN_TRGM_QUERY_LENGTH = 3;
    private static final double TITLE_TRGM_SIMILARITY_THRESHOLD = 0.2d;

    private RecipeSpecifications() {
    }

    public static Specification<Recipe> buildPublicFilter(RecipeSearchCriteria criteria) {
        return buildFilter(criteria, true);
    }

    public static Specification<Recipe> buildAdminFilter(RecipeSearchCriteria criteria) {
        return buildFilter(criteria, false);
    }

    private static Specification<Recipe> buildFilter(RecipeSearchCriteria criteria, boolean publicOnly) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            boolean includeDeleted = !publicOnly && criteria != null && Boolean.TRUE.equals(criteria.includeDeleted());
            if (!includeDeleted) {
                predicates.add(cb.isNull(root.get("deletedAt")));
            }

            if (publicOnly) {
                predicates.add(cb.equal(root.get("status"), RecipeStatus.PUBLISHED));
            } else if (criteria != null && criteria.status() != null) {
                predicates.add(cb.equal(root.get("status"), criteria.status()));
            }

            if (criteria == null) {
                return cb.and(predicates.toArray(Predicate[]::new));
            }

            if (!publicOnly && criteria.authorId() != null) {
                predicates.add(cb.equal(root.get("author").get("id"), criteria.authorId()));
            }
            if (!publicOnly && criteria.sourceType() != null) {
                predicates.add(cb.equal(root.get("sourceType"), criteria.sourceType()));
            }

            if (criteria.difficulty() != null) {
                predicates.add(cb.equal(root.get("difficulty"), criteria.difficulty()));
            }

            if (criteria.maxCookTime() != null) {
                predicates.add(cb.le(root.get("cookTimeMinutes"), criteria.maxCookTime()));
            }

            String categoryFilter = NormalizationUtils.collapseWhitespace(criteria.category());
            if (categoryFilter != null) {
                Join<Recipe, Category> categoryJoin = root.join("category", JoinType.INNER);
                if (!includeDeleted) {
                    predicates.add(cb.isNull(categoryJoin.get("deletedAt")));
                }

                UUID categoryUuid = parseUuidOrNull(categoryFilter);
                if (categoryUuid != null) {
                    predicates.add(cb.equal(categoryJoin.get("id"), categoryUuid));
                } else {
                    String lowerCategory = categoryFilter.toLowerCase(Locale.ROOT);
                    predicates.add(cb.or(
                            cb.equal(cb.lower(categoryJoin.get("slug")), lowerCategory),
                            cb.equal(cb.lower(categoryJoin.get("code")), lowerCategory)
                    ));
                }
            }

            if (criteria.maxCalories() != null) {
                Subquery<UUID> nutritionSubquery = query.subquery(UUID.class);
                Root<RecipeNutrition> nutritionRoot = nutritionSubquery.from(RecipeNutrition.class);
                nutritionSubquery.select(nutritionRoot.get("recipeId"));
                nutritionSubquery.where(
                        cb.equal(nutritionRoot.get("recipeId"), root.get("id")),
                        cb.isNotNull(nutritionRoot.get("calories")),
                        cb.le(nutritionRoot.get("calories"), criteria.maxCalories())
                );
                predicates.add(cb.exists(nutritionSubquery));
            }

            String tagFilter = NormalizationUtils.collapseWhitespace(criteria.tag());
            if (tagFilter != null) {
                String lowerTag = tagFilter.toLowerCase(Locale.ROOT);
                String slugTag = NormalizationUtils.generateSlug(tagFilter);

                Subquery<UUID> tagSubquery = query.subquery(UUID.class);
                Root<RecipeTag> recipeTagRoot = tagSubquery.from(RecipeTag.class);
                Join<RecipeTag, Tag> tagJoin = recipeTagRoot.join("tag", JoinType.INNER);
                tagSubquery.select(recipeTagRoot.get("id").get("recipeId"));

                List<Predicate> tagMatchers = new ArrayList<>();
                tagMatchers.add(cb.equal(cb.lower(tagJoin.get("slug")), lowerTag));
                tagMatchers.add(cb.equal(cb.lower(tagJoin.get("name")), lowerTag));
                if (slugTag != null && !slugTag.equals(lowerTag)) {
                    tagMatchers.add(cb.equal(cb.lower(tagJoin.get("slug")), slugTag));
                }

                tagSubquery.where(
                        cb.equal(recipeTagRoot.get("id").get("recipeId"), root.get("id")),
                        cb.or(tagMatchers.toArray(Predicate[]::new))
                );
                predicates.add(cb.exists(tagSubquery));
            }

            String keyword = NormalizationUtils.collapseWhitespace(criteria.q());
            if (keyword != null) {
                String lowerKeyword = keyword.toLowerCase(Locale.ROOT);
                String likePattern = "%" + NormalizationUtils.escapeSqlLike(lowerKeyword) + "%";

                List<Predicate> keywordMatchers = new ArrayList<>();
                keywordMatchers.add(cb.like(cb.lower(root.get("title")), likePattern, '\\'));
                keywordMatchers.add(cb.like(cb.lower(root.get("summary")), likePattern, '\\'));
                keywordMatchers.add(cb.like(cb.lower(root.get("recipeCode")), likePattern, '\\'));
                keywordMatchers.add(cb.like(cb.lower(root.get("slug")), likePattern, '\\'));

                String slugifiedKeyword = NormalizationUtils.generateSlug(keyword);
                if (slugifiedKeyword != null) {
                    String slugPattern = "%" + NormalizationUtils.escapeSqlLike(slugifiedKeyword) + "%";
                    keywordMatchers.add(cb.like(cb.lower(root.get("slug")), slugPattern, '\\'));
                }

                Subquery<UUID> ingredientSubquery = query.subquery(UUID.class);
                Root<RecipeIngredient> ingredientRoot = ingredientSubquery.from(RecipeIngredient.class);
                ingredientSubquery.select(ingredientRoot.get("recipe").get("id"));
                ingredientSubquery.where(
                        cb.equal(ingredientRoot.get("recipe").get("id"), root.get("id")),
                        cb.like(cb.lower(ingredientRoot.get("ingredientName")), likePattern, '\\')
                );
                keywordMatchers.add(cb.exists(ingredientSubquery));

                if (lowerKeyword.length() >= MIN_TRGM_QUERY_LENGTH) {
                    keywordMatchers.add(cb.greaterThanOrEqualTo(
                            cb.function(
                                    "similarity",
                                    Double.class,
                                    cb.lower(root.get("title")),
                                    cb.literal(lowerKeyword)
                            ),
                            TITLE_TRGM_SIMILARITY_THRESHOLD
                    ));
                }

                predicates.add(cb.or(keywordMatchers.toArray(Predicate[]::new)));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static UUID parseUuidOrNull(String candidate) {
        try {
            return UUID.fromString(candidate);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
