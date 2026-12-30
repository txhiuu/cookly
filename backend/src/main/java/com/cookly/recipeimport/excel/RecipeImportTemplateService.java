package com.cookly.recipeimport.excel;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * Generates the official 4-sheet {@code cookly_recipes_template.xlsx} workbook using Apache POI.
 * Outputs literal strings and numbers only (zero formulas, zero macros, zero external links).
 */
@Service
public class RecipeImportTemplateService {

    public byte[] generateTemplateWorkbook() {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream(16_384)) {

            CellStyle headerStyle = createHeaderStyle(workbook);
            CellStyle textStyle = createBodyTextStyle(workbook);

            writeSheet(
                    workbook,
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    RecipeImportWorkbookSchema.RECIPES_HEADERS,
                    List.of(
                            List.of(
                                    "PHO_BO_SAMPLE",
                                    "Phở bò Hà Nội (mẫu)",
                                    "",
                                    "Nước dùng xương bò trong thanh, thơm thảo mộc cùng thịt bò thái mỏng.",
                                    "Công thức mẫu minh họa cấu trúc import 4 sheet của Cookly.",
                                    "NOODLES",
                                    "MEDIUM",
                                    30,
                                    180,
                                    4,
                                    "phở,món nước,truyền thống",
                                    520,
                                    32.5,
                                    65.0,
                                    14.0,
                                    3.5,
                                    "PENDING_REVIEW"
                            )
                    ),
                    headerStyle,
                    textStyle
            );

            writeSheet(
                    workbook,
                    RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                    RecipeImportWorkbookSchema.INGREDIENTS_HEADERS,
                    List.of(
                            List.of("PHO_BO_SAMPLE", 1, "Nước dùng", "BEEF_SHANK", "Thịt bắp bò", 500, "gram", "Thái lát mỏng", false),
                            List.of("PHO_BO_SAMPLE", 2, "Hoàn thiện", "", "Hành lá thái nhỏ", 30, "gram", "Chần sơ", true)
                    ),
                    headerStyle,
                    textStyle
            );

            writeSheet(
                    workbook,
                    RecipeImportWorkbookSchema.SHEET_COOKING_STEPS,
                    RecipeImportWorkbookSchema.COOKING_STEPS_HEADERS,
                    List.of(
                            List.of(
                                    "PHO_BO_SAMPLE",
                                    1,
                                    "Chần xương và nướng thảo mộc",
                                    "Nướng hành tây, gừng và hồi quế cho dậy mùi thơm; chần xương bò qua nước sôi 5 phút rồi rửa sạch.",
                                    900,
                                    "Không đậy nắp khi chần xương để nước dùng trong."
                            ),
                            List.of(
                                    "PHO_BO_SAMPLE",
                                    2,
                                    "Ninh nước dùng và chan phở",
                                    "Ninh xương lửa nhỏ trong 3 giờ, nêm vừa ăn rồi chan lên bánh phở và thịt bò.",
                                    10800,
                                    "Vớt bọt thường xuyên để giữ nước dùng thanh ngọt."
                            )
                    ),
                    headerStyle,
                    textStyle
            );

            writeSheet(
                    workbook,
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    RecipeImportWorkbookSchema.RECIPE_IMAGES_HEADERS,
                    List.of(
                            List.of("PHO_BO_SAMPLE", "pho-bo-cover.jpg", "COVER", "", true, "Tô phở bò Hà Nội nóng hổi", 0),
                            List.of("PHO_BO_SAMPLE", "pho-bo-step-1.jpg", "STEP", 1, false, "Sơ chế xương bò và thảo mộc", 1)
                    ),
                    headerStyle,
                    textStyle
            );

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to generate Cookly recipe import Excel template", ex);
        }
    }

    private static void writeSheet(
            XSSFWorkbook workbook,
            String sheetName,
            List<String> headers,
            List<List<Object>> sampleRows,
            CellStyle headerStyle,
            CellStyle textStyle
    ) {
        Sheet sheet = workbook.createSheet(sheetName);
        sheet.createFreezePane(0, 1);

        Row headerRow = sheet.createRow(0);
        for (int col = 0; col < headers.size(); col++) {
            Cell cell = headerRow.createCell(col);
            cell.setCellValue(headers.get(col));
            cell.setCellStyle(headerStyle);
        }

        for (int rowIndex = 0; rowIndex < sampleRows.size(); rowIndex++) {
            List<Object> rowValues = sampleRows.get(rowIndex);
            Row row = sheet.createRow(rowIndex + 1);
            for (int col = 0; col < headers.size(); col++) {
                Object value = col < rowValues.size() ? rowValues.get(col) : null;
                Cell cell = row.createCell(col);
                writeTypedLiteralCell(cell, value, textStyle);
            }
        }

        for (int col = 0; col < headers.size(); col++) {
            int maxWidthChars = headers.get(col).length();
            for (List<Object> rowValues : sampleRows) {
                if (col < rowValues.size() && rowValues.get(col) != null) {
                    maxWidthChars = Math.max(maxWidthChars, Math.min(48, String.valueOf(rowValues.get(col)).length()));
                }
            }
            sheet.setColumnWidth(col, Math.min(52 * 256, (maxWidthChars + 4) * 256));
        }
    }

    private static void writeTypedLiteralCell(Cell cell, Object value, CellStyle textStyle) {
        if (value == null) {
            cell.setBlank();
            return;
        }
        if (value instanceof Boolean boolVal) {
            cell.setCellValue(boolVal);
            return;
        }
        if (value instanceof Number numVal) {
            cell.setCellValue(numVal.doubleValue());
            return;
        }
        cell.setCellValue(String.valueOf(value));
        cell.setCellStyle(textStyle);
    }

    private static CellStyle createHeaderStyle(XSSFWorkbook workbook) {
        Font headerFont = workbook.createFont();
        headerFont.setBold(true);
        headerFont.setFontHeightInPoints((short) 11);

        CellStyle style = workbook.createCellStyle();
        style.setFont(headerFont);
        style.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    private static CellStyle createBodyTextStyle(XSSFWorkbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setWrapText(false);
        return style;
    }
}
