package com.cookly.media.validation;

import com.cookly.media.config.MediaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Enforces defense-in-depth image upload validation:
 * bounded streaming size checks before buffering, filename safety checks, magic-byte inspection,
 * declared MIME anti-spoofing, pre-decode dimension/pixel bomb rejection via {@link ImageReader},
 * and full bitstream decode (JPEG, PNG, and pure-Java WebP via TwelveMonkeys {@code imageio-webp}).
 */
@Service
public class ImageValidationService {

    private static final Logger log = LoggerFactory.getLogger(ImageValidationService.class);

    private static final int STREAM_CHUNK_BYTES = 8192;
    private static final int MAX_FILENAME_LENGTH = 255;
    private static final int MIN_WEBP_VP8X_LENGTH = 30;
    private static final int WEBP_VP8X_ANIMATION_FLAG = 0x02;

    private static final Set<String> SUPPORTED_DECLARED_MIMES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp"
    );

    static {
        ImageIO.scanForPlugins();
    }

    private final MediaProperties mediaProperties;
    private final ImageMetadataStripper metadataStripper = new ImageMetadataStripper();

    public ImageValidationService(MediaProperties mediaProperties) {
        this.mediaProperties = Objects.requireNonNull(mediaProperties, "mediaProperties must not be null");
    }

    /**
     * Validates a multipart upload without invoking {@code MultipartFile.getBytes()} prior to size checks.
     */
    public ValidatedImage validateMultipart(MultipartFile file) {
        if (file == null) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_FILE_REQUIRED",
                    "Image file is required"
            );
        }

        validateOriginalFilename(file.getOriginalFilename());

        long declaredSize = file.getSize();
        long maxFileSizeBytes = mediaProperties.getMaxFileSizeBytes();
        if (declaredSize <= 0 || file.isEmpty()) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_EMPTY_FILE",
                    "Uploaded image file must not be empty"
            );
        }
        if (declaredSize > maxFileSizeBytes) {
            throw new ImageValidationException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "MEDIA_FILE_TOO_LARGE",
                    "Uploaded image exceeds maximum allowed size of " + maxFileSizeBytes + " bytes"
            );
        }

        byte[] boundedBytes = readBoundedBytes(file, maxFileSizeBytes);
        return validateContentAndDecode(boundedBytes, file.getContentType());
    }

    /**
     * Validates raw image bytes through the same security pipeline (used by Batch 04 ZIP/Excel import).
     */
    public ValidatedImage validateBytes(byte[] bytes, String originalFilename) {
        validateOriginalFilename(originalFilename);

        if (bytes == null || bytes.length == 0) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_EMPTY_FILE",
                    "Image byte payload must not be empty"
            );
        }
        long maxFileSizeBytes = mediaProperties.getMaxFileSizeBytes();
        if (bytes.length > maxFileSizeBytes) {
            throw new ImageValidationException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "MEDIA_FILE_TOO_LARGE",
                    "Uploaded image exceeds maximum allowed size of " + maxFileSizeBytes + " bytes"
            );
        }

        return validateContentAndDecode(bytes, null);
    }

    private ValidatedImage validateContentAndDecode(byte[] bytes, String declaredContentType) {
        if (bytes.length == 0) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_EMPTY_FILE",
                    "Uploaded image file must not be empty"
            );
        }

        DetectedImageFormat detectedFormat = detectAndVerifyMagicFormat(bytes);
        validateDeclaredContentType(declaredContentType, detectedFormat);

        if (detectedFormat == DetectedImageFormat.WEBP) {
            validateWebpContainer(bytes);
        }

        return inspectBoundsAndDecodeFullImage(bytes, detectedFormat);
    }

    private static byte[] readBoundedBytes(MultipartFile file, long maxFileSizeBytes) {
        int initialCapacity = (int) Math.min(Math.max(file.getSize(), 4096L), maxFileSizeBytes);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(initialCapacity);
        byte[] chunk = new byte[STREAM_CHUNK_BYTES];
        long totalRead = 0L;

        try (InputStream inputStream = file.getInputStream()) {
            int bytesRead;
            while ((bytesRead = inputStream.read(chunk)) != -1) {
                totalRead += bytesRead;
                if (totalRead > maxFileSizeBytes) {
                    throw new ImageValidationException(
                            HttpStatus.PAYLOAD_TOO_LARGE,
                            "MEDIA_FILE_TOO_LARGE",
                            "Uploaded image exceeds maximum allowed size of " + maxFileSizeBytes + " bytes"
                    );
                }
                buffer.write(chunk, 0, bytesRead);
            }
        } catch (ImageValidationException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_UNREADABLE_UPLOAD",
                    "Failed to read uploaded image stream",
                    ex
            );
        }

        if (totalRead == 0L) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_EMPTY_FILE",
                    "Uploaded image file must not be empty"
            );
        }
        return buffer.toByteArray();
    }

    private static void validateOriginalFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isEmpty()) {
            return;
        }
        if (originalFilename.length() > MAX_FILENAME_LENGTH) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_INVALID_FILENAME",
                    "Uploaded filename exceeds maximum permitted length"
            );
        }
        if (originalFilename.contains("..")
                || originalFilename.indexOf('/') >= 0
                || originalFilename.indexOf('\\') >= 0) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_INVALID_FILENAME",
                    "Uploaded filename contains forbidden path traversal or separator characters"
            );
        }
        for (int i = 0; i < originalFilename.length(); i++) {
            char ch = originalFilename.charAt(i);
            if (ch == '\0' || ch < 0x20 || ch == 0x7F) {
                throw new ImageValidationException(
                        HttpStatus.BAD_REQUEST,
                        "MEDIA_INVALID_FILENAME",
                        "Uploaded filename contains forbidden control characters"
                );
            }
        }
    }

    private static DetectedImageFormat detectAndVerifyMagicFormat(byte[] bytes) {
        if (looksLikeMarkupPayload(bytes)) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_UNSUPPORTED_FORMAT",
                    "Markup, SVG, HTML, and XML payloads are not permitted"
            );
        }
        if (isJpegMagic(bytes)) {
            return DetectedImageFormat.JPEG;
        }
        if (isPngMagic(bytes)) {
            return DetectedImageFormat.PNG;
        }
        if (isWebpRiffMagic(bytes)) {
            return DetectedImageFormat.WEBP;
        }
        throw new ImageValidationException(
                HttpStatus.BAD_REQUEST,
                "MEDIA_UNSUPPORTED_FORMAT",
                "Unsupported image format; only JPEG, PNG, and WebP images are permitted"
        );
    }

    private static void validateDeclaredContentType(String declaredContentType, DetectedImageFormat detectedFormat) {
        if (declaredContentType == null || declaredContentType.isBlank()) {
            return;
        }
        String normalized = declaredContentType.trim().toLowerCase(Locale.ROOT);
        int paramSeparator = normalized.indexOf(';');
        if (paramSeparator >= 0) {
            normalized = normalized.substring(0, paramSeparator).trim();
        }
        if (normalized.isEmpty() || "application/octet-stream".equals(normalized)) {
            return;
        }
        if ("image/jpg".equals(normalized)) {
            normalized = "image/jpeg";
        }
        if (!SUPPORTED_DECLARED_MIMES.contains(normalized)
                || !detectedFormat.getMimeType().equals(normalized)) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_MIME_MISMATCH",
                    "Declared Content-Type does not match actual image file signature"
            );
        }
    }

    private static void validateWebpContainer(byte[] bytes) {
        if (bytes.length < 16) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_CORRUPT_IMAGE",
                    "WebP header is truncated or malformed"
            );
        }
        long riffChunkSize = Integer.toUnsignedLong(
                (bytes[4] & 0xFF)
                        | ((bytes[5] & 0xFF) << 8)
                        | ((bytes[6] & 0xFF) << 16)
                        | ((bytes[7] & 0xFF) << 24)
        );
        if (riffChunkSize < 8L) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_CORRUPT_IMAGE",
                    "WebP RIFF container size is invalid"
            );
        }
        String chunkFourCc = new String(bytes, 12, 4, StandardCharsets.US_ASCII);
        if ("VP8X".equals(chunkFourCc)) {
            if (bytes.length < MIN_WEBP_VP8X_LENGTH) {
                throw new ImageValidationException(
                        HttpStatus.BAD_REQUEST,
                        "MEDIA_CORRUPT_IMAGE",
                        "WebP extended VP8X header is truncated"
                );
            }
            int vp8xFlags = bytes[20] & 0xFF;
            if ((vp8xFlags & WEBP_VP8X_ANIMATION_FLAG) != 0) {
                throw new ImageValidationException(
                        HttpStatus.BAD_REQUEST,
                        "MEDIA_UNSUPPORTED_FORMAT",
                        "Animated WebP images are not supported; upload a static WebP, PNG, or JPEG image"
                );
            }
            return;
        }
        if (!"VP8 ".equals(chunkFourCc) && !"VP8L".equals(chunkFourCc)) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_CORRUPT_IMAGE",
                    "Unsupported or malformed WebP bitstream chunk"
            );
        }
    }

    private ValidatedImage inspectBoundsAndDecodeFullImage(byte[] bytes, DetectedImageFormat detectedFormat) {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(detectedFormat.getImageIoFormatName());
        if (!readers.hasNext()) {
            log.error("No ImageReader plugin registered for supported format {}", detectedFormat);
            throw new IllegalStateException("Required ImageIO reader unavailable for " + detectedFormat);
        }
        ImageReader reader = readers.next();

        try (ImageInputStream imageInput = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            // Seek forward and skip metadata parsing so EXIF/XMP text chunks cannot trigger metadata parser edge cases.
            reader.setInput(imageInput, true, true);

            final int width;
            final int height;
            try {
                width = reader.getWidth(0);
                height = reader.getHeight(0);
            } catch (IOException | RuntimeException ex) {
                throw new ImageValidationException(
                        HttpStatus.BAD_REQUEST,
                        "MEDIA_CORRUPT_IMAGE",
                        "Failed to read valid image dimensions from header",
                        ex
                );
            }

            validateDimensions(width, height);

            final BufferedImage decoded;
            try {
                decoded = reader.read(0);
            } catch (IOException | RuntimeException ex) {
                throw new ImageValidationException(
                        HttpStatus.BAD_REQUEST,
                        "MEDIA_CORRUPT_IMAGE",
                        "Uploaded image is corrupted or cannot be decoded cleanly",
                        ex
                );
            }

            if (decoded == null || decoded.getWidth() != width || decoded.getHeight() != height) {
                throw new ImageValidationException(
                        HttpStatus.BAD_REQUEST,
                        "MEDIA_CORRUPT_IMAGE",
                        "Decoded raster dimensions do not match image header"
                );
            }

            ImageMetadataStripper.StrippedImageResult stripped =
                    metadataStripper.stripSensitiveMetadata(detectedFormat, bytes, decoded);
            byte[] finalBytes = stripped.bytes();
            int finalWidth = stripped.width();
            int finalHeight = stripped.height();
            if (stripped.modified()) {
                validateDimensions(finalWidth, finalHeight);
                verifyStrippedDecodeIntegrity(detectedFormat, finalBytes, finalWidth, finalHeight);
            }

            return new ValidatedImage(detectedFormat, finalBytes, finalWidth, finalHeight, finalBytes.length);
        } catch (IOException ex) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_CORRUPT_IMAGE",
                    "Failed to initialize image input stream",
                    ex
            );
        } finally {
            reader.dispose();
        }
    }

    private void validateDimensions(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_CORRUPT_IMAGE",
                    "Image header reports non-positive dimensions"
            );
        }
        if (width > mediaProperties.getMaxImageWidth() || height > mediaProperties.getMaxImageHeight()) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_IMAGE_DIMENSIONS_EXCEEDED",
                    "Image dimensions exceed maximum allowed "
                            + mediaProperties.getMaxImageWidth() + "x" + mediaProperties.getMaxImageHeight()
            );
        }
        long totalPixels = (long) width * (long) height;
        if (totalPixels > mediaProperties.getMaxImagePixels()) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_IMAGE_DIMENSIONS_EXCEEDED",
                    "Image pixel count exceeds maximum allowed " + mediaProperties.getMaxImagePixels() + " pixels"
            );
        }
    }

    private static void verifyStrippedDecodeIntegrity(
            DetectedImageFormat format,
            byte[] strippedBytes,
            int expectedWidth,
            int expectedHeight
    ) {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.getImageIoFormatName());
        if (!readers.hasNext()) {
            throw new IllegalStateException("Required ImageIO reader unavailable for " + format);
        }
        ImageReader reader = readers.next();
        try (ImageInputStream imageInput = new MemoryCacheImageInputStream(new ByteArrayInputStream(strippedBytes))) {
            reader.setInput(imageInput, true, true);
            BufferedImage verified = reader.read(0);
            if (verified == null || verified.getWidth() != expectedWidth || verified.getHeight() != expectedHeight) {
                throw new ImageValidationException(
                        HttpStatus.BAD_REQUEST,
                        "MEDIA_CORRUPT_IMAGE",
                        "Metadata-stripped image failed integrity verification"
                );
            }
        } catch (IOException | RuntimeException ex) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_CORRUPT_IMAGE",
                    "Metadata-stripped image is invalid or unreadable",
                    ex
            );
        } finally {
            reader.dispose();
        }
    }

    private static boolean isJpegMagic(byte[] bytes) {
        return bytes.length >= 3
                && bytes[0] == (byte) 0xFF
                && bytes[1] == (byte) 0xD8
                && bytes[2] == (byte) 0xFF;
    }

    private static boolean isPngMagic(byte[] bytes) {
        return bytes.length >= 8
                && bytes[0] == (byte) 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A;
    }

    private static boolean isWebpRiffMagic(byte[] bytes) {
        return bytes.length >= 12
                && bytes[0] == 'R'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == 'F'
                && bytes[8] == 'W'
                && bytes[9] == 'E'
                && bytes[10] == 'B'
                && bytes[11] == 'P';
    }

    private static boolean looksLikeMarkupPayload(byte[] bytes) {
        int index = 0;
        if (bytes.length >= 3
                && bytes[0] == (byte) 0xEF
                && bytes[1] == (byte) 0xBB
                && bytes[2] == (byte) 0xBF) {
            index = 3;
        }
        while (index < bytes.length && Character.isWhitespace(bytes[index] & 0xFF)) {
            index++;
        }
        if (index >= bytes.length || bytes[index] != '<') {
            return false;
        }
        int prefixLength = Math.min(bytes.length - index, 64);
        String prefix = new String(bytes, index, prefixLength, StandardCharsets.US_ASCII)
                .toLowerCase(Locale.ROOT);
        return prefix.startsWith("<svg")
                || prefix.startsWith("<?xml")
                || prefix.startsWith("<!doctype")
                || prefix.startsWith("<html")
                || prefix.startsWith("<script");
    }
}
