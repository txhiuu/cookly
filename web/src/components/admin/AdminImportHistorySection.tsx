"use client";

import { Eye, FileSpreadsheet, RefreshCw, Trash2 } from "lucide-react";
import { AdminDataTable, type AdminDataTableColumn } from "@/components/admin/AdminDataTable";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { Select } from "@/components/ui/select";
import { Heading, Text } from "@/components/ui/typography";
import {
  formatImportFileSize,
  IMPORT_BATCH_STATUS_META,
  mapImportApiError,
} from "@/features/admin/admin-imports-api";
import {
  ADMIN_IMPORT_BATCH_STATUS_OPTIONS,
  ADMIN_IMPORT_SORT_OPTIONS,
  type AdminImportBatchListResult,
  type ImportBatchStatus,
  type ImportBatchSummaryResponse,
} from "@/features/admin/types";
import {
  abbreviateBatchId,
  formatImportTimestamp,
  ImportBatchStatusBadge,
} from "./admin-import-ui";

export interface AdminImportHistorySectionProps {
  activeBatchId: string | null;
  statusFilter: string;
  sortOption: string;
  data: AdminImportBatchListResult | undefined;
  isLoading: boolean;
  isFetching: boolean;
  error: unknown;
  loadingBatchId: string | null;
  cancellingBatchId: string | null;
  onStatusFilterChange: (value: string) => void;
  onSortOptionChange: (value: string) => void;
  onPageChange: (page: number) => void;
  onPageSizeChange: (size: number) => void;
  onRefresh: () => void;
  onOpenBatch: (batchId: string) => void;
  onRequestCancelBatch: (batch: ImportBatchSummaryResponse) => void;
}

export function AdminImportHistorySection({
  activeBatchId,
  statusFilter,
  sortOption,
  data,
  isLoading,
  isFetching,
  error,
  loadingBatchId,
  cancellingBatchId,
  onStatusFilterChange,
  onSortOptionChange,
  onPageChange,
  onPageSizeChange,
  onRefresh,
  onOpenBatch,
  onRequestCancelBatch,
}: AdminImportHistorySectionProps) {
  const mappedError = error ? mapImportApiError(error, "list") : null;
  const rows = data?.items ?? [];

  const columns: readonly AdminDataTableColumn<ImportBatchSummaryResponse>[] = [
    {
      key: "package",
      header: "Gói ZIP & Batch ID",
      renderCell: (row) => (
        <div className="max-w-xs space-y-1">
          <div className="flex flex-wrap items-center gap-1.5">
            <span className="break-all font-semibold text-text-primary">
              {row.originalFilename}
            </span>
            {activeBatchId === row.batchId && (
              <Badge variant="sage">Đang mở</Badge>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-2 text-xs text-text-muted tabular-nums">
            <code className="rounded bg-surface-tint px-1.5 py-0.5 text-[11px]">
              {abbreviateBatchId(row.batchId)}
            </code>
            <span>{formatImportFileSize(row.archiveSizeBytes)}</span>
          </div>
        </div>
      ),
    },
    {
      key: "status",
      header: "Trạng thái",
      renderCell: (row) => (
        <div className="space-y-1">
          <ImportBatchStatusBadge status={row.status} />
          {row.failureReason && (
            <p className="max-w-52 line-clamp-2 text-[11px] text-danger-ink">
              {row.failureReason}
            </p>
          )}
        </div>
      ),
    },
    {
      key: "counts",
      header: "Tóm tắt",
      renderCell: (row) => (
        <div className="space-y-0.5 text-xs tabular-nums">
          <p className="font-semibold text-text-primary">
            {row.totalRecipes} công thức ({row.validCount} hợp lệ)
          </p>
          <p className="text-text-muted">
            {row.errorCount + row.globalErrorCount} lỗi • {row.warningCount} cảnh
            báo
          </p>
        </div>
      ),
    },
    {
      key: "actors",
      header: "Người tải & Mốc thời gian",
      renderCell: (row) => (
        <div className="space-y-0.5 text-xs text-text-secondary tabular-nums">
          <p className="truncate font-medium text-text-primary">
            {row.uploadedByEmail ?? "Admin"}
          </p>
          <p className="text-text-muted">
            Tạo: {formatImportTimestamp(row.createdAt)}
          </p>
          <p className="text-text-muted">
            {row.completedAt
              ? `Xong: ${formatImportTimestamp(row.completedAt)}`
              : `Hạn: ${formatImportTimestamp(row.expiresAt)}`}
          </p>
        </div>
      ),
    },
    {
      key: "actions",
      header: "Thao tác",
      align: "right",
      renderCell: (row) => {
        const canCancel =
          row.status === "PREVIEWED" || row.status === "PREVIEW_FAILED";
        const isOpeningThis = loadingBatchId === row.batchId;
        const isCancellingThis = cancellingBatchId === row.batchId;
        return (
          <div className="flex flex-wrap justify-end gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11"
              isLoading={isOpeningThis}
              loadingLabel="Đang mở..."
              leftIcon={<Eye className="h-3.5 w-3.5" />}
              onClick={() => onOpenBatch(row.batchId)}
            >
              Mở chi tiết
            </Button>
            {canCancel && (
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11 border-danger/35 text-danger-ink hover:bg-danger-tint"
                isLoading={isCancellingThis}
                loadingLabel="Đang hủy..."
                leftIcon={<Trash2 className="h-3.5 w-3.5" />}
                onClick={() => onRequestCancelBatch(row)}
              >
                Hủy
              </Button>
            )}
          </div>
        );
      },
    },
  ];

  return (
    <section aria-labelledby="import-history-heading" className="space-y-4">
      <Card variant="elevated">
        <CardContent className="flex flex-col gap-4 p-5 lg:flex-row lg:items-end lg:justify-between">
          <div>
            <Heading
              id="import-history-heading"
              variant="h2"
              as="h2"
              className="text-xl"
            >
              Lịch sử các đợt Import ({data?.meta.totalElements ?? rows.length})
            </Heading>
            <Text variant="body-sm" className="mt-1 text-text-secondary">
              Mở lại các đợt Preview đang chờ, xem kết quả Batch đã hoàn tất
              hoặc hủy đợt không còn dùng.
            </Text>
          </div>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3 lg:w-auto">
            <div>
              <label
                htmlFor="import-history-status-filter"
                className="mb-1 block text-xs font-semibold text-text-secondary"
              >
                Trạng thái
              </label>
              <Select
                id="import-history-status-filter"
                value={statusFilter}
                onChange={(event) => onStatusFilterChange(event.target.value)}
                options={[
                  { value: "ALL", label: "Tất cả trạng thái" },
                  ...ADMIN_IMPORT_BATCH_STATUS_OPTIONS.map((st) => ({
                    value: st,
                    label:
                      IMPORT_BATCH_STATUS_META[st as ImportBatchStatus]?.label ??
                      st,
                  })),
                ]}
              />
            </div>

            <div>
              <label
                htmlFor="import-history-sort"
                className="mb-1 block text-xs font-semibold text-text-secondary"
              >
                Sắp xếp
              </label>
              <Select
                id="import-history-sort"
                value={sortOption}
                onChange={(event) => onSortOptionChange(event.target.value)}
                options={ADMIN_IMPORT_SORT_OPTIONS.map((opt) => ({
                  value: opt.value,
                  label: opt.label,
                }))}
              />
            </div>

            <div className="flex items-end">
              <Button
                type="button"
                variant="outline"
                size="md"
                fullWidth
                className="min-h-11"
                isLoading={isFetching && !isLoading}
                leftIcon={<RefreshCw className="h-4 w-4" />}
                onClick={onRefresh}
              >
                Làm mới
              </Button>
            </div>
          </div>
        </CardContent>
      </Card>

      <AdminDataTable
        ariaLabel="Lịch sử các đợt Import Excel/ZIP"
        rows={rows}
        getRowKey={(row) => row.batchId}
        columns={columns}
        isLoading={isLoading}
        loadingLabel="Đang tải lịch sử Import..."
        errorTitle={mappedError?.title}
        errorMessage={mappedError?.message}
        onRetry={onRefresh}
        meta={data?.meta}
        itemUnitLabel="đợt import"
        onPageChange={onPageChange}
        onPageSizeChange={onPageSizeChange}
        isFetching={isFetching}
        emptyState={
          <EmptyState
            icon={<FileSpreadsheet className="h-5 w-5" />}
            title="Chưa có đợt Import nào khớp bộ lọc"
            description="Tải gói ZIP 4 sheet ở Bước 1 để tạo đợt kiểm tra Preview đầu tiên hoặc đổi bộ lọc trạng thái."
          />
        }
        renderCard={(row) => {
          const canCancel =
            row.status === "PREVIEWED" || row.status === "PREVIEW_FAILED";
          const isOpeningThis = loadingBatchId === row.batchId;
          const isCancellingThis = cancellingBatchId === row.batchId;
          return (
            <article className="space-y-3 rounded-[var(--radius-control)] border border-border bg-surface p-4 shadow-soft">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="min-w-0 flex-1">
                  <p className="break-all font-semibold text-text-primary">
                    {row.originalFilename}
                  </p>
                  <p className="mt-0.5 text-xs text-text-muted tabular-nums">
                    {abbreviateBatchId(row.batchId)} •{" "}
                    {formatImportFileSize(row.archiveSizeBytes)}
                  </p>
                </div>
                <ImportBatchStatusBadge status={row.status} />
              </div>

              <div className="flex flex-wrap gap-2 text-xs text-text-secondary tabular-nums">
                <Badge variant="outline">{row.totalRecipes} công thức</Badge>
                <Badge variant="sage">{row.validCount} hợp lệ</Badge>
                {(row.errorCount > 0 || row.globalErrorCount > 0) && (
                  <Badge variant="danger">
                    {row.errorCount + row.globalErrorCount} lỗi
                  </Badge>
                )}
              </div>

              <p className="text-xs text-text-muted tabular-nums">
                {row.uploadedByEmail ?? "Admin"} • Tạo:{" "}
                {formatImportTimestamp(row.createdAt)}
              </p>

              {row.failureReason && (
                <p className="rounded-[var(--radius-control)] border border-danger/25 bg-danger-tint/60 p-2 text-xs text-danger-ink">
                  {row.failureReason}
                </p>
              )}

              <div className="flex flex-wrap gap-2 border-t border-border pt-3">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11 flex-1"
                  isLoading={isOpeningThis}
                  leftIcon={<Eye className="h-3.5 w-3.5" />}
                  onClick={() => onOpenBatch(row.batchId)}
                >
                  Mở chi tiết
                </Button>
                {canCancel && (
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11 border-danger/35 text-danger-ink hover:bg-danger-tint"
                    isLoading={isCancellingThis}
                    leftIcon={<Trash2 className="h-3.5 w-3.5" />}
                    onClick={() => onRequestCancelBatch(row)}
                  >
                    Hủy
                  </Button>
                )}
              </div>
            </article>
          );
        }}
      />
    </section>
  );
}
