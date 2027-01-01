package com.cookly.moderation.repository;

import com.cookly.moderation.entity.ReportModerationLog;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Append-only persistence repository for {@link ReportModerationLog} entries (V15).
 */
public interface ReportModerationLogRepository extends JpaRepository<ReportModerationLog, UUID> {

    @EntityGraph(attributePaths = {"actor"})
    List<ReportModerationLog> findAllByModerationReport_IdOrderByCreatedAtDescIdDesc(UUID moderationReportId);
}
