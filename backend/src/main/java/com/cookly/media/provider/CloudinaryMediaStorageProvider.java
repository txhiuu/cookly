package com.cookly.media.provider;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import com.cloudinary.utils.ObjectUtils;
import com.cookly.media.config.CloudinaryFolderMode;
import com.cookly.media.config.MediaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Cloudinary-backed {@link MediaStorageProvider} using {@code cloudinary-http5}.
 * Enforces {@code resource_type=image}, {@code overwrite=false}, server-generated paths under
 * the configured root folder, HTTPS-only {@code secure_url}, and secret-free error handling.
 */
@Component
@ConditionalOnProperty(prefix = "app.media", name = "enabled", havingValue = "true")
public class CloudinaryMediaStorageProvider implements MediaStorageProvider {

    private static final Logger log = LoggerFactory.getLogger(CloudinaryMediaStorageProvider.class);

    private static final Pattern SAFE_FOLDER_SEGMENT = Pattern.compile("^[a-z0-9][a-z0-9_-]*$");
    private static final Pattern SAFE_LEAF_PUBLIC_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,127}$");
    private static final Pattern SAFE_FULL_PUBLIC_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9/_-]{0,254}$");
    private static final Pattern SIGNATURE_SCRUB_PATTERN =
            Pattern.compile("(?i)(api_secret|api_key|signature)=[^&\\s,]+");
    private static final Pattern CLOUDINARY_URI_SCRUB_PATTERN =
            Pattern.compile("(?i)cloudinary://[^\\s]+");

    private static final String SAFE_UPLOAD_FILENAME = "image";
    private static final String INCOMING_STRIP_METADATA_TRANSFORMATION =
            new Transformation<>().flags("force_strip").generate();

    private final Cloudinary cloudinary;
    private final MediaProperties mediaProperties;

    public CloudinaryMediaStorageProvider(Cloudinary cloudinary, MediaProperties mediaProperties) {
        this.cloudinary = Objects.requireNonNull(cloudinary, "cloudinary must not be null");
        this.mediaProperties = Objects.requireNonNull(mediaProperties, "mediaProperties must not be null");
    }

    @Override
    public MediaUploadResult uploadImage(byte[] imageBytes, String folder, String leafPublicId) {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new MediaStorageException(
                    MediaStorageErrorKind.INVALID_REQUEST,
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_UPLOAD_EMPTY_BYTES",
                    "Image bytes must not be empty"
            );
        }

        CloudinaryFolderMode folderMode = mediaProperties.getCloudinary() != null
                ? mediaProperties.getCloudinary().getFolderMode()
                : null;
        if (folderMode == null) {
            throw new MediaStorageException(
                    MediaStorageErrorKind.INVALID_CONFIGURATION,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "MEDIA_STORAGE_CONFIG_ERROR",
                    "Cloudinary folder mode is not configured"
            );
        }

        String validatedFolder = validateTargetFolder(folder);
        String validatedLeafId = validateLeafPublicId(leafPublicId);
        String expectedFullPublicId = validatedFolder + "/" + validatedLeafId;

        Map<String, Object> options = buildUploadOptions(folderMode, validatedFolder, validatedLeafId, expectedFullPublicId);

        final Map<?, ?> rawResult;
        try {
            rawResult = cloudinary.uploader().upload(imageBytes, options);
        } catch (IllegalArgumentException ex) {
            throw mapInvalidConfigException("upload", ex);
        } catch (SocketTimeoutException ex) {
            throw mapTimeoutException("upload", expectedFullPublicId, ex);
        } catch (IOException ex) {
            throw mapIoException("upload", expectedFullPublicId, ex);
        } catch (RuntimeException ex) {
            throw mapRuntimeException("upload", expectedFullPublicId, ex);
        }

        if (rawResult == null) {
            throw unexpectedResponse("upload", "Provider returned a null upload response");
        }
        throwIfStructuredError("upload", expectedFullPublicId, rawResult);

        return parseUploadResult(rawResult, expectedFullPublicId, folderMode, validatedFolder);
    }

    private static Map<String, Object> buildUploadOptions(
            CloudinaryFolderMode folderMode,
            String validatedFolder,
            String validatedLeafId,
            String expectedFullPublicId
    ) {
        if (folderMode == CloudinaryFolderMode.DYNAMIC) {
            return ObjectUtils.asMap(
                    "resource_type", "image",
                    "asset_folder", validatedFolder,
                    "public_id", expectedFullPublicId,
                    "transformation", INCOMING_STRIP_METADATA_TRANSFORMATION,
                    "overwrite", Boolean.FALSE,
                    "use_filename", Boolean.FALSE,
                    "unique_filename", Boolean.FALSE,
                    "filename", SAFE_UPLOAD_FILENAME,
                    "return_error", Boolean.TRUE
            );
        }
        return ObjectUtils.asMap(
                "resource_type", "image",
                "folder", validatedFolder,
                "public_id", validatedLeafId,
                "transformation", INCOMING_STRIP_METADATA_TRANSFORMATION,
                "overwrite", Boolean.FALSE,
                "use_filename", Boolean.FALSE,
                "unique_filename", Boolean.FALSE,
                "filename", SAFE_UPLOAD_FILENAME,
                "return_error", Boolean.TRUE
        );
    }

    @Override
    public MediaDeleteResult destroyImage(String publicId) {
        String validatedPublicId = validateFullPublicId(publicId);

        Map<String, Object> options = ObjectUtils.asMap(
                "resource_type", "image",
                "invalidate", Boolean.TRUE,
                "return_error", Boolean.TRUE
        );

        final Map<?, ?> rawResult;
        try {
            rawResult = cloudinary.uploader().destroy(validatedPublicId, options);
        } catch (IllegalArgumentException ex) {
            throw mapInvalidConfigException("destroy", ex);
        } catch (SocketTimeoutException ex) {
            throw mapTimeoutException("destroy", validatedPublicId, ex);
        } catch (IOException ex) {
            throw mapIoException("destroy", validatedPublicId, ex);
        } catch (RuntimeException ex) {
            throw mapRuntimeException("destroy", validatedPublicId, ex);
        }

        if (rawResult == null) {
            throw unexpectedResponse("destroy", "Provider returned a null delete response");
        }
        throwIfStructuredError("destroy", validatedPublicId, rawResult);

        String resultValue = asTrimmedString(rawResult.get("result"));
        if ("ok".equalsIgnoreCase(resultValue)) {
            return new MediaDeleteResult(validatedPublicId, true, false, "ok");
        }
        if ("not found".equalsIgnoreCase(resultValue)) {
            return new MediaDeleteResult(validatedPublicId, false, true, "not found");
        }

        throw unexpectedResponse(
                "destroy",
                "Unexpected destroy result status from media provider"
        );
    }

    private MediaUploadResult parseUploadResult(
            Map<?, ?> rawResult,
            String expectedFullPublicId,
            CloudinaryFolderMode folderMode,
            String expectedFolder
    ) {
        String returnedPublicId = asTrimmedString(rawResult.get("public_id"));
        String secureUrl = asTrimmedString(rawResult.get("secure_url"));
        String format = asTrimmedString(rawResult.get("format"));
        Integer width = asPositiveInt(rawResult.get("width"));
        Integer height = asPositiveInt(rawResult.get("height"));
        Long bytes = asPositiveLong(rawResult.get("bytes"));

        if (returnedPublicId == null || !expectedFullPublicId.equals(returnedPublicId)) {
            String safeReportedPublicId = sanitizeReportedPublicId(returnedPublicId);
            log.warn(
                    "Cloudinary upload public_id mismatch: expectedPublicId={}, reportedPresent={}",
                    expectedFullPublicId,
                    safeReportedPublicId != null
            );
            throw new MediaPublicIdMismatchException("upload", expectedFullPublicId, safeReportedPublicId);
        }
        if (folderMode == CloudinaryFolderMode.DYNAMIC) {
            String returnedAssetFolder = asTrimmedString(rawResult.get("asset_folder"));
            if (returnedAssetFolder != null && !expectedFolder.equalsIgnoreCase(returnedAssetFolder)) {
                throw unexpectedResponse("upload", "Provider returned mismatched asset_folder");
            }
        }
        if (secureUrl == null || !secureUrl.toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw unexpectedResponse("upload", "Provider did not return a valid HTTPS secure_url");
        }
        if (format == null) {
            throw unexpectedResponse("upload", "Provider response is missing image format");
        }
        if (width == null || height == null || bytes == null) {
            throw unexpectedResponse("upload", "Provider response is missing positive image dimensions or byte count");
        }
        String returnedResourceType = asTrimmedString(rawResult.get("resource_type"));
        if (returnedResourceType != null && !"image".equalsIgnoreCase(returnedResourceType)) {
            throw unexpectedResponse("upload", "Provider returned non-image resource type");
        }

        return new MediaUploadResult(
                returnedPublicId,
                secureUrl,
                format,
                width,
                height,
                bytes
        );
    }

    private void throwIfStructuredError(String operation, String publicId, Map<?, ?> rawResult) {
        Object errorObj = rawResult.get("error");
        if (errorObj == null) {
            return;
        }
        Integer httpCode = null;
        String rawMessage = null;
        if (errorObj instanceof Map<?, ?> errorMap) {
            Object codeObj = errorMap.get("http_code");
            if (codeObj instanceof Number num) {
                httpCode = num.intValue();
            } else if (codeObj != null) {
                try {
                    httpCode = Integer.parseInt(codeObj.toString().trim());
                } catch (NumberFormatException ignored) {
                    httpCode = null;
                }
            }
            rawMessage = asTrimmedString(errorMap.get("message"));
        } else {
            rawMessage = asTrimmedString(errorObj);
        }

        throw mapHttpError(operation, publicId, httpCode, rawMessage, null);
    }

    private MediaStorageException mapInvalidConfigException(String operation, IllegalArgumentException ex) {
        log.error("Cloudinary SDK configuration error during {}: {}", operation, sanitizeMessage(ex.getMessage()));
        return new MediaStorageException(
                MediaStorageErrorKind.INVALID_CONFIGURATION,
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_CONFIG_ERROR",
                "Media storage configuration is invalid",
                ex
        );
    }

    private MediaStorageException mapTimeoutException(String operation, String publicId, Throwable ex) {
        log.warn("Cloudinary HTTP timeout during {} for publicId={}: {}",
                operation, publicId, sanitizeMessage(ex.getMessage()));
        return new MediaStorageException(
                MediaStorageErrorKind.TIMEOUT,
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_TIMEOUT",
                "Media storage request timed out",
                ex
        );
    }

    private MediaStorageException mapIoException(String operation, String publicId, IOException ex) {
        if (hasCause(ex, SocketTimeoutException.class) || ex instanceof InterruptedIOException) {
            return mapTimeoutException(operation, publicId, ex);
        }
        log.warn("Cloudinary I/O error during {} for publicId={}: {}",
                operation, publicId, sanitizeMessage(ex.getMessage()));
        return new MediaStorageException(
                MediaStorageErrorKind.IO_ERROR,
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_UNAVAILABLE",
                "Media storage transport error occurred",
                ex
        );
    }

    private MediaStorageException mapRuntimeException(String operation, String publicId, RuntimeException ex) {
        if (ex instanceof MediaStorageException mse) {
            return mse;
        }
        if (hasCause(ex, SocketTimeoutException.class)) {
            return mapTimeoutException(operation, publicId, ex);
        }
        if (hasCause(ex, IOException.class)) {
            log.warn("Cloudinary wrapped I/O error during {} for publicId={}: {}",
                    operation, publicId, sanitizeMessage(ex.getMessage()));
            return new MediaStorageException(
                    MediaStorageErrorKind.IO_ERROR,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "MEDIA_STORAGE_UNAVAILABLE",
                    "Media storage transport error occurred",
                    ex
            );
        }

        String msg = ex.getMessage();
        Integer inferredCode = inferHttpStatusFromMessage(msg);
        return mapHttpError(operation, publicId, inferredCode, msg, ex);
    }

    private MediaStorageException mapHttpError(
            String operation,
            String publicId,
            Integer httpCode,
            String rawMessage,
            Throwable cause
    ) {
        String safeDetail = sanitizeMessage(rawMessage);
        String lower = safeDetail.toLowerCase(Locale.ROOT);

        if ((httpCode != null && (httpCode == 401 || httpCode == 403))
                || lower.contains("invalid signature")
                || lower.contains("unknown api_key")
                || lower.contains("must supply api_key")
                || lower.contains("unauthorized")) {
            log.error("Cloudinary authentication failure during {} for publicId={} (httpCode={}): {}",
                    operation, publicId, httpCode, safeDetail);
            return new MediaStorageException(
                    MediaStorageErrorKind.AUTHENTICATION_ERROR,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "MEDIA_STORAGE_AUTH_ERROR",
                    "Media storage authentication failed",
                    cause
            );
        }

        if (httpCode != null && (httpCode == 420 || httpCode == 429) || lower.contains("rate limit")) {
            log.warn("Cloudinary rate limit hit during {} for publicId={} (httpCode={}): {}",
                    operation, publicId, httpCode, safeDetail);
            return new MediaStorageException(
                    MediaStorageErrorKind.RATE_LIMITED,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "MEDIA_STORAGE_RATE_LIMITED",
                    "Media storage rate limit exceeded",
                    cause
            );
        }

        if (httpCode != null && httpCode >= 400 && httpCode < 500) {
            log.warn("Cloudinary rejected {} for publicId={} (httpCode={}): {}",
                    operation, publicId, httpCode, safeDetail);
            return new MediaStorageException(
                    MediaStorageErrorKind.INVALID_REQUEST,
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_STORAGE_BAD_REQUEST",
                    "Media file or upload parameters were rejected by storage provider",
                    cause
            );
        }

        log.warn("Cloudinary upstream error during {} for publicId={} (httpCode={}): {}",
                operation, publicId, httpCode, safeDetail);
        return new MediaStorageException(
                MediaStorageErrorKind.UPSTREAM_SERVER_ERROR,
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_UNAVAILABLE",
                "Media storage provider is temporarily unavailable",
                cause
        );
    }

    private MediaStorageException unexpectedResponse(String operation, String safeMessage) {
        log.warn("Unexpected Cloudinary {} response: {}", operation, safeMessage);
        return new MediaStorageException(
                MediaStorageErrorKind.UNEXPECTED_RESPONSE,
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_INVALID_RESPONSE",
                safeMessage,
                operation,
                null,
                null,
                null
        );
    }

    private String validateTargetFolder(String folder) {
        String root = mediaProperties.getNormalizedRootFolder();
        if (folder == null || folder.isBlank()) {
            throw new MediaStorageException(
                    MediaStorageErrorKind.INVALID_REQUEST,
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_INVALID_FOLDER",
                    "Target folder must not be blank"
            );
        }
        String trimmed = folder.trim();
        if (trimmed.contains("..") || trimmed.contains("//") || trimmed.endsWith("/")
                || (!trimmed.equals(root) && !trimmed.startsWith(root + "/"))) {
            throw new MediaStorageException(
                    MediaStorageErrorKind.INVALID_REQUEST,
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_INVALID_FOLDER",
                    "Target folder must stay within configured root folder"
            );
        }
        String[] segments = trimmed.split("/");
        for (String segment : segments) {
            if (!SAFE_FOLDER_SEGMENT.matcher(segment).matches()) {
                throw new MediaStorageException(
                        MediaStorageErrorKind.INVALID_REQUEST,
                        HttpStatus.BAD_REQUEST,
                        "MEDIA_INVALID_FOLDER",
                        "Target folder contains unsupported characters"
                );
            }
        }
        return trimmed;
    }

    private static String validateLeafPublicId(String leafPublicId) {
        if (leafPublicId == null || leafPublicId.isBlank()) {
            throw new MediaStorageException(
                    MediaStorageErrorKind.INVALID_REQUEST,
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_INVALID_PUBLIC_ID",
                    "Public ID must not be blank"
            );
        }
        String trimmed = leafPublicId.trim();
        if (!SAFE_LEAF_PUBLIC_ID.matcher(trimmed).matches()) {
            throw new MediaStorageException(
                    MediaStorageErrorKind.INVALID_REQUEST,
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_INVALID_PUBLIC_ID",
                    "Server-generated leaf public ID has invalid format"
            );
        }
        return trimmed;
    }

    private static String validateFullPublicId(String publicId) {
        if (publicId == null || publicId.isBlank()) {
            throw new MediaStorageException(
                    MediaStorageErrorKind.INVALID_REQUEST,
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_INVALID_PUBLIC_ID",
                    "Public ID must not be blank"
            );
        }
        String trimmed = publicId.trim();
        if (trimmed.contains("..") || trimmed.contains("//") || trimmed.endsWith("/")
                || !SAFE_FULL_PUBLIC_ID.matcher(trimmed).matches()) {
            throw new MediaStorageException(
                    MediaStorageErrorKind.INVALID_REQUEST,
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_INVALID_PUBLIC_ID",
                    "Invalid media public ID"
            );
        }
        return trimmed;
    }

    private String sanitizeMessage(String raw) {
        if (raw == null || raw.isBlank()) {
            return "none";
        }
        String sanitized = raw;
        MediaProperties.CloudinaryProperties creds = mediaProperties.getCloudinary();
        if (creds != null) {
            if (creds.getApiSecret() != null && !creds.getApiSecret().isBlank()) {
                sanitized = sanitized.replace(creds.getApiSecret().trim(), "[REDACTED]");
            }
            if (creds.getApiKey() != null && !creds.getApiKey().isBlank()) {
                sanitized = sanitized.replace(creds.getApiKey().trim(), "[REDACTED]");
            }
        }
        sanitized = CLOUDINARY_URI_SCRUB_PATTERN.matcher(sanitized).replaceAll("[REDACTED_URI]");
        sanitized = SIGNATURE_SCRUB_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        return sanitized.length() > 300 ? sanitized.substring(0, 300) + "..." : sanitized;
    }

    private String sanitizeReportedPublicId(String rawPublicId) {
        if (rawPublicId == null || rawPublicId.isBlank()) {
            return null;
        }
        String sanitized = rawPublicId
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replace('\t', ' ')
                .replace("\0", "")
                .trim();
        MediaProperties.CloudinaryProperties creds = mediaProperties.getCloudinary();
        if (creds != null) {
            if (creds.getApiSecret() != null && !creds.getApiSecret().isBlank()) {
                sanitized = sanitized.replace(creds.getApiSecret().trim(), "[REDACTED]");
            }
            if (creds.getApiKey() != null && !creds.getApiKey().isBlank()) {
                sanitized = sanitized.replace(creds.getApiKey().trim(), "[REDACTED]");
            }
        }
        sanitized = CLOUDINARY_URI_SCRUB_PATTERN.matcher(sanitized).replaceAll("[REDACTED_URI]");
        sanitized = SIGNATURE_SCRUB_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        if (sanitized.length() > 512) {
            sanitized = sanitized.substring(0, 512);
        }
        return sanitized.isEmpty() ? null : sanitized;
    }

    private static Integer inferHttpStatusFromMessage(String message) {
        if (message == null) {
            return null;
        }
        if (message.contains("status code - 401") || message.contains(" 401 ")) {
            return 401;
        }
        if (message.contains("status code - 403") || message.contains(" 403 ")) {
            return 403;
        }
        if (message.contains("status code - 400") || message.contains(" 400 ")) {
            return 400;
        }
        if (message.contains("status code - 429") || message.contains(" 429 ")
                || message.contains("status code - 420")) {
            return 429;
        }
        if (message.contains("status code - 5")) {
            return 503;
        }
        return null;
    }

    private static boolean hasCause(Throwable root, Class<? extends Throwable> type) {
        Throwable cur = root;
        for (int depth = 0; cur != null && depth < 15; depth++) {
            if (type.isInstance(cur)) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private static String asTrimmedString(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static Integer asPositiveInt(Object value) {
        if (value instanceof Number number) {
            int parsed = number.intValue();
            return parsed > 0 ? parsed : null;
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                int parsed = Integer.parseInt(s.trim());
                return parsed > 0 ? parsed : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Long asPositiveLong(Object value) {
        if (value instanceof Number number) {
            long parsed = number.longValue();
            return parsed > 0L ? parsed : null;
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                long parsed = Long.parseLong(s.trim());
                return parsed > 0L ? parsed : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
