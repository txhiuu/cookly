package com.cookly.planner.service;

import com.cookly.common.util.NormalizationUtils;
import com.cookly.planner.dto.ShoppingListDtos.SkippedMealEntryResponse;
import com.cookly.planner.entity.MealPlanEntry;
import com.cookly.planner.entity.ShoppingListItemSourceRecipe;
import com.cookly.planner.service.ShoppingUnitNormalizer.NormalizedMeasurement;
import com.cookly.recipe.service.PlannerRecipeReadPort.PlannerRecipeIngredientLine;
import com.cookly.recipe.service.PlannerRecipeReadPort.PlannerRecipeSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure aggregation builder transforming chronological {@link MealPlanEntry} recipes into
 * compatible-unit shopping items plus {@code skippedEntries} for archived/deleted recipes.
 */
@Component
public class ShoppingListAggregationService {

    private final ShoppingUnitNormalizer unitNormalizer;

    public ShoppingListAggregationService(ShoppingUnitNormalizer unitNormalizer) {
        this.unitNormalizer = Objects.requireNonNull(unitNormalizer, "unitNormalizer must not be null");
    }

    public AggregationResult aggregate(
            List<MealPlanEntry> orderedEntries,
            Map<UUID, PlannerRecipeSnapshot> recipeSnapshots,
            Map<UUID, List<PlannerRecipeIngredientLine>> ingredientLinesByRecipeId
    ) {
        List<SkippedMealEntryResponse> skippedEntries = new ArrayList<>();
        Map<AggregationKey, MutableAggregatedItem> aggregatedMap = new LinkedHashMap<>();
        int availableEntryCount = 0;

        for (MealPlanEntry entry : orderedEntries) {
            PlannerRecipeSnapshot snapshot = recipeSnapshots.get(entry.getRecipeId());
            if (snapshot == null || !snapshot.available()) {
                skippedEntries.add(new SkippedMealEntryResponse(
                        entry.getId(),
                        entry.getPlanDate(),
                        entry.getMealSlot().name(),
                        entry.getRecipeId(),
                        entry.getRecipeTitleSnapshot(),
                        snapshot != null && snapshot.unavailableReason() != null
                                ? snapshot.unavailableReason()
                                : "RECIPE_NOT_FOUND"
                ));
                continue;
            }

            availableEntryCount++;
            List<PlannerRecipeIngredientLine> lines =
                    ingredientLinesByRecipeId.getOrDefault(entry.getRecipeId(), List.of());

            for (PlannerRecipeIngredientLine line : lines) {
                String rawDisplayName = line.canonicalName() != null
                        ? line.canonicalName()
                        : NormalizationUtils.collapseWhitespace(line.fallbackIngredientName());
                if (rawDisplayName == null) {
                    continue;
                }
                if (rawDisplayName.length() > 150) {
                    rawDisplayName = rawDisplayName.substring(0, 150);
                }

                String normalizedIngredientKey = unitNormalizer.normalizeIngredientKey(
                        line.masterIngredientId(),
                        line.normalizedName(),
                        rawDisplayName
                );
                NormalizedMeasurement measurement = unitNormalizer.scaleAndNormalize(
                        line.quantity(),
                        line.unit(),
                        snapshot.servings(),
                        entry.getServings()
                );

                AggregationKey key = new AggregationKey(normalizedIngredientKey, measurement.canonicalUnitKey());
                ShoppingListItemSourceRecipe sourceRef = new ShoppingListItemSourceRecipe(
                        entry.getId(),
                        entry.getRecipeId(),
                        snapshot.title(),
                        measurement.quantity(),
                        measurement.displayUnit()
                );

                String groupName = line.ingredientGroup() != null && !line.ingredientGroup().isBlank()
                        ? line.ingredientGroup()
                        : "OTHER";

                MutableAggregatedItem existing = aggregatedMap.get(key);
                if (existing == null) {
                    aggregatedMap.put(key, new MutableAggregatedItem(
                            line.masterIngredientId(),
                            rawDisplayName,
                            normalizedIngredientKey,
                            groupName,
                            measurement.quantity(),
                            measurement.displayUnit(),
                            measurement.canonicalUnitKey(),
                            sourceRef
                    ));
                } else {
                    existing.merge(line.masterIngredientId(), groupName, measurement.quantity(), sourceRef, unitNormalizer);
                }
            }
        }

        List<AggregatedIngredientLine> sortedLines = aggregatedMap.values().stream()
                .map(MutableAggregatedItem::toImmutable)
                .sorted(Comparator
                        .comparing(AggregatedIngredientLine::ingredientGroup)
                        .thenComparing(AggregatedIngredientLine::ingredientName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(AggregatedIngredientLine::canonicalUnitKey))
                .toList();

        return new AggregationResult(availableEntryCount, sortedLines, List.copyOf(skippedEntries));
    }

    public record AggregationKey(String normalizedIngredientKey, String canonicalUnitKey) {
    }

    public record AggregatedIngredientLine(
            UUID ingredientId,
            String ingredientName,
            String normalizedIngredientKey,
            String ingredientGroup,
            BigDecimal quantity,
            String unit,
            String canonicalUnitKey,
            List<ShoppingListItemSourceRecipe> sourceRecipes
    ) {
        public AggregationKey key() {
            return new AggregationKey(normalizedIngredientKey, canonicalUnitKey);
        }
    }

    public record AggregationResult(
            int availableEntryCount,
            List<AggregatedIngredientLine> lines,
            List<SkippedMealEntryResponse> skippedEntries
    ) {
    }

    private static final class MutableAggregatedItem {
        private UUID ingredientId;
        private final String ingredientName;
        private final String normalizedIngredientKey;
        private String ingredientGroup;
        private BigDecimal quantity;
        private final String unit;
        private final String canonicalUnitKey;
        private final List<ShoppingListItemSourceRecipe> sourceRecipes = new ArrayList<>();

        private MutableAggregatedItem(
                UUID ingredientId,
                String ingredientName,
                String normalizedIngredientKey,
                String ingredientGroup,
                BigDecimal quantity,
                String unit,
                String canonicalUnitKey,
                ShoppingListItemSourceRecipe firstSource
        ) {
            this.ingredientId = ingredientId;
            this.ingredientName = ingredientName;
            this.normalizedIngredientKey = normalizedIngredientKey;
            this.ingredientGroup = ingredientGroup;
            this.quantity = quantity;
            this.unit = unit;
            this.canonicalUnitKey = canonicalUnitKey;
            this.sourceRecipes.add(firstSource);
        }

        private void merge(
                UUID candidateIngredientId,
                String candidateGroup,
                BigDecimal addition,
                ShoppingListItemSourceRecipe sourceRef,
                ShoppingUnitNormalizer normalizer
        ) {
            if (this.ingredientId == null && candidateIngredientId != null) {
                this.ingredientId = candidateIngredientId;
            }
            if ("OTHER".equals(this.ingredientGroup) && candidateGroup != null && !"OTHER".equals(candidateGroup)) {
                this.ingredientGroup = candidateGroup;
            }
            this.quantity = normalizer.addCompatibleQuantities(this.quantity, addition);
            this.sourceRecipes.add(sourceRef);
        }

        private AggregatedIngredientLine toImmutable() {
            return new AggregatedIngredientLine(
                    ingredientId,
                    ingredientName,
                    normalizedIngredientKey,
                    ingredientGroup,
                    quantity,
                    unit,
                    canonicalUnitKey,
                    List.copyOf(sourceRecipes)
            );
        }
    }
}
