package com.cookly.category.service;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CategorySummaryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.entity.Category;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.IngredientSummaryResponse;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.service.IngredientService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CategoryAndIngredientServiceIntegrationTest {

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private IngredientService ingredientService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldManageCategoryLifecycleInPostgres_enforcingDuplicatesSoftDeleteAndCleanJson() {
        CategoryResponse created = categoryService.create(new CreateCategoryRequest(
                "  mon_nuoc ",
                "  Món   Nước ",
                null,
                "Phở, bún và mì nước",
                "https://res.cloudinary.com/demo/mon-nuoc.jpg",
                "categories/mon-nuoc",
                1,
                true
        ));

        assertThat(created.code()).isEqualTo("MON_NUOC");
        assertThat(created.slug()).isEqualTo("mon-nuoc");
        assertThat(created.active()).isTrue();

        assertThatThrownBy(() -> categoryService.create(new CreateCategoryRequest(
                "OTHER_CODE", "Món Nước", "other-slug", null, null, null, 2, true
        ))).isInstanceOf(DuplicateResourceException.class);

        CategorySummaryResponse publicBySlug = categoryService.getActiveBySlug("MON-NUOC");
        assertThat(publicBySlug.id()).isEqualTo(created.id());

        Category usable = categoryService.requireUsableCategoryByCode("mon_nuoc");
        assertThat(usable.getId()).isEqualTo(created.id());

        categoryService.updateStatus(created.id(), false);
        assertThatThrownBy(() -> categoryService.requireUsableCategory(created.id()))
                .isInstanceOf(BadRequestException.class);

        categoryService.softDelete(created.id());

        CategoryResponse recreated = categoryService.create(new CreateCategoryRequest(
                "MON_NUOC", "Món Nước", null, "Khôi phục", null, null, 1, true
        ));
        assertThat(recreated.id()).isNotEqualTo(created.id());

        String json = objectMapper.writeValueAsString(recreated);
        assertThat(json).contains("\"slug\":\"mon-nuoc\"").doesNotContain("deletedAt");
    }

    @Test
    void shouldManageIngredientLifecycleInPostgres_blockingAccentFoldedDuplicatesAndSupportingAutocomplete() {
        IngredientResponse beef = ingredientService.create(new CreateIngredientRequest(
                "ing_thit_bo",
                "Thịt Bò Thăn",
                "meat-seafood",
                "g",
                List.of("kg", "G", "lạng"),
                "https://res.cloudinary.com/demo/beef.jpg",
                "ingredients/beef",
                true
        ));

        assertThat(beef.code()).isEqualTo("ING_THIT_BO");
        assertThat(beef.normalizedName()).isEqualTo("thit bo than");
        assertThat(beef.ingredientGroup()).isEqualTo("MEAT_SEAFOOD");
        assertThat(beef.allowedUnits()).containsExactly("g", "kg", "lạng");

        // Accent-folded duplicate ("thit bo than") must be blocked cleanly
        assertThatThrownBy(() -> ingredientService.create(new CreateIngredientRequest(
                "ING_THIT_BO_ALT",
                "thit bo (than)",
                "MEAT_SEAFOOD",
                "g",
                null,
                null,
                null,
                true
        ))).isInstanceOf(DuplicateResourceException.class)
                .extracting(ex -> ((DuplicateResourceException) ex).getErrorCode())
                .isEqualTo("INGREDIENT_NAME_ALREADY_EXISTS");

        Page<IngredientSummaryResponse> searchResult = ingredientService.searchActiveIngredients(
                "Thịt bò", "MEAT_SEAFOOD", PageRequest.of(0, 10)
        );
        assertThat(searchResult.getContent()).extracting(IngredientSummaryResponse::code)
                .containsExactly("ING_THIT_BO");

        Map<String, Ingredient> batchByCode = ingredientService.findUsableByCodes(List.of("ing_thit_bo", "UNKNOWN"));
        assertThat(batchByCode).containsOnlyKeys("ING_THIT_BO");

        Map<UUID, Ingredient> batchById = ingredientService.findUsableByIds(List.of(beef.id(), UUID.randomUUID()));
        assertThat(batchById).containsOnlyKeys(beef.id());

        String json = objectMapper.writeValueAsString(beef);
        assertThat(json).contains("\"allowedUnits\":[\"g\",\"kg\",\"lạng\"]").doesNotContain("deletedAt");
    }
}
