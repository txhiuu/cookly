package com.cookly.recipeimport.excel;

import java.util.List;
import java.util.Map;

/**
 * Raw parsed representation of all 4 worksheets read safely from {@code cookly_recipes.xlsx}.
 * Each row preserves exact Excel row number and header-keyed trimmed string cell values.
 */
public record ParsedImportWorkbook(
        List<ParsedWorksheetRow> recipes,
        List<ParsedWorksheetRow> ingredients,
        List<ParsedWorksheetRow> cookingSteps,
        List<ParsedWorksheetRow> recipeImages
) {
    public record ParsedWorksheetRow(
            int rowNumber,
            Map<String, String> cellsByHeader
    ) {
        public String get(String header) {
            return cellsByHeader.get(header);
        }
    }
}
