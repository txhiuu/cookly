package com.cookly.recipe.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.recipe.entity.Tag;
import com.cookly.recipe.repository.RecipeIngredientRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.repository.TagRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TagServiceUnitTest {

    @Mock
    private TagRepository tagRepository;

    @Mock
    private TagCreationService tagCreationService;

    @Mock
    private RecipeRepository recipeRepository;

    @Mock
    private RecipeIngredientRepository recipeIngredientRepository;

    private TagServiceImpl tagService;
    private RecipeCategoryDeletionGuard categoryDeletionGuard;
    private RecipeIngredientDeletionGuard ingredientDeletionGuard;

    @BeforeEach
    void setUp() {
        tagService = new TagServiceImpl(tagRepository, tagCreationService);
        categoryDeletionGuard = new RecipeCategoryDeletionGuard(recipeRepository);
        ingredientDeletionGuard = new RecipeIngredientDeletionGuard(recipeIngredientRepository);
    }

    @Test
    void shouldRejectNullBlankOversizedHtmlAndInvalidSlugInputs() {
        assertThatThrownBy(() -> tagService.resolveOrCreate(null))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("TAG_NAME_BLANK");
        assertThatThrownBy(() -> tagService.resolveOrCreate("   \t  "))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("TAG_NAME_BLANK");
        assertThatThrownBy(() -> tagService.resolveOrCreate("<b>Món ngon</b>"))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("INVALID_TEXT_INPUT");
        assertThatThrownBy(() -> tagService.resolveOrCreate("x".repeat(61)))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("TAG_NAME_TOO_LONG");
        assertThatThrownBy(() -> tagService.resolveOrCreate("!!!"))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo("TAG_SLUG_INVALID");

        assertThat(tagService.resolveTags(null)).isEmpty();
        assertThat(tagService.resolveTags(List.of())).isEmpty();
        assertThatThrownBy(() -> tagService.resolveTags(Arrays.asList("Món Việt", "   ")))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(tagRepository, tagCreationService);
    }

    @Test
    void shouldNormalizeWhitespaceGenerateVietnameseSlugAndCreateTag() {
        Tag created = new Tag("Đồ Ăn Sáng", "do-an-sang");
        ReflectionTestUtils.setField(created, "id", UUID.randomUUID());

        when(tagRepository.findByNameIgnoreCase("Đồ Ăn Sáng")).thenReturn(Optional.empty());
        when(tagRepository.findBySlugIgnoreCase("do-an-sang")).thenReturn(Optional.empty());
        when(tagCreationService.createTag("Đồ Ăn Sáng", "do-an-sang")).thenReturn(created);

        Tag result = tagService.resolveOrCreate("   Đồ   Ăn   Sáng  ");
        assertThat(result).isSameAs(created);
        verify(tagCreationService).createTag("Đồ Ăn Sáng", "do-an-sang");
    }

    @Test
    void shouldReuseExistingTagCaseInsensitivelyAndRejectSlugCollisionWithDifferentName() {
        Tag existing = new Tag("Món Việt", "mon-viet");
        ReflectionTestUtils.setField(existing, "id", UUID.randomUUID());

        when(tagRepository.findByNameIgnoreCase("món việt")).thenReturn(Optional.of(existing));
        assertThat(tagService.resolveOrCreate("món việt")).isSameAs(existing);
        verifyNoInteractions(tagCreationService);

        when(tagRepository.findByNameIgnoreCase("Mon Viet")).thenReturn(Optional.empty());
        when(tagRepository.findBySlugIgnoreCase("mon-viet")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> tagService.resolveOrCreate("Mon Viet"))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("TAG_SLUG_CONFLICT");
        verifyNoInteractions(tagCreationService);
    }

    @Test
    void shouldDeduplicateSameRequestNamesAndRejectSameRequestSlugCollisions() {
        Tag monChay = new Tag("Món Chay", "mon-chay");
        Tag itBeo = new Tag("Ít Béo", "it-beo");
        ReflectionTestUtils.setField(monChay, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(itBeo, "id", UUID.randomUUID());

        when(tagRepository.findAllByLowerNameIn(any())).thenReturn(List.of(monChay));
        when(tagRepository.findAllByLowerSlugIn(any())).thenReturn(List.of(monChay));
        when(tagCreationService.createTag("Ít Béo", "it-beo")).thenReturn(itBeo);

        List<Tag> resolved = tagService.resolveTags(List.of("Món Chay", "  món   chay ", "Ít  Béo"));
        assertThat(resolved).containsExactly(monChay, itBeo);

        assertThatThrownBy(() -> tagService.resolveTags(List.of("Món Việt", "Mon Viet")))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("TAG_SLUG_CONFLICT");
    }

    @Test
    void shouldRecoverFromConcurrent23505ViaRequiresNewBoundaryAndStopAfterBoundedRetries() {
        Tag winner = new Tag("Cơm Nhà", "com-nha");
        ReflectionTestUtils.setField(winner, "id", UUID.randomUUID());

        when(tagRepository.findByNameIgnoreCase("Cơm Nhà"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(tagRepository.findBySlugIgnoreCase("com-nha")).thenReturn(Optional.empty());
        when(tagCreationService.createTag("Cơm Nhà", "com-nha"))
                .thenThrow(new DataIntegrityViolationException("23505 uq_tags_name_lower"));

        assertThat(tagService.resolveOrCreate("Cơm Nhà")).isSameAs(winner);

        Tag otherWinner = new Tag("Món Mới", "mon-moi");
        when(tagRepository.findByNameIgnoreCase("Mon Moi"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.empty());
        when(tagRepository.findBySlugIgnoreCase("mon-moi"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(otherWinner));
        when(tagCreationService.createTag("Mon Moi", "mon-moi"))
                .thenThrow(new DataIntegrityViolationException("23505 uq_tags_slug_lower"));

        assertThatThrownBy(() -> tagService.resolveOrCreate("Mon Moi"))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("TAG_SLUG_CONFLICT");

        when(tagRepository.findByNameIgnoreCase("Lẩu Nấm")).thenReturn(Optional.empty());
        when(tagRepository.findBySlugIgnoreCase("lau-nam")).thenReturn(Optional.empty());
        when(tagCreationService.createTag("Lẩu Nấm", "lau-nam"))
                .thenThrow(new DataIntegrityViolationException("persistent failure"));

        assertThatThrownBy(() -> tagService.resolveOrCreate("Lẩu Nấm"))
                .isInstanceOf(DataIntegrityViolationException.class);
        verify(tagCreationService, times(2)).createTag("Lẩu Nấm", "lau-nam");
    }

    @Test
    void shouldEnforceRecipeCategoryAndIngredientDeletionGuards() {
        UUID categoryId = UUID.randomUUID();
        UUID ingredientId = UUID.randomUUID();

        when(recipeRepository.existsByCategoryIdAndDeletedAtIsNull(categoryId)).thenReturn(true);
        assertThatThrownBy(() -> categoryDeletionGuard.assertCanSoftDelete(categoryId))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("CATEGORY_IN_USE");

        when(recipeRepository.existsByCategoryIdAndDeletedAtIsNull(categoryId)).thenReturn(false);
        assertThatCode(() -> categoryDeletionGuard.assertCanSoftDelete(categoryId)).doesNotThrowAnyException();

        when(recipeIngredientRepository.existsByIngredientIdAndRecipeDeletedAtIsNull(ingredientId)).thenReturn(true);
        assertThatThrownBy(() -> ingredientDeletionGuard.assertCanSoftDelete(ingredientId))
                .isInstanceOf(ConflictException.class)
                .extracting(ex -> ((ConflictException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_IN_USE");

        when(recipeIngredientRepository.existsByIngredientIdAndRecipeDeletedAtIsNull(ingredientId)).thenReturn(false);
        assertThatCode(() -> ingredientDeletionGuard.assertCanSoftDelete(ingredientId)).doesNotThrowAnyException();
    }
}
