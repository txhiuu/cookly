package com.cookly.media.provider;

/**
 * Storage provider abstraction decoupling Cookly domain modules from the underlying CDN/storage SDK.
 */
public interface MediaStorageProvider {

    /**
     * Uploads validated raster image bytes to a server-controlled folder and public ID.
     * Implementations must enforce {@code resource_type=image}, {@code overwrite=false}, and HTTPS URLs.
     */
    MediaUploadResult uploadImage(byte[] imageBytes, String folder, String leafPublicId);

    /**
     * Destroys a stored image by its full {@code publicId} with CDN invalidation enabled.
     * Handles {@code "ok"} and idempotent {@code "not found"} completion explicitly.
     */
    MediaDeleteResult destroyImage(String publicId);
}
