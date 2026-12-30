package com.cookly.recipeimport.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.recipeimport.dto.ImportBatchDetailResponse;
import com.cookly.recipeimport.dto.ImportBatchSummaryResponse;
import com.cookly.recipeimport.entity.ImportBatchStatus;
import com.cookly.recipeimport.excel.RecipeImportTemplateService;
import com.cookly.recipeimport.excel.RecipeImportWorkbookSchema;
import com.cookly.recipeimport.model.ImportBatchResultPayload;
import com.cookly.recipeimport.security.RecipeImportRateLimitGuard;
import com.cookly.recipeimport.service.RecipeImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Administrative (ROLE_ADMIN) bulk ZIP/Excel recipe import endpoints supporting
 * template download, 2-phase Preview & Confirm, cancellation, and batch audit history.
 */
@RestController
@RequestMapping("/api/v1/admin/imports")
@Validated
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Admin Recipe Imports",
        description = "Administrative (ROLE_ADMIN) bulk ZIP/Excel 4-sheet recipe import workflow"
)
public class AdminRecipeImportController {

    private static final MediaType XLSX_MEDIA_TYPE = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    );
    private static final Sort DEFAULT_SORT = RecipeImportService.DEFAULT_HISTORY_SORT;
    private static final Set<String> ALLOWED_SORT_FIELDS = RecipeImportService.ALLOWED_HISTORY_SORT_FIELDS;

    private final RecipeImportTemplateService templateService;
    private final RecipeImportService recipeImportService;
    private final RecipeImportRateLimitGuard rateLimitGuard;

    public AdminRecipeImportController(
            RecipeImportTemplateService templateService,
            RecipeImportService recipeImportService,
            RecipeImportRateLimitGuard rateLimitGuard
    ) {
        this.templateService = templateService;
        this.recipeImportService = recipeImportService;
        this.rateLimitGuard = rateLimitGuard;
    }

    @GetMapping("/template")
    @Operation(
            summary = "Download 4-sheet Excel recipe import template (Admin)",
            description = "Downloads the official `cookly_recipes_template.xlsx` file matching `docs/IMPORT_TEMPLATE_GUIDE.md` (`Recipes`, `Ingredients`, `CookingSteps`, `RecipeImages`) with literal sample rows and zero formulas/macros.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Official 4-sheet Excel template generated",
                    headers = @Header(name = HttpHeaders.CONTENT_DISPOSITION, description = "Attachment filename for download")
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<byte[]> downloadTemplate(
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        requireActiveAdminPrincipal(principal);
        byte[] bytes = templateService.generateTemplateWorkbook();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(XLSX_MEDIA_TYPE);
        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename(RecipeImportWorkbookSchema.TEMPLATE_DOWNLOAD_FILENAME, StandardCharsets.UTF_8)
                        .build()
        );
        headers.setContentLength(bytes.length);
        headers.set("X-Content-Type-Options", "nosniff");
        headers.setCacheControl(CacheControl.noStore());
        headers.setPragma("no-cache");
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "Upload and validate ZIP import package (Phase 1 Preview)",
            description = "Accepts a single `file` multipart `.zip` containing `cookly_recipes.xlsx` and `images/*`. Performs strict ZIP/OOXML security scanning, 4-sheet relational validation, catalog lookup, local raster image verification without Cloudinary uploads, and creates an auditable `PREVIEWED` or `PREVIEW_FAILED` batch.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Archive parsed and preview batch created"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid ZIP/XLSX security check, formulas/macros/XXE, missing part, or multiple files", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "413", description = "Archive, decompressed entry, total size, or row count exceeds safety bounds", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Missing required sheet, missing required column, unsupported legacy column, or empty Recipes sheet", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "429",
                    description = "Rate limit exceeded; check Retry-After header in seconds (RATE_LIMIT_EXCEEDED)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before retrying", schema = @Schema(type = "integer")),
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    public ResponseEntity<ApiResponse<ImportBatchDetailResponse>> previewImport(
            @Parameter(
                    description = "Single `.zip` archive containing `cookly_recipes.xlsx` and `images/`",
                    required = true,
                    content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE, schema = @Schema(type = "string", format = "binary"))
            )
            @RequestPart("file") MultipartFile file,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        CooklyUserPrincipal activeAdmin = requireActiveAdminPrincipal(principal);
        ensureSingleMultipartFile(httpRequest);
        rateLimitGuard.guardPreview(activeAdmin.getId(), httpRequest);

        ImportBatchDetailResponse response = recipeImportService.previewImport(activeAdmin.getId(), file);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("Import archive preview completed", response));
    }

    @PostMapping("/{batchId}/confirm")
    @Operation(
            summary = "Confirm and execute a validated import batch (Phase 2)",
            description = "Idempotently executes an error-free `PREVIEWED` batch: acquires an exclusive fenced confirm lease (`confirmAttemptId`), uploads images via MediaService outside DB transactions, atomically commits CREATE/UPDATE recipes in `DRAFT` or `PENDING_REVIEW` with `IMPORT_CREATE`/`IMPORT_UPDATE` moderation logs, and cleans up staged assets on rollback.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Import batch committed (or replayed idempotently)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Import batch not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Batch cancelled/expired/failed, concurrent confirm in progress, or target recipe version/soft-delete conflict", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Batch has validation errors or targets an archived recipe", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "429",
                    description = "Rate limit exceeded; check Retry-After header in seconds (RATE_LIMIT_EXCEEDED)",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before retrying", schema = @Schema(type = "integer")),
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Upstream media storage gateway failure", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "Media storage unavailable or disabled during confirm upload", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ImportBatchResultPayload>> confirmImport(
            @Parameter(description = "Import batch UUID", required = true)
            @PathVariable UUID batchId,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        CooklyUserPrincipal activeAdmin = requireActiveAdminPrincipal(principal);
        rateLimitGuard.guardConfirm(activeAdmin.getId(), httpRequest);

        ImportBatchResultPayload result = recipeImportService.confirmImport(batchId, activeAdmin.getId());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("Import batch confirmed successfully", result));
    }

    @DeleteMapping("/{batchId}")
    @Operation(
            summary = "Cancel an unconfirmed import batch and discard staging archive",
            description = "Cancels a `PREVIEWED` or `PREVIEW_FAILED` import batch and deletes its staged ZIP package from private storage if present. Rejects `COMPLETED` and active `CONFIRMING` batches with HTTP 409.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Import batch cancelled"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Import batch not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Batch already completed, expired, failed, or currently confirming", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ImportBatchDetailResponse>> cancelImport(
            @Parameter(description = "Import batch UUID", required = true)
            @PathVariable UUID batchId,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        CooklyUserPrincipal activeAdmin = requireActiveAdminPrincipal(principal);
        ImportBatchDetailResponse response = recipeImportService.cancelBatch(batchId, activeAdmin.getId());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("Import batch cancelled successfully", response));
    }

    @GetMapping
    @Operation(
            summary = "List bulk recipe import batches (Admin)",
            description = "Returns paginated import batch history sorted by newest first, optionally filtered by status.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Import batches retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid status filter or sort/page parameter", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<ImportBatchSummaryResponse>>> listBatches(
            @Parameter(description = "Optional batch status filter")
            @RequestParam(required = false) ImportBatchStatus status,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..100)", example = "20")
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = PaginationUtils.MAX_PAGE_SIZE, message = "Page size must not exceed " + PaginationUtils.MAX_PAGE_SIZE)
            int size,
            HttpServletRequest request
    ) {
        Sort sort = PaginationUtils.parseSort(
                request.getParameterValues("sort"),
                DEFAULT_SORT,
                ALLOWED_SORT_FIELDS,
                "import batch"
        );
        Page<ImportBatchSummaryResponse> result = recipeImportService.listBatches(
                status,
                PageRequest.of(page, size, sort)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Import batches retrieved successfully",
                result.getContent(),
                PageMeta.from(result)
        ));
    }

    @GetMapping("/{batchId}")
    @Operation(
            summary = "Get detailed status and item breakdown of an import batch (Admin)",
            description = "Retrieves full batch state, item-level validation diagnostics, and completion result summary.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Import batch detail retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid batch UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Authenticated user lacks ROLE_ADMIN", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Import batch not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ImportBatchDetailResponse>> getBatchDetail(
            @Parameter(description = "Import batch UUID", required = true)
            @PathVariable UUID batchId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Import batch detail retrieved successfully",
                recipeImportService.getBatchDetail(batchId)
        ));
    }

    private static CooklyUserPrincipal requireActiveAdminPrincipal(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (!principal.isActiveAccount()) {
            throw new ForbiddenException("ACCOUNT_NOT_ACTIVE", "Administrator account is not active");
        }
        boolean hasAdmin = principal.getAuthorities()
                .stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        if (!hasAdmin) {
            throw new ForbiddenException("ADMIN_ROLE_REQUIRED", "Administrator privileges are required");
        }
        return principal;
    }

    private static void ensureSingleMultipartFile(HttpServletRequest request) {
        if (request instanceof MultipartHttpServletRequest multipartRequest) {
            int totalFiles = multipartRequest.getMultiFileMap()
                    .values()
                    .stream()
                    .filter(Objects::nonNull)
                    .mapToInt(List::size)
                    .sum();
            if (totalFiles > 1) {
                throw new BadRequestException(
                        "IMPORT_MULTIPLE_FILES_NOT_ALLOWED",
                        "Only a single import ZIP file may be uploaded per request"
                );
            }
        }
    }
}
