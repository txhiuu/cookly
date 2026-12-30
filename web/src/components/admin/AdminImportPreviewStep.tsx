"use client";

import {
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  ExternalLink,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
  Trash2,
} from "lucide-react";
import Link from "next/link";
import { useMemo, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Heading, Text } from "@/components/ui/typography";
import {
  formatImportFileSize,
  getPublishedUpdateWarningItems,
} from "@/features/admin/admin-imports-api";
import type {
  ImportBatchDetailResponse,
  ImportBatchItemResponse,
} from "@/features/admin/types";
import { cn } from "@/lib/cn";
import {
  abbreviateBatchId,
  formatImportTimestamp,
  ImportActionBadge,
  ImportBatchStatusBadge,
  ImportIssueList,
  ImportItemStatusBadge,
} from "./admin-import-ui";
import { AdminRecipeStatusBadges } from "./admin-recipe-ui";

type PreviewItemFilter = "ALL" | "INVALID" | "UPDATE" | "WARNINGS";

export interface AdminImportPreviewStepProps {
  batch: ImportBatchDetailResponse;
  isRefreshing: boolean;
  isCancelling: boolean;
  onRefreshBatch: () => void;
  onRequestCancelBatch: () => void;
  onUploadAnother: () => void;
  onProceedToConfirm: () => void;
  onJumpToResult: () => void;
}

export function AdminImportPreviewStep({
  batch,
  isRefreshing,
  isCancelling,
  onRefreshBatch,
  onRequestCancelBatch,
  onUploadAnother,
  onProceedToConfirm,
  onJumpToResult,
}: AdminImportPreviewStepProps) {
  const [itemFilter, setItemFilter] = useState<PreviewItemFilter>("ALL");

  const publishedWarningItems = useMemo(
    () => getPublishedUpdateWarningItems(batch),
    [batch],
  );

  const filterCounts = useMemo(() => {
    let invalid = 0;
    let updates = 0;
    let warnings = 0;
    for (const item of batch.items) {
      if (item.status === "INVALID" || item.errors.length > 0) {
        invalid += 1;
      }
      if (item.action === "UPDATE") {
        updates += 1;
      }
      if (item.warnings.length > 0) {
        warnings += 1;
      }
    }
    return {
      all: batch.items.length,
      invalid,
      updates,
      warnings,
    };
  }, [batch.items]);

  const filteredItems = useMemo(() => {
    return batch.items.filter((item) => {
      switch (itemFilter) {
        case "INVALID":
          return item.status === "INVALID" || item.errors.length > 0;
        case "UPDATE":
          return item.action === "UPDATE";
        case "WARNINGS":
          return item.warnings.length > 0;
        default:
          return true;
      }
    });
  }, [batch.items, itemFilter]);

  const canProceedToConfirm =
    batch.canConfirm && batch.status === "PREVIEWED" && !isCancelling;
  const canCancelBatch =
    (batch.status === "PREVIEWED" || batch.status === "PREVIEW_FAILED") &&
    !isCancelling;
  const isTerminalState =
    batch.status === "COMPLETED" ||
    batch.status === "FAILED" ||
    batch.status === "CANCELLED" ||
    batch.status === "EXPIRED" ||
    batch.status === "CONFIRMING";

  const totalErrors = batch.errorCount + batch.globalErrors.length;

  return (
    <div className="space-y-5">
      {/* Header Metadata & KPI Summary */}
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
                Tạo lúc: {formatImportTimestamp(batch.createdAt)} • Hết hạn
                Preview: {formatImportTimestamp(batch.expiresAt)}
                {batch.uploadedByEmail
                  ? ` • Người tải: ${batch.uploadedByEmail}`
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
                loadingLabel="Đang làm mới..."
                leftIcon={<RefreshCw className="h-4 w-4" />}
                onClick={onRefreshBatch}
              >
                Làm mới trạng thái
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11"
                leftIcon={<RotateCcw className="h-4 w-4" />}
                onClick={onUploadAnother}
              >
                Tải gói ZIP khác
              </Button>
            </div>
          </div>

          {/* Numeric Summary Cards strictly from Backend DTO counts */}
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5">
              <p className="text-xs font-medium text-text-muted">Tổng công thức</p>
              <p className="mt-1 text-2xl font-bold text-text-primary tabular-nums">
                {batch.totalRecipes}
              </p>
            </div>
            <div className="rounded-[var(--radius-control)] border border-sage/30 bg-sage-tint/50 p-3.5">
              <p className="text-xs font-medium text-sage-ink">Sẽ TẠO MỚI</p>
              <p className="mt-1 text-2xl font-bold text-sage-ink tabular-nums">
                {batch.createCount}
              </p>
            </div>
            <div className="rounded-[var(--radius-control)] border border-butter/60 bg-butter-tint/60 p-3.5">
              <p className="text-xs font-medium text-on-butter">Sẽ CẬP NHẬT</p>
              <p className="mt-1 text-2xl font-bold text-on-butter tabular-nums">
                {batch.updateCount}
              </p>
            </div>
            <div className="rounded-[var(--radius-control)] border border-sage/30 bg-surface p-3.5">
              <p className="text-xs font-medium text-text-muted">Dòng hợp lệ</p>
              <p className="mt-1 text-2xl font-bold text-sage-ink tabular-nums">
                {batch.validCount}
              </p>
            </div>
            <div className="rounded-[var(--radius-control)] border border-butter/60 bg-surface p-3.5">
              <p className="text-xs font-medium text-text-muted">Cảnh báo</p>
              <p className="mt-1 text-2xl font-bold text-on-butter tabular-nums">
                {batch.warningCount}
              </p>
            </div>
            <div
              className={cn(
                "rounded-[var(--radius-control)] border p-3.5",
                totalErrors > 0
                  ? "border-danger/35 bg-danger-tint/70"
                  : "border-border bg-surface",
              )}
            >
              <p
                className={cn(
                  "text-xs font-medium",
                  totalErrors > 0 ? "text-danger-ink" : "text-text-muted",
                )}
              >
                Lỗi chặn Confirm
              </p>
              <p
                className={cn(
                  "mt-1 text-2xl font-bold tabular-nums",
                  totalErrors > 0 ? "text-danger-ink" : "text-text-primary",
                )}
              >
                {totalErrors}
              </p>
            </div>
          </div>
        </CardContent>
      </Card>

      {/* Blocking Error / Status Explanations */}
      {!canProceedToConfirm && (
        <FeedbackBanner
          tone={isTerminalState && batch.status === "COMPLETED" ? "success" : "error"}
          title={
            batch.status === "PREVIEW_FAILED"
              ? "Không thể Confirm vì gói Preview còn lỗi chặn"
              : batch.status === "COMPLETED"
                ? "Batch này đã được Confirm hoàn tất"
                : batch.status === "FAILED"
                  ? "Batch này đã thất bại ở pha Confirm"
                  : batch.status === "CANCELLED"
                    ? "Batch này đã bị hủy"
                    : batch.status === "EXPIRED"
                      ? "Batch Preview đã hết hạn"
                      : "Chưa đủ điều kiện Confirm"
          }
          message={
            batch.status === "PREVIEW_FAILED"
              ? `Phát hiện ${batch.errorItemCount} công thức không hợp lệ (${totalErrors} lỗi). Vui lòng sửa tệp cookly_recipes.xlsx hoặc hình ảnh trong gói ZIP và tải lên bản Preview mới.`
              : batch.failureReason
                ? batch.failureReason
                : "Trạng thái hiện tại của Batch không cho phép Confirm lại trực tiếp."
          }
          action={
            isTerminalState ? (
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11"
                onClick={onJumpToResult}
              >
                Xem báo cáo kết quả
              </Button>
            ) : undefined
          }
        />
      )}

      {canProceedToConfirm && publishedWarningItems.length > 0 && (
        <FeedbackBanner
          tone="warning"
          title={`Cảnh báo ghi đè ${publishedWarningItems.length} công thức đang PUBLISHED`}
          message={`Các mã công thức (${publishedWarningItems
            .map((item) => item.recipeCode ?? `#${item.rowNumber}`)
            .join(", ")}) đang xuất bản công khai. Nếu Confirm Import, nội dung mới sẽ ghi đè ngay và trạng thái tự động rời khỏi PUBLISHED sang DRAFT hoặc PENDING_REVIEW để kiểm duyệt lại.`}
        />
      )}

      {canProceedToConfirm && publishedWarningItems.length === 0 && (
        <FeedbackBanner
          tone="success"
          title="Bản Preview hợp lệ, sẵn sàng sang bước Xác nhận Import"
          message={`Không có lỗi chặn nào (${batch.createCount} tạo mới, ${batch.updateCount} cập nhật). Rà soát bảng chi tiết bên dưới rồi tiếp tục sang Bước 3 để thực thi.`}
        />
      )}

      {/* Global Errors Card */}
      {batch.globalErrors.length > 0 && (
        <Card variant="elevated" className="border-danger/35">
          <CardContent className="space-y-3 p-5">
            <div className="flex items-center gap-2 text-danger-ink">
              <ShieldAlert className="h-5 w-5 shrink-0" aria-hidden="true" />
              <Heading variant="h3" as="h3" className="text-lg text-danger-ink">
                Lỗi toàn cục ở gói nén hoặc liên kết chéo ({batch.globalErrors.length})
              </Heading>
            </div>
            <Text variant="body-sm" className="text-text-secondary">
              Các lỗi này ảnh hưởng toàn workbook hoặc chứa dòng con không khớp{" "}
              <code className="font-mono">recipe_code</code> ở sheet{" "}
              <code className="font-mono">Recipes</code>.
            </Text>
            <ImportIssueList issues={batch.globalErrors} tone="error" />
          </CardContent>
        </Card>
      )}

      {/* Items Breakdown Table + Responsive Cards */}
      <Card variant="elevated" className="overflow-hidden">
        <div className="flex flex-col gap-3 border-b border-border bg-surface-tint px-5 py-4 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <Heading variant="h3" as="h3" className="text-lg">
              Chi tiết từng công thức trong gói ({filteredItems.length}/
              {batch.items.length})
            </Heading>
            <Text variant="body-sm" className="text-text-muted">
              Hiển thị chính xác kết quả phân tích CREATE / UPDATE / ERROR từ
              Backend Preview.
            </Text>
          </div>

          <div
            role="group"
            aria-label="Lọc danh sách công thức trong bản Preview"
            className="flex flex-wrap gap-2"
          >
            {(
              [
                { key: "ALL", label: "Tất cả", count: filterCounts.all },
                { key: "INVALID", label: "Có lỗi", count: filterCounts.invalid },
                { key: "UPDATE", label: "Cập nhật", count: filterCounts.updates },
                {
                  key: "WARNINGS",
                  label: "Cảnh báo",
                  count: filterCounts.warnings,
                },
              ] as const
            ).map((tab) => {
              const active = itemFilter === tab.key;
              return (
                <button
                  key={tab.key}
                  type="button"
                  aria-pressed={active}
                  onClick={() => setItemFilter(tab.key)}
                  className={cn(
                    "inline-flex min-h-11 items-center gap-1.5 rounded-[var(--radius-control)] border px-3 py-2 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
                    active
                      ? "border-sage bg-sage-tint text-sage-ink"
                      : "border-border bg-surface text-text-secondary hover:bg-surface-tint hover:text-text-primary",
                  )}
                >
                  <span>{tab.label}</span>
                  <span className="rounded-full bg-surface px-1.5 py-0.5 text-[11px] tabular-nums">
                    {tab.count}
                  </span>
                </button>
              );
            })}
          </div>
        </div>

        {filteredItems.length === 0 ? (
          <div className="p-6 text-center text-sm text-text-muted">
            Không có công thức nào khớp bộ lọc đang chọn.
          </div>
        ) : (
          <>
            {/* Desktop Table */}
            <div className="hidden overflow-x-auto xl:block">
              <table className="w-full border-collapse text-left text-sm">
                <caption className="sr-only">
                  Bảng chi tiết các công thức trong bản Preview Import
                </caption>
                <thead className="border-b border-border bg-surface-tint text-xs font-semibold uppercase tracking-wide text-text-muted">
                  <tr>
                    <th scope="col" className="px-4 py-3">
                      Dòng
                    </th>
                    <th scope="col" className="px-4 py-3">
                      Mã &amp; Tên món
                    </th>
                    <th scope="col" className="px-4 py-3">
                      Hành động
                    </th>
                    <th scope="col" className="px-4 py-3">
                      Trạng thái kiểm tra
                    </th>
                    <th scope="col" className="px-4 py-3">
                      Trạng thái sau Import
                    </th>
                    <th scope="col" className="px-4 py-3">
                      Cấu phần
                    </th>
                    <th scope="col" className="px-4 py-3">
                      Chẩn đoán lỗi &amp; cảnh báo
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {filteredItems.map((item) => (
                    <PreviewItemDesktopRow key={item.id} item={item} />
                  ))}
                </tbody>
              </table>
            </div>

            {/* Mobile & Tablet Cards */}
            <div className="grid grid-cols-1 gap-3.5 p-4 md:grid-cols-2 xl:hidden">
              {filteredItems.map((item) => (
                <PreviewItemCard key={item.id} item={item} />
              ))}
            </div>
          </>
        )}

        {/* Action Footer */}
        <div className="flex flex-col-reverse gap-3 border-t border-border bg-surface-tint px-5 py-4 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex flex-wrap items-center gap-2.5">
            {canCancelBatch && (
              <Button
                type="button"
                variant="outline"
                size="md"
                className="min-h-11 border-danger/35 text-danger-ink hover:bg-danger-tint"
                isLoading={isCancelling}
                loadingLabel="Đang hủy Preview..."
                leftIcon={<Trash2 className="h-4 w-4" />}
                onClick={onRequestCancelBatch}
              >
                Hủy đợt Preview
              </Button>
            )}
          </div>

          <Button
            type="button"
            variant="primary"
            size="md"
            className="min-h-11 w-full sm:w-auto"
            disabled={!canProceedToConfirm}
            rightIcon={<ArrowRight className="h-4 w-4" />}
            onClick={onProceedToConfirm}
          >
            {canProceedToConfirm
              ? "Tiếp tục sang Xác nhận Import"
              : "Bị chặn — không thể Confirm"}
          </Button>
        </div>
      </Card>
    </div>
  );
}

function PreviewItemDesktopRow({ item }: { item: ImportBatchItemResponse }) {
  const hasPublishedWarning = item.warnings.some(
    (w) => w.code === "UPDATING_PUBLISHED_RECIPE",
  );

  return (
    <tr className="align-top transition-colors hover:bg-surface-tint/60">
      <td className="px-4 py-3.5 font-mono text-xs font-semibold text-text-secondary tabular-nums">
        #{item.rowNumber}
      </td>
      <td className="px-4 py-3.5">
        <div className="space-y-1">
          <p className="font-semibold text-text-primary">
            {item.title ?? "— (Thiếu tiêu đề)"}
          </p>
          <div className="flex flex-wrap items-center gap-2">
            <code className="rounded bg-surface-tint px-1.5 py-0.5 text-xs font-medium text-text-primary">
              {item.recipeCode ?? "CHƯA CÓ MÃ"}
            </code>
            {item.targetRecipeId && (
              <Link
                href={`/admin/recipes/${item.targetRecipeId}`}
                className="inline-flex min-h-9 items-center gap-1 text-xs font-semibold text-sage-ink underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
              >
                <span>Mở món hiện có</span>
                <ExternalLink className="h-3 w-3" aria-hidden="true" />
              </Link>
            )}
          </div>
          {item.targetRecipeVersion !== null && (
            <p className="text-[11px] text-text-muted tabular-nums">
              Phiên bản hiện tại: v{item.targetRecipeVersion}
            </p>
          )}
        </div>
      </td>
      <td className="px-4 py-3.5">
        <ImportActionBadge action={item.action} />
      </td>
      <td className="px-4 py-3.5">
        <ImportItemStatusBadge status={item.status} />
      </td>
      <td className="px-4 py-3.5">
        {item.targetStatus ? (
          <AdminRecipeStatusBadges status={item.targetStatus} />
        ) : (
          <span className="text-xs text-text-muted">Chưa xác định</span>
        )}
      </td>
      <td className="px-4 py-3.5 text-xs text-text-secondary tabular-nums">
        <div>{item.ingredientCount} nguyên liệu</div>
        <div>{item.cookingStepCount} bước nấu</div>
        <div>{item.imageCount} ảnh</div>
      </td>
      <td className="min-w-72 max-w-md px-4 py-3.5 space-y-2">
        {item.errors.length === 0 && item.warnings.length === 0 ? (
          <span className="inline-flex items-center gap-1.5 text-xs font-medium text-sage-ink">
            <CheckCircle2 className="h-4 w-4" aria-hidden="true" />
            <span>Sạch lỗi &amp; cảnh báo</span>
          </span>
        ) : (
          <>
            {hasPublishedWarning && (
              <div className="inline-flex items-center gap-1 rounded bg-butter-tint px-2 py-0.5 text-[11px] font-semibold text-on-butter">
                <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Ghi đè món PUBLISHED</span>
              </div>
            )}
            <ImportIssueList issues={item.errors} tone="error" />
            <ImportIssueList issues={item.warnings} tone="warning" />
          </>
        )}
      </td>
    </tr>
  );
}

function PreviewItemCard({ item }: { item: ImportBatchItemResponse }) {
  return (
    <article className="space-y-3 rounded-[var(--radius-control)] border border-border bg-surface p-4 shadow-soft">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          <Badge variant="outline" tabularNums>
            Dòng #{item.rowNumber}
          </Badge>
          <ImportActionBadge action={item.action} />
          <ImportItemStatusBadge status={item.status} />
        </div>
        {item.targetStatus && (
          <AdminRecipeStatusBadges status={item.targetStatus} />
        )}
      </div>

      <div>
        <h4 className="font-semibold text-text-primary">
          {item.title ?? "— (Thiếu tiêu đề)"}
        </h4>
        <div className="mt-1 flex flex-wrap items-center gap-2 text-xs text-text-muted">
          <code className="rounded bg-surface-tint px-1.5 py-0.5 font-medium text-text-primary">
            {item.recipeCode ?? "CHƯA CÓ MÃ"}
          </code>
          {item.targetRecipeVersion !== null && (
            <span className="tabular-nums">v{item.targetRecipeVersion}</span>
          )}
        </div>
      </div>

      <p className="text-xs text-text-secondary tabular-nums">
        {item.ingredientCount} nguyên liệu • {item.cookingStepCount} bước nấu •{" "}
        {item.imageCount} ảnh
      </p>

      {item.targetRecipeId && (
        <Link
          href={`/admin/recipes/${item.targetRecipeId}`}
          className={buttonVariants({
            variant: "outline",
            size: "sm",
            className: "min-h-11 w-full",
          })}
        >
          <span>Xem công thức hiện có</span>
          <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      )}

      {item.errors.length === 0 && item.warnings.length === 0 ? (
        <p className="inline-flex items-center gap-1.5 text-xs font-medium text-sage-ink">
          <CheckCircle2 className="h-4 w-4" aria-hidden="true" />
          <span>Hợp lệ, không có lỗi hay cảnh báo</span>
        </p>
      ) : (
        <div className="space-y-2 border-t border-border pt-2.5">
          <ImportIssueList issues={item.errors} tone="error" />
          <ImportIssueList issues={item.warnings} tone="warning" />
        </div>
      )}
    </article>
  );
}
