package com.cookly.media.service;

import com.cookly.media.dto.MediaDashboardStatistics;

/**
 * Read-only dashboard statistics port for persisted media assets.
 */
public interface MediaAssetStatsService {

    MediaDashboardStatistics getAdminMediaStatistics();
}
