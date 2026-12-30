package com.cookly.recipeimport;

import com.cookly.auth.security.JwtProperties;
import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.service.CategoryService;
import com.cookly.recipeimport.excel.RecipeImportWorkbookSchema;
import com.cookly.recipeimport.repository.ImportBatchRepository;
import com.cookly.recipeimport.storage.ImportArchiveStorage;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies distributed PostgreSQL token-bucket rate limiting (429 + Retry-After) on
 * {@code POST /api/v1/admin/imports/preview} and {@code POST /api/v1/admin/imports/{batchId}/confirm}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.security.rate-limit.enabled=true",
        "app.security.rate-limit.hmac-secret=Y29va2x5LXRlc3Qtb25seS1yYXRlLWxpbWl0LWhtYWMta2V5LTIwMjYtMzJieXRlcyE=",
        "app.security.rate-limit.policies.import-preview-user.capacity=2",
        "app.security.rate-limit.policies.import-preview-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.import-preview-user.cooldown-seconds=0",
        "app.security.rate-limit.policies.import-preview-ip.capacity=10",
        "app.security.rate-limit.policies.import-preview-ip.refill-rate-per-second=0.1",
        "app.security.rate-limit.policies.import-confirm-user.capacity=1",
        "app.security.rate-limit.policies.import-confirm-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.import-confirm-user.cooldown-seconds=0",
        "app.security.rate-limit.policies.import-confirm-ip.capacity=10",
        "app.security.rate-limit.policies.import-confirm-ip.refill-rate-per-second=0.1"
})
class RecipeImportRateLimitPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private ImportBatchRepository importBatchRepository;

    @Autowired
    private ImportArchiveStorage importArchiveStorage;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdBatchIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdCategoryIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM rate_limit_buckets");
            for (UUID batchId : createdBatchIds) {
                importBatchRepository.findById(batchId).ifPresent(b -> {
                    if (b.getStagingArchiveKey() != null) {
                        importArchiveStorage.deleteIfExists(b.getStagingArchiveKey());
                    }
                });
                jdbcTemplate.update("DELETE FROM import_batch_items WHERE batch_id = ?", batchId);
                jdbcTemplate.update("DELETE FROM import_batches WHERE id = ?", batchId);
            }
            for (UUID catId : createdCategoryIds) {
                jdbcTemplate.update("DELETE FROM categories WHERE id = ?", catId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdBatchIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldThrottleImportPreviewAndConfirmRequestsWithRetryAfterHeader() throws Exception {
        UserResponse admin = userService.createUser(new CreateUserRequest(
                "wp04c.rl." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn",
                null,
                "Str0ng!Pass#2026",
                "Admin RL"
        ));
        userService.assignRole(admin.id(), RoleName.ADMIN);
        createdUserIds.add(admin.id());
        String adminToken = issueToken(admin.id());

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        CategoryResponse cat = categoryService.create(new CreateCategoryRequest("CAT_RL_" + suffix, "Cat RL " + suffix, null, null, null, null, 0, true));
        createdCategoryIds.add(cat.id());

        byte[] invalidZip = createMinimalZip(cat.code());

        // 1 & 2 succeed (capacity = 2)
        MvcResult first = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "p1.zip", "application/zip", invalidZip))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        UUID batchId = UUID.fromString(objectMapper.readTree(first.getResponse().getContentAsString()).path("data").path("batchId").asString());
        createdBatchIds.add(batchId);

        MvcResult second = mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "p2.zip", "application/zip", invalidZip))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        createdBatchIds.add(UUID.fromString(objectMapper.readTree(second.getResponse().getContentAsString()).path("data").path("batchId").asString()));

        // 3rd preview exceeds bucket -> 429 + Retry-After
        mockMvc.perform(multipart("/api/v1/admin/imports/preview")
                        .file(new MockMultipartFile("file", "p3.zip", "application/zip", invalidZip))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        // 1st confirm call consumes token (capacity = 1, fails validation at 422 after guard check)
        mockMvc.perform(post("/api/v1/admin/imports/" + batchId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isUnprocessableContent());

        // 2nd confirm call throttled -> 429 + Retry-After
        mockMvc.perform(post("/api/v1/admin/imports/" + batchId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));
    }

    private String issueToken(UUID userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(jwtProperties.getIssuer())
                .audience().add(jwtProperties.getAudience()).and()
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .claim("auth_version", 0L)
                .claim("roles", List.of("ADMIN"))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(900)))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.getSecret())))
                .compact();
    }

    private static byte[] createMinimalZip(String catCode) throws IOException {
        byte[] xlsxBytes;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            writeHeadersAndRow(wb, RecipeImportWorkbookSchema.SHEET_RECIPES, RecipeImportWorkbookSchema.RECIPES_HEADERS,
                    List.of("RL_DISH", "Dish", "", "Summary", "", catCode, "EASY", "5", "5", "1", "", "", "", "", "", "", "DRAFT"));
            writeHeadersAndRow(wb, RecipeImportWorkbookSchema.SHEET_INGREDIENTS, RecipeImportWorkbookSchema.INGREDIENTS_HEADERS, List.of());
            writeHeadersAndRow(wb, RecipeImportWorkbookSchema.SHEET_COOKING_STEPS, RecipeImportWorkbookSchema.COOKING_STEPS_HEADERS, List.of());
            writeHeadersAndRow(wb, RecipeImportWorkbookSchema.SHEET_RECIPE_IMAGES, RecipeImportWorkbookSchema.RECIPE_IMAGES_HEADERS, List.of());
            wb.write(out);
            xlsxBytes = out.toByteArray();
        }
        ByteArrayOutputStream zipOut = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipOut)) {
            zos.putNextEntry(new ZipEntry(RecipeImportWorkbookSchema.EXPECTED_WORKBOOK_FILENAME));
            zos.write(xlsxBytes);
            zos.closeEntry();
        }
        return zipOut.toByteArray();
    }

    private static void writeHeadersAndRow(XSSFWorkbook wb, String name, List<String> headers, List<String> rowValues) {
        Sheet sheet = wb.createSheet(name);
        Row header = sheet.createRow(0);
        for (int i = 0; i < headers.size(); i++) {
            header.createCell(i).setCellValue(headers.get(i));
        }
        if (!rowValues.isEmpty()) {
            Row r = sheet.createRow(1);
            for (int i = 0; i < rowValues.size(); i++) {
                r.createCell(i).setCellValue(rowValues.get(i));
            }
        }
    }
}
