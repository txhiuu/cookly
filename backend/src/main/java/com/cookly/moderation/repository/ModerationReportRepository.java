package com.cookly.moderation.repository;

import com.cookly.moderation.entity.ModerationReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence gateway for {@link ModerationReport} cases (V15 {@code moderation_reports}).
 */
public interface ModerationReportRepository extends
        JpaRepository<ModerationReport, UUID>,
        JpaSpecificationExecutor<ModerationReport> {

    @Query(
            value = "SELECT * FROM moderation_reports WHERE id = :reportId FOR UPDATE",
            nativeQuery = true
    )
    Optional<ModerationReport> findByIdForUpdate(@Param("reportId") UUID reportId);

    @Query(
            "SELECT r FROM ModerationReport r "
                    + "JOIN FETCH r.reporter "
                    + "JOIN FETCH r.targetAuthor "
                    + "LEFT JOIN FETCH r.resolvedBy "
                    + "WHERE r.id = :reportId"
    )
    Optional<ModerationReport> findByIdWithUsers(@Param("reportId") UUID reportId);
}
