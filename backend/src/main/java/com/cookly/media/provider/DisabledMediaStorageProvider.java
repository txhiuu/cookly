package com.cookly.media.provider;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Safe fallback {@link MediaStorageProvider} active whenever {@code app.media.enabled=false} (or unset).
 * Allows the backend application to boot cleanly without Cloudinary credentials while failing
 * any media storage call cleanly without network access.
 */
@Component
@ConditionalOnProperty(prefix = "app.media", name = "enabled", havingValue = "false", matchIfMissing = true)
public class DisabledMediaStorageProvider implements MediaStorageProvider {

    @Override
    public MediaUploadResult uploadImage(byte[] imageBytes, String folder, String leafPublicId) {
        throw new MediaStorageException(
                MediaStorageErrorKind.DISABLED,
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_DISABLED",
                "Media storage is disabled"
        );
    }

    @Override
    public MediaDeleteResult destroyImage(String publicId) {
        throw new MediaStorageException(
                MediaStorageErrorKind.DISABLED,
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_DISABLED",
                "Media storage is disabled"
        );
    }
}
