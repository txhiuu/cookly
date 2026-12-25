package com.cookly.ingredient.repository;

import com.cookly.config.JpaAuditingConfig;
import com.cookly.ingredient.entity.Ingredient;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(JpaAuditingConfig.class)
class IngredientRepositoryIntegrationTest {

    @Autowired
    private IngredientRepository ingredientRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldPersistAndUpdateJsonbAllowedUnitsUnderDdlAutoValidate() {
        Ingredient beef = new Ingredient(
                "THIT_BO",
                "Thịt bò thăn",
                "thit bo than",
                "MEAT_SEAFOOD",
                "g",
                List.of("g", "kg"),
                "https://res.cloudinary.com/demo/beef.jpg",
                "ing/beef",
                true
        );
        Ingredient saved = ingredientRepository.saveAndFlush(beef);
        entityManager.clear();

        Ingredient reloaded = ingredientRepository.findByIdAndDeletedAtIsNull(saved.getId()).orElseThrow();
        assertThat(reloaded.getAllowedUnits()).containsExactly("g", "kg");

        reloaded.setAllowedUnits(List.of("g", "kg", "lạng"));
        ingredientRepository.saveAndFlush(reloaded);
        entityManager.clear();

        Ingredient updated = ingredientRepository.findByIdAndDeletedAtIsNull(saved.getId()).orElseThrow();
        assertThat(updated.getAllowedUnits()).containsExactly("g", "kg", "lạng");
    }

    @Test
    void shouldEnforcePartialUniqueConstraintsOnCodeAndNormalizedName() {
        Ingredient sugar = new Ingredient(
                "DUONG_TRANG",
                "Đường trắng",
                "duong trang",
                "SPICE",
                "g",
                List.of("g", "kg", "muỗng cà phê"),
                null,
                null,
                true
        );
        ingredientRepository.saveAndFlush(sugar);

        Ingredient duplicateNormName = new Ingredient(
                "DUONG_RE",
                "Đường Trắng (mịn)",
                "DUONG TRANG",
                "SPICE",
                "g",
                List.of("g"),
                null,
                null,
                true
        );
        assertThatThrownBy(() -> ingredientRepository.saveAndFlush(duplicateNormName))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldAllowReuseOfCodeAndNormalizedNameAfterSoftDelete() {
        Ingredient sugar = new Ingredient(
                "DUONG_TRANG",
                "Đường trắng",
                "duong trang",
                "SPICE",
                "g",
                List.of("g", "kg", "muỗng cà phê"),
                null,
                null,
                true
        );
        Ingredient saved = ingredientRepository.saveAndFlush(sugar);

        saved.softDelete(Instant.now());
        ingredientRepository.saveAndFlush(saved);
        entityManager.clear();

        Ingredient recreated = new Ingredient(
                "DUONG_TRANG",
                "Đường trắng",
                "duong trang",
                "SPICE",
                "g",
                List.of("g"),
                null,
                null,
                true
        );
        Ingredient savedRecreated = ingredientRepository.saveAndFlush(recreated);
        assertThat(savedRecreated.getId()).isNotEqualTo(saved.getId());
        assertThat(ingredientRepository.findByIdAndDeletedAtIsNull(saved.getId())).isEmpty();
    }

    @Test
    void shouldEnforceJsonbArrayCheckConstraintOnAllowedUnits() {
        assertThatThrownBy(() -> {
            entityManager.createNativeQuery(
                    "INSERT INTO ingredients (code, name, normalized_name, ingredient_group, default_unit, allowed_units) "
                            + "VALUES ('BAD_UNIT', 'Bad Unit', 'bad unit', 'OTHER', 'g', '{}'::jsonb)"
            ).executeUpdate();
            entityManager.flush();
        }).isInstanceOf(Exception.class);
    }

    @Test
    void shouldRankPostgresTrgmSearchExcludeInactiveOrDeletedAndEscapeWildcards() {
        Ingredient onion = new Ingredient(
                "HANH_TAY", "Hành tây", "hanh tay", "VEGETABLE", "củ", List.of("củ", "g"), null, null, true);
        Ingredient scallion = new Ingredient(
                "HANH_LA", "Hành lá", "hanh la", "HERB", "g", List.of("g", "nhánh"), null, null, true);
        Ingredient inactiveGarlic = new Ingredient(
                "HANH_TIM_CU", "Hành tím cũ", "hanh tim cu", "VEGETABLE", "củ", List.of("củ"), null, null, false);
        Ingredient deletedShallot = new Ingredient(
                "HANH_DELETED", "Hành phi", "hanh phi", "SPICE", "g", List.of("g"), null, null, true);
        deletedShallot.softDelete(Instant.now());

        ingredientRepository.saveAllAndFlush(List.of(onion, scallion, inactiveGarlic, deletedShallot));

        // Exact normalized match ranks first; inactive and soft-deleted rows excluded
        Page<Ingredient> exactFirst = ingredientRepository.searchByKeywordTrgm(
                "hanh tay", "hanh tay", "hanh tay", "hanh tay", "", true, 0.2d, PageRequest.of(0, 10)
        );
        assertThat(exactFirst.getContent()).extracting(Ingredient::getCode)
                .startsWith("HANH_TAY")
                .doesNotContain("HANH_TIM_CU", "HANH_DELETED");

        // Group filter + trigram fuzzy match ("hanh tyy" typo for "hanh tay")
        Page<Ingredient> typoInVegetable = ingredientRepository.searchByKeywordTrgm(
                "hanh tyy", "hanh tyy", "hanh tyy", "hanh tyy", "VEGETABLE", true, 0.2d, PageRequest.of(0, 10)
        );
        assertThat(typoInVegetable.getContent()).extracting(Ingredient::getCode)
                .containsExactly("HANH_TAY");

        // Escaped SQL wildcard characters must not match everything
        Page<Ingredient> escapedWildcard = ingredientRepository.searchByKeywordTrgm(
                "%_", "\\%\\_", "%_", "\\%\\_", "", true, 0.2d, PageRequest.of(0, 10)
        );
        assertThat(escapedWildcard.getContent()).isEmpty();
    }
}
