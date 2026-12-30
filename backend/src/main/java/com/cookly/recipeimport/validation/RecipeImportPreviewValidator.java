package com.cookly.recipeimport.validation;

import com.cookly.category.entity.Category;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.media.validation.ImageValidationException;
import com.cookly.media.validation.ImageValidationService;
import com.cookly.media.validation.ValidatedImage;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.repository.RecipeIngredientRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipeimport.config.RecipeImportProperties;
import com.cookly.recipeimport.dto.ImportIssue;
import com.cookly.recipeimport.entity.ImportBatchAction;
import com.cookly.recipeimport.entity.ImportBatchItemStatus;
import com.cookly.recipeimport.excel.ParsedImportWorkbook;
import com.cookly.recipeimport.excel.ParsedImportWorkbook.ParsedWorksheetRow;
import com.cookly.recipeimport.excel.RecipeImportWorkbookSchema;
import com.cookly.recipeimport.model.NormalizedImportPayload;
import com.cookly.recipeimport.model.NormalizedImportPayload.NormalizedImage;
import com.cookly.recipeimport.model.NormalizedImportPayload.NormalizedIngredient;
import com.cookly.recipeimport.model.NormalizedImportPayload.NormalizedNutrition;
import com.cookly.recipeimport.model.NormalizedImportPayload.NormalizedStep;
import com.cookly.recipeimport.validation.RecipeImportValidationOutcome.ValidatedRecipeItem;
import com.cookly.recipeimport.zip.ExtractedImportArchive;
import com.cookly.recipeimport.zip.ExtractedImportArchive.ExtractedZipImage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Performs comprehensive single-pass batch validation and conflict resolution across all 4 worksheets,
 * ZIP image bytes, and live PostgreSQL catalog/recipe records without mutating recipes or uploading to Cloudinary.
 */
@Component
public class RecipeImportPreviewValidator {

    private static final int MAX_RECIPE_CODE_LENGTH = 64;
    private static final int MAX_TITLE_LENGTH = 200;
    private static final int MAX_SLUG_LENGTH = 220;
    private static final int MAX_SUMMARY_LENGTH = 500;
    private static final int MAX_DESCRIPTION_LENGTH = 20_000;
    private static final int MAX_INGREDIENT_NAME_LENGTH = 150;
    private static final int MAX_GROUP_NAME_LENGTH = 100;
    private static final int MAX_UNIT_LENGTH = 40;
    private static final int MAX_PREP_NOTE_LENGTH = 200;
    private static final int MAX_STEP_TITLE_LENGTH = 150;
    private static final int MAX_STEP_INSTRUCTION_LENGTH = 10_000;
    private static final int MAX_STEP_TIP_LENGTH = 2000;
    private static final int MAX_ALT_TEXT_LENGTH = 255;
    private static final int MAX_TAGS_PER_RECIPE = 20;
    private static final int MAX_TAG_LENGTH = 60;
    private static final int MAX_INGREDIENTS_PER_RECIPE = 100;
    private static final int MAX_STEPS_PER_RECIPE = 100;
    private static final int MAX_IMAGES_PER_RECIPE = 50;

    private static final BigDecimal MAX_INGREDIENT_QUANTITY = new BigDecimal("9999999.999");
    private static final BigDecimal MAX_NUTRITION_DECIMAL = new BigDecimal("999999.99");

    private static final Pattern RECIPE_CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_-]*$");
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    private final CategoryService categoryService;
    private final IngredientService ingredientService;
    private final RecipeRepository recipeRepository;
    private final RecipeIngredientRepository recipeIngredientRepository;
    private final ImageValidationService imageValidationService;
    private final RecipeImportProperties properties;

    public RecipeImportPreviewValidator(
            CategoryService categoryService,
            IngredientService ingredientService,
            RecipeRepository recipeRepository,
            RecipeIngredientRepository recipeIngredientRepository,
            ImageValidationService imageValidationService,
            RecipeImportProperties properties
    ) {
        this.categoryService = categoryService;
        this.ingredientService = ingredientService;
        this.recipeRepository = recipeRepository;
        this.recipeIngredientRepository = recipeIngredientRepository;
        this.imageValidationService = imageValidationService;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public RecipeImportValidationOutcome validate(ParsedImportWorkbook workbook, ExtractedImportArchive archive) {
        List<ImportIssue> globalErrors = new ArrayList<>();

        Map<String, List<Integer>> recipeRowsByUpperCode = new LinkedHashMap<>();
        Set<String> validUpperCodes = new LinkedHashSet<>();
        Set<String> allCategoryCodes = new LinkedHashSet<>();
        Set<String> allSlugCandidates = new LinkedHashSet<>();

        for (ParsedWorksheetRow row : workbook.recipes()) {
            String rawCode = row.get("recipe_code");
            String normalizedCode = NormalizationUtils.normalizeCode(rawCode);
            if (normalizedCode != null && normalizedCode.length() <= MAX_RECIPE_CODE_LENGTH
                    && RECIPE_CODE_PATTERN.matcher(normalizedCode).matches()) {
                validUpperCodes.add(normalizedCode);
                recipeRowsByUpperCode.computeIfAbsent(normalizedCode, ignored -> new ArrayList<>()).add(row.rowNumber());
            }
            String categoryCode = NormalizationUtils.normalizeCode(row.get("category_code"));
            if (categoryCode != null) {
                allCategoryCodes.add(categoryCode);
            }
            String slug = NormalizationUtils.trimToNull(row.get("slug"));
            if (slug != null && slug.length() <= MAX_SLUG_LENGTH) {
                allSlugCandidates.add(slug.toLowerCase(Locale.ROOT));
            }
        }

        Map<String, List<ParsedWorksheetRow>> ingredientsByCode = groupChildRows(
                workbook.ingredients(),
                RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                validUpperCodes,
                globalErrors
        );
        Map<String, List<ParsedWorksheetRow>> stepsByCode = groupChildRows(
                workbook.cookingSteps(),
                RecipeImportWorkbookSchema.SHEET_COOKING_STEPS,
                validUpperCodes,
                globalErrors
        );
        Map<String, List<ParsedWorksheetRow>> imagesByCode = groupChildRows(
                workbook.recipeImages(),
                RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                validUpperCodes,
                globalErrors
        );

        Set<String> allIngredientCodes = new LinkedHashSet<>();
        for (ParsedWorksheetRow row : workbook.ingredients()) {
            String code = NormalizationUtils.normalizeCode(row.get("ingredient_code"));
            if (code != null) {
                allIngredientCodes.add(code);
            }
        }

        Map<String, Recipe> existingRecipesByCode = prefetchRecipes(validUpperCodes);
        Map<UUID, Set<UUID>> existingIngredientIdsByRecipeId = prefetchExistingRecipeIngredients(existingRecipesByCode);
        Map<String, Category> categoriesByCode = categoryService.findNonDeletedByCodes(allCategoryCodes);
        Map<String, Ingredient> ingredientsByCodeMap = ingredientService.findNonDeletedByCodes(allIngredientCodes);
        Map<String, Recipe> existingSlugOwners = prefetchSlugOwners(allSlugCandidates);
        Map<String, CachedImageValidation> imageValidationCache = new HashMap<>();

        Map<String, List<Integer>> slugRowOccurrences = collectWorkbookSlugOccurrences(workbook.recipes());

        List<ValidatedRecipeItem> validatedItems = new ArrayList<>(workbook.recipes().size());
        int validCount = 0;
        int warningCount = 0;
        int errorCount = 0;

        for (ParsedWorksheetRow recipeRow : workbook.recipes()) {
            ValidatedRecipeItem item = validateSingleRecipe(
                    recipeRow,
                    recipeRowsByUpperCode,
                    slugRowOccurrences,
                    ingredientsByCode,
                    stepsByCode,
                    imagesByCode,
                    existingRecipesByCode,
                    existingIngredientIdsByRecipeId,
                    categoriesByCode,
                    ingredientsByCodeMap,
                    existingSlugOwners,
                    archive,
                    imageValidationCache
            );
            validatedItems.add(item);
            if (item.status() == ImportBatchItemStatus.INVALID) {
                errorCount++;
            } else {
                validCount++;
            }
            if (!item.warnings().isEmpty()) {
                warningCount++;
            }
        }

        int maxStoredIssues = properties.getMaxErrorRowsStored();
        List<ImportIssue> boundedGlobalErrors = globalErrors.size() > maxStoredIssues
                ? List.copyOf(globalErrors.subList(0, maxStoredIssues))
                : List.copyOf(globalErrors);

        int totalRecipes = validatedItems.size();
        boolean canConfirm = totalRecipes > 0 && errorCount == 0 && globalErrors.isEmpty();

        return new RecipeImportValidationOutcome(
                totalRecipes,
                validCount,
                warningCount,
                errorCount,
                canConfirm,
                boundedGlobalErrors,
                List.copyOf(validatedItems)
        );
    }

    private ValidatedRecipeItem validateSingleRecipe(
            ParsedWorksheetRow recipeRow,
            Map<String, List<Integer>> recipeRowsByUpperCode,
            Map<String, List<Integer>> slugRowOccurrences,
            Map<String, List<ParsedWorksheetRow>> ingredientsByCode,
            Map<String, List<ParsedWorksheetRow>> stepsByCode,
            Map<String, List<ParsedWorksheetRow>> imagesByCode,
            Map<String, Recipe> existingRecipesByCode,
            Map<UUID, Set<UUID>> existingIngredientIdsByRecipeId,
            Map<String, Category> categoriesByCode,
            Map<String, Ingredient> ingredientsByCodeMap,
            Map<String, Recipe> existingSlugOwners,
            ExtractedImportArchive archive,
            Map<String, CachedImageValidation> imageValidationCache
    ) {
        int rowNum = recipeRow.rowNumber();
        List<ImportIssue> errors = new ArrayList<>();
        List<ImportIssue> warnings = new ArrayList<>();

        String rawCode = recipeRow.get("recipe_code");
        String recipeCode = parseRecipeCode(rawCode, rowNum, errors);
        boolean duplicateCodeInWorkbook = false;
        if (recipeCode != null) {
            List<Integer> duplicateRows = recipeRowsByUpperCode.getOrDefault(recipeCode, List.of());
            if (duplicateRows.size() > 1) {
                duplicateCodeInWorkbook = true;
                errors.add(ImportIssue.of(
                        RecipeImportWorkbookSchema.SHEET_RECIPES,
                        rowNum,
                        "recipe_code",
                        "DUPLICATE_RECIPE_CODE_IN_WORKBOOK",
                        "Duplicate recipe_code '" + recipeCode + "' appears multiple times in Recipes sheet (rows " + duplicateRows + ")"
                ));
            }
        }

        String title = parseTextField(recipeRow.get("title"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "title", MAX_TITLE_LENGTH, true, errors);
        String summary = parseTextField(recipeRow.get("summary"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "summary", MAX_SUMMARY_LENGTH, true, errors);
        String description = parseTextField(recipeRow.get("description"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "description", MAX_DESCRIPTION_LENGTH, false, errors);

        Recipe existingRecipe = (recipeCode != null && !duplicateCodeInWorkbook) ? existingRecipesByCode.get(recipeCode) : null;
        ParsedImportStatus parsedStatus = parseImportStatus(recipeRow.get("import_status"), rowNum, errors);

        ResolutionResult resolution = resolveRecipeAction(recipeCode, existingRecipe, parsedStatus, rowNum, errors, warnings);
        RecipeStatus targetStatus = resolveEffectiveTargetStatus(existingRecipe, parsedStatus);
        UUID targetRecipeId = resolution.targetRecipeId();
        Long targetRecipeVersion = resolution.targetRecipeVersion();

        String explicitSlug = validateExplicitSlug(
                recipeRow.get("slug"),
                rowNum,
                targetRecipeId,
                slugRowOccurrences,
                existingSlugOwners,
                errors
        );

        Category resolvedCategory = resolveCategory(
                recipeRow.get("category_code"),
                rowNum,
                resolution.action(),
                existingRecipe,
                categoriesByCode,
                errors
        );

        RecipeDifficulty difficulty = parseDifficulty(recipeRow.get("difficulty"), rowNum, errors);
        Integer prepTimeMinutes = parseInteger(recipeRow.get("prep_time_minutes"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "prep_time_minutes", 0, true, errors);
        Integer cookTimeMinutes = parseInteger(recipeRow.get("cook_time_minutes"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "cook_time_minutes", 0, true, errors);
        Integer servings = parseInteger(recipeRow.get("servings"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "servings", 1, true, errors);
        List<String> tags = parseTags(recipeRow.get("tags"), rowNum, errors);
        NormalizedNutrition nutrition = parseNutrition(recipeRow, rowNum, errors);

        List<ParsedWorksheetRow> rawIngredientRows = recipeCode == null ? List.of() : ingredientsByCode.getOrDefault(recipeCode, List.of());
        Set<UUID> unchangedRecipeIngredientIds = targetRecipeId == null
                ? Set.of()
                : existingIngredientIdsByRecipeId.getOrDefault(targetRecipeId, Set.of());
        List<NormalizedIngredient> ingredients = validateIngredients(
                rawIngredientRows,
                recipeCode,
                rowNum,
                unchangedRecipeIngredientIds,
                ingredientsByCodeMap,
                errors
        );

        List<ParsedWorksheetRow> rawStepRows = recipeCode == null ? List.of() : stepsByCode.getOrDefault(recipeCode, List.of());
        List<NormalizedStep> steps = validateCookingSteps(rawStepRows, recipeCode, rowNum, errors);

        Set<Integer> validStepNumbers = new HashSet<>();
        for (NormalizedStep step : steps) {
            validStepNumbers.add(step.stepNumber());
        }
        List<ParsedWorksheetRow> rawImageRows = recipeCode == null ? List.of() : imagesByCode.getOrDefault(recipeCode, List.of());
        List<NormalizedImage> images = validateImages(
                rawImageRows,
                validStepNumbers,
                archive,
                imageValidationCache,
                errors,
                warnings
        );

        ImportBatchItemStatus itemStatus;
        ImportBatchAction finalAction;
        NormalizedImportPayload payload = null;

        if (!errors.isEmpty()) {
            itemStatus = ImportBatchItemStatus.INVALID;
            finalAction = ImportBatchAction.ERROR;
        } else {
            itemStatus = ImportBatchItemStatus.VALID;
            finalAction = resolution.action();
            payload = new NormalizedImportPayload(
                    recipeCode,
                    title,
                    explicitSlug,
                    summary,
                    description,
                    resolvedCategory.getId(),
                    resolvedCategory.getCode(),
                    difficulty,
                    prepTimeMinutes,
                    cookTimeMinutes,
                    servings,
                    tags,
                    targetStatus,
                    ingredients,
                    steps,
                    images,
                    nutrition
            );
        }

        return new ValidatedRecipeItem(
                rowNum,
                safeDbRecipeCode(recipeCode, rawCode),
                safeDbTitle(title, recipeRow.get("title")),
                finalAction,
                itemStatus,
                targetRecipeId,
                targetRecipeVersion,
                targetStatus,
                payload,
                boundIssues(errors),
                boundIssues(warnings)
        );
    }

    private Map<String, List<ParsedWorksheetRow>> groupChildRows(
            List<ParsedWorksheetRow> rows,
            String sheetName,
            Set<String> validUpperCodes,
            List<ImportIssue> globalErrors
    ) {
        Map<String, List<ParsedWorksheetRow>> grouped = new LinkedHashMap<>();
        for (ParsedWorksheetRow row : rows) {
            String code = NormalizationUtils.normalizeCode(row.get("recipe_code"));
            if (code == null) {
                globalErrors.add(ImportIssue.of(
                        sheetName,
                        row.rowNumber(),
                        "recipe_code",
                        "CHILD_RECIPE_CODE_REQUIRED",
                        "Worksheet '" + sheetName + "' row " + row.rowNumber() + " must declare recipe_code"
                ));
                continue;
            }
            if (!validUpperCodes.contains(code)) {
                globalErrors.add(ImportIssue.of(
                        sheetName,
                        row.rowNumber(),
                        "recipe_code",
                        "ORPHAN_RECIPE_CODE",
                        "Worksheet '" + sheetName + "' row " + row.rowNumber() + " references unknown recipe_code '" + code + "'"
                ));
                continue;
            }
            grouped.computeIfAbsent(code, ignored -> new ArrayList<>()).add(row);
        }
        return grouped;
    }

    private Map<String, Recipe> prefetchRecipes(Set<String> upperCodes) {
        if (upperCodes.isEmpty()) {
            return Map.of();
        }
        Map<String, Recipe> map = new HashMap<>();
        for (Recipe r : recipeRepository.findAllByUpperRecipeCodesWithCategory(upperCodes)) {
            map.putIfAbsent(r.getRecipeCode().toUpperCase(Locale.ROOT), r);
        }
        return map;
    }

    private Map<UUID, Set<UUID>> prefetchExistingRecipeIngredients(Map<String, Recipe> existingRecipesByCode) {
        List<UUID> nonDeletedIds = existingRecipesByCode.values().stream()
                .filter(r -> r.getDeletedAt() == null)
                .map(Recipe::getId)
                .toList();
        if (nonDeletedIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Set<UUID>> result = new HashMap<>();
        for (RecipeIngredient ri : recipeIngredientRepository.findAllWithIngredientByRecipeIdIn(nonDeletedIds)) {
            if (ri.getIngredient() != null) {
                result.computeIfAbsent(ri.getRecipe().getId(), ignored -> new HashSet<>()).add(ri.getIngredient().getId());
            }
        }
        return result;
    }

    private Map<String, Recipe> prefetchSlugOwners(Set<String> lowerSlugs) {
        if (lowerSlugs.isEmpty()) {
            return Map.of();
        }
        Map<String, Recipe> map = new HashMap<>();
        for (Recipe r : recipeRepository.findAllActiveByLowerSlugs(lowerSlugs)) {
            map.putIfAbsent(r.getSlug().toLowerCase(Locale.ROOT), r);
        }
        return map;
    }

    private static Map<String, List<Integer>> collectWorkbookSlugOccurrences(List<ParsedWorksheetRow> recipes) {
        Map<String, List<Integer>> occurrences = new HashMap<>();
        for (ParsedWorksheetRow row : recipes) {
            String slug = NormalizationUtils.trimToNull(row.get("slug"));
            if (slug != null) {
                occurrences.computeIfAbsent(slug.toLowerCase(Locale.ROOT), ignored -> new ArrayList<>()).add(row.rowNumber());
            }
        }
        return occurrences;
    }

    private static String parseRecipeCode(String rawCode, int rowNum, List<ImportIssue> errors) {
        String trimmed = NormalizationUtils.trimToNull(rawCode);
        if (trimmed == null) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    rowNum,
                    "recipe_code",
                    "RECIPE_CODE_REQUIRED",
                    "recipe_code is required"
            ));
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (upper.length() > MAX_RECIPE_CODE_LENGTH) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    rowNum,
                    "recipe_code",
                    "RECIPE_CODE_TOO_LONG",
                    "recipe_code must not exceed " + MAX_RECIPE_CODE_LENGTH + " characters"
            ));
            return null;
        }
        if (!RECIPE_CODE_PATTERN.matcher(upper).matches()) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    rowNum,
                    "recipe_code",
                    "INVALID_RECIPE_CODE",
                    "recipe_code may only start with A-Z/0-9 and contain A-Z, 0-9, '_' or '-'"
            ));
            return null;
        }
        return upper;
    }

    private static String parseTextField(
            String raw,
            String sheet,
            int rowNum,
            String column,
            int maxLength,
            boolean required,
            List<ImportIssue> errors
    ) {
        String trimmed = NormalizationUtils.trimToNull(raw);
        if (trimmed == null) {
            if (required) {
                errors.add(ImportIssue.of(sheet, rowNum, column, "REQUIRED_FIELD_MISSING", column + " is required"));
            }
            return null;
        }
        if (trimmed.length() > maxLength) {
            errors.add(ImportIssue.of(sheet, rowNum, column, "FIELD_TOO_LONG", column + " must not exceed " + maxLength + " characters"));
            return null;
        }
        try {
            NormalizationUtils.rejectHtmlMarkup(trimmed, column);
        } catch (BadRequestException ex) {
            errors.add(ImportIssue.of(sheet, rowNum, column, "HTML_MARKUP_NOT_ALLOWED", ex.getMessage()));
            return null;
        }
        return trimmed;
    }

    private static ParsedImportStatus parseImportStatus(String rawStatus, int rowNum, List<ImportIssue> errors) {
        String trimmed = NormalizationUtils.trimToNull(rawStatus);
        if (trimmed == null) {
            return new ParsedImportStatus(null, false, true);
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if ("DRAFT".equals(upper)) {
            return new ParsedImportStatus(RecipeStatus.DRAFT, true, true);
        }
        if ("PENDING_REVIEW".equals(upper)) {
            return new ParsedImportStatus(RecipeStatus.PENDING_REVIEW, true, true);
        }
        errors.add(ImportIssue.of(
                RecipeImportWorkbookSchema.SHEET_RECIPES,
                rowNum,
                "import_status",
                "IMPORT_STATUS_FORBIDDEN",
                "import_status only permits DRAFT or PENDING_REVIEW (rejected value: '" + trimmed + "')"
        ));
        return new ParsedImportStatus(null, false, false);
    }

    private static RecipeStatus resolveEffectiveTargetStatus(Recipe existing, ParsedImportStatus parsedStatus) {
        if (!parsedStatus.valid()) {
            return null;
        }
        if (parsedStatus.explicit()) {
            return parsedStatus.status();
        }
        if (existing != null && existing.getDeletedAt() == null && existing.getStatus() == RecipeStatus.PUBLISHED) {
            return null;
        }
        return RecipeStatus.PENDING_REVIEW;
    }

    private static ResolutionResult resolveRecipeAction(
            String recipeCode,
            Recipe existing,
            ParsedImportStatus parsedStatus,
            int rowNum,
            List<ImportIssue> errors,
            List<ImportIssue> warnings
    ) {
        if (recipeCode == null || existing == null) {
            return new ResolutionResult(ImportBatchAction.CREATE, null, null);
        }
        if (existing.getDeletedAt() != null) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    rowNum,
                    "recipe_code",
                    "RECIPE_SOFT_DELETED_CONFLICT",
                    "Recipe '" + recipeCode + "' is soft-deleted and cannot be overwritten by import; restore it first"
            ));
            return new ResolutionResult(ImportBatchAction.ERROR, existing.getId(), existing.getVersion());
        }
        if (existing.getStatus() == RecipeStatus.ARCHIVED) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    rowNum,
                    "recipe_code",
                    "RECIPE_ARCHIVED_BLOCKED",
                    "Recipe '" + recipeCode + "' is ARCHIVED and cannot be updated via import; unarchive it first"
            ));
            return new ResolutionResult(ImportBatchAction.ERROR, existing.getId(), existing.getVersion());
        }
        if (existing.getStatus() == RecipeStatus.PUBLISHED) {
            if (parsedStatus.explicit() && parsedStatus.status() != null) {
                warnings.add(ImportIssue.of(
                        RecipeImportWorkbookSchema.SHEET_RECIPES,
                        rowNum,
                        "recipe_code",
                        "UPDATING_PUBLISHED_RECIPE",
                        "Recipe '" + recipeCode + "' is currently PUBLISHED; confirming import will move it to "
                                + parsedStatus.status().name() + " for re-review"
                ));
            } else {
                warnings.add(ImportIssue.of(
                        RecipeImportWorkbookSchema.SHEET_RECIPES,
                        rowNum,
                        "recipe_code",
                        "UPDATING_PUBLISHED_RECIPE",
                        "Recipe '" + recipeCode + "' is currently PUBLISHED and requires explicit import_status (DRAFT or PENDING_REVIEW) for re-review"
                ));
                if (parsedStatus.valid()) {
                    errors.add(ImportIssue.of(
                            RecipeImportWorkbookSchema.SHEET_RECIPES,
                            rowNum,
                            "import_status",
                            "PUBLISHED_UPDATE_REQUIRES_EXPLICIT_IMPORT_STATUS",
                            "Recipe '" + recipeCode + "' is currently PUBLISHED; specify import_status explicitly as DRAFT or PENDING_REVIEW"
                    ));
                }
            }
        }
        return new ResolutionResult(ImportBatchAction.UPDATE, existing.getId(), existing.getVersion());
    }

    private static String validateExplicitSlug(
            String rawSlug,
            int rowNum,
            UUID targetRecipeId,
            Map<String, List<Integer>> workbookSlugOccurrences,
            Map<String, Recipe> existingSlugOwners,
            List<ImportIssue> errors
    ) {
        String trimmed = NormalizationUtils.trimToNull(rawSlug);
        if (trimmed == null) {
            return null;
        }
        try {
            NormalizationUtils.rejectHtmlMarkup(trimmed, "slug");
        } catch (BadRequestException ex) {
            errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "slug", "HTML_MARKUP_NOT_ALLOWED", ex.getMessage()));
            return null;
        }
        String normalized = trimmed.toLowerCase(Locale.ROOT);
        if (normalized.length() > MAX_SLUG_LENGTH || !SLUG_PATTERN.matcher(normalized).matches()) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    rowNum,
                    "slug",
                    "INVALID_SLUG",
                    "slug must be lowercase kebab-case alphanumeric (max " + MAX_SLUG_LENGTH + " chars)"
            ));
            return null;
        }
        List<Integer> sameWorkbookRows = workbookSlugOccurrences.getOrDefault(normalized, List.of());
        if (sameWorkbookRows.size() > 1) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    rowNum,
                    "slug",
                    "DUPLICATE_SLUG_IN_WORKBOOK",
                    "slug '" + normalized + "' is duplicated in Recipes sheet at rows " + sameWorkbookRows
            ));
            return null;
        }
        Recipe dbOwner = existingSlugOwners.get(normalized);
        if (dbOwner != null && !dbOwner.getId().equals(targetRecipeId)) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    rowNum,
                    "slug",
                    "RECIPE_SLUG_ALREADY_EXISTS",
                    "slug '" + normalized + "' is already used by another active recipe"
            ));
            return null;
        }
        return normalized;
    }

    private static Category resolveCategory(
            String rawCategoryCode,
            int rowNum,
            ImportBatchAction action,
            Recipe existingRecipe,
            Map<String, Category> categoriesByCode,
            List<ImportIssue> errors
    ) {
        String code = NormalizationUtils.normalizeCode(rawCategoryCode);
        if (code == null) {
            errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "category_code", "REQUIRED_FIELD_MISSING", "category_code is required"));
            return null;
        }
        Category category = categoriesByCode.get(code);
        if (category == null) {
            errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "category_code", "CATEGORY_NOT_FOUND", "Category not found for code: " + code));
            return null;
        }
        boolean unchangedExistingCategory = action == ImportBatchAction.UPDATE
                && existingRecipe != null
                && existingRecipe.getDeletedAt() == null
                && existingRecipe.getCategory() != null
                && Objects.equals(existingRecipe.getCategory().getId(), category.getId());
        if (!category.isActive() && !unchangedExistingCategory) {
            errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "category_code", "CATEGORY_INACTIVE", "Category '" + code + "' is currently inactive"));
            return null;
        }
        return category;
    }

    private static RecipeDifficulty parseDifficulty(String raw, int rowNum, List<ImportIssue> errors) {
        String trimmed = NormalizationUtils.trimToNull(raw);
        if (trimmed == null) {
            errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "difficulty", "REQUIRED_FIELD_MISSING", "difficulty is required (EASY, MEDIUM, HARD)"));
            return null;
        }
        try {
            return RecipeDifficulty.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "difficulty", "INVALID_DIFFICULTY", "difficulty must be EASY, MEDIUM, or HARD"));
            return null;
        }
    }

    private static Integer parseInteger(
            String raw,
            String sheet,
            int rowNum,
            String column,
            int minValue,
            boolean required,
            List<ImportIssue> errors
    ) {
        String trimmed = NormalizationUtils.trimToNull(raw);
        if (trimmed == null) {
            if (required) {
                errors.add(ImportIssue.of(sheet, rowNum, column, "REQUIRED_FIELD_MISSING", column + " is required"));
            }
            return null;
        }
        try {
            BigDecimal decimal = new BigDecimal(trimmed);
            if (decimal.stripTrailingZeros().scale() > 0) {
                errors.add(ImportIssue.of(sheet, rowNum, column, "INVALID_INTEGER", column + " must be a whole integer"));
                return null;
            }
            int parsed = decimal.intValueExact();
            if (parsed < minValue) {
                errors.add(ImportIssue.of(sheet, rowNum, column, "NUMBER_OUT_OF_RANGE", column + " must be at least " + minValue));
                return null;
            }
            return parsed;
        } catch (NumberFormatException | ArithmeticException ex) {
            errors.add(ImportIssue.of(sheet, rowNum, column, "INVALID_INTEGER", column + " must be a valid integer"));
            return null;
        }
    }

    private static List<String> parseTags(String rawTags, int rowNum, List<ImportIssue> errors) {
        String trimmed = NormalizationUtils.trimToNull(rawTags);
        if (trimmed == null) {
            return List.of();
        }
        String[] parts = trimmed.split(",", -1);
        List<String> tags = new ArrayList<>();
        Set<String> seenLower = new HashSet<>();
        for (String part : parts) {
            String collapsed = NormalizationUtils.collapseWhitespace(part);
            if (collapsed == null) {
                continue;
            }
            try {
                NormalizationUtils.rejectHtmlMarkup(collapsed, "tags");
            } catch (BadRequestException ex) {
                errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "tags", "HTML_MARKUP_NOT_ALLOWED", ex.getMessage()));
                return List.of();
            }
            if (collapsed.length() > MAX_TAG_LENGTH) {
                errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "tags", "TAG_TOO_LONG", "Each tag must not exceed " + MAX_TAG_LENGTH + " characters"));
                return List.of();
            }
            String slug = NormalizationUtils.generateSlug(collapsed);
            if (slug == null || slug.length() > 80) {
                errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "tags", "INVALID_TAG", "Invalid tag value: '" + collapsed + "'"));
                return List.of();
            }
            if (seenLower.add(collapsed.toLowerCase(Locale.ROOT))) {
                tags.add(collapsed);
            }
        }
        if (tags.size() > MAX_TAGS_PER_RECIPE) {
            errors.add(ImportIssue.of(RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "tags", "TOO_MANY_TAGS", "Recipe cannot exceed " + MAX_TAGS_PER_RECIPE + " tags"));
            return List.of();
        }
        return List.copyOf(tags);
    }

    private static NormalizedNutrition parseNutrition(ParsedWorksheetRow row, int rowNum, List<ImportIssue> errors) {
        Integer calories = parseInteger(row.get("calories"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "calories", 0, false, errors);
        BigDecimal proteinG = parseDecimal(row.get("protein_g"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "protein_g", true, 2, MAX_NUTRITION_DECIMAL, errors);
        BigDecimal carbsG = parseDecimal(row.get("carbs_g"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "carbs_g", true, 2, MAX_NUTRITION_DECIMAL, errors);
        BigDecimal fatG = parseDecimal(row.get("fat_g"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "fat_g", true, 2, MAX_NUTRITION_DECIMAL, errors);
        BigDecimal fiberG = parseDecimal(row.get("fiber_g"), RecipeImportWorkbookSchema.SHEET_RECIPES, rowNum, "fiber_g", true, 2, MAX_NUTRITION_DECIMAL, errors);

        if (calories == null && proteinG == null && carbsG == null && fatG == null && fiberG == null) {
            return null;
        }
        return new NormalizedNutrition(calories, proteinG, carbsG, fatG, fiberG);
    }

    private static BigDecimal parseDecimal(
            String raw,
            String sheet,
            int rowNum,
            String column,
            boolean allowZero,
            int maxScale,
            BigDecimal maxValue,
            List<ImportIssue> errors
    ) {
        String trimmed = NormalizationUtils.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(trimmed).stripTrailingZeros();
            if (value.scale() < 0) {
                value = value.setScale(0);
            }
            int cmpZero = value.compareTo(BigDecimal.ZERO);
            if (allowZero ? cmpZero < 0 : cmpZero <= 0) {
                errors.add(ImportIssue.of(
                        sheet,
                        rowNum,
                        column,
                        "NUMBER_OUT_OF_RANGE",
                        column + (allowZero ? " must be >= 0" : " must be > 0")
                ));
                return null;
            }
            if (value.scale() > maxScale || value.compareTo(maxValue) > 0) {
                errors.add(ImportIssue.of(
                        sheet,
                        rowNum,
                        column,
                        "DECIMAL_PRECISION_EXCEEDED",
                        column + " exceeds supported numeric precision (max " + maxValue + ", scale <= " + maxScale + ")"
                ));
                return null;
            }
            return value;
        } catch (NumberFormatException ex) {
            errors.add(ImportIssue.of(sheet, rowNum, column, "INVALID_DECIMAL", column + " must be a valid decimal number"));
            return null;
        }
    }

    private static Boolean parseOptionalBoolean(String raw, String sheet, int rowNum, String column, List<ImportIssue> errors) {
        String trimmed = NormalizationUtils.trimToNull(raw);
        if (trimmed == null) {
            return false;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if ("true".equals(lower) || "1".equals(lower)) {
            return true;
        }
        if ("false".equals(lower) || "0".equals(lower)) {
            return false;
        }
        errors.add(ImportIssue.of(sheet, rowNum, column, "INVALID_BOOLEAN", column + " must be TRUE or FALSE"));
        return null;
    }

    private static List<NormalizedIngredient> validateIngredients(
            List<ParsedWorksheetRow> rows,
            String recipeCode,
            int recipeRowNum,
            Set<UUID> unchangedRecipeIngredientIds,
            Map<String, Ingredient> ingredientsByCodeMap,
            List<ImportIssue> errors
    ) {
        if (rows.isEmpty()) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    recipeRowNum,
                    "recipe_code",
                    "RECIPE_INGREDIENTS_REQUIRED",
                    "Recipe '" + (recipeCode != null ? recipeCode : "(unknown)") + "' must have at least 1 row in Ingredients sheet"
            ));
            return List.of();
        }
        if (rows.size() > MAX_INGREDIENTS_PER_RECIPE) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                    rows.get(MAX_INGREDIENTS_PER_RECIPE).rowNumber(),
                    "recipe_code",
                    "TOO_MANY_INGREDIENTS",
                    "Recipe exceeds maximum of " + MAX_INGREDIENTS_PER_RECIPE + " ingredients"
            ));
            return List.of();
        }

        List<NormalizedIngredient> result = new ArrayList<>(rows.size());
        Set<UUID> seenCatalogIds = new HashSet<>();
        Set<String> seenFreeTextKeys = new HashSet<>();

        for (ParsedWorksheetRow row : rows) {
            int rowNum = row.rowNumber();
            Integer sortOrder = parseInteger(row.get("sort_order"), RecipeImportWorkbookSchema.SHEET_INGREDIENTS, rowNum, "sort_order", 1, true, errors);
            String groupName = parseTextField(row.get("group_name"), RecipeImportWorkbookSchema.SHEET_INGREDIENTS, rowNum, "group_name", MAX_GROUP_NAME_LENGTH, false, errors);
            String rawIngCode = NormalizationUtils.normalizeCode(row.get("ingredient_code"));
            String ingredientName = parseTextField(row.get("ingredient_name"), RecipeImportWorkbookSchema.SHEET_INGREDIENTS, rowNum, "ingredient_name", MAX_INGREDIENT_NAME_LENGTH, true, errors);
            BigDecimal quantity = parseDecimal(row.get("quantity"), RecipeImportWorkbookSchema.SHEET_INGREDIENTS, rowNum, "quantity", false, 3, MAX_INGREDIENT_QUANTITY, errors);
            String unit = parseTextField(row.get("unit"), RecipeImportWorkbookSchema.SHEET_INGREDIENTS, rowNum, "unit", MAX_UNIT_LENGTH, false, errors);
            String prepNote = parseTextField(row.get("preparation_note"), RecipeImportWorkbookSchema.SHEET_INGREDIENTS, rowNum, "preparation_note", MAX_PREP_NOTE_LENGTH, false, errors);
            Boolean optional = parseOptionalBoolean(row.get("is_optional"), RecipeImportWorkbookSchema.SHEET_INGREDIENTS, rowNum, "is_optional", errors);

            Ingredient master = null;
            if (rawIngCode != null) {
                master = ingredientsByCodeMap.get(rawIngCode);
                if (master == null) {
                    errors.add(ImportIssue.of(
                            RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                            rowNum,
                            "ingredient_code",
                            "INGREDIENT_NOT_FOUND",
                            "Ingredient not found for ingredient_code: " + rawIngCode
                    ));
                } else {
                    boolean unchangedOnUpdate = unchangedRecipeIngredientIds.contains(master.getId());
                    if (!master.isActive() && !unchangedOnUpdate) {
                        errors.add(ImportIssue.of(
                                RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                                rowNum,
                                "ingredient_code",
                                "INGREDIENT_INACTIVE",
                                "Ingredient '" + rawIngCode + "' is currently inactive"
                        ));
                    } else if (!seenCatalogIds.add(master.getId())) {
                        errors.add(ImportIssue.of(
                                RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                                rowNum,
                                "ingredient_code",
                                "DUPLICATE_RECIPE_INGREDIENT",
                                "Duplicate master ingredient_code '" + rawIngCode + "' in recipe"
                        ));
                    } else if (unit != null) {
                        unit = validateIngredientAllowedUnit(master, unit, rowNum, errors);
                    }
                }
            } else if (ingredientName != null) {
                String freeTextKey = NormalizationUtils.normalizeSearchText(ingredientName);
                if (freeTextKey != null && !seenFreeTextKeys.add(freeTextKey)) {
                    errors.add(ImportIssue.of(
                            RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                            rowNum,
                            "ingredient_name",
                            "DUPLICATE_RECIPE_INGREDIENT",
                            "Duplicate ingredient name '" + ingredientName + "' in recipe"
                    ));
                }
            }

            if (sortOrder != null && optional != null) {
                result.add(new NormalizedIngredient(
                        sortOrder,
                        groupName,
                        master != null ? master.getId() : null,
                        master != null ? master.getCode() : null,
                        ingredientName,
                        quantity,
                        unit,
                        prepNote,
                        optional
                ));
            }
        }
        return List.copyOf(result);
    }

    private static String validateIngredientAllowedUnit(
            Ingredient master,
            String requestedUnit,
            int rowNum,
            List<ImportIssue> errors
    ) {
        List<String> allowedUnits = master.getAllowedUnits();
        String defaultUnit = master.getDefaultUnit();
        if ((allowedUnits == null || allowedUnits.isEmpty()) && defaultUnit == null) {
            return requestedUnit;
        }
        if (defaultUnit != null && defaultUnit.equalsIgnoreCase(requestedUnit)) {
            return defaultUnit;
        }
        if (allowedUnits != null) {
            for (String allowed : allowedUnits) {
                if (allowed != null && allowed.equalsIgnoreCase(requestedUnit)) {
                    return allowed;
                }
            }
        }
        errors.add(ImportIssue.of(
                RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                rowNum,
                "unit",
                "UNSUPPORTED_INGREDIENT_UNIT",
                "Unit '" + requestedUnit + "' is not allowed for ingredient '" + master.getCode() + "'"
        ));
        return requestedUnit;
    }

    private static List<NormalizedStep> validateCookingSteps(
            List<ParsedWorksheetRow> rows,
            String recipeCode,
            int recipeRowNum,
            List<ImportIssue> errors
    ) {
        if (rows.isEmpty()) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    recipeRowNum,
                    "recipe_code",
                    "RECIPE_COOKING_STEPS_REQUIRED",
                    "Recipe '" + (recipeCode != null ? recipeCode : "(unknown)") + "' must have at least 1 row in CookingSteps sheet"
            ));
            return List.of();
        }
        if (rows.size() > MAX_STEPS_PER_RECIPE) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_COOKING_STEPS,
                    rows.get(MAX_STEPS_PER_RECIPE).rowNumber(),
                    "recipe_code",
                    "TOO_MANY_COOKING_STEPS",
                    "Recipe exceeds maximum of " + MAX_STEPS_PER_RECIPE + " cooking steps"
            ));
            return List.of();
        }

        Map<Integer, NormalizedStep> byNumber = new LinkedHashMap<>();
        boolean parseFailed = false;
        for (ParsedWorksheetRow row : rows) {
            int rowNum = row.rowNumber();
            Integer stepNum = parseInteger(row.get("step_number"), RecipeImportWorkbookSchema.SHEET_COOKING_STEPS, rowNum, "step_number", 1, true, errors);
            String title = parseTextField(row.get("title"), RecipeImportWorkbookSchema.SHEET_COOKING_STEPS, rowNum, "title", MAX_STEP_TITLE_LENGTH, false, errors);
            String instruction = parseTextField(row.get("instruction"), RecipeImportWorkbookSchema.SHEET_COOKING_STEPS, rowNum, "instruction", MAX_STEP_INSTRUCTION_LENGTH, true, errors);
            Integer durationSeconds = parseInteger(row.get("duration_seconds"), RecipeImportWorkbookSchema.SHEET_COOKING_STEPS, rowNum, "duration_seconds", 0, false, errors);
            String tip = parseTextField(row.get("tip"), RecipeImportWorkbookSchema.SHEET_COOKING_STEPS, rowNum, "tip", MAX_STEP_TIP_LENGTH, false, errors);

            if (stepNum == null || instruction == null) {
                parseFailed = true;
                continue;
            }
            NormalizedStep step = new NormalizedStep(stepNum, title, instruction, durationSeconds, tip);
            if (byNumber.putIfAbsent(stepNum, step) != null) {
                errors.add(ImportIssue.of(
                        RecipeImportWorkbookSchema.SHEET_COOKING_STEPS,
                        rowNum,
                        "step_number",
                        "DUPLICATE_STEP_NUMBER",
                        "Duplicate step_number " + stepNum + " in recipe"
                ));
                parseFailed = true;
            }
        }

        if (parseFailed) {
            return List.copyOf(byNumber.values());
        }

        List<NormalizedStep> contiguous = new ArrayList<>(byNumber.size());
        for (int expected = 1; expected <= byNumber.size(); expected++) {
            NormalizedStep step = byNumber.get(expected);
            if (step == null) {
                errors.add(ImportIssue.of(
                        RecipeImportWorkbookSchema.SHEET_COOKING_STEPS,
                        rows.getFirst().rowNumber(),
                        "step_number",
                        "NON_CONTIGUOUS_STEP_NUMBERS",
                        "Cooking steps must be contiguous starting from 1; missing step " + expected
                ));
                return List.copyOf(contiguous);
            }
            contiguous.add(step);
        }
        return List.copyOf(contiguous);
    }

    private List<NormalizedImage> validateImages(
            List<ParsedWorksheetRow> rows,
            Set<Integer> validStepNumbers,
            ExtractedImportArchive archive,
            Map<String, CachedImageValidation> imageValidationCache,
            List<ImportIssue> errors,
            List<ImportIssue> warnings
    ) {
        if (rows.isEmpty()) {
            return List.of();
        }
        if (rows.size() > MAX_IMAGES_PER_RECIPE) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    rows.get(MAX_IMAGES_PER_RECIPE).rowNumber(),
                    "recipe_code",
                    "TOO_MANY_IMAGES",
                    "Recipe exceeds maximum of " + MAX_IMAGES_PER_RECIPE + " images"
            ));
            return List.of();
        }

        List<NormalizedImage> normalized = new ArrayList<>(rows.size());
        int primaryCount = 0;

        for (int idx = 0; idx < rows.size(); idx++) {
            ParsedWorksheetRow row = rows.get(idx);
            int rowNum = row.rowNumber();

            String rawImageCell = NormalizationUtils.trimToNull(row.get("image_file_name"));
            String normalizedZipPath = normalizeImageReference(rawImageCell, rowNum, errors);
            RecipeImageType imageType = parseImageType(row.get("image_type"), rowNum, errors);
            Integer stepNumber = parseInteger(row.get("step_number"), RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES, rowNum, "step_number", 1, false, errors);
            Boolean primary = parseOptionalBoolean(row.get("is_primary"), RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES, rowNum, "is_primary", errors);
            String altText = parseTextField(row.get("alt_text"), RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES, rowNum, "alt_text", MAX_ALT_TEXT_LENGTH, false, errors);
            Integer sortOrder = parseInteger(row.get("sort_order"), RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES, rowNum, "sort_order", 0, false, errors);
            int effectiveSortOrder = sortOrder != null ? sortOrder : idx;

            if (imageType == RecipeImageType.STEP) {
                if (stepNumber == null || !validStepNumbers.contains(stepNumber)) {
                    errors.add(ImportIssue.of(
                            RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                            rowNum,
                            "step_number",
                            "INVALID_STEP_IMAGE_REFERENCE",
                            "STEP image must reference an existing step_number in CookingSteps for this recipe"
                    ));
                }
            } else if (imageType != null && stepNumber != null) {
                errors.add(ImportIssue.of(
                        RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                        rowNum,
                        "step_number",
                        "INVALID_STEP_IMAGE_REFERENCE",
                        "COVER and GALLERY images must leave step_number blank"
                ));
            }

            if (Boolean.TRUE.equals(primary)) {
                primaryCount++;
                if (primaryCount > 1) {
                    errors.add(ImportIssue.of(
                            RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                            rowNum,
                            "is_primary",
                            "MULTIPLE_PRIMARY_IMAGES",
                            "Recipe may have at most one image with is_primary=TRUE"
                    ));
                } else if (imageType != null && imageType != RecipeImageType.COVER) {
                    warnings.add(ImportIssue.of(
                            RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                            rowNum,
                            "is_primary",
                            "PRIMARY_IMAGE_NOT_COVER",
                            "Recommended to mark a COVER image as is_primary=TRUE"
                    ));
                }
            }

            ValidatedImage validatedImg = null;
            if (normalizedZipPath != null) {
                CachedImageValidation cached = validateArchiveImageCached(normalizedZipPath, archive, imageValidationCache);
                if (cached.errorCode() != null) {
                    errors.add(ImportIssue.of(
                            RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                            rowNum,
                            "image_file_name",
                            cached.errorCode(),
                            cached.errorMessage()
                    ));
                } else {
                    validatedImg = cached.validatedImage();
                }
            }

            if (validatedImg != null && imageType != null && primary != null) {
                normalized.add(new NormalizedImage(
                        normalizedZipPath,
                        rawImageCell,
                        imageType,
                        stepNumber,
                        primary,
                        altText,
                        effectiveSortOrder,
                        validatedImg.width(),
                        validatedImg.height(),
                        validatedImg.format().name(),
                        validatedImg.sizeBytes()
                ));
            }
        }

        if (!normalized.isEmpty() && primaryCount == 0 && errors.isEmpty()) {
            warnings.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    rows.getFirst().rowNumber(),
                    "is_primary",
                    "NO_PRIMARY_IMAGE_SELECTED",
                    "No image marked is_primary=TRUE for this recipe"
            ));
        }

        return List.copyOf(normalized);
    }

    private CachedImageValidation validateArchiveImageCached(
            String normalizedLowerZipPath,
            ExtractedImportArchive archive,
            Map<String, CachedImageValidation> cache
    ) {
        CachedImageValidation existing = cache.get(normalizedLowerZipPath);
        if (existing != null) {
            return existing;
        }
        ExtractedZipImage zipImg = archive.imagesByNormalizedPath().get(normalizedLowerZipPath);
        CachedImageValidation computed;
        if (zipImg == null) {
            computed = new CachedImageValidation(
                    null,
                    "IMAGE_FILE_NOT_FOUND",
                    "Image '" + normalizedLowerZipPath + "' does not exist inside archive"
            );
        } else {
            try {
                ValidatedImage validated = imageValidationService.validateBytes(zipImg.bytes(), zipImg.fileName());
                computed = new CachedImageValidation(validated, null, null);
            } catch (ImageValidationException ex) {
                computed = new CachedImageValidation(null, ex.getErrorCode(), ex.getMessage());
            }
        }
        cache.put(normalizedLowerZipPath, computed);
        return computed;
    }

    private static String normalizeImageReference(String rawCell, int rowNum, List<ImportIssue> errors) {
        if (rawCell == null) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    rowNum,
                    "image_file_name",
                    "IMAGE_FILE_NAME_REQUIRED",
                    "image_file_name is required"
            ));
            return null;
        }
        if (rawCell.contains("\\") || rawCell.contains("..") || rawCell.startsWith("/") || rawCell.indexOf('\0') >= 0) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    rowNum,
                    "image_file_name",
                    "INVALID_IMAGE_PATH",
                    "image_file_name contains unsafe path characters: '" + rawCell + "'"
            ));
            return null;
        }
        String lower = rawCell.toLowerCase(Locale.ROOT);
        if (lower.startsWith("images/")) {
            String remainder = lower.substring("images/".length());
            if (remainder.isBlank()) {
                errors.add(ImportIssue.of(
                        RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                        rowNum,
                        "image_file_name",
                        "INVALID_IMAGE_PATH",
                        "image_file_name must identify a file inside images/"
                ));
                return null;
            }
            return lower;
        }
        if (lower.contains("/")) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    rowNum,
                    "image_file_name",
                    "INVALID_IMAGE_PATH",
                    "image_file_name must be a bare filename (e.g. pho-bo.jpg) or relative images/<filename> path"
            ));
            return null;
        }
        return "images/" + lower;
    }

    private static RecipeImageType parseImageType(String rawType, int rowNum, List<ImportIssue> errors) {
        String trimmed = NormalizationUtils.trimToNull(rawType);
        if (trimmed == null) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    rowNum,
                    "image_type",
                    "REQUIRED_FIELD_MISSING",
                    "image_type is required (COVER, GALLERY, or STEP)"
            ));
            return null;
        }
        try {
            return RecipeImageType.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            errors.add(ImportIssue.of(
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    rowNum,
                    "image_type",
                    "INVALID_IMAGE_TYPE",
                    "image_type must be COVER, GALLERY, or STEP"
            ));
            return null;
        }
    }

    private List<ImportIssue> boundIssues(List<ImportIssue> issues) {
        if (issues.isEmpty()) {
            return List.of();
        }
        int limit = properties.getMaxErrorRowsStored();
        return issues.size() > limit ? List.copyOf(issues.subList(0, limit)) : List.copyOf(issues);
    }

    private static String safeDbRecipeCode(String validCode, String rawCode) {
        if (validCode != null) {
            return validCode;
        }
        String trimmed = NormalizationUtils.trimToNull(rawCode);
        if (trimmed == null) {
            return null;
        }
        return trimmed.length() > MAX_RECIPE_CODE_LENGTH ? trimmed.substring(0, MAX_RECIPE_CODE_LENGTH) : trimmed;
    }

    private static String safeDbTitle(String validTitle, String rawTitle) {
        String chosen = validTitle != null ? validTitle : NormalizationUtils.trimToNull(rawTitle);
        if (chosen == null) {
            return null;
        }
        return chosen.length() > MAX_TITLE_LENGTH ? chosen.substring(0, MAX_TITLE_LENGTH) : chosen;
    }

    private record ParsedImportStatus(RecipeStatus status, boolean explicit, boolean valid) {
    }

    private record ResolutionResult(ImportBatchAction action, UUID targetRecipeId, Long targetRecipeVersion) {
    }

    private record CachedImageValidation(ValidatedImage validatedImage, String errorCode, String errorMessage) {
    }
}
