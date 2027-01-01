package com.cookly.moderation.service;

import com.cookly.moderation.dto.AdminModerationReportDetailResponse;
import com.cookly.moderation.dto.AdminModerationReportSummaryResponse;
import com.cookly.moderation.dto.CreateReportRequest;
import com.cookly.moderation.dto.ModerateReportRequest;
import com.cookly.moderation.dto.ReportReceiptResponse;
import com.cookly.moderation.entity.ReportReasonType;
import com.cookly.moderation.entity.ReportStatus;
import com.cookly.moderation.entity.ReportTargetType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Application service contract for user content reporting and Admin moderation report processing.
 */
public interface ReportService {

    ReportReceiptResponse createReport(UUID reporterId, CreateReportRequest request);

    Page<AdminModerationReportSummaryResponse> getAdminReports(
            ReportStatus status,
            ReportTargetType targetType,
            ReportReasonType reasonType,
            Pageable pageable
    );

    AdminModerationReportDetailResponse getAdminReportDetail(UUID reportId);

    AdminModerationReportDetailResponse moderateReport(
            UUID reportId,
            UUID adminUserId,
            String ifMatchHeader,
            ModerateReportRequest request
    );
}
