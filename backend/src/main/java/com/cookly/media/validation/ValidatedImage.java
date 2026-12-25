package com.cookly.media.validation;

import java.util.Objects;

/**
 * Validated in-memory raster image ready for durable staging and server-side Cloudinary upload.
 */
public record ValidatedImage(
        DetectedImageFormat format,
        byte[] bytes,
        int width,
        int height,
        long sizeBytes
) {

    public ValidatedImage {
        Objects.requireNonNull(format, "format must not be null");
        Objects.requireNonNull(bytes, "bytes must not be null");
        if (bytes.length == 0 || sizeBytes <= 0 || bytes.length != sizeBytes) {
            throw new IllegalArgumentException("Validated image bytes must be non-empty and match sizeBytes");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Validated image dimensions must be positive");
        }
    }
}
