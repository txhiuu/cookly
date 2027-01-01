package com.cookly.moderation.service;

import com.cookly.common.exception.PreconditionFailedException;
import com.cookly.common.util.HttpPreconditionSupport;
import com.cookly.moderation.dto.AdminModerationReportDetailResponse;
import com.cookly.moderation.entity.ModerationReport;
import com.cookly.moderation.entity.ReportStatus;

import java.util.UUID;

/**
 * Strong opaque HTTP {@code ETag} generator and {@code If-Match} validator
 * for Admin moderation report triage ({@code "rpt-<32hex>"}).
 */
public final class ReportEtagSupport {

    private static final String DOMAIN_PREFIX = "cookly:report-etag:v1:";

    private ReportEtagSupport() {
    }

    public static String fromReport(ModerationReport report) {
        if (report == null || report.getId() == null || report.getStatus() == null) {
            throw new IllegalArgumentException("ModerationReport must have non-null id and status to compute ETag");
        }
        return computeStrongEtag(report.getId(), report.getVersion(), report.getStatus());
    }

    public static String fromDetailResponse(AdminModerationReportDetailResponse detail) {
        if (detail == null || detail.id() == null || detail.status() == null) {
            throw new IllegalArgumentException("Report detail must have non-null id and status to compute ETag");
        }
        return computeStrongEtag(detail.id(), detail.version(), detail.status());
    }

    public static String computeStrongEtag(UUID reportId, long version, ReportStatus status) {
        if (reportId == null || status == null) {
            throw new IllegalArgumentException("Report id and status must not be null");
        }
        String canonical = DOMAIN_PREFIX + reportId + ":" + version + ":" + status.name();
        return HttpPreconditionSupport.computeSha256StrongEtag("rpt", canonical);
    }

    public static String parseSingleStrongEtag(String rawIfMatch) {
        return HttpPreconditionSupport.parseSingleStrongEtag(rawIfMatch);
    }

    public static void assertMatchesCurrent(String clientStrongEtag, ModerationReport report) {
        String currentEtag = fromReport(report);
        if (!HttpPreconditionSupport.matchesStrong(clientStrongEtag, currentEtag)) {
            throw new PreconditionFailedException(
                    "Report has changed since the supplied ETag. Refresh the report and try again."
            );
        }
    }
}
