package com.cookly.media.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.config.OpenApiConfig;
import com.cookly.media.dto.MediaUploadResponse;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.security.MediaRateLimitGuard;
import com.cookly.media.service.MediaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Authenticated media upload and staged cleanup endpoints.
 * Derives actor identity and roles strictly from {@link CooklyUserPrincipal}, validates multipart cardinality,
 * enforces distributed rate limiting, and delegates durable Cloudinary staging to {@link MediaService}.
 */
@RestController
@RequestMapping("/api/v1/media")
@Validated
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Media",
        description = "Authenticated multipart image upload staging and staged-asset discard endpoints"
)
public class MediaController {

    private final MediaService mediaService;
    private final MediaRateLimitGuard mediaRateLimitGuard;

    public MediaController(MediaService mediaService, MediaRateLimitGuard mediaRateLimitGuard) {
        this.mediaService = Objects.requireNonNull(mediaService, "mediaService must not be null");
        this.mediaRateLimitGuard = Objects.requireNonNull(mediaRateLimitGuard, "mediaRateLimitGuard must not be null");
    }

    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "Upload image asset to staging",
            description = "Uploads a validated raster image (`JPEG`, `PNG`, or static `WebP`; max 5 MB application limit, 4096x4096, 16,777,216 pixels) to Cloudinary using server-generated paths under a durable `UPLOAD_PENDING` -> `STAGED` state machine. `USER` may upload `RECIPE_IMAGE` and `COMMUNITY_POST_IMAGE`; `ADMIN` may upload all scopes including `CATEGORY_IMAGE` and `INGREDIENT_IMAGE`. Protected by distributed per-USER and per-IP rate limiting.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Image validated, uploaded, and persisted in STAGED state"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Missing/empty/corrupt image, unsupported format, MIME mismatch, invalid filename, multiple files, pixel limit exceeded, or invalid scope", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "USER attempting CATEGORY_IMAGE/INGREDIENT_IMAGE or inactive/locked/disabled account", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "413", description = "Uploaded image or multipart request exceeds size limit", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "429",
                    description = "Media upload rate limit exceeded; check Retry-After header",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before retrying", schema = @Schema(type = "integer")),
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Bad gateway from upstream storage provider", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "Media storage provider disabled, misconfigured, timed out, or unavailable", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<MediaUploadResponse>> uploadImage(
            @Parameter(
                    description = "Single raster image file (`image/jpeg`, `image/png`, `image/webp`; max 5 MB)",
                    required = true,
                    content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE, schema = @Schema(type = "string", format = "binary"))
            )
            @RequestPart("file") MultipartFile file,
            @Parameter(
                    description = "Target asset domain scope (`RECIPE_IMAGE` and `COMMUNITY_POST_IMAGE` for USER/ADMIN; `CATEGORY_IMAGE` and `INGREDIENT_IMAGE` for ADMIN only)",
                    required = true,
                    schema = @Schema(implementation = MediaAssetScope.class)
            )
            @RequestParam("scope") String rawScope,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        CooklyUserPrincipal activePrincipal = requireActivePrincipal(principal);
        ensureSingleMultipartFile(httpRequest);
        MediaAssetScope scope = parseScope(rawScope);
        mediaRateLimitGuard.guardUpload(activePrincipal.getId(), httpRequest);

        MediaUploadResponse uploaded = mediaService.uploadStaged(
                activePrincipal.getId(),
                hasAdminRole(activePrincipal),
                scope,
                file
        );
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/v1/media/images/staged/{assetId}")
                .buildAndExpand(uploaded.assetId())
                .toUri();
        return ResponseEntity.created(location)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("Media image uploaded successfully", uploaded));
    }

    @DeleteMapping("/images/staged/{assetId}")
    @Operation(
            summary = "Discard a staged image asset",
            description = "Deletes an unattached `STAGED` media asset owned by the caller (or any `STAGED` asset for `ADMIN`). Commits `DELETE_PENDING` before invoking external provider destruction outside transactions, marks `DELETED` upon `ok`/`not found`, retains `DELETE_PENDING` on upstream failures, and rejects `ATTACHED` assets with HTTP 409.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Staged asset deleted (or already DELETED idempotently)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid asset UUID", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid Bearer JWT", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Caller is not the owner and lacks ROLE_ADMIN, or account is not active", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Media asset not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Asset is ATTACHED, UPLOAD_PENDING, DELETE_PENDING, or DELETE_FAILED", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "502", description = "Bad gateway from upstream storage provider", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "Upstream delete failed or provider disabled; asset retained in DELETE_PENDING", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<Void>> discardStagedImage(
            @Parameter(description = "Media asset UUID", required = true)
            @PathVariable UUID assetId,
            @Parameter(hidden = true)
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        CooklyUserPrincipal activePrincipal = requireActivePrincipal(principal);
        mediaService.discardStagedAsset(activePrincipal.getId(), hasAdminRole(activePrincipal), assetId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("Staged media asset deleted"));
    }

    private static CooklyUserPrincipal requireActivePrincipal(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (!principal.isActiveAccount()) {
            throw new ForbiddenException("ACCOUNT_NOT_ACTIVE", "User account is not active");
        }
        return principal;
    }

    private static boolean hasAdminRole(CooklyUserPrincipal principal) {
        return principal.getAuthorities()
                .stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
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
                        "MEDIA_MULTIPLE_FILES_NOT_ALLOWED",
                        "Only a single image file may be uploaded per request"
                );
            }
        }
    }

    private static MediaAssetScope parseScope(String rawScope) {
        if (rawScope == null || rawScope.isBlank()) {
            throw new BadRequestException("INVALID_MEDIA_SCOPE", "Media upload scope is required");
        }
        try {
            return MediaAssetScope.valueOf(rawScope.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "INVALID_MEDIA_SCOPE",
                    "Invalid media scope; permitted values are RECIPE_IMAGE, CATEGORY_IMAGE, INGREDIENT_IMAGE, COMMUNITY_POST_IMAGE"
            );
        }
    }
}
