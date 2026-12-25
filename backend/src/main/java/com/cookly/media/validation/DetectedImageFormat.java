package com.cookly.media.validation;

/**
 * Supported raster image formats permitted for Cookly media uploads after strict magic-byte
 * and decoder verification.
 */
public enum DetectedImageFormat {

    JPEG("jpg", "image/jpeg", "jpeg"),
    PNG("png", "image/png", "png"),
    WEBP("webp", "image/webp", "webp");

    private final String canonicalExtension;
    private final String mimeType;
    private final String imageIoFormatName;

    DetectedImageFormat(String canonicalExtension, String mimeType, String imageIoFormatName) {
        this.canonicalExtension = canonicalExtension;
        this.mimeType = mimeType;
        this.imageIoFormatName = imageIoFormatName;
    }

    public String getCanonicalExtension() {
        return canonicalExtension;
    }

    public String getMimeType() {
        return mimeType;
    }

    public String getImageIoFormatName() {
        return imageIoFormatName;
    }
}
