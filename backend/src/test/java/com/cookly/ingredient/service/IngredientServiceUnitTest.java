package com.cookly.ingredient.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.UpdateIngredientRequest;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.mapper.IngredientMapper;
import com.cookly.ingredient.repository.IngredientRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IngredientServiceUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-25T08:30:00Z");

    @Mock
    private IngredientRepository ingredientRepository;

    private IngredientServiceImpl ingredientService;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        ingredientService = new IngredientServiceImpl(ingredientRepository, new IngredientMapper(), clock);
    }

    @Test
    void shouldCreateIngredient_foldingVietnameseNameAndEnsuringDefaultUnitInAllowedUnits() {
        when(ingredientRepository.existsByCodeIgnoreCaseAndDeletedAtIsNull("DUONG_PHEN")).thenReturn(false);
        when(ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNull("duong phen vang")).thenReturn(false);
        when(ingredientRepository.saveAndFlush(any(Ingredient.class))).thenAnswer(inv -> {
            Ingredient ing = inv.getArgument(0);
            ReflectionTestUtils.setField(ing, "id", UUID.randomUUID());
            return ing;
        });

        IngredientResponse response = ingredientService.create(new CreateIngredientRequest(
                " duong_phen ",
                "  Đường phèn (vàng) ",
                "spice",
                "g",
                List.of("kg", "G", "muỗng   canh", "kg"),
                "https://res.cloudinary.com/demo/sugar.jpg",
                "ing/sugar",
                null
        ));

        ArgumentCaptor<Ingredient> captor = ArgumentCaptor.forClass(Ingredient.class);
        verify(ingredientRepository).saveAndFlush(captor.capture());
        Ingredient saved = captor.getValue();

        assertThat(saved.getCode()).isEqualTo("DUONG_PHEN");
        assertThat(saved.getNormalizedName()).isEqualTo("duong phen vang");
        assertThat(saved.getIngredientGroup()).isEqualTo("SPICE");
        assertThat(saved.getDefaultUnit()).isEqualTo("g");
        assertThat(saved.getAllowedUnits()).containsExactly("g", "kg", "muỗng canh");
        assertThat(saved.isActive()).isTrue();
        assertThat(response.normalizedName()).isEqualTo("duong phen vang");
    }

    @Test
    void shouldRejectDuplicateAccentFoldedNameAndConcurrent23505Violation() {
        when(ingredientRepository.existsByCodeIgnoreCaseAndDeletedAtIsNull("THIT_BO_2")).thenReturn(false);
        when(ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNull("thit bo")).thenReturn(true);

        assertThatThrownBy(() -> ingredientService.create(new CreateIngredientRequest(
                "THIT_BO_2", "Thịt bò", null, "g", null, null, null, true
        ))).isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_NAME_ALREADY_EXISTS");

        when(ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNull("thit bo")).thenReturn(false);
        SQLException sqlEx = new SQLException("duplicate key", "23505");
        ConstraintViolationException hibernateEx = new ConstraintViolationException(
                "duplicate", sqlEx, "uq_ingredients_code_active");
        when(ingredientRepository.saveAndFlush(any(Ingredient.class)))
                .thenThrow(new DataIntegrityViolationException("unique violation", hibernateEx));

        assertThatThrownBy(() -> ingredientService.create(new CreateIngredientRequest(
                "THIT_BO_2", "Thịt bò", "MEAT_SEAFOOD", "g", null, null, null, true
        ))).isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_CODE_ALREADY_EXISTS");
    }

    @Test
    void shouldUpdateSoftDeleteAndEnforceUsableInterModuleLookups() {
        UUID id = UUID.randomUUID();
        Ingredient existing = new Ingredient(
                "HANH_LA", "Hành lá", "hanh la", "HERB", "g", List.of("g"), null, null, true);
        ReflectionTestUtils.setField(existing, "id", id);

        when(ingredientRepository.findByIdAndDeletedAtIsNull(id)).thenReturn(Optional.of(existing));
        when(ingredientRepository.findByIdAndDeletedAtIsNullForUpdate(id)).thenReturn(Optional.of(existing));
        when(ingredientRepository.existsByCodeIgnoreCaseAndDeletedAtIsNullAndIdNot("HANH_TA", id)).thenReturn(false);
        when(ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNullAndIdNot("hanh ta", id)).thenReturn(false);
        when(ingredientRepository.saveAndFlush(any(Ingredient.class))).thenAnswer(inv -> inv.getArgument(0));

        IngredientResponse updated = ingredientService.update(id, new UpdateIngredientRequest(
                "hanh_ta", "Hành ta", null, "củ", null, null, null, false
        ));
        assertThat(updated.ingredientGroup()).isEqualTo("OTHER");
        assertThat(updated.allowedUnits()).containsExactly("củ");
        assertThat(updated.active()).isFalse();

        assertThatThrownBy(() -> ingredientService.requireUsableIngredient(id))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_INACTIVE");

        ingredientService.softDelete(id);
        assertThat(existing.getDeletedAt()).isEqualTo(FIXED_NOW);
        assertThat(existing.isDeleted()).isTrue();
    }

    @Test
    void shouldSearchUsingEscapedTrgmQueryAndSupportBatchLookups() {
        Ingredient beef = new Ingredient(
                "THIT_BO", "Thịt bò", "thit bo", "MEAT_SEAFOOD", "g", List.of("g"), null, null, true);
        UUID beefId = UUID.randomUUID();
        ReflectionTestUtils.setField(beef, "id", beefId);

        when(ingredientRepository.searchByKeywordTrgm(
                eq("100 thit bo"),
                eq("100 thit bo"),
                eq("100% thịt_bò"),
                eq("100\\% thịt\\_bò"),
                eq("MEAT_SEAFOOD"),
                eq(true),
                eq(0.2d),
                any(PageRequest.class)
        )).thenReturn(new PageImpl<>(List.of(beef)));

        var page = ingredientService.searchActiveIngredients("  100%  thịt_bò ", "meat-seafood", PageRequest.of(0, 10));
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().getFirst().code()).isEqualTo("THIT_BO");

        assertThat(ingredientService.findUsableByCodes(List.of())).isEmpty();
        assertThat(ingredientService.findUsableByIds(List.of())).isEmpty();
        verifyNoMoreInteractions(ingredientRepository);
    }

    @Test
    void shouldBatchResolveUsableIngredientsAndRejectInvalidSortOrCode() {
        Ingredient salt = new Ingredient(
                "MUOI", "Muối tinh", "muoi tinh", "SPICE", "g", List.of("g"), null, null, true);
        UUID saltId = UUID.randomUUID();
        ReflectionTestUtils.setField(salt, "id", saltId);

        when(ingredientRepository.findAllActiveByUpperCodes(any())).thenReturn(List.of(salt));
        Map<String, Ingredient> byCode = ingredientService.findUsableByCodes(List.of(" muoi ", "MUOI"));
        assertThat(byCode).containsKey("MUOI");

        when(ingredientRepository.findAllActiveByIds(any())).thenReturn(List.of(salt));
        Map<UUID, Ingredient> byId = ingredientService.findUsableByIds(List.of(saltId));
        assertThat(byId).containsKey(saltId);

        assertThatThrownBy(() -> ingredientService.requireUsableIngredientByCode("   "))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ingredientService.searchIngredients(null, null, true, PageRequest.of(0, 10, Sort.by("deletedAt"))))
                .isInstanceOf(BadRequestException.class);
        when(ingredientRepository.findByIdAndDeletedAtIsNull(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> ingredientService.getById(UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void shouldHandleKeywordTrgmFallbackPageForPunctuationOnlySearch() {
        when(ingredientRepository.searchByKeywordTrgm(
                eq("%%%"), eq("\\%\\%\\%"), eq("%%%"), eq("\\%\\%\\%"), eq(""), eq(true), eq(0.2d), any()
        )).thenReturn(Page.empty());

        var result = ingredientService.searchActiveIngredients("%%%", null, PageRequest.of(0, 5));
        assertThat(result.getContent()).isEmpty();
    }

    @Test
    void shouldRejectTooShortAndTooLongSearchKeywordsWithoutQueryingDatabase() {
        assertThatThrownBy(() -> ingredientService.searchActiveIngredients("a", null, PageRequest.of(0, 10)))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("SEARCH_KEYWORD_TOO_SHORT");

        assertThatThrownBy(() -> ingredientService.searchActiveIngredients("a!", null, PageRequest.of(0, 10)))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("SEARCH_KEYWORD_TOO_SHORT");

        String over100 = "x".repeat(101);
        assertThatThrownBy(() -> ingredientService.searchActiveIngredients(over100, null, PageRequest.of(0, 10)))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("SEARCH_KEYWORD_TOO_LONG");

        verifyNoMoreInteractions(ingredientRepository);
    }

    @Test
    void shouldDisableFuzzySimilarityForTwoCharVietnameseKeywordWhileKeepingSubstringSearch() {
        when(ingredientRepository.searchByKeywordTrgm(
                eq("ga"), eq("ga"), eq("gà"), eq("gà"), eq(""), eq(true), eq(1.1d), any()
        )).thenReturn(Page.empty());

        var result = ingredientService.searchActiveIngredients(" gà ", null, PageRequest.of(0, 10));
        assertThat(result.getContent()).isEmpty();
    }

    @Test
    void shouldRejectHtmlMarkupInIngredientFieldsAndEnforceBoundsOnInactiveAdminSearch() {
        assertThatThrownBy(() -> ingredientService.create(new CreateIngredientRequest(
                "XSS_ING", "<script>alert(1)</script>", "SPICE", "g", null, null, null, true
        ))).isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INVALID_TEXT_INPUT");

        assertThatThrownBy(() -> ingredientService.create(new CreateIngredientRequest(
                "XSS_UNIT", "Muối", "SPICE", "<b>g</b>", null, null, null, true
        ))).isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INVALID_TEXT_INPUT");

        assertThatThrownBy(() -> ingredientService.searchIngredients("a", null, false, PageRequest.of(0, 10)))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("SEARCH_KEYWORD_TOO_SHORT");
    }

    @Test
    void shouldAcquireWriteLockBeforeInvokingDeletionGuardsAndAbortOnIngredientInUse() {
        UUID ingredientId = UUID.randomUUID();
        Ingredient ingredient = new Ingredient(
                "NUOC_MAM", "Nước mắm", "nuoc mam", "SPICE", "ml", List.of("ml"), null, null, true);
        ReflectionTestUtils.setField(ingredient, "id", ingredientId);
        IngredientDeletionGuard passingGuard = mock(IngredientDeletionGuard.class);
        IngredientDeletionGuard blockingGuard = mock(IngredientDeletionGuard.class);

        IngredientServiceImpl guardedService = new IngredientServiceImpl(
                ingredientRepository,
                new IngredientMapper(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC),
                List.of(passingGuard, blockingGuard)
        );

        when(ingredientRepository.findByIdAndDeletedAtIsNullForUpdate(ingredientId))
                .thenReturn(Optional.of(ingredient));
        doNothing().when(passingGuard).assertCanSoftDelete(ingredientId);
        doNothing().when(blockingGuard).assertCanSoftDelete(ingredientId);
        when(ingredientRepository.saveAndFlush(ingredient)).thenReturn(ingredient);

        guardedService.softDelete(ingredientId);
        InOrder order = inOrder(ingredientRepository, passingGuard, blockingGuard);
        order.verify(ingredientRepository).findByIdAndDeletedAtIsNullForUpdate(ingredientId);
        order.verify(passingGuard).assertCanSoftDelete(ingredientId);
        order.verify(blockingGuard).assertCanSoftDelete(ingredientId);
        order.verify(ingredientRepository).saveAndFlush(ingredient);
        assertThat(ingredient.isDeleted()).isTrue();

        UUID blockedId = UUID.randomUUID();
        Ingredient inUse = new Ingredient(
                "TIU", "Tiêu đen", "tieu den", "SPICE", "g", List.of("g"), null, null, true);
        ReflectionTestUtils.setField(inUse, "id", blockedId);
        when(ingredientRepository.findByIdAndDeletedAtIsNullForUpdate(blockedId)).thenReturn(Optional.of(inUse));
        doNothing().when(passingGuard).assertCanSoftDelete(blockedId);
        doThrow(new ConflictException("INGREDIENT_IN_USE", "Ingredient in use"))
                .when(blockingGuard).assertCanSoftDelete(blockedId);

        assertThatThrownBy(() -> guardedService.softDelete(blockedId))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_IN_USE");
        assertThat(inUse.isDeleted()).isFalse();
        verify(ingredientRepository, never()).saveAndFlush(inUse);
    }

    @Test
    void shouldSortDistinctUuidsDeterministicallyBeforeAcquiringBatchShareLocks() {
        UUID uuidLow = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID uuidMid = UUID.fromString("40000000-0000-0000-0000-000000000001");
        UUID uuidHigh = UUID.fromString("f0000000-0000-0000-0000-000000000001");

        Ingredient low = new Ingredient("LOW", "Low", "low", "OTHER", "g", List.of("g"), null, null, true);
        Ingredient high = new Ingredient("HIGH", "High", "high", "OTHER", "g", List.of("g"), null, null, true);
        ReflectionTestUtils.setField(low, "id", uuidLow);
        ReflectionTestUtils.setField(high, "id", uuidHigh);

        when(ingredientRepository.findAllActiveByIdsForShare(any())).thenReturn(List.of(low, high));

        Map<UUID, Ingredient> result = ingredientService.findUsableByIdsForReference(
                Arrays.asList(uuidHigh, null, uuidLow, uuidMid, uuidLow)
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<UUID>> captor = ArgumentCaptor.forClass(List.class);
        verify(ingredientRepository).findAllActiveByIdsForShare(captor.capture());
        assertThat(captor.getValue()).containsExactly(uuidLow, uuidMid, uuidHigh);
        assertThat(result).containsOnlyKeys(uuidLow, uuidHigh);
        assertThat(ingredientService.findUsableByIdsForReference(Arrays.asList((UUID) null))).isEmpty();
    }

    @Test
    void shouldRejectXssInAliasesAndCrossIngredientAliasConflictsAndReleaseOnSoftDelete() {
        var termRepo = mock(com.cookly.ingredient.repository.IngredientTermRepository.class);
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        IngredientServiceImpl serviceWithTerms = new IngredientServiceImpl(
                ingredientRepository, termRepo, new IngredientMapper(), clock, List.of(), null
        );

        assertThatThrownBy(() -> serviceWithTerms.create(new CreateIngredientRequest(
                "DUA_VN", "Dứa", "FRUIT", "quả", List.of("quả"), null, null, true,
                List.of("<script>alert(1)</script>")
        ))).isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INVALID_TEXT_INPUT");

        when(ingredientRepository.existsByCodeIgnoreCaseAndDeletedAtIsNull("DUA_VN")).thenReturn(false);
        when(ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNull("dua")).thenReturn(false);
        when(termRepo.existsActiveByNormalizedTerm("dua")).thenReturn(false);
        when(termRepo.existsActiveByLowerNormalizedTermIn(Set.of("thom"))).thenReturn(true);

        assertThatThrownBy(() -> serviceWithTerms.create(new CreateIngredientRequest(
                "DUA_VN", "Dứa", "FRUIT", "quả", List.of("quả"), null, null, true,
                List.of("Thơm", "thơm", "Dứa")
        ))).isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_ALIAS_CONFLICT");

        UUID id = UUID.randomUUID();
        Ingredient existing = new Ingredient(
                "DUA_VN", "Dứa", "dua", "FRUIT", "quả", List.of("quả"), null, null, true);
        ReflectionTestUtils.setField(existing, "id", id);
        when(ingredientRepository.findByIdAndDeletedAtIsNullForUpdate(id)).thenReturn(Optional.of(existing));

        serviceWithTerms.softDelete(id);
        verify(termRepo).softDeleteAllActiveByIngredientId(id, FIXED_NOW);
    }
}
