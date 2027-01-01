"use client";

import { ExternalLink, Eye, Flag, RefreshCw } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import {
  AdminDataTable,
  type AdminDataTableColumn,
} from "@/components/admin/AdminDataTable";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { Heading, Text } from "@/components/ui/typography";
import {
  DEFAULT_ADMIN_REPORT_PAGE_SIZE,
  DEFAULT_ADMIN_REPORT_SORT,
  mapAdminModerationError,
} from "@/features/admin/admin-moderation-api";
import type { AdminModerationReportSummaryResponse } from "@/features/admin/types";
import { useAdminModerationReportsQuery } from "@/features/admin/use-admin-moderation-query";
import {
  REPORT_REASON_LABELS,
  REPORT_REASON_TYPE_OPTIONS,
  REPORT_STATUS_LABELS,
  REPORT_STATUS_OPTIONS,
  REPORT_TARGET_TYPE_LABELS,
  REPORT_TARGET_TYPE_OPTIONS,
  type ReportReasonType,
  type ReportStatus,
  type ReportTargetType,
} from "@/features/moderation/types";
import { AdminReportDetailDrawer } from "./AdminReportDetailDrawer";

function getStatusBadgeVariant(status: ReportStatus) {
  switch (status) {
    case "OPEN":
      return "terracotta" as const;
    case "IN_REVIEW":
      return "butter" as const;
    case "RESOLVED_HIDDEN":
      return "sage" as const;
    case "RESOLVED_DISMISSED":
      return "neutral" as const;
  }
}

function formatDateTimeVi(isoDate: string): string {
  const parsed = new Date(isoDate);
  if (Number.isNaN(parsed.getTime())) {
    return "—";
  }
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(parsed);
}

export interface AdminModerationReportsViewProps {
  initialReportId?: string | null;
}

export function AdminModerationReportsView({
  initialReportId = null,
}: AdminModerationReportsViewProps) {
  const { user, reportBackendForbidden } = useAdminSession();

  const [statusFilter, setStatusFilter] = useState<ReportStatus | "">("OPEN");
  const [targetTypeFilter, setTargetTypeFilter] = useState<
    ReportTargetType | ""
  >("");
  const [reasonTypeFilter, setReasonTypeFilter] = useState<
    ReportReasonType | ""
  >("");
  const [sortOption, setSortOption] = useState<
    "createdAt,asc" | "createdAt,desc" | "updatedAt,desc"
  >(DEFAULT_ADMIN_REPORT_SORT);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_ADMIN_REPORT_PAGE_SIZE);
  const [selectedReportId, setSelectedReportId] = useState<string | null>(
    initialReportId,
  );
  const [actionBanner, setActionBanner] = useState<string | null>(null);

  const reportsQuery = useAdminModerationReportsQuery({
    userId: user.id,
    params: {
      status: statusFilter || null,
      targetType: targetTypeFilter || null,
      reasonType: reasonTypeFilter || null,
      page,
      size,
      sort: sortOption,
    },
    onForbidden: reportBackendForbidden,
  });

  const mappedError = reportsQuery.isError
    ? mapAdminModerationError(reportsQuery.error)
    : null;

  const columns: AdminDataTableColumn<AdminModerationReportSummaryResponse>[] = [
    {
      key: "target",
      header: "Đối tượng & Bằng chứng snapshot",
      renderCell: (row) => (
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-1.5">
            <Badge variant="outline">
              {REPORT_TARGET_TYPE_LABELS[row.targetType]}
            </Badge>
            <span className="text-xs font-semibold text-text-primary">
              {row.targetAuthor?.fullName || "Không rõ tác giả"}
            </span>
          </div>
          <p className="line-clamp-2 max-w-md text-xs text-text-muted">
            {row.targetContentSnapshot}
          </p>
        </div>
      ),
    },
    {
      key: "reason",
      header: "Lý do & Người báo cáo",
      renderCell: (row) => (
        <div className="space-y-1">
          <Badge variant="terracotta">
            {REPORT_REASON_LABELS[row.reasonType]}
          </Badge>
          <p className="text-xs text-text-muted">
            Bởi: {row.reporter?.fullName || "Thành viên Cookly"}
          </p>
        </div>
      ),
    },
    {
      key: "status",
      header: "Trạng thái",
      renderCell: (row) => (
        <Badge variant={getStatusBadgeVariant(row.status)}>
          {REPORT_STATUS_LABELS[row.status]}
        </Badge>
      ),
    },
    {
      key: "createdAt",
      header: "Thời điểm gửi (FIFO)",
      renderCell: (row) => (
        <span className="text-xs text-text-muted tabular-nums">
          {formatDateTimeVi(row.createdAt)}
        </span>
      ),
    },
    {
      key: "actions",
      header: "Thao tác",
      align: "right",
      renderCell: (row) => (
        <div className="flex flex-wrap items-center justify-end gap-2">
          {row.targetType === "REVIEW" && (
            <Link
              href={`/admin/moderation/reviews/${encodeURIComponent(row.targetId)}`}
              className={buttonVariants({
                variant: "outline",
                size: "sm",
                className: "min-h-10",
              })}
            >
              <span>Đánh giá</span>
              <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
            </Link>
          )}
          <Button
            type="button"
            variant="primary"
            size="sm"
            className="min-h-10"
            leftIcon={<Eye className="h-3.5 w-3.5" aria-hidden="true" />}
            onClick={() => setSelectedReportId(row.id)}
          >
            Xem &amp; Xử lý
          </Button>
        </div>
      ),
    },
  ];

  const items = reportsQuery.data?.items ?? [];
  const meta = reportsQuery.data?.meta;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
            Kiểm duyệt Nội dung • Phase 5.1B/5.1C
          </p>
          <Heading as="h1" variant="h1" className="mt-1">
            Báo cáo vi phạm từ Cộng đồng
          </Heading>
          <Text variant="body-sm" muted className="mt-1.5 text-text-muted">
            Xử lý hàng đợi FIFO với bằng chứng chụp nguyên trạng tại thời điểm
            báo cáo và khóa đồng bộ HTTP ETag / If-Match.
          </Text>
        </div>

        <Button
          type="button"
          variant="outline"
          size="sm"
          className="min-h-11"
          leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
          onClick={() => void reportsQuery.refetch()}
        >
          Làm mới hàng đợi
        </Button>
      </div>

      {actionBanner && (
        <FeedbackBanner tone="success" message={actionBanner} />
      )}

      {/* Quick Status Tabs */}
      <div
        role="group"
        aria-label="Lọc nhanh theo trạng thái báo cáo"
        className="flex flex-wrap gap-2"
      >
        {(["", ...REPORT_STATUS_OPTIONS] as const).map((statusOption) => {
          const active = statusFilter === statusOption;
          const label =
            statusOption === ""
              ? "Tất cả trạng thái"
              : REPORT_STATUS_LABELS[statusOption];
          return (
            <Button
              key={statusOption || "ALL"}
              type="button"
              size="sm"
              variant={active ? "primary" : "outline"}
              aria-pressed={active}
              className="min-h-10"
              onClick={() => {
                setStatusFilter(statusOption);
                setPage(0);
              }}
            >
              {label}
            </Button>
          );
        })}
      </div>

      {/* Filters */}
      <Card variant="tint">
        <CardContent className="grid gap-4 p-4 sm:grid-cols-3 sm:p-5">
          <div>
            <label
              htmlFor="admin-report-target-filter"
              className="mb-1.5 block text-xs font-semibold text-text-primary"
            >
              Loại đối tượng
            </label>
            <Select
              id="admin-report-target-filter"
              value={targetTypeFilter}
              onChange={(event) => {
                setTargetTypeFilter(
                  event.target.value as ReportTargetType | "",
                );
                setPage(0);
              }}
            >
              <option value="">Tất cả đối tượng</option>
              {REPORT_TARGET_TYPE_OPTIONS.map((t) => (
                <option key={t} value={t}>
                  {REPORT_TARGET_TYPE_LABELS[t]}
                </option>
              ))}
            </Select>
          </div>

          <div>
            <label
              htmlFor="admin-report-reason-filter"
              className="mb-1.5 block text-xs font-semibold text-text-primary"
            >
              Nhóm lý do vi phạm
            </label>
            <Select
              id="admin-report-reason-filter"
              value={reasonTypeFilter}
              onChange={(event) => {
                setReasonTypeFilter(
                  event.target.value as ReportReasonType | "",
                );
                setPage(0);
              }}
            >
              <option value="">Tất cả lý do</option>
              {REPORT_REASON_TYPE_OPTIONS.map((r) => (
                <option key={r} value={r}>
                  {REPORT_REASON_LABELS[r]}
                </option>
              ))}
            </Select>
          </div>

          <div>
            <label
              htmlFor="admin-report-sort"
              className="mb-1.5 block text-xs font-semibold text-text-primary"
            >
              Thứ tự hàng đợi
            </label>
            <Select
              id="admin-report-sort"
              value={sortOption}
              onChange={(event) => {
                setSortOption(
                  event.target.value as
                    | "createdAt,asc"
                    | "createdAt,desc"
                    | "updatedAt,desc",
                );
                setPage(0);
              }}
              options={[
                { value: "createdAt,asc", label: "Cũ nhất trước (FIFO)" },
                { value: "createdAt,desc", label: "Mới nhất trước" },
                { value: "updatedAt,desc", label: "Cập nhật gần nhất" },
              ]}
            />
          </div>
        </CardContent>
      </Card>

      <AdminDataTable<AdminModerationReportSummaryResponse>
        ariaLabel="Danh sách báo cáo vi phạm cần kiểm duyệt"
        columns={columns}
        rows={items}
        getRowKey={(row) => row.id}
        isLoading={reportsQuery.isLoading}
        isFetching={reportsQuery.isFetching}
        errorTitle="Không tải được hàng đợi báo cáo"
        errorMessage={mappedError ? mappedError.message : null}
        onRetry={() => void reportsQuery.refetch()}
        meta={meta ?? null}
        itemUnitLabel="báo cáo"
        onPageChange={setPage}
        onPageSizeChange={(nextSize) => {
          setSize(nextSize);
          setPage(0);
        }}
        renderCard={(row) => (
          <Card variant="surface">
            <CardContent className="space-y-3 p-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <Badge variant="outline">
                  {REPORT_TARGET_TYPE_LABELS[row.targetType]}
                </Badge>
                <Badge variant={getStatusBadgeVariant(row.status)}>
                  {REPORT_STATUS_LABELS[row.status]}
                </Badge>
              </div>
              <p className="text-sm font-semibold text-text-primary">
                Tác giả: {row.targetAuthor?.fullName || "Không rõ"}
              </p>
              <p className="line-clamp-3 text-xs text-text-muted">
                {row.targetContentSnapshot}
              </p>
              <div className="flex flex-wrap items-center gap-2 pt-1">
                {row.targetType === "REVIEW" && (
                  <Link
                    href={`/admin/moderation/reviews/${encodeURIComponent(row.targetId)}`}
                    className={buttonVariants({
                      variant: "outline",
                      size: "sm",
                      className: "min-h-10",
                    })}
                  >
                    Mở Review
                  </Link>
                )}
                <Button
                  type="button"
                  variant="primary"
                  size="sm"
                  className="min-h-10"
                  onClick={() => setSelectedReportId(row.id)}
                >
                  Xem &amp; Xử lý
                </Button>
              </div>
            </CardContent>
          </Card>
        )}
        emptyState={
          <EmptyState
            icon={<Flag className="h-6 w-6" />}
            title="Không có báo cáo phù hợp"
            description="Thay đổi bộ lọc trạng thái hoặc loại đối tượng để kiểm tra các báo cáo khác."
          />
        }
      />

      <AdminReportDetailDrawer
        key={selectedReportId ?? "closed"}
        reportId={selectedReportId}
        onClose={() => setSelectedReportId(null)}
        onActionSuccess={(msg) => setActionBanner(msg)}
      />
    </div>
  );
}
