package com.cookly.recipeimport.security;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.PayloadTooLargeException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.recipeimport.config.RecipeImportProperties;
import com.cookly.recipeimport.excel.ParsedImportWorkbook;
import com.cookly.recipeimport.excel.RecipeImportTemplateService;
import com.cookly.recipeimport.excel.RecipeImportWorkbookSchema;
import com.cookly.recipeimport.excel.StrictWorkbookParser;
import com.cookly.recipeimport.zip.ExtractedImportArchive;
import com.cookly.recipeimport.zip.SecureZipImportExtractor;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit security tests verifying outer ZIP hardening and strict OOXML (.xlsx) workbook parsing
 * against Zip Slip, symlinks, duplicate entries, nested archives, compression bombs, XXE,
 * external links, macros, formulas, encrypted files, missing sheets/columns, and legacy columns.
 */
class SecureZipAndWorkbookSecurityUnitTest {

    private final RecipeImportTemplateService templateService = new RecipeImportTemplateService();

    private static RecipeImportProperties defaultProperties() {
        return new RecipeImportProperties();
    }

    @Test
    void shouldExtractValidZipPackageAndSkipBenignOsNoise() throws Exception {
        byte[] xlsx = templateService.generateTemplateWorkbook();
        byte[] zipBytes = buildApacheZip(out -> {
            putEntry(out, RecipeImportWorkbookSchema.EXPECTED_WORKBOOK_FILENAME, xlsx);
            putEntry(out, "images/pho-bo.jpg", new byte[]{1, 2, 3, 4});
            putEntry(out, "__MACOSX/._pho-bo.jpg", new byte[]{5, 6});
            putEntry(out, ".DS_Store", new byte[]{7, 8});
        });

        SecureZipImportExtractor extractor = new SecureZipImportExtractor(defaultProperties());
        ExtractedImportArchive archive = extractor.extractFromMultipart(
                new MockMultipartFile("file", "cookly_recipes_import.zip", "application/zip", zipBytes)
        );

        assertThat(archive.workbookBytes()).isEqualTo(xlsx);
        assertThat(archive.imagesByNormalizedPath()).containsOnlyKeys("images/pho-bo.jpg");
    }

    @Test
    void shouldRejectNonZipExtensionEmptyFileAndOversizedArchive() throws Exception {
        SecureZipImportExtractor extractor = new SecureZipImportExtractor(defaultProperties());

        assertThatThrownBy(() -> extractor.extractFromMultipart(
                new MockMultipartFile("file", "recipes.xlsx", "application/octet-stream", new byte[]{1, 2, 3})
        ))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_INVALID_ARCHIVE_EXTENSION");

        assertThatThrownBy(() -> extractor.extractFromMultipart(
                new MockMultipartFile("file", "empty.zip", "application/zip", new byte[0])
        ))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_EMPTY_ARCHIVE");

        RecipeImportProperties tinyLimit = defaultProperties();
        tinyLimit.getZip().setMaxCompressedBytes(64);
        SecureZipImportExtractor smallExtractor = new SecureZipImportExtractor(tinyLimit);
        byte[] validZip = buildApacheZip(out -> putEntry(out, "cookly_recipes.xlsx", templateService.generateTemplateWorkbook()));

        assertThatThrownBy(() -> smallExtractor.extractFromMultipart(
                new MockMultipartFile("file", "large.zip", "application/zip", validZip)
        ))
                .isInstanceOf(PayloadTooLargeException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_ARCHIVE_TOO_LARGE");
    }

    @Test
    void shouldRejectZipSlipBackslashAbsoluteDriveAndNulPaths() throws Exception {
        SecureZipImportExtractor extractor = new SecureZipImportExtractor(defaultProperties());
        byte[] xlsx = templateService.generateTemplateWorkbook();

        for (String maliciousPath : List.of(
                "../evil.jpg",
                "images/../../etc/passwd",
                "images\\pho.jpg",
                "/etc/passwd",
                "C:/evil/pho.jpg",
                "images/bad\0name.jpg"
        )) {
            byte[] zipBytes = buildRawJdkZip(maliciousPath, xlsx);
            assertThatThrownBy(() -> extractor.extractFromBytes(zipBytes))
                    .as("Expected malicious path to be rejected: %s", maliciousPath)
                    .isInstanceOf(BadRequestException.class);
        }
    }

    private static byte[] buildRawJdkZip(String entryName, byte[] xlsx) throws IOException {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("cookly_recipes.xlsx"));
            zos.write(xlsx);
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry(entryName));
            zos.write(new byte[]{1, 2, 3});
            zos.closeEntry();
            return baos.toByteArray();
        }
    }

    @Test
    void shouldRejectUnixSymlinkZipEntry() throws Exception {
        SecureZipImportExtractor extractor = new SecureZipImportExtractor(defaultProperties());
        byte[] xlsx = templateService.generateTemplateWorkbook();

        byte[] zipBytes = buildApacheZip(out -> {
            putEntry(out, "cookly_recipes.xlsx", xlsx);
            ZipArchiveEntry symlink = new ZipArchiveEntry("images/link.jpg");
            symlink.setUnixMode(UnixStat.LINK_FLAG | 0777);
            out.putArchiveEntry(symlink);
            out.write("/etc/passwd".getBytes(StandardCharsets.UTF_8));
            out.closeArchiveEntry();
        });

        assertThatThrownBy(() -> extractor.extractFromBytes(zipBytes))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_SYMLINK_NOT_ALLOWED");
    }

    @Test
    void shouldRejectDuplicateAndCaseConflictingZipEntries() throws Exception {
        SecureZipImportExtractor extractor = new SecureZipImportExtractor(defaultProperties());
        byte[] xlsx = templateService.generateTemplateWorkbook();

        byte[] exactDup = buildApacheZip(out -> {
            putEntry(out, "cookly_recipes.xlsx", xlsx);
            putEntry(out, "images/pho.jpg", new byte[]{1, 2});
            putEntry(out, "images/pho.jpg", new byte[]{3, 4});
        });
        assertThatThrownBy(() -> extractor.extractFromBytes(exactDup))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_DUPLICATE_ARCHIVE_ENTRY");

        byte[] caseDup = buildApacheZip(out -> {
            putEntry(out, "cookly_recipes.xlsx", xlsx);
            putEntry(out, "images/Pho.jpg", new byte[]{1, 2});
            putEntry(out, "images/pho.jpg", new byte[]{3, 4});
        });
        assertThatThrownBy(() -> extractor.extractFromBytes(caseDup))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_DUPLICATE_ARCHIVE_ENTRY");
    }

    @Test
    void shouldRejectNestedArchivesDepthAndBombLimits() throws Exception {
        byte[] xlsx = templateService.generateTemplateWorkbook();
        SecureZipImportExtractor extractor = new SecureZipImportExtractor(defaultProperties());

        byte[] nestedZip = buildApacheZip(out -> {
            putEntry(out, "cookly_recipes.xlsx", xlsx);
            putEntry(out, "images/inner.zip", new byte[]{80, 75, 3, 4});
        });
        assertThatThrownBy(() -> extractor.extractFromBytes(nestedZip))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_NESTED_ARCHIVE_NOT_ALLOWED");

        RecipeImportProperties strictDepth = defaultProperties();
        strictDepth.getZip().setMaxPathDepth(2);
        SecureZipImportExtractor depthExtractor = new SecureZipImportExtractor(strictDepth);
        byte[] deepZip = buildApacheZip(out -> {
            putEntry(out, "cookly_recipes.xlsx", xlsx);
            putEntry(out, "images/sub/pho.jpg", new byte[]{1, 2});
        });
        assertThatThrownBy(() -> depthExtractor.extractFromBytes(deepZip))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_PATH_DEPTH_EXCEEDED");

        RecipeImportProperties tightEntry = defaultProperties();
        tightEntry.getZip().setMaxEntryBytes(512);
        SecureZipImportExtractor entryLimitExtractor = new SecureZipImportExtractor(tightEntry);
        byte[] largeImageZip = buildApacheZip(out -> {
            putEntry(out, "cookly_recipes.xlsx", xlsx);
            putEntry(out, "images/huge.jpg", new byte[1024]);
        });
        assertThatThrownBy(() -> entryLimitExtractor.extractFromBytes(largeImageZip))
                .isInstanceOf(PayloadTooLargeException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_ENTRY_TOO_LARGE");

        RecipeImportProperties tightTotal = defaultProperties();
        tightTotal.getZip().setMaxExpandedBytes(20_000);
        SecureZipImportExtractor totalExtractor = new SecureZipImportExtractor(tightTotal);
        byte[] manyImagesZip = buildApacheZip(out -> {
            putEntry(out, "cookly_recipes.xlsx", xlsx);
            for (int i = 0; i < 5; i++) {
                putEntry(out, "images/img-" + i + ".jpg", new byte[5000]);
            }
        });
        assertThatThrownBy(() -> totalExtractor.extractFromBytes(manyImagesZip))
                .isInstanceOf(PayloadTooLargeException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_ARCHIVE_EXPANDED_TOO_LARGE");

        RecipeImportProperties ratioProps = defaultProperties();
        ratioProps.getZip().setMaxCompressionRatio(5.0d);
        SecureZipImportExtractor ratioExtractor = new SecureZipImportExtractor(ratioProps);
        byte[] compressibleBomb = new byte[100_000];
        byte[] ratioZip = buildApacheZip(out -> {
            putEntry(out, "cookly_recipes.xlsx", xlsx);
            putEntry(out, "images/bomb.jpg", compressibleBomb);
        });
        assertThatThrownBy(() -> ratioExtractor.extractFromBytes(ratioZip))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_COMPRESSION_RATIO_EXCEEDED");
    }

    @Test
    void shouldRejectWorkbookMissingAndMalformedXlsxSecurityCases() throws Exception {
        SecureZipImportExtractor extractor = new SecureZipImportExtractor(defaultProperties());
        byte[] noWorkbookZip = buildApacheZip(out -> putEntry(out, "images/pho.jpg", new byte[]{1, 2}));
        assertThatThrownBy(() -> extractor.extractFromBytes(noWorkbookZip))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_WORKBOOK_MISSING");

        StrictWorkbookParser parser = new StrictWorkbookParser(defaultProperties());

        // Legacy / encrypted OLE2 magic header D0 CF 11 E0 A1 B1 1A E1
        byte[] ole2Magic = new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0};
        assertThatThrownBy(() -> parser.parse(ole2Magic))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_ENCRYPTED_OR_LEGACY_WORKBOOK");

        // Workbook with formula cell
        byte[] formulaXlsx = modifyTemplateWorkbook(wb -> {
            Row row = wb.getSheet(RecipeImportWorkbookSchema.SHEET_RECIPES).getRow(1);
            row.createCell(7).setCellFormula("1+1");
        });
        assertThatThrownBy(() -> parser.parse(formulaXlsx))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_FORMULAS_NOT_ALLOWED");

        // Missing required sheet
        byte[] missingSheetXlsx = modifyTemplateWorkbook(wb -> {
            int idx = wb.getSheetIndex(RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES);
            wb.removeSheetAt(idx);
        });
        assertThatThrownBy(() -> parser.parse(missingSheetXlsx))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_MISSING_REQUIRED_SHEET");

        // Forbidden legacy column (sugar_g)
        byte[] legacyColXlsx = modifyTemplateWorkbook(wb -> {
            Row header = wb.getSheet(RecipeImportWorkbookSchema.SHEET_RECIPES).getRow(0);
            header.createCell(RecipeImportWorkbookSchema.RECIPES_HEADERS.size()).setCellValue("sugar_g");
        });
        assertThatThrownBy(() -> parser.parse(legacyColXlsx))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_UNSUPPORTED_COLUMN");

        // Empty Recipes sheet
        byte[] emptyRecipesXlsx = modifyTemplateWorkbook(wb -> {
            Sheet recipes = wb.getSheet(RecipeImportWorkbookSchema.SHEET_RECIPES);
            recipes.removeRow(recipes.getRow(1));
        });
        assertThatThrownBy(() -> parser.parse(emptyRecipesXlsx))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_EMPTY_RECIPES_SHEET");
    }

    @Test
    void shouldRejectOoxmlWithMacrosExternalLinksAndXxeDoctype() throws Exception {
        StrictWorkbookParser parser = new StrictWorkbookParser(defaultProperties());
        byte[] baseXlsx = templateService.generateTemplateWorkbook();

        byte[] macroXlsx = appendZipEntryToOoxml(baseXlsx, "xl/vbaProject.bin", new byte[]{1, 2, 3});
        assertThatThrownBy(() -> parser.parse(macroXlsx))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_MACROS_NOT_SUPPORTED");

        byte[] extLinkPartXlsx = appendZipEntryToOoxml(baseXlsx, "xl/externalLinks/externalLink1.xml", "<externalLink/>".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> parser.parse(extLinkPartXlsx))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_EXTERNAL_LINKS_NOT_ALLOWED");

        byte[] extRelXlsx = appendZipEntryToOoxml(
                baseXlsx,
                "xl/_rels/extra.xml.rels",
                "<Relationships><Relationship Id=\"r1\" Target=\"https://evil.test/x\" TargetMode=\"External\"/></Relationships>".getBytes(StandardCharsets.UTF_8)
        );
        assertThatThrownBy(() -> parser.parse(extRelXlsx))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_EXTERNAL_LINKS_NOT_ALLOWED");

        byte[] xxeXlsx = appendZipEntryToOoxml(
                baseXlsx,
                "xl/customXxe.xml",
                "<?xml version=\"1.0\"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><root>&xxe;</root>".getBytes(StandardCharsets.UTF_8)
        );
        assertThatThrownBy(() -> parser.parse(xxeXlsx))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_XXE_NOT_ALLOWED");
    }

    @Test
    void shouldParseValidTemplateWorkbookIntoExpectedRows() {
        StrictWorkbookParser parser = new StrictWorkbookParser(defaultProperties());
        ParsedImportWorkbook parsed = parser.parse(templateService.generateTemplateWorkbook());

        assertThat(parsed.recipes()).hasSize(1);
        assertThat(parsed.recipes().getFirst().get("recipe_code")).isEqualTo("PHO_BO_SAMPLE");
        assertThat(parsed.recipes().getFirst().get("protein_g")).isEqualTo("32.5");
        assertThat(parsed.ingredients()).hasSize(2);
        assertThat(parsed.cookingSteps()).hasSize(2);
        assertThat(parsed.recipeImages()).hasSize(2);
    }

    private byte[] modifyTemplateWorkbook(java.util.function.Consumer<XSSFWorkbook> mutator) throws Exception {
        byte[] template = templateService.generateTemplateWorkbook();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(template));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            mutator.accept(wb);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static byte[] appendZipEntryToOoxml(byte[] baseXlsx, String extraName, byte[] extraBytes) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(baseXlsx));
             ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream out = new ZipOutputStream(baos)) {
            ZipEntry existing;
            while ((existing = in.getNextEntry()) != null) {
                out.putNextEntry(new ZipEntry(existing.getName()));
                out.write(in.readAllBytes());
                out.closeEntry();
            }
            out.putNextEntry(new ZipEntry(extraName));
            out.write(extraBytes);
            out.closeEntry();
            out.finish();
            return baos.toByteArray();
        }
    }

    private interface ZipWriterCallback {
        void write(ZipArchiveOutputStream out) throws IOException;
    }

    private static byte[] buildApacheZip(ZipWriterCallback callback) throws IOException {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipArchiveOutputStream out = new ZipArchiveOutputStream(baos)) {
            callback.write(out);
            out.finish();
            return baos.toByteArray();
        }
    }

    private static void putEntry(ZipArchiveOutputStream out, String name, byte[] data) throws IOException {
        ZipArchiveEntry entry = new ZipArchiveEntry(name);
        out.putArchiveEntry(entry);
        out.write(data);
        out.closeArchiveEntry();
    }
}
