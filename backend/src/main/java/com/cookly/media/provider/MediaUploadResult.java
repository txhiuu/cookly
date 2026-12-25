package com.cookly.media.provider;

import java.util.Locale;

/**
 * Internal immutable result returned by {@link MediaStorageProvider} after a successful image upload.
 */
public record MediaUploadResult(
        String publicId,
        String secureUrl,
        String format,
        int width,
        int height,
        long bytes
) {

    public MediaUploadResult {
        if (publicId == null || publicId.isBlank()) {
            throw new IllegalArgumentException("publicId must not be blank");
        }
        if (secureUrl == null || secureUrl.isBlank()
                || !secureUrl.trim().toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw new IllegalArgumentException("secureUrl must use https scheme");
        }
        if (format == null || format.isBlank()) {
            throw new IllegalArgumentException("format must not be blank");
        }
        if (width <= 0 || height <= 0 || bytes <= 0) {
            throw new IllegalArgumentException("Image dimensions and byte size must be positive");
        }
        publicId = publicId.trim();
        secureUrl = secureUrl.trim();
        format = format.trim().toLowerCase(Locale.ROOT);
    }
}
