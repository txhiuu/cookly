package com.cookly.recipeimport.excel;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.PayloadTooLargeException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.recipeimport.config.RecipeImportConfiguration;
import com.cookly.recipeimport.config.RecipeImportProperties;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.NumberToTextConverter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hardened OOXML (.xlsx) workbook parser that rejects OLE2/encrypted files, macros/VBA,
 * external links or relationships, XXE DTD/ENTITY declarations inside OOXML parts,
 * Excel formulas, missing sheets/columns, unsupported columns, and oversized row counts.
 */
@Component
public class StrictWorkbookParser {

    private static final Logger log = LoggerFactory.getLogger(StrictWorkbookParser.class);
    private static final int XML_INSPECT_MAX_BYTES = 8 * 1024 * 1024;
    private static final Set<String> DISALLOWED_LEGACY_COLUMNS = Set.of("sugar_g", "sodium_mg", "serving_unit");

    private final RecipeImportProperties properties;

    public StrictWorkbookParser(RecipeImportProperties properties) {
        this.properties = properties;
    }

    public ParsedImportWorkbook parse(byte[] workbookBytes) {
        if (workbookBytes == null || workbookBytes.length == 0) {
            throw new BadRequestException("IMPORT_WORKBOOK_EMPTY", "Workbook file must not be empty");
        }
        RecipeImportConfiguration.applyPoiZipSecureLimits(properties.getWorkbook());

        preflightInspectOoxmlPackage(workbookBytes);

        try (OPCPackage opcPackage = OPCPackage.open(new ByteArrayInputStream(workbookBytes));
             XSSFWorkbook workbook = new XSSFWorkbook(opcPackage)) {

            if (workbook.isMacroEnabled()) {
                throw new BadRequestException(
                        "IMPORT_MACROS_NOT_SUPPORTED",
                        "Macro-enabled workbooks (.xlsm) are not allowed; upload a standard .xlsx workbook"
                );
            }
            if (!workbook.getExternalLinksTable().isEmpty()) {
                throw new BadRequestException(
                        "IMPORT_EXTERNAL_LINKS_NOT_ALLOWED",
                        "Workbooks containing external workbook links are not permitted"
                );
            }

            List<ParsedImportWorkbook.ParsedWorksheetRow> recipes = readSheet(
                    requireSheet(workbook, RecipeImportWorkbookSchema.SHEET_RECIPES),
                    RecipeImportWorkbookSchema.SHEET_RECIPES,
                    RecipeImportWorkbookSchema.RECIPES_HEADERS
            );
            List<ParsedImportWorkbook.ParsedWorksheetRow> ingredients = readSheet(
                    requireSheet(workbook, RecipeImportWorkbookSchema.SHEET_INGREDIENTS),
                    RecipeImportWorkbookSchema.SHEET_INGREDIENTS,
                    RecipeImportWorkbookSchema.INGREDIENTS_HEADERS
            );
            List<ParsedImportWorkbook.ParsedWorksheetRow> steps = readSheet(
                    requireSheet(workbook, RecipeImportWorkbookSchema.SHEET_COOKING_STEPS),
                    RecipeImportWorkbookSchema.SHEET_COOKING_STEPS,
                    RecipeImportWorkbookSchema.COOKING_STEPS_HEADERS
            );
            List<ParsedImportWorkbook.ParsedWorksheetRow> images = readSheet(
                    requireSheet(workbook, RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES),
                    RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES,
                    RecipeImportWorkbookSchema.RECIPE_IMAGES_HEADERS
            );

            if (recipes.isEmpty()) {
                throw new UnprocessableEntityException(
                        "IMPORT_EMPTY_RECIPES_SHEET",
                        "Sheet 'Recipes' must contain at least 1 recipe row"
                );
            }
            if (recipes.size() > properties.getMaxRecipesPerBatch()) {
                throw new PayloadTooLargeException(
                        "IMPORT_MAX_RECIPES_EXCEEDED",
                        "Workbook exceeds maximum allowed recipes per batch (" + properties.getMaxRecipesPerBatch() + ")"
                );
            }

            return new ParsedImportWorkbook(recipes, ingredients, steps, images);
        } catch (BadRequestException | UnprocessableEntityException | PayloadTooLargeException ex) {
            throw ex;
        } catch (InvalidFormatException ex) {
            throw new BadRequestException("IMPORT_INVALID_WORKBOOK", "Invalid OOXML workbook package");
        } catch (IOException | RuntimeException ex) {
            String msg = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase(Locale.ROOT);
            if (msg.contains("zip bomb") || msg.contains("inflate") || msg.contains("max. entry size")) {
                throw new PayloadTooLargeException(
                        "IMPORT_WORKBOOK_BOMB_DETECTED",
                        "Workbook violates OOXML safe decompression thresholds"
                );
            }
            log.warn("StrictWorkbookParser rejected workbook due to unexpected error: {}: {}", ex.getClass().getName(), ex.getMessage(), ex);
            throw new BadRequestException("IMPORT_INVALID_WORKBOOK", "Corrupt or unsupported .xlsx workbook");
        }
    }

    private void preflightInspectOoxmlPackage(byte[] workbookBytes) {
        try {
            FileMagic magic = FileMagic.valueOf(new ByteArrayInputStream(workbookBytes));
            if (magic == FileMagic.OLE2) {
                throw new BadRequestException(
                        "IMPORT_ENCRYPTED_OR_LEGACY_WORKBOOK",
                        "Encrypted workbooks or legacy binary .xls files are not permitted; provide an unencrypted .xlsx"
                );
            }
            if (magic != FileMagic.OOXML) {
                throw new BadRequestException(
                        "IMPORT_INVALID_WORKBOOK",
                        "Workbook file is not a valid OOXML (.xlsx) archive"
                );
            }
        } catch (BadRequestException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BadRequestException("IMPORT_INVALID_WORKBOOK", "Unable to inspect workbook header");
        }

        Set<String> seenEntries = new HashSet<>();
        try (SeekableInMemoryByteChannel channel = new SeekableInMemoryByteChannel(workbookBytes);
             ZipFile xlsxZip = ZipFile.builder()
                     .setSeekableByteChannel(channel)
                     .setIgnoreLocalFileHeader(false)
                     .get()) {
            Enumeration<ZipArchiveEntry> entries = xlsxZip.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!seenEntries.add(name)) {
                    throw new BadRequestException(
                            "IMPORT_DUPLICATE_WORKBOOK_ENTRY",
                            "Workbook OOXML package contains duplicate zip entry"
                    );
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.contains("vbaproject") || lower.contains("vbadata") || lower.contains("activex")) {
                    throw new BadRequestException(
                            "IMPORT_MACROS_NOT_SUPPORTED",
                            "Workbook contains embedded macros or ActiveX controls which are forbidden"
                    );
                }
                if (lower.contains("externallinks/")) {
                    throw new BadRequestException(
                            "IMPORT_EXTERNAL_LINKS_NOT_ALLOWED",
                            "Workbook contains forbidden external link parts"
                    );
                }
                if (!entry.isDirectory() && (lower.endsWith(".xml") || lower.endsWith(".rels"))) {
                    String content = readBoundedUtf8(xlsxZip, entry);
                    String upperSnippet = content.toUpperCase(Locale.ROOT);
                    if (upperSnippet.contains("<!DOCTYPE") || upperSnippet.contains("<!ENTITY")) {
                        throw new BadRequestException(
                                "IMPORT_XXE_NOT_ALLOWED",
                                "Workbook XML contains forbidden DOCTYPE or ENTITY declarations"
                        );
                    }
                    if (lower.endsWith(".rels") && content.toLowerCase(Locale.ROOT).contains("targetmode=\"external\"")) {
                        throw new BadRequestException(
                                "IMPORT_EXTERNAL_LINKS_NOT_ALLOWED",
                                "Workbook relationships contain forbidden external target URLs"
                        );
                    }
                }
            }
        } catch (BadRequestException | PayloadTooLargeException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BadRequestException("IMPORT_INVALID_WORKBOOK", "Malformed OOXML workbook structure");
        }
    }

    private String readBoundedUtf8(ZipFile zipFile, ZipArchiveEntry entry) throws IOException {
        long limit = Math.min(properties.getZip().getMaxWorkbookBytes(), XML_INSPECT_MAX_BYTES);
        try (InputStream in = zipFile.getInputStream(entry)) {
            byte[] buf = new byte[4096];
            int read;
            int total = 0;
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > limit) {
                    throw new PayloadTooLargeException(
                            "IMPORT_WORKBOOK_BOMB_DETECTED",
                            "Workbook XML part exceeds safe inspection size"
                    );
                }
                out.write(buf, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private static Sheet requireSheet(XSSFWorkbook workbook, String sheetName) {
        Sheet sheet = workbook.getSheet(sheetName);
        if (sheet == null) {
            throw new UnprocessableEntityException(
                    "IMPORT_MISSING_REQUIRED_SHEET",
                    "Workbook is missing required worksheet '" + sheetName + "'"
            );
        }
        return sheet;
    }

    private List<ParsedImportWorkbook.ParsedWorksheetRow> readSheet(
            Sheet sheet,
            String sheetName,
            List<String> expectedHeaders
    ) {
        Row headerRow = sheet.getRow(0);
        if (headerRow == null) {
            throw new UnprocessableEntityException(
                    "IMPORT_MISSING_HEADER_ROW",
                    "Worksheet '" + sheetName + "' must contain header row 1"
            );
        }

        DataFormatter formatter = new DataFormatter(Locale.ROOT, false);
        Map<Integer, String> columnIndexToHeader = parseAndValidateHeaders(sheetName, headerRow, expectedHeaders, formatter);

        int maxRows = properties.getWorkbook().getMaxRowsPerSheet();
        List<ParsedImportWorkbook.ParsedWorksheetRow> parsedRows = new ArrayList<>();
        int lastRowNum = sheet.getLastRowNum();

        for (int r = 1; r <= lastRowNum; r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            Map<String, String> values = new LinkedHashMap<>();
            boolean hasAnyNonBlankCell = false;

            for (Map.Entry<Integer, String> col : columnIndexToHeader.entrySet()) {
                int colIdx = col.getKey();
                String header = col.getValue();
                Cell cell = row.getCell(colIdx, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                String formatted = extractStrictLiteralCellValue(cell, sheetName, r + 1, header, formatter);
                if (formatted != null && !formatted.isBlank()) {
                    hasAnyNonBlankCell = true;
                    values.put(header, formatted.trim());
                }
            }

            if (!hasAnyNonBlankCell) {
                continue;
            }
            parsedRows.add(new ParsedImportWorkbook.ParsedWorksheetRow(r + 1, Map.copyOf(values)));
            if (parsedRows.size() > maxRows) {
                throw new PayloadTooLargeException(
                        "IMPORT_MAX_ROWS_EXCEEDED",
                        "Worksheet '" + sheetName + "' exceeds maximum allowed row count of " + maxRows
                );
            }
        }
        return List.copyOf(parsedRows);
    }

    private static Map<Integer, String> parseAndValidateHeaders(
            String sheetName,
            Row headerRow,
            List<String> expectedHeaders,
            DataFormatter formatter
    ) {
        Map<Integer, String> indexToHeader = new LinkedHashMap<>();
        Set<String> seenHeaders = new HashSet<>();
        int lastCell = Math.max(headerRow.getLastCellNum(), (short) 0);

        for (int c = 0; c < lastCell; c++) {
            Cell cell = headerRow.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
            if (cell == null) {
                continue;
            }
            String rawHeader = extractStrictLiteralCellValue(cell, sheetName, 1, "column_" + (c + 1), formatter);
            if (rawHeader == null || rawHeader.isBlank()) {
                continue;
            }
            String header = rawHeader.trim().toLowerCase(Locale.ROOT);
            if (DISALLOWED_LEGACY_COLUMNS.contains(header)) {
                throw new UnprocessableEntityException(
                        "IMPORT_UNSUPPORTED_COLUMN",
                        "Worksheet '" + sheetName + "' contains unsupported legacy column '" + header + "'"
                );
            }
            if (!seenHeaders.add(header)) {
                throw new UnprocessableEntityException(
                        "IMPORT_DUPLICATE_HEADER",
                        "Worksheet '" + sheetName + "' contains duplicate header column '" + header + "'"
                );
            }
            indexToHeader.put(c, header);
        }

        List<String> missingHeaders = new ArrayList<>();
        for (String required : expectedHeaders) {
            if (!seenHeaders.contains(required)) {
                missingHeaders.add(required);
            }
        }
        if (!missingHeaders.isEmpty()) {
            throw new UnprocessableEntityException(
                    "IMPORT_MISSING_REQUIRED_COLUMNS",
                    "Worksheet '" + sheetName + "' is missing required column(s): " + String.join(", ", missingHeaders)
            );
        }
        return indexToHeader;
    }

    private static String extractStrictLiteralCellValue(
            Cell cell,
            String sheetName,
            int excelRowNumber,
            String headerName,
            DataFormatter formatter
    ) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return null;
        }
        if (cell.getCellType() == CellType.FORMULA) {
            throw new BadRequestException(
                    "IMPORT_FORMULAS_NOT_ALLOWED",
                    "Formula cell is not permitted at " + sheetName + " row " + excelRowNumber + " column '" + headerName + "'"
            );
        }
        if (cell.getCellType() == CellType.ERROR) {
            throw new BadRequestException(
                    "IMPORT_INVALID_CELL_ERROR",
                    "Excel error cell detected at " + sheetName + " row " + excelRowNumber + " column '" + headerName + "'"
            );
        }
        if (cell.getCellType() == CellType.STRING) {
            return cell.getStringCellValue();
        }
        if (cell.getCellType() == CellType.BOOLEAN) {
            return Boolean.toString(cell.getBooleanCellValue());
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            return NumberToTextConverter.toText(cell.getNumericCellValue());
        }
        return formatter.formatCellValue(cell);
    }
}
