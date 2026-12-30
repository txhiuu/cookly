"use client";

import {
  AlertTriangle,
  ArrowLeft,
  CheckCircle2,
  RefreshCw,
  Rocket,
  RotateCcw,
  ShieldCheck,
} from "lucide-react";
import { useMemo, useRef, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Heading, Text } from "@/components/ui/typography";
import {
  formatImportFileSize,
  getPublishedUpdateWarningItems,
  IMPORT_CONFIRMING_LEASE_SECONDS,
  mapImportApiError,
  type MappedImportError,
} from "@/features/admin/admin-imports-api";
import type { ImportBatchDetailResponse } from "@/features/admin/types";
import {
  abbreviateBatchId,
  formatImportTimestamp,
  ImportBatchStatusBadge,
} from "./admin-import-ui";
import { ConfirmDialog } from "./ConfirmDialog";

export interface AdminImportConfirmStepProps {
  batch: ImportBatchDetailResponse;
  isConfirming: boolean;
  isRefreshing: boolean;
  confirmError: unknown;
  onBackToPreview: () => void;
  onRefreshBatch: () => void;
  onUploadAnother: () => void;
  onJumpToResult: () => void;
  onExecuteConfirm: () => void;
  onClearConfirmError: () => void;
}

export function AdminImportConfirmStep({
  batch,
  isConfirming,
  isRefreshing,
  confirmError,
  onBackToPreview,
  onRefreshBatch,
  onUploadAnother,
  onJumpToResult,
  onExecuteConfirm,
  onClearConfirmError,
}: AdminImportConfirmStepProps) {
  const [publishedAck, setPublishedAck] = useState(false);
  const [isConfirmDialogOpen, setIsConfirmDialogOpen] = useState(false);
  const openDialogButtonRef = useRef<HTMLButtonElement | null>(null);

  const publishedWarningItems = useMemo(
    () => getPublishedUpdateWarningItems(batch),
    [batch],
  );

  const executionStats = useMemo(() => {
    let draftCount = 0;
    let pendingReviewCount = 0;
    let totalImageCount = 0;
    for (const item of batch.items) {
      if (item.targetStatus === "DRAFT") {
        draftCount += 1;
      } else if (item.targetStatus === "PENDING_REVIEW") {
        pendingReviewCount += 1;
      }
      totalImageCount += item.imageCount;
    }
    return {
      draftCount,
      pendingReviewCount,
      totalImageCount,
    };
  }, [batch.items]);

  const mappedConfirmError: MappedImportError | null = confirmError
    ? mapImportApiError(confirmError, "confirm")
    : null;

  const canConfirmState = batch.canConfirm && batch.status === "PREVIEWED";
  const requiresPublishedAck = publishedWarningItems.length > 0;
  const isConfirmButtonDisabled =
    !canConfirmState ||
    isConfirming ||
    (requiresPublishedAck && !publishedAck);

  return (
    <div className="space-y-5">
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
              <Heading variant="h2" as="h2" className="text-xl">
                Xác nhận thực thi Import ({batch.originalFilename})
              </Heading>
              <Text variant="body-sm" className="text-text-secondary">
                Rà soát tác động trước khi nhấn thực thi. Khi xác nhận, máy chủ
                giữ lease {IMPORT_CONFIRMING_LEASE_SECONDS} giây để upload ảnh và
                ghi toàn bộ công thức vào PostgreSQL theo transaction an toàn.
              </Text>
            </div>

            <div className="flex flex-wrap items-center gap-2.5">
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11"
                disabled={isConfirming}
                leftIcon={<ArrowLeft className="h-4 w-4" />}
                onClick={onBackToPreview}
              >
                Quay lại Preview
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11"
                isLoading={isRefreshing}
                disabled={isConfirming}
                leftIcon={<RefreshCw className="h-4 w-4" />}
                onClick={onRefreshBatch}
              >
                Làm mới trạng thái
              </Button>
            </div>
          </div>

          {/* Planned Mutations Overview */}
          <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2 lg:grid-cols-4">
            <div className="rounded-[var(--radius-control)] border border-sage/30 bg-sage-tint/50 p-4">
              <p className="text-xs font-medium text-sage-ink">
                Công thức sẽ TẠO MỚI
              </p>
              <p className="mt-1 text-2xl font-bold text-sage-ink tabular-nums">
                {batch.createCount}
              </p>
              <p className="mt-1 text-xs text-sage-ink/85">
                Ghi log <code className="font-mono">IMPORT_CREATE</code>
              </p>
            </div>

            <div className="rounded-[var(--radius-control)] border border-butter/60 bg-butter-tint/60 p-4">
              <p className="text-xs font-medium text-on-butter">
                Công thức sẽ CẬP NHẬT
              </p>
              <p className="mt-1 text-2xl font-bold text-on-butter tabular-nums">
                {batch.updateCount}
              </p>
              <p className="mt-1 text-xs text-on-butter/85">
                Ghi log <code className="font-mono">IMPORT_UPDATE</code>
              </p>
            </div>

            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-4">
              <p className="text-xs font-medium text-text-muted">
                Ảnh sẽ upload ở pha Confirm
              </p>
              <p className="mt-1 text-2xl font-bold text-text-primary tabular-nums">
                {executionStats.totalImageCount}
              </p>
              <p className="mt-1 text-xs text-text-muted">
                Rollback tự động nếu upload lỗi
              </p>
            </div>

            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-4">
              <p className="text-xs font-medium text-text-muted">
                Trạng thái sau Import
              </p>
              <p className="mt-1 text-sm font-bold text-text-primary tabular-nums">
                {executionStats.pendingReviewCount} PENDING_REVIEW •{" "}
                {executionStats.draftCount} DRAFT
              </p>
              <p className="mt-1 text-xs text-text-muted">
                Không tự động xuất bản PUBLISHED
              </p>
            </div>
          </div>

          <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-4 text-xs leading-relaxed text-text-secondary">
            <div className="flex items-start gap-2.5">
              <ShieldCheck
                className="mt-0.5 h-4.5 w-4.5 shrink-0 text-sage-ink"
                aria-hidden="true"
              />
              <div className="space-y-1">
                <p className="font-semibold text-text-primary">
                  Cơ chế bảo vệ nhất quán dữ liệu &amp; Idempotency
                </p>
                <p>
                  Hạn Preview tới{" "}
                  <strong className="tabular-nums text-text-primary">
                    {formatImportTimestamp(batch.expiresAt)}
                  </strong>
                  . Nếu Batch đã hoàn tất và gọi lại Confirm, Backend trả về kết
                  quả idempotent mà không tạo bản sao. Nếu quá trình xử lý bị
                  hết hạn lease hoặc lỗi kho lưu trữ ảnh (
                  <code className="font-mono">503 MEDIA_STORAGE_DISABLED</code>
                  ), hệ thống thu hồi tài nguyên tạm và không ghi dở dang.
                </p>
              </div>
            </div>
          </div>

          {/* Published Overwrite Acknowledgment */}
          {requiresPublishedAck && canConfirmState && (
            <div className="space-y-3 rounded-[var(--radius-control)] border border-butter/80 bg-butter-tint/70 p-4">
              <div className="flex items-start gap-2.5 text-on-butter">
                <AlertTriangle
                  className="mt-0.5 h-5 w-5 shrink-0"
                  aria-hidden="true"
                />
                <div className="space-y-1 text-sm">
                  <p className="font-semibold">
                    Lưu ý đặc biệt: {publishedWarningItems.length} công thức
                    hiện đang PUBLISHED sẽ được ghi đè và gỡ xuất bản tạm thời
                  </p>
                  <p className="text-xs leading-relaxed">
                    Các mã bị ảnh hưởng:{" "}
                    <strong>
                      {publishedWarningItems
                        .map((item) => item.recipeCode ?? `#${item.rowNumber}`)
                        .join(", ")}
                    </strong>
                    . Ngay khi Confirm thành công, người dùng ngoài website sẽ
                    tạm thời không thấy các món này cho tới khi Admin phê duyệt
                    Publish lại.
                  </p>
                </div>
              </div>

              <div className="border-t border-butter/50 pt-3">
                <Checkbox
                  id="ack-published-overwrite"
                  checked={publishedAck}
                  disabled={isConfirming}
                  onChange={(event) => {
                    setPublishedAck(event.target.checked);
                    if (mappedConfirmError) {
                      onClearConfirmError();
                    }
                  }}
                  label={`Tôi hiểu tác động và xác nhận chuyển ${publishedWarningItems.length} công thức PUBLISHED sang kiểm duyệt lại`}
                />
              </div>
            </div>
          )}

          {/* Error Feedback Banner */}
          {mappedConfirmError && (
            <FeedbackBanner
              tone={mappedConfirmError.isRateLimited ? "warning" : "error"}
              title={mappedConfirmError.title}
              message={`${mappedConfirmError.message} (Mã: ${mappedConfirmError.errorCode})`}
              action={
                mappedConfirmError.shouldRefetchBatch ? (
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11 bg-surface"
                    isLoading={isRefreshing}
                    onClick={onRefreshBatch}
                  >
                    Kiểm tra lại trạng thái Batch
                  </Button>
                ) : mappedConfirmError.requiresReupload ? (
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11 bg-surface"
                    onClick={onUploadAnother}
                  >
                    Tải gói ZIP mới
                  </Button>
                ) : undefined
              }
            />
          )}

          {!canConfirmState && (
            <FeedbackBanner
              tone="warning"
              title="Trạng thái Batch không thể tiếp tục Confirm"
              message={
                batch.failureReason ||
                `Batch hiện ở trạng thái ${batch.status}. Vui lòng tải gói ZIP mới nếu cần chạy đợt Import khác.`
              }
              action={
                <div className="flex flex-wrap gap-2">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11 bg-surface"
                    onClick={onJumpToResult}
                  >
                    Xem báo cáo Batch
                  </Button>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11 bg-surface"
                    leftIcon={<RotateCcw className="h-4 w-4" />}
                    onClick={onUploadAnother}
                  >
                    Tải gói ZIP mới
                  </Button>
                </div>
              }
            />
          )}

          <div className="flex flex-col-reverse gap-3 border-t border-border pt-4 sm:flex-row sm:items-center sm:justify-between">
            <div className="flex items-center gap-2 text-xs text-text-muted">
              <CheckCircle2
                className="h-4 w-4 shrink-0 text-sage-ink"
                aria-hidden="true"
              />
              <span>
                Bấm nút xác nhận để mở hộp thoại kiểm tra lần cuối trước khi gọi{" "}
                <code className="font-mono">POST /confirm</code>.
              </span>
            </div>

            <Button
              ref={openDialogButtonRef}
              type="button"
              variant="primary"
              size="lg"
              className="min-h-11 w-full sm:w-auto"
              isLoading={isConfirming}
              loadingLabel="Đang thực thi Import..."
              disabled={isConfirmButtonDisabled}
              leftIcon={<Rocket className="h-4 w-4" />}
              onClick={() => {
                if (!isConfirmButtonDisabled) {
                  setIsConfirmDialogOpen(true);
                }
              }}
            >
              Xác nhận &amp; Thực thi Import
            </Button>
          </div>
        </CardContent>
      </Card>

      <ConfirmDialog
        isOpen={isConfirmDialogOpen}
        tone={requiresPublishedAck ? "warning" : "neutral"}
        title="Xác nhận thực thi Batch Import?"
        description={`Hệ thống sẽ xử lý ${batch.totalRecipes} công thức (${batch.createCount} tạo mới, ${batch.updateCount} cập nhật) và ${executionStats.totalImageCount} ảnh đính kèm.`}
        confirmLabel="Thực thi Import ngay"
        confirmLoadingLabel="Đang upload ảnh & ghi dữ liệu..."
        cancelLabel="Xem lại Preview"
        isConfirming={isConfirming}
        returnFocusRef={openDialogButtonRef}
        onCancel={() => {
          if (!isConfirming) {
            setIsConfirmDialogOpen(false);
          }
        }}
        onConfirm={() => {
          if (isConfirming) {
            return;
          }
          setIsConfirmDialogOpen(false);
          onExecuteConfirm();
        }}
      >
        <div className="space-y-2 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3 text-xs leading-relaxed text-text-secondary">
          <p>
            Gói tệp: <strong className="text-text-primary">{batch.originalFilename}</strong>
          </p>
          <p>
            Trạng thái mục tiêu:{" "}
            <strong className="text-text-primary">
              {executionStats.pendingReviewCount} PENDING_REVIEW,{" "}
              {executionStats.draftCount} DRAFT
            </strong>
            .
          </p>
          {requiresPublishedAck && (
            <p className="font-semibold text-on-butter">
              Bao gồm {publishedWarningItems.length} công thức đang PUBLISHED sẽ
              chuyển sang trạng thái kiểm duyệt lại.
            </p>
          )}
        </div>
      </ConfirmDialog>
    </div>
  );
}
