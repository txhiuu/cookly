package com.cookly.planner.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.planner.entity.MealSlot;
import com.cookly.planner.service.ShoppingUnitNormalizer.NormalizedMeasurement;
import com.cookly.planner.service.ShoppingUnitNormalizer.UnitFamily;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShoppingUnitNormalizerUnitTest {

    private final ShoppingUnitNormalizer normalizer = new ShoppingUnitNormalizer();

    @Test
    void shouldNormalizeAndSumMassUnitsSafely() {
        NormalizedMeasurement grams200 = normalizer.normalize(new BigDecimal("200"), "g");
        NormalizedMeasurement grams300 = normalizer.normalize(new BigDecimal("300"), "gam");
        NormalizedMeasurement kg1 = normalizer.normalize(BigDecimal.ONE, "kg");
        NormalizedMeasurement lang1 = normalizer.normalize(BigDecimal.ONE, "lạng");
        NormalizedMeasurement mg500 = normalizer.normalize(new BigDecimal("500"), "mg");

        assertThat(grams200.family()).isEqualTo(UnitFamily.MASS);
        assertThat(grams200.canonicalUnitKey()).isEqualTo("MASS:g");
        assertThat(grams300.canonicalUnitKey()).isEqualTo("MASS:g");
        assertThat(kg1.canonicalUnitKey()).isEqualTo("MASS:g");
        assertThat(lang1.canonicalUnitKey()).isEqualTo("MASS:g");
        assertThat(mg500.canonicalUnitKey()).isEqualTo("MASS:g");

        assertThat(normalizer.addCompatibleQuantities(grams200.quantity(), grams300.quantity()))
                .isEqualByComparingTo("500.000");

        BigDecimal totalKgAndGrams = normalizer.addCompatibleQuantities(grams200.quantity(), kg1.quantity());
        assertThat(totalKgAndGrams).isEqualByComparingTo("1200.000");

        BigDecimal withLangAndMg = normalizer.addCompatibleQuantities(
                normalizer.addCompatibleQuantities(lang1.quantity(), mg500.quantity()),
                new BigDecimal("500")
        );
        assertThat(withLangAndMg).isEqualByComparingTo("600.500");
    }

    @Test
    void shouldNormalizeAndSumVolumeUnitsSafely() {
        NormalizedMeasurement ml200 = normalizer.normalize(new BigDecimal("200"), "ml");
        NormalizedMeasurement ml100 = normalizer.normalize(new BigDecimal("100"), "ml");
        NormalizedMeasurement liter1Half = normalizer.normalize(new BigDecimal("1.5"), "l");

        assertThat(ml200.family()).isEqualTo(UnitFamily.VOLUME);
        assertThat(ml200.canonicalUnitKey()).isEqualTo("VOLUME:ml");
        assertThat(ml200.displayUnit()).isEqualTo("ml");
        assertThat(liter1Half.canonicalUnitKey()).isEqualTo("VOLUME:ml");

        assertThat(normalizer.addCompatibleQuantities(ml200.quantity(), ml100.quantity()))
                .isEqualByComparingTo("300.000");
        assertThat(normalizer.addCompatibleQuantities(ml200.quantity(), liter1Half.quantity()))
                .isEqualByComparingTo("1700.000");
    }

    @Test
    void shouldKeepMassVolumeAndDiscreteUnitsStrictlyIncompatible() {
        NormalizedMeasurement mass = normalizer.normalize(new BigDecimal("200"), "g");
        NormalizedMeasurement volume = normalizer.normalize(new BigDecimal("200"), "ml");
        NormalizedMeasurement piecesA = normalizer.normalize(new BigDecimal("2"), "quả");
        NormalizedMeasurement piecesB = normalizer.normalize(new BigDecimal("3"), "Quả ");
        NormalizedMeasurement unitless = normalizer.normalize(new BigDecimal("4"), null);

        assertThat(mass.canonicalUnitKey()).isEqualTo("MASS:g");
        assertThat(volume.canonicalUnitKey()).isEqualTo("VOLUME:ml");
        assertThat(mass.canonicalUnitKey()).isNotEqualTo(volume.canonicalUnitKey());

        assertThat(piecesA.family()).isEqualTo(UnitFamily.DISCRETE_EXACT);
        assertThat(piecesA.canonicalUnitKey()).isEqualTo("EXACT:qua");
        assertThat(piecesB.canonicalUnitKey()).isEqualTo("EXACT:qua");
        assertThat(normalizer.addCompatibleQuantities(piecesA.quantity(), piecesB.quantity()))
                .isEqualByComparingTo("5.000");

        assertThat(unitless.family()).isEqualTo(UnitFamily.NONE);
        assertThat(unitless.canonicalUnitKey()).isEqualTo("EXACT:NONE");
    }

    @Test
    void shouldPreserveNullQuantityNeverCoercingToZeroAndScaleSafely() {
        NormalizedMeasurement unquantifiedScaled = normalizer.scaleAndNormalize(null, "kg", 2, 6);
        assertThat(unquantifiedScaled.quantity()).isNull();
        assertThat(unquantifiedScaled.canonicalUnitKey()).isEqualTo("UNQUANTIFIED:MASS:g");
        assertThat(normalizer.normalize(null, "nhánh").canonicalUnitKey()).isEqualTo("UNQUANTIFIED:nhanh");
        assertThat(normalizer.normalize(null, null).canonicalUnitKey()).isEqualTo("UNQUANTIFIED:NONE");

        assertThat(normalizer.addCompatibleQuantities(new BigDecimal("100"), null)).isNull();
        assertThat(normalizer.addCompatibleQuantities(null, new BigDecimal("100"))).isNull();

        NormalizedMeasurement scaledPositive = normalizer.scaleAndNormalize(new BigDecimal("250"), "g", 2, 3);
        assertThat(scaledPositive.quantity()).isEqualByComparingTo("375.000");

        NormalizedMeasurement clampedTiny = normalizer.scaleAndNormalize(new BigDecimal("0.001"), "g", 10, 1);
        assertThat(clampedTiny.quantity()).isEqualByComparingTo("0.001");
    }

    @Test
    void shouldNormalizeIngredientKeyDeterministically() {
        UUID id = UUID.randomUUID();
        assertThat(normalizer.normalizeIngredientKey(id, "Thịt bò", "Thịt bò Úc"))
                .isEqualTo("TERM:thit bo");
        assertThat(normalizer.normalizeIngredientKey(null, null, "  Cà chua bi  "))
                .isEqualTo("TERM:ca chua bi");
    }

    @Test
    void shouldParseMealSlotsStrictly() {
        assertThat(MealSlot.parseStrict("breakfast")).isEqualTo(MealSlot.BREAKFAST);
        assertThat(MealSlot.parseStrict(" Lunch ")).isEqualTo(MealSlot.LUNCH);
        assertThat(MealSlot.parseStrict("DINNER")).isEqualTo(MealSlot.DINNER);

        assertThatThrownBy(() -> MealSlot.parseStrict("SNACK"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("BREAKFAST, LUNCH, DINNER");
        assertThatThrownBy(() -> MealSlot.parseStrict(" "))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> MealSlot.parseStrict(null))
                .isInstanceOf(BadRequestException.class);
    }
}
