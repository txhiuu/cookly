package com.cookly.recipeimport.storage;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.PayloadTooLargeException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.recipeimport.config.RecipeImportProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Local private filesystem staging adapter for validated ZIP import archives.
 * Stores archives strictly under an isolated staging directory outside web roots under UUID keys,
 * applies owner-only POSIX permissions where supported, verifies symlink safety, size, and SHA-256
 * fail-closed on reload, and never discloses host filesystem paths in exceptions or API payloads.
 */
@Component
public class LocalImportArchiveStorage implements ImportArchiveStorage {

    private static final Logger log = LoggerFactory.getLogger(LocalImportArchiveStorage.class);
    private static final Pattern SAFE_STORAGE_KEY_PATTERN =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.zip$");

    private static final Set<PosixFilePermission> OWNER_ONLY_DIR_PERMISSIONS = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.OWNER_EXECUTE
    );

    private static final Set<PosixFilePermission> OWNER_ONLY_FILE_PERMISSIONS = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE
    );

    private final RecipeImportProperties properties;

    public LocalImportArchiveStorage(RecipeImportProperties properties) {
        this.properties = properties;
    }

    @Override
    public StoredImportArchive store(byte[] zipBytes) {
        if (zipBytes == null || zipBytes.length == 0) {
            throw new BadRequestException("IMPORT_EMPTY_ARCHIVE", "Import archive must not be empty");
        }
        long maxCompressed = properties.getZip().getMaxCompressedBytes();
        if (zipBytes.length > maxCompressed) {
            throw new PayloadTooLargeException(
                    "IMPORT_ARCHIVE_TOO_LARGE",
                    "Import archive exceeds maximum compressed size limit"
            );
        }

        Path stagingRoot = ensurePrivateStagingDirectory();
        String storageKey = UUID.randomUUID() + ".zip";
        Path targetPath = resolveSafeChildPath(stagingRoot, storageKey);
        Path tempPath = resolveSafeChildPath(stagingRoot, storageKey + ".tmp");

        try {
            if (Files.isSymbolicLink(tempPath) || Files.isSymbolicLink(targetPath)) {
                throw new IllegalStateException("Refusing to write to symbolic link in staging directory");
            }
            Files.write(tempPath, zipBytes);
            applyOwnerOnlyFilePermissions(tempPath);
            try {
                Files.move(tempPath, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
            applyOwnerOnlyFilePermissions(targetPath);
        } catch (IOException ex) {
            tryDeleteQuietly(tempPath);
            tryDeleteQuietly(targetPath);
            log.warn("Failed to persist staged import archive key={}: {}", storageKey, ex.getClass().getSimpleName());
            throw new IllegalStateException("Unable to store staged import archive securely", ex);
        }

        return new StoredImportArchive(storageKey, sha256Hex(zipBytes), zipBytes.length);
    }

    @Override
    public byte[] loadVerified(String storageKey, String expectedSha256Hex, long expectedSizeBytes) {
        if (storageKey == null || !SAFE_STORAGE_KEY_PATTERN.matcher(storageKey).matches()) {
            throw new UnprocessableEntityException(
                    "IMPORT_STAGING_KEY_INVALID",
                    "Staged import archive reference is invalid"
            );
        }
        if (expectedSizeBytes <= 0 || expectedSizeBytes > properties.getZip().getMaxCompressedBytes()) {
            throw new UnprocessableEntityException(
                    "IMPORT_ARCHIVE_INTEGRITY_FAILED",
                    "Staged import archive metadata size check failed"
            );
        }
        if (expectedSha256Hex == null || !expectedSha256Hex.matches("^[0-9a-f]{64}$")) {
            throw new UnprocessableEntityException(
                    "IMPORT_ARCHIVE_INTEGRITY_FAILED",
                    "Staged import archive checksum metadata is invalid"
            );
        }

        Path stagingRoot = resolveVerifiedStagingRoot();
        Path targetPath = resolveSafeChildPath(stagingRoot, storageKey);
        if (!Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(targetPath)
                || !Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new ConflictException(
                    "IMPORT_STAGING_ARCHIVE_UNAVAILABLE",
                    "Staged import archive is no longer available; please upload and preview again"
            );
        }

        final byte[] loadedBytes;
        try {
            long actualSize = Files.size(targetPath);
            if (actualSize != expectedSizeBytes || actualSize > properties.getZip().getMaxCompressedBytes()) {
                throw new UnprocessableEntityException(
                        "IMPORT_ARCHIVE_INTEGRITY_FAILED",
                        "Staged import archive size verification failed"
                );
            }
            loadedBytes = Files.readAllBytes(targetPath);
        } catch (IOException ex) {
            log.warn("Failed reading staged import archive key={}: {}", storageKey, ex.getClass().getSimpleName());
            throw new ConflictException(
                    "IMPORT_STAGING_ARCHIVE_UNAVAILABLE",
                    "Staged import archive could not be read; please upload and preview again"
            );
        }

        if (loadedBytes.length != expectedSizeBytes) {
            throw new UnprocessableEntityException(
                    "IMPORT_ARCHIVE_INTEGRITY_FAILED",
                    "Staged import archive length mismatch"
            );
        }
        String actualHash = sha256Hex(loadedBytes);
        if (!MessageDigest.isEqual(
                actualHash.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                expectedSha256Hex.getBytes(java.nio.charset.StandardCharsets.US_ASCII)
        )) {
            throw new UnprocessableEntityException(
                    "IMPORT_ARCHIVE_INTEGRITY_FAILED",
                    "Staged import archive integrity checksum mismatch"
            );
        }
        return loadedBytes;
    }

    @Override
    public void deleteIfExists(String storageKey) {
        if (storageKey == null || !SAFE_STORAGE_KEY_PATTERN.matcher(storageKey).matches()) {
            return;
        }
        try {
            Path stagingRoot = properties.resolveNormalizedStagingPath();
            if (!Files.exists(stagingRoot, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(stagingRoot)) {
                return;
            }
            Path targetPath = resolveSafeChildPath(stagingRoot, storageKey);
            if (Files.isSymbolicLink(targetPath)) {
                return;
            }
            Files.deleteIfExists(targetPath);
        } catch (IOException | RuntimeException ex) {
            log.warn("Failed deleting staged archive key={}: {}", storageKey, ex.getClass().getSimpleName());
        }
    }

    private Path ensurePrivateStagingDirectory() {
        Path stagingRoot = properties.resolveNormalizedStagingPath();
        try {
            if (Files.exists(stagingRoot, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(stagingRoot)) {
                throw new IllegalStateException("Configured staging directory must not be a symbolic link");
            }
            Files.createDirectories(stagingRoot);
            if (Files.isSymbolicLink(stagingRoot) || !Files.isDirectory(stagingRoot, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("Configured staging path is not a regular private directory");
            }
            applyOwnerOnlyDirectoryPermissions(stagingRoot);
            return stagingRoot;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to initialize private import staging directory", ex);
        }
    }

    private Path resolveVerifiedStagingRoot() {
        Path stagingRoot = properties.resolveNormalizedStagingPath();
        if (!Files.exists(stagingRoot, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(stagingRoot)
                || !Files.isDirectory(stagingRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new ConflictException(
                    "IMPORT_STAGING_ARCHIVE_UNAVAILABLE",
                    "Staged import archive is no longer available; please upload and preview again"
            );
        }
        return stagingRoot;
    }

    private static Path resolveSafeChildPath(Path stagingRoot, String childFilename) {
        if (childFilename.contains("/") || childFilename.contains("\\") || childFilename.contains("..") || childFilename.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid staging filename");
        }
        Path resolved = stagingRoot.resolve(childFilename).normalize();
        if (!resolved.startsWith(stagingRoot) || resolved.equals(stagingRoot)) {
            throw new IllegalStateException("Staging path escapes configured root");
        }
        return resolved;
    }

    private static void applyOwnerOnlyDirectoryPermissions(Path directory) {
        try {
            Files.setPosixFilePermissions(directory, OWNER_ONLY_DIR_PERMISSIONS);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows ACL filesystems do not expose POSIX permissions; best-effort hardening applied cleanly.
        }
    }

    private static void applyOwnerOnlyFilePermissions(Path file) {
        try {
            Files.setPosixFilePermissions(file, OWNER_ONLY_FILE_PERMISSIONS);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Non-POSIX filesystem fallback
        }
    }

    private static void tryDeleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest not available", ex);
        }
    }
}
