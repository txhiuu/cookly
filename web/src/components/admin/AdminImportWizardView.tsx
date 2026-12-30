"use client";

import { useQueryClient } from "@tanstack/react-query";
import { BookOpen, ClipboardCheck, FileSpreadsheet } from "lucide-react";
import Link from "next/link";
import { useCallback, useRef, useState } from "react";
import { useAccessibleAnnouncer } from "@/components/admin/admin-recipe-ui";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { buttonVariants } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { ErrorState } from "@/components/ui/error-state";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import {
  DEFAULT_ADMIN_IMPORT_PAGE_SIZE,
  DEFAULT_ADMIN_IMPORT_SORT,
  fetchImportBatchDetail,
  formatImportFileSize,
  mapImportApiError,
  triggerBrowserFileDownload,
} from "@/features/admin/admin-imports-api";
import type {
  ImportBatchDetailResponse,
  ImportBatchStatus,
} from "@/features/admin/types";
import {
  useAdminImportBatchDetailQuery,
  useAdminImportBatchesQuery,
  useCancelRecipeImportMutation,
  useConfirmRecipeImportMutation,
  useDownloadImportTemplateMutation,
  usePreviewRecipeImportMutation,
} from "@/features/admin/use-admin-imports-query";
import { ApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import { AdminImportConfirmStep } from "./AdminImportConfirmStep";
import { AdminImportHistorySection } from "./AdminImportHistorySection";
import { AdminImportPreviewStep } from "./AdminImportPreviewStep";
import { AdminImportResultStep } from "./AdminImportResultStep";
import { AdminImportUploadStep } from "./AdminImportUploadStep";
import {
  abbreviateBatchId,
  canStepBeVisited,
  ImportWizardStepper,
  type ImportWizardStepId,
  resolveDefaultStepForBatch,
} from "./admin-import-ui";

interface CancelTargetState {
  batchId: string;
  filename: string;
  fromActivePreview: boolean;
}

export function AdminImportWizardView() {
  const { user, reportBackendForbidden } = useAdminSession();
  const queryClient = useQueryClient();
  const { announcement, announce, hasSharedLiveRegion } =
    useAccessibleAnnouncer();

  const [currentStep, setCurrentStep] = useState<ImportWizardStepId>(1);
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [uploadProgress, setUploadProgress] = useState<number | null>(null);
  const [activeBatchId, setActiveBatchId] = useState<string | null>(null);
  const [openingBatchId, setOpeningBatchId] = useState<string | null>(null);
  const [confirmError, setConfirmError] = useState<unknown>(null);
  const [isIdempotentReplay, setIsIdempotentReplay] = useState(false);
  const [cancelTarget, setCancelTarget] = useState<CancelTargetState | null>(
    null,
  );
  const [actionBanner, setActionBanner] = useState<{
    tone: "success" | "info" | "warning" | "error";
    title: string;
    message: string;
  } | null>(null);

  const [historyStatusFilter, setHistoryStatusFilter] = useState<string>("ALL");
  const [historySort, setHistorySort] = useState<string>(
    DEFAULT_ADMIN_IMPORT_SORT,
  );
  const [historyPage, setHistoryPage] = useState<number>(0);
  const [historyPageSize, setHistoryPageSize] = useState<number>(
    DEFAULT_ADMIN_IMPORT_PAGE_SIZE,
  );

  const confirmInFlightRef = useRef<string | null>(null);
  const stepPanelRef = useRef<HTMLDivElement | null>(null);

  const scrollStepIntoView = useCallback(() => {
    const el = stepPanelRef.current;
    if (!el) {
      return;
    }
    if (typeof el.focus === "function") {
      el.focus({ preventScroll: true });
    }
    if (typeof el.scrollIntoView === "function") {
      el.scrollIntoView({
        behavior: "smooth",
        block: "start",
      });
    }
  }, []);

  const batchDetailQuery = useAdminImportBatchDetailQuery({
    userId: user.id,
    batchId: activeBatchId,
    enabled: Boolean(activeBatchId),
    onForbidden: reportBackendForbidden,
  });

  const historyQuery = useAdminImportBatchesQuery({
    userId: user.id,
    params: {
      status:
        historyStatusFilter !== "ALL"
          ? (historyStatusFilter as ImportBatchStatus)
          : null,
      page: historyPage,
      size: historyPageSize,
      sort: historySort,
    },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const downloadTemplateMutation = useDownloadImportTemplateMutation({
    onForbidden: reportBackendForbidden,
  });
  const previewMutation = usePreviewRecipeImportMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });
  const confirmMutation = useConfirmRecipeImportMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });
  const cancelMutation = useCancelRecipeImportMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const activeBatch: ImportBatchDetailResponse | null =
    batchDetailQuery.data ?? null;

  function handleSelectStep(stepId: ImportWizardStepId) {
    if (!canStepBeVisited(stepId, activeBatch)) {
      return;
    }
    setCurrentStep(stepId);
    announce(`Chuyển sang Bước ${stepId} trong quy trình Import Excel/ZIP.`);
  }

  async function handleDownloadTemplate() {
    setActionBanner(null);
    downloadTemplateMutation.reset();
    try {
      const result = await downloadTemplateMutation.mutateAsync();
      triggerBrowserFileDownload(result.blob, result.filename);
      const sizeText = formatImportFileSize(result.sizeBytes);
      setActionBanner({
        tone: "success",
        title: `Đã tải tệp mẫu ${result.filename}`,
        message: `Kích thước ${sizeText}. Điền dữ liệu vào 4 sheet rồi nén cùng thư mục images/ thành một tệp .zip trước khi tải lên.`,
      });
      announce(`Đã tải xuống tệp mẫu chuẩn ${result.filename}.`);
    } catch (error) {
      const mapped = mapImportApiError(error, "template");
      announce(`Không thể tải tệp mẫu: ${mapped.message}`);
    }
  }

  function handleSelectFile(file: File | null) {
    setSelectedFile(file);
    setUploadProgress(null);
    if (previewMutation.isError) {
      previewMutation.reset();
    }
  }

  async function handleStartPreview(file: File) {
    setActionBanner(null);
    setConfirmError(null);
    setIsIdempotentReplay(false);
    setUploadProgress(0);

    try {
      const detail = await previewMutation.mutateAsync({
        file,
        onUploadProgress: (percent) => {
          setUploadProgress(percent);
        },
      });
      setUploadProgress(100);
      setActiveBatchId(detail.batchId);
      setCurrentStep(2);

      if (detail.canConfirm && detail.status === "PREVIEWED") {
        announce(
          `Preview hoàn tất cho ${detail.originalFilename}: ${detail.createCount} tạo mới, ${detail.updateCount} cập nhật, sẵn sàng Confirm.`,
        );
      } else {
        announce(
          `Preview phát hiện ${detail.errorCount + detail.globalErrors.length} lỗi chặn trong ${detail.originalFilename}.`,
        );
      }
      scrollStepIntoView();
    } catch (error) {
      setUploadProgress(null);
      const mapped = mapImportApiError(error, "upload");
      announce(`Lỗi khi kiểm tra Preview: ${mapped.message}`);
    }
  }

  async function handleExecuteConfirm() {
    if (!activeBatch) {
      return;
    }
    const batchId = activeBatch.batchId;
    if (
      confirmMutation.isPending ||
      confirmInFlightRef.current === batchId
    ) {
      return;
    }

    confirmInFlightRef.current = batchId;
    const wasAlreadyCompleted = activeBatch.status === "COMPLETED";
    setConfirmError(null);
    setActionBanner(null);

    try {
      const result = await confirmMutation.mutateAsync(batchId);
      setIsIdempotentReplay(wasAlreadyCompleted);
      setCurrentStep(4);

      queryClient.setQueryData<ImportBatchDetailResponse>(
        queryKeys.admin.importDetail(user.id, batchId),
        (prev) => {
          if (!prev) {
            return prev;
          }
          return {
            ...prev,
            status: result.status,
            confirmedAt: result.confirmedAt ?? prev.confirmedAt,
            completedAt: result.completedAt ?? prev.completedAt,
            canConfirm: false,
            result,
          };
        },
      );

      announce(
        `Import hoàn tất: đã tạo mới ${result.createdCount} và cập nhật ${result.updatedCount} công thức.`,
      );
      scrollStepIntoView();
    } catch (error) {
      setConfirmError(error);
      const mapped = mapImportApiError(error, "confirm");
      announce(`Confirm Import không thành công: ${mapped.message}`);
    } finally {
      if (confirmInFlightRef.current === batchId) {
        confirmInFlightRef.current = null;
      }
    }
  }

  async function handleOpenHistoryBatch(batchId: string) {
    setActionBanner(null);
    setConfirmError(null);
    setIsIdempotentReplay(false);
    setOpeningBatchId(batchId);

    try {
      const detail = await queryClient.fetchQuery({
        queryKey: queryKeys.admin.importDetail(user.id, batchId),
        queryFn: ({ signal }) => fetchImportBatchDetail(batchId, signal),
        staleTime: 0,
      });
      setActiveBatchId(detail.batchId);
      const nextStep = resolveDefaultStepForBatch(detail);
      setCurrentStep(nextStep);
      announce(
        `Đã mở đợt import ${detail.originalFilename} (${detail.status}).`,
      );
      scrollStepIntoView();
    } catch (error) {
      if (error instanceof ApiError && error.status === 403) {
        reportBackendForbidden();
        return;
      }
      const mapped = mapImportApiError(error, "detail");
      setActionBanner({
        tone: "error",
        title: mapped.title,
        message: mapped.message,
      });
      announce(`Không thể mở batch: ${mapped.message}`);
    } finally {
      setOpeningBatchId(null);
    }
  }

  async function handleConfirmCancelBatch() {
    if (!cancelTarget || cancelMutation.isPending) {
      return;
    }
    const target = cancelTarget;
    try {
      const updated = await cancelMutation.mutateAsync(target.batchId);
      setCancelTarget(null);
      if (activeBatchId === updated.batchId || target.fromActivePreview) {
        setCurrentStep(4);
      }
      setActionBanner({
        tone: "info",
        title: `Đã hủy đợt Preview ${updated.originalFilename}`,
        message: `Batch ${abbreviateBatchId(updated.batchId)} đã chuyển sang CANCELLED và giải phóng tệp staging.`,
      });
      announce(`Đã hủy đợt Preview ${updated.originalFilename}.`);
    } catch (error) {
      setCancelTarget(null);
      const mapped = mapImportApiError(error, "cancel");
      setActionBanner({
        tone: "error",
        title: mapped.title,
        message: mapped.message,
      });
      announce(`Không thể hủy batch: ${mapped.message}`);
    }
  }

  function handleStartNewUpload() {
    setSelectedFile(null);
    setUploadProgress(null);
    setConfirmError(null);
    setActionBanner(null);
    previewMutation.reset();
    setCurrentStep(1);
    announce("Quay lại Bước 1 để tải gói ZIP mới.");
    scrollStepIntoView();
  }

  return (
    <div className="space-y-6">
      {!hasSharedLiveRegion && (
        <div
          id="announce"
          role="status"
          aria-live="polite"
          aria-atomic="true"
          className="sr-only"
        >
          {announcement}
        </div>
      )}

      {/* Page Header */}
      <header className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between">
        <div>
          <p className="text-xs font-semibold uppercase tracking-wider text-sage-ink">
            Công cụ nhập dữ liệu hàng loạt
          </p>
          <Heading variant="h1" as="h1" className="mt-1 text-2xl sm:text-3xl">
            Nhập Excel / ZIP 4 sheet
          </Heading>
          <Text variant="body-sm" className="mt-1.5 max-w-3xl text-text-secondary">
            Quy trình an toàn 2 pha cho{" "}
            <strong className="text-text-primary">
              cookly_recipes_import.zip
            </strong>
            : kiểm tra schema 4 sheet + ảnh ở Preview trước khi ghi dữ liệu vào
            hệ thống ở Confirm.
          </Text>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <Link
            href="/admin/recipes/review"
            className={buttonVariants({
              variant: "outline",
              size: "sm",
              className: "min-h-11",
            })}
          >
            <ClipboardCheck className="h-4 w-4" aria-hidden="true" />
            <span>Hàng đợi duyệt</span>
          </Link>
          <Link
            href="/admin/recipes"
            className={buttonVariants({
              variant: "outline",
              size: "sm",
              className: "min-h-11",
            })}
          >
            <BookOpen className="h-4 w-4" aria-hidden="true" />
            <span>Quản lý công thức</span>
          </Link>
        </div>
      </header>

      {/* 4-Step Wizard Navigation */}
      <div
        ref={stepPanelRef}
        tabIndex={-1}
        className="outline-none focus:outline-none"
      >
        <ImportWizardStepper
          currentStep={currentStep}
          activeBatch={activeBatch}
          onSelectStep={handleSelectStep}
        />
      </div>

      {/* Transient Global Action Banner (e.g. template downloaded, cancel confirmation) */}
      {actionBanner && (
        <FeedbackBanner
          tone={actionBanner.tone}
          title={actionBanner.title}
          message={actionBanner.message}
        />
      )}

      {/* Active Step Panel */}
      {currentStep === 1 && (
        <AdminImportUploadStep
          selectedFile={selectedFile}
          onSelectFile={handleSelectFile}
          onStartPreview={(file) => void handleStartPreview(file)}
          isUploading={previewMutation.isPending}
          uploadProgress={uploadProgress}
          uploadError={previewMutation.isError ? previewMutation.error : null}
          isDownloadingTemplate={downloadTemplateMutation.isPending}
          templateError={
            downloadTemplateMutation.isError
              ? downloadTemplateMutation.error
              : null
          }
          onDownloadTemplate={() => void handleDownloadTemplate()}
          hasActiveBatch={Boolean(activeBatch)}
          onBackToActiveBatch={() => {
            if (activeBatch) {
              setCurrentStep(resolveDefaultStepForBatch(activeBatch));
            }
          }}
        />
      )}

      {currentStep >= 2 && activeBatchId && !activeBatch && batchDetailQuery.isPending && (
        <div
          aria-busy="true"
          aria-label="Đang tải chi tiết đợt import..."
          className="space-y-4 rounded-[var(--radius-card)] border border-border bg-surface p-6 shadow-soft"
        >
          <Skeleton className="h-8 w-64" />
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            <Skeleton className="h-20 w-full" />
            <Skeleton className="h-20 w-full" />
            <Skeleton className="h-20 w-full" />
            <Skeleton className="h-20 w-full" />
          </div>
          <Skeleton className="h-56 w-full" />
        </div>
      )}

      {currentStep >= 2 &&
        activeBatchId &&
        !activeBatch &&
        batchDetailQuery.isError && (
          <ErrorState
            title={mapImportApiError(batchDetailQuery.error, "detail").title}
            message={
              mapImportApiError(batchDetailQuery.error, "detail").message
            }
            retryLabel="Thử tải lại"
            onRetry={() => void batchDetailQuery.refetch()}
          />
        )}

      {currentStep === 2 && activeBatch && (
        <AdminImportPreviewStep
          batch={activeBatch}
          isRefreshing={batchDetailQuery.isFetching}
          isCancelling={cancelMutation.isPending}
          onRefreshBatch={() => void batchDetailQuery.refetch()}
          onRequestCancelBatch={() =>
            setCancelTarget({
              batchId: activeBatch.batchId,
              filename: activeBatch.originalFilename,
              fromActivePreview: true,
            })
          }
          onUploadAnother={handleStartNewUpload}
          onProceedToConfirm={() => {
            if (activeBatch.canConfirm && activeBatch.status === "PREVIEWED") {
              setConfirmError(null);
              setCurrentStep(3);
              announce("Chuyển sang Bước 3: Xác nhận thực thi Import.");
              scrollStepIntoView();
            }
          }}
          onJumpToResult={() => {
            setCurrentStep(4);
            scrollStepIntoView();
          }}
        />
      )}

      {currentStep === 3 && activeBatch && (
        <AdminImportConfirmStep
          key={activeBatch.batchId}
          batch={activeBatch}
          isConfirming={confirmMutation.isPending}
          isRefreshing={batchDetailQuery.isFetching}
          confirmError={confirmError}
          onBackToPreview={() => {
            setConfirmError(null);
            setCurrentStep(2);
            announce("Quay lại Bước 2: Kiểm tra Preview.");
          }}
          onRefreshBatch={() => {
            void (async () => {
              const res = await batchDetailQuery.refetch();
              const latest = res.data;
              if (latest?.status === "COMPLETED") {
                setConfirmError(null);
                setCurrentStep(4);
                announce(
                  `Batch ${latest.originalFilename} đã hoàn tất trên máy chủ.`,
                );
              }
            })();
          }}
          onUploadAnother={handleStartNewUpload}
          onJumpToResult={() => {
            setCurrentStep(4);
            scrollStepIntoView();
          }}
          onExecuteConfirm={() => void handleExecuteConfirm()}
          onClearConfirmError={() => setConfirmError(null)}
        />
      )}

      {currentStep === 4 && activeBatch && (
        <div className="space-y-4">
          {Boolean(confirmError) && (
            <FeedbackBanner
              tone={
                mapImportApiError(confirmError, "confirm").isRateLimited
                  ? "warning"
                  : "error"
              }
              title={mapImportApiError(confirmError, "confirm").title}
              message={`${mapImportApiError(confirmError, "confirm").message} (Mã: ${mapImportApiError(confirmError, "confirm").errorCode})`}
            />
          )}
          <AdminImportResultStep
            batch={activeBatch}
            isIdempotentReplay={isIdempotentReplay}
            isRefreshing={batchDetailQuery.isFetching}
            onRefreshBatch={() => void batchDetailQuery.refetch()}
            onStartNewImport={handleStartNewUpload}
          />
        </div>
      )}

      {currentStep >= 2 && !activeBatchId && (
        <FeedbackBanner
          tone="info"
          title="Chưa có đợt Preview nào đang mở"
          message="Vui lòng tải một gói nén .zip ở Bước 1 hoặc mở lại một đợt từ bảng Lịch sử bên dưới."
          action={
            <button
              type="button"
              onClick={handleStartNewUpload}
              className="inline-flex min-h-11 items-center gap-2 rounded-[var(--radius-control)] border border-border bg-surface px-4 py-2 text-xs font-semibold text-text-primary hover:bg-surface-tint"
            >
              <FileSpreadsheet className="h-4 w-4" aria-hidden="true" />
              <span>Về Bước 1</span>
            </button>
          }
        />
      )}

      {/* Batch History Table / Reopen Panel */}
      <AdminImportHistorySection
        activeBatchId={activeBatchId}
        statusFilter={historyStatusFilter}
        sortOption={historySort}
        data={historyQuery.data}
        isLoading={historyQuery.isPending}
        isFetching={historyQuery.isFetching}
        error={historyQuery.isError ? historyQuery.error : null}
        loadingBatchId={openingBatchId}
        cancellingBatchId={
          cancelMutation.isPending ? (cancelTarget?.batchId ?? null) : null
        }
        onStatusFilterChange={(next) => {
          setHistoryStatusFilter(next);
          setHistoryPage(0);
        }}
        onSortOptionChange={(next) => {
          setHistorySort(next);
          setHistoryPage(0);
        }}
        onPageChange={(nextPage) => setHistoryPage(nextPage)}
        onPageSizeChange={(nextSize) => {
          setHistoryPageSize(nextSize);
          setHistoryPage(0);
        }}
        onRefresh={() => void historyQuery.refetch()}
        onOpenBatch={(batchId) => void handleOpenHistoryBatch(batchId)}
        onRequestCancelBatch={(batch) =>
          setCancelTarget({
            batchId: batch.batchId,
            filename: batch.originalFilename,
            fromActivePreview: activeBatchId === batch.batchId,
          })
        }
      />

      {/* Cancel Preview Confirmation Dialog */}
      <ConfirmDialog
        isOpen={Boolean(cancelTarget)}
        tone="danger"
        title="Hủy đợt Preview Import này?"
        description={
          cancelTarget
            ? `Gói "${cancelTarget.filename}" (${abbreviateBatchId(cancelTarget.batchId)}) sẽ chuyển sang trạng thái CANCELLED và xóa tệp ZIP tạm trên máy chủ.`
            : undefined
        }
        confirmLabel="Xác nhận hủy Preview"
        confirmLoadingLabel="Đang hủy..."
        cancelLabel="Giữ lại"
        isConfirming={cancelMutation.isPending}
        onCancel={() => {
          if (!cancelMutation.isPending) {
            setCancelTarget(null);
          }
        }}
        onConfirm={() => void handleConfirmCancelBatch()}
      />
    </div>
  );
}
