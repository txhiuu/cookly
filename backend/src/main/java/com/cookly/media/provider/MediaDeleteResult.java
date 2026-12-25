package com.cookly.media.provider;

/**
 * Internal immutable result returned by {@link MediaStorageProvider} after an image deletion request.
 */
public record MediaDeleteResult(
        String publicId,
        boolean deleted,
        boolean notFound,
        String providerResult
) {

    public boolean isCompleted() {
        return deleted || notFound;
    }
}
