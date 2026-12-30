"use client";

import {
  AlertCircle,
  CheckCircle2,
  ClipboardCheck,
  ExternalLink,
  History,
  Pencil,
  RefreshCw,
  RotateCcw,
  UploadCloud,
} from "lucide-react";
import Link from "next/link";
import { useMemo } from "react";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Heading, Text } from "@/components/ui/typography";
import { formatImportFileSize } from "@/features/admin/admin-imports-api";
import type { ImportBatchDetailResponse } from "@/features/admin/types";
import {
  abbreviateBatchId,
  formatImportTimestamp,
  ImportActionBadge,
  ImportBatchStatusBadge,
  ImportIssueList,
  ImportItemStatusBadge,
} from "./admin-import-ui";
import { AdminRecipeStatusBadges } from "./admin-recipe-ui";

export interface AdminImportResultStepProps {
  batch: ImportBatchDetailResponse;
  isIdempotentReplay?: boolean;
  isRefreshing: boolean;
  onRefreshBatch: () => void;
  onStartNewImport: () => void;
}

export function AdminImportResultStep({
  batch,
  isIdempotentReplay = false,
  isRefreshing,
  onRefreshBatch,
  onStartNewImport,
}: AdminImportResultStepProps) {
  const result = batch.result;

  const totalUploadedImages = useMemo(() => {
    if (!result) {
      return 0;
    }
    return result.items.reduce(
      (sum, item) => sum + (item.uploadedImageCount ?? 0),
      0,
    );
  }, [result]);

  return (
    <div className="space-y-5">
      {/* Status Banner */}
      {batch.status === "COMPLETED" && result && (
        <FeedbackBanner
          tone="success"
          title={
            isIdempotentReplay
              ? "Kết quả Import đã hoàn tất (Idempotent Replay)"
              : "Import công thức hoàn tất thành công"
          }
          message={`Đã tạo mới ${result.createdCount} và cập nhật ${result.updatedCount} công thức (đã upload ${totalUploadedImages} ảnh). Toàn bộ công thức đang ở trạng thái DRAFT hoặc PENDING_REVIEW chờ kiểm duyệt.`}
        />
      )}

      {batch.status === "FAILED" && (
        <FeedbackBanner
          tone="error"
          title="Đợt Import thất bại ở bước Confirm"
          message={
            batch.failureReason ||
            "Quá trình thực thi Confirm gặp lỗi. Máy chủ đã thu hồi các ảnh tạm vừa upload và không ghi dở dang công thức vào cơ sở dữ liệu."
          }
        />
      )}

      {batch.status === "CANCELLED" && (
        <FeedbackBanner
          tone="info"
          title="Đợt Preview này đã được hủy"
          message={`Admin đã hủy đợt Preview vào lúc ${formatImportTimestamp(batch.cancelledAt)}. Không có công thức nào bị thay đổi và tệp staging đã được xóa.`}
        />
      )}

      {batch.status === "EXPIRED" && (
        <FeedbackBanner
          tone="warning"
          title="Đợt Preview đã hết hạn lưu trữ"
          message={`Thời hạn Preview (${formatImportTimestamp(batch.expiresAt)}) đã kết thúc. Vui lòng tải lên gói ZIP mới để kiểm tra lại trước khi Import.`}
        />
      )}

      {batch.status === "CONFIRMING" && (
        <FeedbackBanner
          tone="warning"
          title="Batch đang được xử lý trên máy chủ"
          message="Hệ thống đang giữ lease thực thi upload ảnh và ghi giao dịch PostgreSQL. Trạng thái sẽ tự động làm mới mỗi 3 giây."
          action={
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11"
              isLoading={isRefreshing}
              leftIcon={<RefreshCw className="h-4 w-4" />}
              onClick={onRefreshBatch}
            >
              Làm mới ngay
            </Button>
          }
        />
      )}

      {/* Batch Summary Card */}
      <Card variant="elevated">
        <CardContent className="space-y-5 p-5 sm:p-6">
          <div className="flex flex-col gap-4 lg:flex-row lg:items-start lg:justify-between">
            <div className="min-w-0 space-y-1.5">
              <div className="flex flex-wrap items-center gap-2">
                <ImportBatchStatusBadge status={batch.status} />
                <Badge variant="outline" tabularNums>
                  Batch {abbreviateBatchId(batch.batchId)}
                </Badge>
                <Badge variant="neutral" tabularNums>
                  {formatImportFileSize(batch.archiveSizeBytes)}
                </Badge>
              </div>
              <Heading variant="h2" as="h2" className="break-all text-xl">
                {batch.originalFilename}
              </Heading>
              <p className="text-xs leading-relaxed text-text-muted tabular-nums">
                Tạo lúc: {formatImportTimestamp(batch.createdAt)}
                {batch.confirmedAt
                  ? ` • Bắt đầu Confirm: ${formatImportTimestamp(batch.confirmedAt)}`
                  : ""}
                {batch.completedAt
                  ? ` • Hoàn tất: ${formatImportTimestamp(batch.completedAt)}`
                  : ""}
                {batch.confirmedByEmail
                  ? ` • Người xác nhận: ${batch.confirmedByEmail}`
                  : ""}
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-2.5">
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11"
                isLoading={isRefreshing}
                loadingLabel="Đang cập nhật..."
                leftIcon={<RefreshCw className="h-4 w-4" />}
                onClick={onRefreshBatch}
              >
                Làm mới trạng thái
              </Button>
              <Button
                type="button"
                variant="primary"
                size="sm"
                className="min-h-11"
                leftIcon={<UploadCloud className="h-4 w-4" />}
                onClick={onStartNewImport}
              >
                Tạo đợt Import mới
              </Button>
            </div>
          </div>

          {result ? (
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
              <div className="rounded-[var(--radius-control)] border border-sage/30 bg-sage-tint/50 p-3.5">
                <p className="text-xs font-medium text-sage-ink">Đã tạo mới</p>
                <p className="mt-1 text-2xl font-bold text-sage-ink tabular-nums">
                  {result.createdCount}
                </p>
              </div>
              <div className="rounded-[var(--radius-control)] border border-butter/60 bg-butter-tint/60 p-3.5">
                <p className="text-xs font-medium text-on-butter">Đã cập nhật</p>
                <p className="mt-1 text-2xl font-bold text-on-butter tabular-nums">
                  {result.updatedCount}
                </p>
              </div>
              <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5">
                <p className="text-xs font-medium text-text-muted">Ảnh đã upload</p>
                <p className="mt-1 text-2xl font-bold text-text-primary tabular-nums">
                  {totalUploadedImages}
                </p>
              </div>
              <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5">
                <p className="text-xs font-medium text-text-muted">Mục lỗi</p>
                <p className="mt-1 text-2xl font-bold text-text-primary tabular-nums">
                  {result.errorItemCount}
                </p>
              </div>
            </div>
          ) : (
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
              <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5">
                <p className="text-xs font-medium text-text-muted">Tổng công thức</p>
                <p className="mt-1 text-2xl font-bold text-text-primary tabular-nums">
                  {batch.totalRecipes}
                </p>
              </div>
              <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5">
                <p className="text-xs font-medium text-text-muted">Đã tạo mới</p>
                <p className="mt-1 text-2xl font-bold text-text-muted tabular-nums">
                  0
                </p>
              </div>
              <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5">
                <p className="text-xs font-medium text-text-muted">Đã cập nhật</p>
                <p className="mt-1 text-2xl font-bold text-text-muted tabular-nums">
                  0
                </p>
              </div>
              <div className="rounded-[var(--radius-control)] border border-danger/30 bg-danger-tint/60 p-3.5">
                <p className="text-xs font-medium text-danger-ink">Trạng thái mục</p>
                <p className="mt-1 text-base font-bold text-danger-ink">
                  {batch.status}
                </p>
              </div>
            </div>
          )}
        </CardContent>
      </Card>

      {/* Executed Recipe Outcomes Table */}
      {batch.status === "COMPLETED" && result && (
        <Card variant="elevated" className="overflow-hidden">
          <div className="flex flex-col gap-3 border-b border-border bg-surface-tint px-5 py-4 sm:flex-row sm:items-center sm:justify-between">
            <div>
              <Heading variant="h3" as="h3" className="text-lg">
                Danh sách công thức đã ghi nhận ({result.items.length})
              </Heading>
              <Text variant="body-sm" className="text-text-muted">
                Mở nhanh trang chi tiết, chỉnh sửa hoặc hàng đợi kiểm duyệt để
                Approve &amp; Publish.
              </Text>
            </div>
            <div className="flex flex-wrap gap-2">
              <Link
                href="/admin/recipes/review"
                className={buttonVariants({
                  variant: "secondary",
                  size: "sm",
                  className: "min-h-11",
                })}
              >
                <ClipboardCheck className="h-4 w-4" aria-hidden="true" />
                <span>Mở Hàng đợi duyệt</span>
              </Link>
              <Link
                href="/admin/recipes"
                className={buttonVariants({
                  variant: "outline",
                  size: "sm",
                  className: "min-h-11",
                })}
              >
                <span>Danh sách Công thức</span>
              </Link>
            </div>
          </div>

          <div className="hidden overflow-x-auto xl:block">
            <table className="w-full border-collapse text-left text-sm">
              <caption className="sr-only">
                Kết quả từng công thức đã Import thành công
              </caption>
              <thead className="border-b border-border bg-surface-tint text-xs font-semibold uppercase tracking-wide text-text-muted">
                <tr>
                  <th scope="col" className="px-4 py-3">
                    Dòng
                  </th>
                  <th scope="col" className="px-4 py-3">
                    Mã công thức &amp; Slug
                  </th>
                  <th scope="col" className="px-4 py-3">
                    Hành động
                  </th>
                  <th scope="col" className="px-4 py-3">
                    Trạng thái &amp; Version
                  </th>
                  <th scope="col" className="px-4 py-3">
                    Ảnh đã upload
                  </th>
                  <th scope="col" className="px-4 py-3 text-right">
                    Thao tác nhanh
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {result.items.map((outcome) => (
                  <tr
                    key={`${outcome.recipeId}-${outcome.rowNumber}`}
                    className="hover:bg-surface-tint/60"
                  >
                    <td className="px-4 py-3.5 font-mono text-xs font-semibold text-text-secondary tabular-nums">
                      #{outcome.rowNumber}
                    </td>
                    <td className="px-4 py-3.5">
                      <code className="rounded bg-surface-tint px-1.5 py-0.5 text-xs font-semibold text-text-primary">
                        {outcome.recipeCode}
                      </code>
                      <p className="mt-1 font-mono text-xs text-text-muted">
                        /{outcome.slug}
                      </p>
                    </td>
                    <td className="px-4 py-3.5">
                      <ImportActionBadge action={outcome.action} />
                    </td>
                    <td className="px-4 py-3.5">
                      <div className="flex flex-wrap items-center gap-2">
                        <AdminRecipeStatusBadges status={outcome.recipeStatus} />
                        <Badge variant="outline" tabularNums>
                          v{outcome.version}
                        </Badge>
                      </div>
                    </td>
                    <td className="px-4 py-3.5 text-xs font-medium text-text-primary tabular-nums">
                      {outcome.uploadedImageCount} ảnh
                    </td>
                    <td className="px-4 py-3.5">
                      <div className="flex flex-wrap justify-end gap-2">
                        <Link
                          href={`/admin/recipes/${outcome.recipeId}`}
                          className={buttonVariants({
                            variant: "outline",
                            size: "sm",
                            className: "min-h-11",
                          })}
                        >
                          <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
                          <span>Chi tiết</span>
                        </Link>
                        <Link
                          href={`/admin/recipes/${outcome.recipeId}/edit`}
                          className={buttonVariants({
                            variant: "outline",
                            size: "sm",
                            className: "min-h-11",
                          })}
                        >
                          <Pencil className="h-3.5 w-3.5" aria-hidden="true" />
                          <span>Sửa</span>
                        </Link>
                        <Link
                          href={`/admin/recipes/${outcome.recipeId}/history`}
                          className={buttonVariants({
                            variant: "ghost",
                            size: "sm",
                            className: "min-h-11",
                          })}
                        >
                          <History className="h-3.5 w-3.5" aria-hidden="true" />
                          <span>Log</span>
                        </Link>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="grid grid-cols-1 gap-3.5 p-4 md:grid-cols-2 xl:hidden">
            {result.items.map((outcome) => (
              <article
                key={`${outcome.recipeId}-${outcome.rowNumber}`}
                className="space-y-3 rounded-[var(--radius-control)] border border-border bg-surface p-4 shadow-soft"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <Badge variant="outline" tabularNums>
                      Dòng #{outcome.rowNumber}
                    </Badge>
                    <ImportActionBadge action={outcome.action} />
                  </div>
                  <Badge variant="outline" tabularNums>
                    v{outcome.version}
                  </Badge>
                </div>

                <div>
                  <code className="rounded bg-surface-tint px-1.5 py-0.5 text-xs font-semibold text-text-primary">
                    {outcome.recipeCode}
                  </code>
                  <p className="mt-1 break-all font-mono text-xs text-text-muted">
                    /{outcome.slug}
                  </p>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2">
                  <AdminRecipeStatusBadges status={outcome.recipeStatus} />
                  <span className="text-xs font-medium text-text-secondary tabular-nums">
                    {outcome.uploadedImageCount} ảnh
                  </span>
                </div>

                <div className="flex flex-wrap gap-2 border-t border-border pt-3">
                  <Link
                    href={`/admin/recipes/${outcome.recipeId}`}
                    className={buttonVariants({
                      variant: "outline",
                      size: "sm",
                      className: "min-h-11 flex-1",
                    })}
                  >
                    <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>Chi tiết</span>
                  </Link>
                  <Link
                    href={`/admin/recipes/${outcome.recipeId}/edit`}
                    className={buttonVariants({
                      variant: "outline",
                      size: "sm",
                      className: "min-h-11 flex-1",
                    })}
                  >
                    <Pencil className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>Sửa</span>
                  </Link>
                </div>
              </article>
            ))}
          </div>
        </Card>
      )}

      {/* Non-completed item breakdown (FAILED / CANCELLED / EXPIRED / CONFIRMING) */}
      {batch.status !== "COMPLETED" && batch.items.length > 0 && (
        <Card variant="elevated">
          <CardContent className="space-y-4 p-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                {batch.status === "FAILED" ? (
                  <AlertCircle
                    className="h-5 w-5 text-danger-ink"
                    aria-hidden="true"
                  />
                ) : (
                  <CheckCircle2
                    className="h-5 w-5 text-text-secondary"
                    aria-hidden="true"
                  />
                )}
                <Heading variant="h3" as="h3" className="text-lg">
                  Trạng thái các công thức trong Batch ({batch.items.length})
                </Heading>
              </div>
              <Button
                type="button"
                variant="primary"
                size="sm"
                className="min-h-11"
                leftIcon={<RotateCcw className="h-4 w-4" />}
                onClick={onStartNewImport}
              >
                Tải gói ZIP mới
              </Button>
            </div>

            <div className="grid grid-cols-1 gap-3 md:grid-cols-2">
              {batch.items.map((item) => (
                <div
                  key={item.id}
                  className="space-y-2 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5 text-xs"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="font-mono font-semibold text-text-primary">
                      #{item.rowNumber} • {item.recipeCode ?? "CHƯA CÓ MÃ"}
                    </span>
                    <div className="flex items-center gap-1.5">
                      <ImportActionBadge action={item.action} />
                      <ImportItemStatusBadge status={item.status} />
                    </div>
                  </div>
                  <p className="font-medium text-text-primary">
                    {item.title ?? "—"}
                  </p>
                  <ImportIssueList issues={item.errors} tone="error" />
                  <ImportIssueList issues={item.warnings} tone="warning" />
                </div>
              ))}
            </div>
          </CardContent>
        </Card>
      )}
    </div>
  );
}
