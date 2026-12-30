package com.cookly.recipeimport.storage;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.PayloadTooLargeException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.recipeimport.config.RecipeImportConfiguration;
import com.cookly.recipeimport.config.RecipeImportProperties;
import com.cookly.recipeimport.excel.RecipeImportTemplateService;
import com.cookly.recipeimport.excel.RecipeImportWorkbookSchema;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies official 4-sheet Excel template conformance, private archive storage isolation/integrity,
 * and production fail-closed import configuration guards.
 */
class RecipeImportTemplateAndStorageUnitTest {

    @TempDir
    Path tempDir;

    @Test
    void generatedTemplateMatchesCanonicalFourSheetsHeadersAndSecurityRules() throws Exception {
        RecipeImportTemplateService templateService = new RecipeImportTemplateService();
        byte[] bytes = templateService.generateTemplateWorkbook();

        assertThat(bytes).isNotEmpty();

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(workbook.isMacroEnabled()).isFalse();
            assertThat(workbook.getExternalLinksTable()).isEmpty();
            assertThat(workbook.getNumberOfSheets()).isEqualTo(4);

            assertSheetHeaders(workbook.getSheetAt(0), RecipeImportWorkbookSchema.SHEET_RECIPES, RecipeImportWorkbookSchema.RECIPES_HEADERS);
            assertSheetHeaders(workbook.getSheetAt(1), RecipeImportWorkbookSchema.SHEET_INGREDIENTS, RecipeImportWorkbookSchema.INGREDIENTS_HEADERS);
            assertSheetHeaders(workbook.getSheetAt(2), RecipeImportWorkbookSchema.SHEET_COOKING_STEPS, RecipeImportWorkbookSchema.COOKING_STEPS_HEADERS);
            assertSheetHeaders(workbook.getSheetAt(3), RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES, RecipeImportWorkbookSchema.RECIPE_IMAGES_HEADERS);

            // Ensure zero formulas exist anywhere in the generated template
            for (int s = 0; s < workbook.getNumberOfSheets(); s++) {
                Sheet sheet = workbook.getSheetAt(s);
                for (Row row : sheet) {
                    for (Cell cell : row) {
                        assertThat(cell.getCellType()).isNotEqualTo(CellType.FORMULA);
                    }
                }
            }
        }
    }

    @Test
    void localArchiveStorageUsesRandomUuidKeysVerifiesIntegrityAndBlocksTraversal() throws Exception {
        RecipeImportProperties properties = new RecipeImportProperties();
        Path stagingRoot = tempDir.resolve("private-staging");
        properties.setStagingDir(stagingRoot.toString());

        LocalImportArchiveStorage storage = new LocalImportArchiveStorage(properties);
        byte[] payload = "PK\u0003\u0004synthetic-zip-content".getBytes(StandardCharsets.UTF_8);

        StoredImportArchive stored = storage.store(payload);
        assertThat(stored.storageKey()).matches("^[0-9a-f-]{36}\\.zip$");
        assertThat(stored.sizeBytes()).isEqualTo(payload.length);
        assertThat(Files.exists(stagingRoot.resolve(stored.storageKey()))).isTrue();

        byte[] loaded = storage.loadVerified(stored.storageKey(), stored.sha256Hex(), stored.sizeBytes());
        assertThat(loaded).isEqualTo(payload);

        // Tamper stored archive on disk and confirm fail-closed integrity rejection
        Files.write(stagingRoot.resolve(stored.storageKey()), "PK\u0003\u0004tampered!!-content".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> storage.loadVerified(stored.storageKey(), stored.sha256Hex(), stored.sizeBytes()))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_ARCHIVE_INTEGRITY_FAILED");

        // Block malicious traversal / malformed keys
        assertThatThrownBy(() -> storage.loadVerified("../escape.zip", stored.sha256Hex(), stored.sizeBytes()))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_STAGING_KEY_INVALID");

        storage.deleteIfExists(stored.storageKey());
        assertThat(Files.exists(stagingRoot.resolve(stored.storageKey()))).isFalse();
        assertThat(Files.isDirectory(stagingRoot)).isTrue();

        assertThatThrownBy(() -> storage.loadVerified(stored.storageKey(), stored.sha256Hex(), stored.sizeBytes()))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "IMPORT_STAGING_ARCHIVE_UNAVAILABLE");

        assertThatThrownBy(() -> storage.store(new byte[0]))
                .isInstanceOf(BadRequestException.class);

        properties.getZip().setMaxCompressedBytes(10);
        assertThatThrownBy(() -> storage.store(payload))
                .isInstanceOf(PayloadTooLargeException.class);
    }

    @Test
    void importPropertiesFailClosedInProductionWithoutDurableStorageTempPathCleanupOrWebRoot() {
        Path persistentStaging = Path.of("").toAbsolutePath().resolve("var-cookly-import-staging-test").normalize();

        // Dev/test profile remains convenient with default java.io.tmpdir
        RecipeImportProperties devProps = new RecipeImportProperties();
        assertThatCode(() -> devProps.validateConfiguration(false)).doesNotThrowAnyException();

        // Prod rejects default java.io.tmpdir cleanly without leaking host filesystem paths
        RecipeImportProperties prodDefaultTmp = new RecipeImportProperties();
        assertThatThrownBy(() -> prodDefaultTmp.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("java.io.tmpdir")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(prodDefaultTmp.resolveNormalizedStagingPath().toString()));

        // Prod rejects JUnit/ephemeral @TempDir even if writable & confirmed
        RecipeImportProperties prodTempDir = new RecipeImportProperties();
        prodTempDir.setStagingDir(tempDir.resolve("writable-temp-dir").toString());
        prodTempDir.getStorage().setDurableStorageConfirmed(true);
        assertThatThrownBy(() -> prodTempDir.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("java.io.tmpdir")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(tempDir.toString()));

        // Prod rejects explicit /tmp path
        RecipeImportProperties prodSlashTmp = new RecipeImportProperties();
        prodSlashTmp.setStagingDir(persistentStaging.getRoot().resolve("tmp").resolve("cookly").toString());
        prodSlashTmp.getStorage().setDurableStorageConfirmed(true);
        assertThatThrownBy(() -> prodSlashTmp.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ephemeral temp directories");

        // Prod rejects relative path
        RecipeImportProperties prodRelative = new RecipeImportProperties();
        prodRelative.setStagingDir("./relative-staging");
        prodRelative.getStorage().setDurableStorageConfirmed(true);
        assertThatThrownBy(() -> prodRelative.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("absolute path")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain("./relative-staging"));

        // Prod rejects persistent absolute path if durable-storage-confirmed is false
        RecipeImportProperties unconfirmedProd = new RecipeImportProperties();
        unconfirmedProd.setStagingDir(persistentStaging.toString());
        assertThatThrownBy(() -> unconfirmedProd.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_IMPORT_DURABLE_STORAGE_CONFIRMED")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(persistentStaging.toString()));

        // Valid persistent prod config succeeds
        unconfirmedProd.getStorage().setDurableStorageConfirmed(true);
        assertThatCode(() -> unconfirmedProd.validateConfiguration(true)).doesNotThrowAnyException();

        // Prod rejects cleanup disabled
        unconfirmedProd.getCleanup().setEnabled(false);
        assertThatThrownBy(() -> unconfirmedProd.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_IMPORT_CLEANUP_ENABLED");

        // Prod rejects web-served directories without leaking host path
        unconfirmedProd.getCleanup().setEnabled(true);
        Path webServedPath = persistentStaging.resolve("src/main/resources/static/uploads");
        unconfirmedProd.setStagingDir(webServedPath.toString());
        assertThatThrownBy(() -> unconfirmedProd.validateConfiguration(true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outside web-served directories")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(persistentStaging.toString()));
    }

    @Test
    void importConfigurationBeanFailsContextStartupInProdWhenPersistentStorageNotConfirmed() {
        Path persistentStaging = Path.of("").toAbsolutePath().resolve("var-cookly-import-staging-ctx").normalize();
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(RecipeImportConfiguration.class)
                .withPropertyValues("spring.profiles.active=prod");

        runner.run(context -> {
            assertThat(context).hasFailed();
            Throwable startupError = context.getStartupFailure();
            assertThat(startupError).hasRootCauseInstanceOf(IllegalStateException.class);
        });

        new ApplicationContextRunner()
                .withUserConfiguration(RecipeImportConfiguration.class)
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "app.import.staging-dir=" + persistentStaging.toString(),
                        "app.import.storage.durable-storage-confirmed=true",
                        "app.import.cleanup.enabled=true"
                )
                .run(context -> assertThat(context).hasNotFailed());
    }

    private static void assertSheetHeaders(Sheet sheet, String expectedName, List<String> expectedHeaders) {
        assertThat(sheet.getSheetName()).isEqualTo(expectedName);
        Row header = sheet.getRow(0);
        List<String> actual = new ArrayList<>();
        for (int c = 0; c < expectedHeaders.size(); c++) {
            actual.add(header.getCell(c).getStringCellValue());
        }
        assertThat(actual).containsExactlyElementsOf(expectedHeaders);
        assertThat(actual).doesNotContain("sugar_g", "sodium_mg", "serving_unit");
    }
}
