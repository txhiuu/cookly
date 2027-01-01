package com.cookly.planner.service;

import com.cookly.common.util.NormalizationUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Pure domain normalizer converting compatible culinary mass ({@code mg/g/lạng/kg -> g})
 * and volume ({@code ml/l -> ml}) quantities while strictly forbidding {@code mass <-> volume}
 * guesses and keeping {@code quantity == NULL} unquantified lines intact (OPD-07 / BR-53-06).
 */
@Component
public class ShoppingUnitNormalizer {

    public static final BigDecimal MIN_POSITIVE_QUANTITY = new BigDecimal("0.001");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal THOUSAND = new BigDecimal("1000");
    private static final BigDecimal ONE_MILLIGRAM_IN_GRAMS = new BigDecimal("0.001");

    private static final Map<String, BigDecimal> MASS_TO_GRAMS = Map.ofEntries(
            Map.entry("mg", ONE_MILLIGRAM_IN_GRAMS),
            Map.entry("milligram", ONE_MILLIGRAM_IN_GRAMS),
            Map.entry("milligrams", ONE_MILLIGRAM_IN_GRAMS),
            Map.entry("miligam", ONE_MILLIGRAM_IN_GRAMS),
            Map.entry("g", BigDecimal.ONE),
            Map.entry("gr", BigDecimal.ONE),
            Map.entry("gram", BigDecimal.ONE),
            Map.entry("grams", BigDecimal.ONE),
            Map.entry("gam", BigDecimal.ONE),
            Map.entry("lang", HUNDRED),
            Map.entry("kg", THOUSAND),
            Map.entry("kilogram", THOUSAND),
            Map.entry("kilograms", THOUSAND),
            Map.entry("kilogam", THOUSAND),
            Map.entry("ky", THOUSAND)
    );

    private static final Map<String, BigDecimal> VOLUME_TO_ML = Map.ofEntries(
            Map.entry("ml", BigDecimal.ONE),
            Map.entry("milliliter", BigDecimal.ONE),
            Map.entry("milliliters", BigDecimal.ONE),
            Map.entry("millilitre", BigDecimal.ONE),
            Map.entry("millilitres", BigDecimal.ONE),
            Map.entry("mililit", BigDecimal.ONE),
            Map.entry("l", THOUSAND),
            Map.entry("lit", THOUSAND),
            Map.entry("liter", THOUSAND),
            Map.entry("liters", THOUSAND),
            Map.entry("litre", THOUSAND),
            Map.entry("litres", THOUSAND)
    );

    public enum UnitFamily {
        MASS,
        VOLUME,
        DISCRETE_EXACT,
        NONE
    }

    public record NormalizedMeasurement(
            UnitFamily family,
            BigDecimal quantity,
            String displayUnit,
            String canonicalUnitKey
    ) {
    }

    public String normalizeIngredientKey(UUID masterIngredientId, String normalizedMasterName, String rawDisplayName) {
        String masterNorm = NormalizationUtils.normalizeSearchText(normalizedMasterName);
        if (masterNorm != null) {
            return truncateKey("TERM:" + masterNorm);
        }
        String fallbackNorm = NormalizationUtils.normalizeSearchText(rawDisplayName);
        if (fallbackNorm != null) {
            return truncateKey("TERM:" + fallbackNorm);
        }
        String collapsed = NormalizationUtils.collapseWhitespace(rawDisplayName);
        String rawKey = collapsed != null ? collapsed.toLowerCase(Locale.ROOT) : (masterIngredientId != null ? masterIngredientId.toString() : "unknown");
        return truncateKey("RAW:" + rawKey);
    }

    public NormalizedMeasurement scaleAndNormalize(
            BigDecimal rawQuantity,
            String rawUnit,
            int recipeServings,
            int plannedServings
    ) {
        if (rawQuantity == null) {
            return normalize(null, rawUnit);
        }
        int safeBaseServings = Math.max(1, recipeServings);
        int safePlannedServings = Math.max(1, plannedServings);
        BigDecimal scaled = rawQuantity
                .multiply(BigDecimal.valueOf(safePlannedServings), MathContext.DECIMAL64)
                .divide(BigDecimal.valueOf(safeBaseServings), 8, RoundingMode.HALF_UP);
        return normalize(scaled, rawUnit);
    }

    public NormalizedMeasurement normalize(BigDecimal rawQuantity, String rawUnit) {
        String collapsedUnit = NormalizationUtils.collapseWhitespace(rawUnit);
        String normalizedUnitToken = collapsedUnit != null ? NormalizationUtils.normalizeSearchText(collapsedUnit) : null;
        String compactUnitToken = normalizedUnitToken != null ? normalizedUnitToken.replace(" ", "") : null;

        if (compactUnitToken != null && MASS_TO_GRAMS.containsKey(compactUnitToken)) {
            if (rawQuantity == null) {
                return new NormalizedMeasurement(UnitFamily.MASS, null, "g", "UNQUANTIFIED:MASS:g");
            }
            BigDecimal converted = clampPositiveScale3(
                    rawQuantity.multiply(MASS_TO_GRAMS.get(compactUnitToken), MathContext.DECIMAL64)
            );
            return new NormalizedMeasurement(UnitFamily.MASS, converted, "g", "MASS:g");
        }

        if (compactUnitToken != null && VOLUME_TO_ML.containsKey(compactUnitToken)) {
            if (rawQuantity == null) {
                return new NormalizedMeasurement(UnitFamily.VOLUME, null, "ml", "UNQUANTIFIED:VOLUME:ml");
            }
            BigDecimal converted = clampPositiveScale3(
                    rawQuantity.multiply(VOLUME_TO_ML.get(compactUnitToken), MathContext.DECIMAL64)
            );
            return new NormalizedMeasurement(UnitFamily.VOLUME, converted, "ml", "VOLUME:ml");
        }

        if (collapsedUnit == null) {
            if (rawQuantity == null) {
                return new NormalizedMeasurement(UnitFamily.NONE, null, null, "UNQUANTIFIED:NONE");
            }
            return new NormalizedMeasurement(UnitFamily.NONE, clampPositiveScale3(rawQuantity), null, "EXACT:NONE");
        }

        String exactKey = normalizedUnitToken != null
                ? normalizedUnitToken.replace(' ', '_')
                : collapsedUnit.toLowerCase(Locale.ROOT);
        if (exactKey.length() > 60) {
            exactKey = exactKey.substring(0, 60);
        }

        if (rawQuantity == null) {
            return new NormalizedMeasurement(
                    UnitFamily.DISCRETE_EXACT,
                    null,
                    collapsedUnit,
                    "UNQUANTIFIED:" + exactKey
            );
        }

        return new NormalizedMeasurement(
                UnitFamily.DISCRETE_EXACT,
                clampPositiveScale3(rawQuantity),
                collapsedUnit,
                "EXACT:" + exactKey
        );
    }

    public BigDecimal addCompatibleQuantities(BigDecimal currentTotal, BigDecimal addition) {
        if (currentTotal == null || addition == null) {
            return null;
        }
        return currentTotal.add(addition).setScale(3, RoundingMode.HALF_UP);
    }

    private static BigDecimal clampPositiveScale3(BigDecimal value) {
        BigDecimal rounded = value.setScale(3, RoundingMode.HALF_UP);
        return rounded.compareTo(MIN_POSITIVE_QUANTITY) < 0 ? MIN_POSITIVE_QUANTITY : rounded;
    }

    private static String truncateKey(String candidate) {
        return candidate.length() <= 150 ? candidate : candidate.substring(0, 150);
    }
}
