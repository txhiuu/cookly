package com.cookly.ingredient.service;

import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.IngredientSummaryResponse;
import com.cookly.ingredient.dto.UpdateIngredientRequest;
import com.cookly.ingredient.entity.IngredientTerm;
import com.cookly.ingredient.entity.IngredientTermType;
import com.cookly.ingredient.repository.IngredientTermRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class IngredientTermsIntegrationTest {

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private IngredientTermRepository ingredientTermRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdIngredientIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            for (UUID ingredientId : createdIngredientIds) {
                jdbcTemplate.update("DELETE FROM recipe_ingredients WHERE ingredient_id = ?", ingredientId);
                jdbcTemplate.update("DELETE FROM ingredients WHERE id = ?", ingredientId);
            }
        });
        createdIngredientIds.clear();
    }

    @Test
    void shouldPersistAliasesPreventGlobalCollisionsAllowCanonicalAliasSwapAndReleaseOnSoftDelete() {
        IngredientResponse pineapple = ingredientService.create(new CreateIngredientRequest(
                "ING_DUA_52",
                "Dứa",
                "FRUIT",
                "quả",
                List.of("quả", "g"),
                null,
                null,
                true,
                List.of("Thơm", "Khóm", "thơm", "Dứa")
        ));
        createdIngredientIds.add(pineapple.id());

        assertThat(pineapple.aliases()).containsExactlyInAnyOrder("Thơm", "Khóm");

        List<IngredientTerm> savedTerms = ingredientTermRepository.findAllActiveByIngredientId(pineapple.id());
        assertThat(savedTerms).hasSize(3);
        assertThat(savedTerms).filteredOn(t -> t.getTermType() == IngredientTermType.CANONICAL)
                .extracting(IngredientTerm::getNormalizedTerm)
                .containsExactly("dua");
        assertThat(savedTerms).filteredOn(t -> t.getTermType() == IngredientTermType.ALIAS)
                .extracting(IngredientTerm::getNormalizedTerm)
                .containsExactlyInAnyOrder("thom", "khom");

        // Public & Admin autocomplete find canonical ingredient via alias (idx_ingredient_terms_norm_trgm)
        Page<IngredientSummaryResponse> publicByAlias = ingredientService.searchActiveIngredients(
                "Thom", "FRUIT", PageRequest.of(0, 10)
        );
        assertThat(publicByAlias.getContent()).hasSize(1);
        assertThat(publicByAlias.getContent().getFirst().code()).isEqualTo("ING_DUA_52");
        assertThat(publicByAlias.getContent().getFirst().aliases()).containsExactlyInAnyOrder("Thơm", "Khóm");

        // Cross-ingredient collision: B canonical name = A alias -> 409 INGREDIENT_NAME_ALREADY_EXISTS
        assertThatThrownBy(() -> ingredientService.create(new CreateIngredientRequest(
                "ING_COLLIDE_1", "Thơm", "FRUIT", "quả", List.of("quả"), null, null, true, null
        ))).isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_NAME_ALREADY_EXISTS");

        // Cross-ingredient collision: B alias = A canonical -> 409 INGREDIENT_ALIAS_CONFLICT
        assertThatThrownBy(() -> ingredientService.create(new CreateIngredientRequest(
                "ING_COLLIDE_2", "Mít", "FRUIT", "quả", List.of("quả"), null, null, true, List.of("Dứa")
        ))).isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_ALIAS_CONFLICT");

        // Cross-ingredient collision on update -> 409 INGREDIENT_ALIAS_CONFLICT
        IngredientResponse carrot = ingredientService.create(new CreateIngredientRequest(
                "ING_CARROT_52", "Cà rốt", "VEGETABLE", "củ", List.of("củ"), null, null, true, List.of("Củ cải đỏ")
        ));
        createdIngredientIds.add(carrot.id());

        assertThatThrownBy(() -> ingredientService.update(carrot.id(), new UpdateIngredientRequest(
                "ING_CARROT_52", "Cà rốt", "VEGETABLE", "củ", List.of("củ"), null, null, true, List.of("khom")
        ))).isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_ALIAS_CONFLICT");

        // Same-ingredient canonical <-> alias swap must succeed cleanly without self-collision
        IngredientResponse swapped = ingredientService.update(pineapple.id(), new UpdateIngredientRequest(
                "ING_DUA_52", "Thơm", "FRUIT", "quả", List.of("quả", "g"), null, null, true,
                List.of("Dứa", "Khóm")
        ));
        assertThat(swapped.name()).isEqualTo("Thơm");
        assertThat(swapped.normalizedName()).isEqualTo("thom");
        assertThat(swapped.aliases()).containsExactlyInAnyOrder("Dứa", "Khóm");

        // Soft-delete frees both canonical and alias terms globally
        ingredientService.softDelete(pineapple.id());
        Integer remainingActiveTerms = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingredient_terms WHERE ingredient_id = ? AND deleted_at IS NULL",
                Integer.class,
                pineapple.id()
        );
        assertThat(remainingActiveTerms).isZero();

        IngredientResponse recreated = ingredientService.create(new CreateIngredientRequest(
                "ING_DUA_52", "Dứa", "FRUIT", "quả", List.of("quả"), null, null, true, List.of("Thơm", "Khóm")
        ));
        createdIngredientIds.add(recreated.id());
        assertThat(recreated.id()).isNotEqualTo(pineapple.id());
        assertThat(recreated.aliases()).containsExactlyInAnyOrder("Thơm", "Khóm");
    }

    @Test
    void shouldEnforceGlobalTermUniquenessUnderConcurrentCreations() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<String> createWithCanonical = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try {
                    IngredientResponse created = ingredientService.create(new CreateIngredientRequest(
                            "RACE_CANON_52", "Bông cải xanh", "VEGETABLE", "g", List.of("g"), null, null, true, null
                    ));
                    createdIngredientIds.add(created.id());
                    return "CREATED";
                } catch (DuplicateResourceException ex) {
                    return "CONFLICT:" + ex.getErrorCode();
                }
            };
            Callable<String> createWithAlias = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try {
                    IngredientResponse created = ingredientService.create(new CreateIngredientRequest(
                            "RACE_ALIAS_52", "Súp lơ xanh", "VEGETABLE", "g", List.of("g"), null, null, true,
                            List.of("Bông Cải Xanh")
                    ));
                    createdIngredientIds.add(created.id());
                    return "CREATED";
                } catch (DuplicateResourceException ex) {
                    return "CONFLICT:" + ex.getErrorCode();
                }
            };

            Future<String> f1 = executor.submit(createWithCanonical);
            Future<String> f2 = executor.submit(createWithAlias);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<String> outcomes = List.of(f1.get(10, TimeUnit.SECONDS), f2.get(10, TimeUnit.SECONDS));
            assertThat(outcomes).filteredOn(s -> s.equals("CREATED")).hasSize(1);
            assertThat(outcomes).filteredOn(s -> s.startsWith("CONFLICT:INGREDIENT_")).hasSize(1);
        } finally {
            executor.shutdownNow();
        }
    }
}
