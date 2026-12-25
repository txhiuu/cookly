package com.cookly.media.provider;

import org.springframework.http.HttpStatus;

/**
 * Structured upload failure thrown when the media storage provider confirms or reports an asset
 * whose returned {@code public_id} does not match the server-reserved {@code expectedPublicId}.
 * External error messages never disclose secrets, raw signatures, or untrusted provider payloads.
 */
public class MediaPublicIdMismatchException extends MediaStorageException {

    public static final String SAFE_CLIENT_MESSAGE =
            "Media storage provider returned an unexpected asset identifier";

    public MediaPublicIdMismatchException(
            String operation,
            String expectedPublicId,
            String providerReportedPublicId
    ) {
        super(
                MediaStorageErrorKind.UNEXPECTED_RESPONSE,
                HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_STORAGE_INVALID_RESPONSE",
                SAFE_CLIENT_MESSAGE,
                operation != null && !operation.isBlank() ? operation : "upload",
                expectedPublicId,
                providerReportedPublicId,
                null
        );
    }
}
