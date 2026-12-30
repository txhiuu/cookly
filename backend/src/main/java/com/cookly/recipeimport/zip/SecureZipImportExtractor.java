package com.cookly.recipeimport.zip;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.PayloadTooLargeException;
import com.cookly.recipeimport.config.RecipeImportProperties;
import com.cookly.recipeimport.excel.RecipeImportWorkbookSchema;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipException;

/**
 * Security-hardened ZIP package extractor guarding against Zip Slip, symlinks,
 * backslash/absolute paths, duplicate or case-conflicting entries, nested archives,
 * macOS/Windows OS junk, compression ratio bombs, and unbounded byte expansion.
 */
@Component
public class SecureZipImportExtractor {

    private static final int READ_BUFFER_SIZE = 8192;
    private static final long MIN_RATIO_CHECK_UNCOMPRESSED_BYTES = 65_536L;
    private static final Set<String> FORBIDDEN_ARCHIVE_EXTENSIONS = Set.of(
            ".zip", ".jar", ".war", ".ear", ".rar", ".7z", ".tar", ".gz", ".bz2", ".xz"
    );

    private final RecipeImportProperties properties;

    public SecureZipImportExtractor(RecipeImportProperties properties) {
        this.properties = properties;
    }

    public ExtractedImportArchive extractFromMultipart(MultipartFile file) {
        if (file == null) {
            throw new BadRequestException("IMPORT_ARCHIVE_REQUIRED", "Import ZIP file is required");
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || !originalFilename.trim().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            throw new BadRequestException("IMPORT_INVALID_ARCHIVE_EXTENSION", "Uploaded import file must have .zip extension");
        }
        long maxCompressed = properties.getZip().getMaxCompressedBytes();
        long declaredSize = file.getSize();
        if (declaredSize == 0 || file.isEmpty()) {
            throw new BadRequestException("IMPORT_EMPTY_ARCHIVE", "Uploaded import ZIP archive must not be empty");
        }
        if (declaredSize > maxCompressed) {
            throw new PayloadTooLargeException(
                    "IMPORT_ARCHIVE_TOO_LARGE",
                    "Uploaded ZIP archive exceeds maximum allowed size of " + maxCompressed + " bytes"
            );
        }

        byte[] boundedBytes = readBoundedMultipartBytes(file, maxCompressed);
        if (boundedBytes.length == 0) {
            throw new BadRequestException("IMPORT_EMPTY_ARCHIVE", "Uploaded import ZIP archive must not be empty");
        }
        return extractFromBytes(boundedBytes);
    }

    public ExtractedImportArchive extractFromBytes(byte[] archiveBytes) {
        if (archiveBytes == null || archiveBytes.length == 0) {
            throw new BadRequestException("IMPORT_EMPTY_ARCHIVE", "Import ZIP archive must not be empty");
        }
        RecipeImportProperties.ZipProperties zipProps = properties.getZip();
        if (archiveBytes.length > zipProps.getMaxCompressedBytes()) {
            throw new PayloadTooLargeException(
                    "IMPORT_ARCHIVE_TOO_LARGE",
                    "Import ZIP archive exceeds maximum allowed size of " + zipProps.getMaxCompressedBytes() + " bytes"
            );
        }

        byte[] workbookBytes = null;
        Map<String, ExtractedImportArchive.ExtractedZipImage> images = new LinkedHashMap<>();
        Set<String> seenExactPaths = new HashSet<>();
        Set<String> seenCaseInsensitivePaths = new HashSet<>();

        int entryCount = 0;
        long totalExpandedBytes = 0L;

        try (SeekableInMemoryByteChannel channel = new SeekableInMemoryByteChannel(archiveBytes);
             ZipFile zipFile = ZipFile.builder()
                     .setSeekableByteChannel(channel)
                     .setIgnoreLocalFileHeader(false)
                     .get()) {

            Enumeration<ZipArchiveEntry> entries = zipFile.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                entryCount++;
                if (entryCount > zipProps.getMaxEntries()) {
                    throw new PayloadTooLargeException(
                            "IMPORT_TOO_MANY_ARCHIVE_ENTRIES",
                            "Import ZIP archive exceeds maximum entry count of " + zipProps.getMaxEntries()
                    );
                }

                String rawName = entry.getName();
                validateRawEntryName(rawName, zipProps.getMaxPathDepth());

                if (entry.isUnixSymlink()) {
                    throw new BadRequestException(
                            "IMPORT_SYMLINK_NOT_ALLOWED",
                            "Symbolic links are not permitted inside import ZIP archive: " + rawName
                    );
                }

                String normalizedPath = normalizeSafeRelativePath(rawName, entry.isDirectory());
                if (isOsNoiseEntry(normalizedPath)) {
                    if (!entry.isDirectory()) {
                        totalExpandedBytes += consumeBoundedEntryBytes(zipFile, entry, zipProps.getMaxEntryBytes(), zipProps.getMaxCompressionRatio()).length;
                        ensureTotalExpandedWithinLimit(totalExpandedBytes, zipProps.getMaxExpandedBytes());
                    }
                    continue;
                }

                if (!seenExactPaths.add(normalizedPath)) {
                    throw new BadRequestException(
                            "IMPORT_DUPLICATE_ARCHIVE_ENTRY",
                            "Archive contains duplicate ZIP entry: " + normalizedPath
                    );
                }
                String lowerPath = normalizedPath.toLowerCase(Locale.ROOT);
                if (!seenCaseInsensitivePaths.add(lowerPath)) {
                    throw new BadRequestException(
                            "IMPORT_DUPLICATE_ARCHIVE_ENTRY",
                            "Archive contains case-conflicting duplicate entry: " + normalizedPath
                    );
                }

                if (entry.isDirectory()) {
                    if (!lowerPath.equals("images") && !lowerPath.startsWith("images/")) {
                        throw new BadRequestException(
                                "IMPORT_UNEXPECTED_ARCHIVE_ENTRY",
                                "Unexpected directory in ZIP archive (only 'images/' directory is supported): " + normalizedPath
                        );
                    }
                    continue;
                }

                if (!zipFile.canReadEntryData(entry)) {
                    throw new BadRequestException(
                            "IMPORT_ENCRYPTED_ARCHIVE_NOT_SUPPORTED",
                            "Encrypted or unsupported compressed ZIP entry is not permitted: " + normalizedPath
                    );
                }

                if (hasNestedArchiveExtension(lowerPath)) {
                    throw new BadRequestException(
                            "IMPORT_NESTED_ARCHIVE_NOT_ALLOWED",
                            "Nested archives are not permitted inside import package: " + normalizedPath
                    );
                }

                if (lowerPath.equals(RecipeImportWorkbookSchema.EXPECTED_WORKBOOK_FILENAME)) {
                    if (!normalizedPath.equals(RecipeImportWorkbookSchema.EXPECTED_WORKBOOK_FILENAME)) {
                        throw new BadRequestException(
                                "IMPORT_WORKBOOK_FILENAME_INVALID",
                                "Workbook filename must be exact '" + RecipeImportWorkbookSchema.EXPECTED_WORKBOOK_FILENAME + "'"
                        );
                    }
                    byte[] bytes = consumeBoundedEntryBytes(zipFile, entry, zipProps.getMaxWorkbookBytes(), zipProps.getMaxCompressionRatio());
                    totalExpandedBytes += bytes.length;
                    ensureTotalExpandedWithinLimit(totalExpandedBytes, zipProps.getMaxExpandedBytes());
                    workbookBytes = bytes;
                    continue;
                }

                if (lowerPath.startsWith("images/")) {
                    byte[] bytes = consumeBoundedEntryBytes(zipFile, entry, zipProps.getMaxEntryBytes(), zipProps.getMaxCompressionRatio());
                    totalExpandedBytes += bytes.length;
                    ensureTotalExpandedWithinLimit(totalExpandedBytes, zipProps.getMaxExpandedBytes());
                    String fileName = normalizedPath.substring(normalizedPath.lastIndexOf('/') + 1);
                    images.put(lowerPath, new ExtractedImportArchive.ExtractedZipImage(normalizedPath, fileName, bytes));
                    continue;
                }

                throw new BadRequestException(
                        "IMPORT_UNEXPECTED_ARCHIVE_ENTRY",
                        "Unexpected entry in import ZIP archive (expected cookly_recipes.xlsx and images/*): " + normalizedPath
                );
            }
        } catch (BadRequestException | PayloadTooLargeException ex) {
            throw ex;
        } catch (ZipException ex) {
            throw new BadRequestException("IMPORT_INVALID_ARCHIVE", "Invalid or malformed ZIP archive");
        } catch (IOException ex) {
            throw new BadRequestException("IMPORT_INVALID_ARCHIVE", "Failed to read import ZIP archive");
        }

        if (workbookBytes == null || workbookBytes.length == 0) {
            throw new BadRequestException(
                    "IMPORT_WORKBOOK_MISSING",
                    "Import ZIP archive must contain '" + RecipeImportWorkbookSchema.EXPECTED_WORKBOOK_FILENAME + "' at package root"
            );
        }

        return new ExtractedImportArchive(archiveBytes, workbookBytes, Map.copyOf(images));
    }

    private static byte[] readBoundedMultipartBytes(MultipartFile file, long maxCompressedBytes) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[READ_BUFFER_SIZE];
        long total = 0L;
        try (InputStream in = file.getInputStream()) {
            int read;
            while ((read = in.read(chunk)) != -1) {
                total += read;
                if (total > maxCompressedBytes) {
                    throw new PayloadTooLargeException(
                            "IMPORT_ARCHIVE_TOO_LARGE",
                            "Uploaded ZIP archive exceeds maximum allowed size of " + maxCompressedBytes + " bytes"
                    );
                }
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        } catch (PayloadTooLargeException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BadRequestException("IMPORT_ARCHIVE_READ_FAILED", "Failed reading uploaded ZIP archive stream");
        }
    }

    private static void validateRawEntryName(String rawName, int maxPathDepth) {
        if (rawName == null || rawName.isBlank()) {
            throw new BadRequestException("IMPORT_INVALID_ARCHIVE_PATH", "ZIP entry path must not be blank");
        }
        if (rawName.indexOf('\0') >= 0) {
            throw new BadRequestException("IMPORT_INVALID_ARCHIVE_PATH", "ZIP entry path must not contain NUL characters");
        }
        for (int i = 0; i < rawName.length(); i++) {
            char ch = rawName.charAt(i);
            if (Character.isISOControl(ch)) {
                throw new BadRequestException("IMPORT_INVALID_ARCHIVE_PATH", "ZIP entry path contains control characters");
            }
        }
        if (rawName.contains("\\")) {
            throw new BadRequestException(
                    "IMPORT_PATH_TRAVERSAL",
                    "Backslashes are not permitted in ZIP entry paths: " + rawName
            );
        }
        if (rawName.startsWith("/") || (rawName.length() >= 2 && Character.isLetter(rawName.charAt(0)) && rawName.charAt(1) == ':')) {
            throw new BadRequestException(
                    "IMPORT_PATH_TRAVERSAL",
                    "Absolute or drive-qualified paths are not permitted in ZIP archive: " + rawName
            );
        }

        String trimmedTrailing = rawName.endsWith("/") ? rawName.substring(0, rawName.length() - 1) : rawName;
        if (trimmedTrailing.isEmpty()) {
            throw new BadRequestException("IMPORT_INVALID_ARCHIVE_PATH", "ZIP root path entry is invalid");
        }

        String[] segments = trimmedTrailing.split("/", -1);
        if (segments.length > maxPathDepth) {
            throw new BadRequestException(
                    "IMPORT_PATH_DEPTH_EXCEEDED",
                    "ZIP entry exceeds maximum nesting depth of " + maxPathDepth + ": " + rawName
            );
        }
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new BadRequestException(
                        "IMPORT_PATH_TRAVERSAL",
                        "Invalid or path-traversal segment in ZIP entry: " + rawName
                );
            }
        }
    }

    private static String normalizeSafeRelativePath(String rawName, boolean directory) {
        if (directory && rawName.endsWith("/")) {
            return rawName.substring(0, rawName.length() - 1);
        }
        return rawName;
    }

    private static boolean isOsNoiseEntry(String normalizedPath) {
        String lower = normalizedPath.toLowerCase(Locale.ROOT);
        return lower.equals("__macosx")
                || lower.startsWith("__macosx/")
                || lower.equals(".ds_store")
                || lower.endsWith("/.ds_store")
                || lower.equals("thumbs.db")
                || lower.endsWith("/thumbs.db");
    }

    private static boolean hasNestedArchiveExtension(String lowerPath) {
        for (String ext : FORBIDDEN_ARCHIVE_EXTENSIONS) {
            if (lowerPath.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    private static byte[] consumeBoundedEntryBytes(
            ZipFile zipFile,
            ZipArchiveEntry entry,
            long maxEntryBytes,
            double maxCompressionRatio
    ) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_BUFFER_SIZE];
        long entryActualSize = 0L;

        try (InputStream in = zipFile.getInputStream(entry)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                entryActualSize += read;
                if (entryActualSize > maxEntryBytes) {
                    throw new PayloadTooLargeException(
                            "IMPORT_ENTRY_TOO_LARGE",
                            "ZIP entry '" + entry.getName() + "' exceeds maximum uncompressed entry size limit"
                    );
                }
                long compressedSize = entry.getCompressedSize();
                if (entryActualSize >= MIN_RATIO_CHECK_UNCOMPRESSED_BYTES && compressedSize > 0) {
                    double ratio = (double) entryActualSize / (double) compressedSize;
                    if (ratio > maxCompressionRatio) {
                        throw new BadRequestException(
                                "IMPORT_COMPRESSION_RATIO_EXCEEDED",
                                "ZIP entry '" + entry.getName() + "' exceeds maximum safe compression ratio"
                        );
                    }
                }
                out.write(buffer, 0, read);
            }
        }
        return out.toByteArray();
    }

    private static void ensureTotalExpandedWithinLimit(long totalExpandedBytes, long maxExpandedBytes) {
        if (totalExpandedBytes > maxExpandedBytes) {
            throw new PayloadTooLargeException(
                    "IMPORT_ARCHIVE_EXPANDED_TOO_LARGE",
                    "Total expanded ZIP archive content exceeds maximum safe limit"
            );
        }
    }
}
