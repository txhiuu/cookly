package com.cookly.media.service;

import com.cookly.media.entity.MediaAssetScope;

import java.util.UUID;

/**
 * Trusted server-side snapshot of a claimed {@code STAGED -> ATTACHED} media asset.
 */
public record ClaimedMediaAsset(
        UUID assetId,
        String publicId,
        String secureUrl,
        MediaAssetScope scope
) {
}
