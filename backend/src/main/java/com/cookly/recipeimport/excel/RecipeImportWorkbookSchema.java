package com.cookly.recipeimport.excel;

import java.util.List;

/**
 * Canonical 4-sheet workbook structure matching {@code docs/IMPORT_TEMPLATE_GUIDE.md}.
 * Shared by template generation and strict preview/validation parsing to prevent drift.
 */
public final class RecipeImportWorkbookSchema {

    public static final String SHEET_RECIPES = "Recipes";
    public static final String SHEET_INGREDIENTS = "Ingredients";
    public static final String SHEET_COOKING_STEPS = "CookingSteps";
    public static final String SHEET_RECIPE_IMAGES = "RecipeImages";

    public static final List<String> REQUIRED_SHEETS = List.of(
            SHEET_RECIPES,
            SHEET_INGREDIENTS,
            SHEET_COOKING_STEPS,
            SHEET_RECIPE_IMAGES
    );

    public static final List<String> RECIPES_HEADERS = List.of(
            "recipe_code",
            "title",
            "slug",
            "summary",
            "description",
            "category_code",
            "difficulty",
            "prep_time_minutes",
            "cook_time_minutes",
            "servings",
            "tags",
            "calories",
            "protein_g",
            "carbs_g",
            "fat_g",
            "fiber_g",
            "import_status"
    );

    public static final List<String> INGREDIENTS_HEADERS = List.of(
            "recipe_code",
            "sort_order",
            "group_name",
            "ingredient_code",
            "ingredient_name",
            "quantity",
            "unit",
            "preparation_note",
            "is_optional"
    );

    public static final List<String> COOKING_STEPS_HEADERS = List.of(
            "recipe_code",
            "step_number",
            "title",
            "instruction",
            "duration_seconds",
            "tip"
    );

    public static final List<String> RECIPE_IMAGES_HEADERS = List.of(
            "recipe_code",
            "image_file_name",
            "image_type",
            "step_number",
            "is_primary",
            "alt_text",
            "sort_order"
    );

    public static final String EXPECTED_WORKBOOK_FILENAME = "cookly_recipes.xlsx";
    public static final String TEMPLATE_DOWNLOAD_FILENAME = "cookly_recipes_template.xlsx";

    private RecipeImportWorkbookSchema() {
    }
}
