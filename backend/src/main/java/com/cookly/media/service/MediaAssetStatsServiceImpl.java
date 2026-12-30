package com.cookly.media.service;

import com.cookly.media.dto.MediaDashboardStatistics;
import com.cookly.media.repository.MediaAssetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single-query aggregate statistics service for persisted media asset lifecycle states.
 */
@Service
public class MediaAssetStatsServiceImpl implements MediaAssetStatsService {

    private final MediaAssetRepository mediaAssetRepository;

    public MediaAssetStatsServiceImpl(MediaAssetRepository mediaAssetRepository) {
        this.mediaAssetRepository = mediaAssetRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public MediaDashboardStatistics getAdminMediaStatistics() {
        MediaAssetRepository.MediaAggregateCountsProjection counts = mediaAssetRepository.fetchDashboardAggregateCounts();
        return new MediaDashboardStatistics(
                counts.getTotalCount(),
                counts.getUploadPendingCount(),
                counts.getStagedCount(),
                counts.getAttachedCount(),
                counts.getDeletePendingCount(),
                counts.getDeletedCount(),
                counts.getDeleteFailedCount()
        );
    }
}
