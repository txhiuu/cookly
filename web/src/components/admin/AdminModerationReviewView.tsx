"use client";

import {
  AlertTriangle,
  ArrowLeft,
  CheckCircle2,
  Eye,
  History,
  RefreshCw,
  ShieldCheck,
  XCircle,
} from "lucide-react";
import Link from "next/link";
import { useId, useRef, useState } from "react";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import {
  AdminRecipeMainContent,
  AdminRecipeMetadataSidebar,
  AdminRecipeDetailSkeleton,
} from "@/components/admin/AdminRecipeReadonlySections";
import {
  AdminRecipeStatusBadges,
  formatAdminRecipeDateTime,
  getModerationActionMeta,
  getRecipeSourceLabel,
  getRecipeStatusLabel,
  useAccessibleAnnouncer,
} from "@/components/admin/admin-recipe-ui";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Textarea } from "@/components/ui/textarea";
import { useToast } from "@/components/ui/toast";
import {
  mapAdminRecipeError,
  MAX_REJECTION_REASON_LENGTH,
  validateRejectionReasonInput,
  type MappedAdminRecipeError,
} from "@/features/admin/admin-recipes-api";
import type { AdminRecipeStatus } from "@/features/admin/types";
import {
  useAdminRecipeDetailWithEtagQuery,
  useAdminRecipeModerationLogsQuery,
  usePublishAdminRecipeMutation,
  useRejectAdminRecipeMutation,
} from "@/features/admin/use-admin-recipes-query";
import { cn } from "@/lib/cn";

type ReviewModalKind = "publish" | "reject" | null;

interface ModerationConflictBannerState {
  recipeId: string;
  kind:
    | "PRECONDITION_FAILED"
    | "PRECONDITION_REQUIRED"
    | "INVALID_IF_MATCH"
    | "STATE_TRANSITION";
  errorCode: string;
  title: string;
  message: string;
  sentIfMatch: string | null;
  reloadedVersion: number | null;
  reloadedStatus: AdminRecipeStatus | null;
  reloadedEtag: string | null;
  keptReason: boolean;
}

interface ModerationSuccessBannerState {
  recipeId: string;
  action: "PUBLISH" | "REJECT";
  recipeCode: string;
  title: string;
  newStatus: AdminRecipeStatus;
  newVersion: number;
  newEtag: string | null;
}

export interface AdminModerationReviewViewProps {
  recipeId: string;
}

export function AdminModerationReviewView({
  recipeId,
}: AdminModerationReviewViewProps) {
  const { user, reportBackendForbidden } = useAdminSession();
  const { pushToast } = useToast();
  const { announcement, announce, hasSharedLiveRegion } =
    useAccessibleAnnouncer();

  const [modalState, setModalState] = useState<{
    recipeId: string;
    kind: ReviewModalKind;
  } | null>(null);
  const [rejectionReasonsByRecipeId, setRejectionReasonsByRecipeId] = useState<
    Record<string, string>
  >({});
  const [rejectionFieldErrorState, setRejectionFieldErrorState] = useState<{
    recipeId: string;
    message: string;
  } | null>(null);
  const [conflictState, setConflictState] =
    useState<ModerationConflictBannerState | null>(null);
  const [actionError, setActionError] = useState<{
    recipeId: string;
    error: MappedAdminRecipeError;
  } | null>(null);
  const [modalErrorState, setModalErrorState] = useState<{
    recipeId: string;
    error: MappedAdminRecipeError;
  } | null>(null);
  const [moderationSuccess, setModerationSuccess] =
    useState<ModerationSuccessBannerState | null>(null);

  const modalTriggerRef = useRef<HTMLButtonElement | null>(null);
  const conflictBannerRef = useRef<HTMLDivElement | null>(null);
  const rejectReasonRef = useRef<HTMLTextAreaElement | null>(null);
  const rejectReasonId = useId();
  const rejectCounterId = useId();
  const rejectErrorId = useId();

  const modalKind: ReviewModalKind =
    modalState?.recipeId === recipeId ? modalState.kind : null;
  const setModalKind = (nextKind: ReviewModalKind) =>
    setModalState(nextKind ? { recipeId, kind: nextKind } : null);

  const rejectionFieldError: string | null =
    rejectionFieldErrorState?.recipeId === recipeId
      ? rejectionFieldErrorState.message
      : null;
  const setRejectionFieldError = (nextMessage: string | null) =>
    setRejectionFieldErrorState(
      nextMessage ? { recipeId, message: nextMessage } : null,
    );

  const modalError: MappedAdminRecipeError | null =
    modalErrorState?.recipeId === recipeId ? modalErrorState.error : null;
  const setModalError = (
    nextError: MappedAdminRecipeError | null,
    targetId = recipeId,
  ) =>
    setModalErrorState(
      nextError ? { recipeId: targetId, error: nextError } : null,
    );

  const detailQuery = useAdminRecipeDetailWithEtagQuery({
    userId: user.id,
    recipeId,
    enabled: Boolean(recipeId),
    onForbidden: reportBackendForbidden,
  });

  const recentLogsQuery = useAdminRecipeModerationLogsQuery({
    userId: user.id,
    recipeId,
    params: { page: 0, size: 5 },
    enabled: Boolean(recipeId),
    onForbidden: reportBackendForbidden,
  });

  const publishMutation = usePublishAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const rejectMutation = useRejectAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const isSubmitting = publishMutation.isPending || rejectMutation.isPending;

  const activeData =
    detailQuery.data && detailQuery.data.recipe.id === recipeId
      ? detailQuery.data
      : undefined;
  const recipe = activeData?.recipe;
  const currentEtag = activeData?.etag ?? null;

  const currentReason = rejectionReasonsByRecipeId[recipeId] ?? "";
  const activeConflict =
    conflictState && conflictState.recipeId === recipeId ? conflictState : null;
  const activeActionError =
    actionError && actionError.recipeId === recipeId ? actionError.error : null;
  const activeSuccess =
    moderationSuccess && moderationSuccess.recipeId === recipeId
      ? moderationSuccess
      : null;

  function setCurrentRejectionReason(nextValue: string) {
    setRejectionReasonsByRecipeId((prev) => ({
      ...prev,
      [recipeId]: nextValue,
    }));
    if (rejectionFieldError) {
      setRejectionFieldError(validateRejectionReasonInput(nextValue));
    }
  }

  async function handleModerationFailure(
    error: unknown,
    attemptedAction: "PUBLISH" | "REJECT",
    sentIfMatch: string | null,
    targetRecipeId: string,
    hasEnteredReason: boolean,
  ) {
    const mapped = mapAdminRecipeError(error);

    if (mapped.kind === "FORBIDDEN") {
      setModalKind(null);
      setModalError(null);
      return;
    }

    if (
      mapped.kind === "PRECONDITION_FAILED" ||
      mapped.kind === "PRECONDITION_REQUIRED" ||
      mapped.kind === "INVALID_IF_MATCH" ||
      mapped.kind === "STATE_TRANSITION"
    ) {
      // Preserve moderator context + entered rejectionReason, reload fresh server state & ETag,
      // and NEVER automatically retry Publish/Reject.
      const refetchResult = await detailQuery.refetch();
      void recentLogsQuery.refetch();

      const reloaded =
        refetchResult.data && refetchResult.data.recipe.id === targetRecipeId
          ? refetchResult.data
          : undefined;

      setConflictState({
        recipeId: targetRecipeId,
        kind: mapped.kind,
        errorCode: mapped.errorCode,
        title: mapped.title,
        message: mapped.message,
        sentIfMatch,
        reloadedVersion: reloaded?.recipe.version ?? null,
        reloadedStatus: reloaded?.recipe.status ?? null,
        reloadedEtag: reloaded?.etag ?? null,
        keptReason: attemptedAction === "REJECT" && hasEnteredReason,
      });
      setModalError(null);
      setActionError(null);
      setModalKind(null);
      window.requestAnimationFrame(() => {
        conflictBannerRef.current?.focus();
      });

      const announceMsg =
        mapped.kind === "PRECONDITION_FAILED"
          ? `Xung đột 412 PRECONDITION_FAILED: ETag đã thay đổi trên máy chủ. Đã tải lại trạng thái mới nhất${
              reloaded?.recipe ? ` v${reloaded.recipe.version}` : ""
            }${attemptedAction === "REJECT" && hasEnteredReason ? "; lý do từ chối đã nhập vẫn được giữ lại." : "."}`
          : mapped.kind === "PRECONDITION_REQUIRED"
            ? `Thiếu If-Match 428 PRECONDITION_REQUIRED. Đã tải lại ETag mới từ máy chủ; chưa có thao tác nào được gửi lại.`
            : `${mapped.title}. Đã tải lại trạng thái mới nhất từ máy chủ.`;
      announce(announceMsg);
      return;
    }

    setModalError(mapped, targetRecipeId);
    setActionError({ recipeId: targetRecipeId, error: mapped });
    announce(`${mapped.title}: ${mapped.message}`);
  }

  async function handleConfirmPublish() {
    if (!recipe || !currentEtag || isSubmitting) {
      return;
    }
    const isPublishable =
      recipe.status === "PENDING_REVIEW" || recipe.status === "DRAFT";
    const incomplete =
      recipe.ingredients.length === 0 || recipe.cookingSteps.length === 0;
    if (!isPublishable || incomplete) {
      return;
    }

    setModalError(null);
    setActionError(null);
    setConflictState(null);

    try {
      const result = await publishMutation.mutateAsync({
        id: recipe.id,
        ifMatch: currentEtag,
      });
      setModalKind(null);
      setModerationSuccess({
        recipeId: result.recipe.id,
        action: "PUBLISH",
        recipeCode: result.recipe.recipeCode,
        title: result.recipe.title,
        newStatus: result.recipe.status,
        newVersion: result.recipe.version,
        newEtag: result.etag,
      });
      void recentLogsQuery.refetch();
      const msg = `Đã xuất bản công thức "${result.recipe.title}" (${result.recipe.recipeCode}).`;
      pushToast({
        tone: "success",
        title: "Xuất bản thành công",
        message: msg,
      });
      announce(msg);
    } catch (error) {
      await handleModerationFailure(
        error,
        "PUBLISH",
        currentEtag,
        recipe.id,
        false,
      );
    }
  }

  async function handleConfirmReject() {
    if (!recipe || !currentEtag || isSubmitting) {
      return;
    }
    if (recipe.status !== "PENDING_REVIEW") {
      return;
    }

    const validationError = validateRejectionReasonInput(currentReason);
    if (validationError) {
      setRejectionFieldError(validationError);
      rejectReasonRef.current?.focus();
      return;
    }

    setRejectionFieldError(null);
    setModalError(null);
    setActionError(null);
    setConflictState(null);

    try {
      const result = await rejectMutation.mutateAsync({
        id: recipe.id,
        ifMatch: currentEtag,
        payload: { rejectionReason: currentReason.trim() },
      });
      setRejectionReasonsByRecipeId((prev) => {
        const next = { ...prev };
        delete next[recipe.id];
        return next;
      });
      setModalKind(null);
      setModerationSuccess({
        recipeId: result.recipe.id,
        action: "REJECT",
        recipeCode: result.recipe.recipeCode,
        title: result.recipe.title,
        newStatus: result.recipe.status,
        newVersion: result.recipe.version,
        newEtag: result.etag,
      });
      void recentLogsQuery.refetch();
      const msg = `Đã từ chối công thức "${result.recipe.title}" (${result.recipe.recipeCode}).`;
      pushToast({
        tone: "warning",
        title: "Đã từ chối công thức",
        message: msg,
      });
      announce(msg);
    } catch (error) {
      await handleModerationFailure(
        error,
        "REJECT",
        currentEtag,
        recipe.id,
        Boolean(currentReason.trim()),
      );
    }
  }

  if (detailQuery.isPending) {
    return (
      <AdminRecipeDetailSkeleton label="Đang tải hồ sơ kiểm duyệt công thức" />
    );
  }

  if (detailQuery.isError) {
    const mapped = mapAdminRecipeError(detailQuery.error);
    return (
      <ErrorState
        title={mapped.title}
        message={mapped.message}
        onRetry={() => void detailQuery.refetch()}
        action={
          <Link
            href="/admin/recipes/review"
            className={cn(
              buttonVariants({ variant: "outline", size: "md" }),
              "min-h-11",
            )}
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại Hàng đợi duyệt</span>
          </Link>
        }
      />
    );
  }

  if (!recipe) {
    return null;
  }

  const isPendingReview = recipe.status === "PENDING_REVIEW";
  const isPublishableStatus =
    recipe.status === "PENDING_REVIEW" || recipe.status === "DRAFT";
  const isIncomplete =
    recipe.ingredients.length === 0 || recipe.cookingSteps.length === 0;
  const hasRealServerEtag =
    typeof currentEtag === "string" && currentEtag.trim().length > 0;
  const isEtagMissingAfterLoad = !detailQuery.isFetching && !hasRealServerEtag;

  const canPublish =
    hasRealServerEtag && isPublishableStatus && !isIncomplete && !isSubmitting;
  const canReject = hasRealServerEtag && isPendingReview && !isSubmitting;

  const recentLogs = recentLogsQuery.data?.items ?? [];

  return (
    <div className="space-y-6 pb-10">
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

      {/* Top Navigation & Header */}
      <div className="flex flex-col gap-4 md:flex-row md:items-start md:justify-between">
        <div className="min-w-0 space-y-2">
          <Link
            href="/admin/recipes/review"
            className="inline-flex min-h-11 items-center gap-1.5 rounded-[var(--radius-control)] px-2 text-sm font-medium text-text-muted transition-colors hover:bg-surface-tint hover:text-text-primary focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại Hàng đợi duyệt</span>
          </Link>

          <div className="flex flex-wrap items-center gap-2">
            <Badge variant="sage" className="gap-1.5">
              <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Kiểm duyệt công thức</span>
            </Badge>
            <span className="rounded-[var(--radius-pill)] border border-border bg-surface-tint px-2.5 py-1 font-mono text-xs font-semibold text-text-primary">
              {recipe.recipeCode}
            </span>
            <AdminRecipeStatusBadges status={recipe.status} />
            <Badge variant="outline">
              {getRecipeSourceLabel(recipe.sourceType)}
            </Badge>
          </div>

          <h1 className="typo-h2 break-words text-text-primary">
            {recipe.title}
          </h1>

          {recipe.summary && (
            <p className="max-w-3xl text-sm leading-relaxed text-text-muted">
              {recipe.summary}
            </p>
          )}
        </div>

        <div className="flex shrink-0 flex-wrap items-center gap-2.5">
          <Button
            type="button"
            variant="outline"
            size="md"
            className="min-h-11"
            isLoading={detailQuery.isFetching}
            loadingLabel="Đang tải lại..."
            leftIcon={<RefreshCw className="h-4 w-4" />}
            onClick={() => {
              setConflictState(null);
              setActionError(null);
              void detailQuery.refetch();
              void recentLogsQuery.refetch();
            }}
          >
            Tải lại trạng thái & ETag
          </Button>
          <Link
            href={`/admin/recipes/${recipe.id}/history`}
            className={cn(
              buttonVariants({ variant: "outline", size: "md" }),
              "min-h-11",
            )}
          >
            <History className="h-4 w-4" aria-hidden="true" />
            <span>Lịch sử kiểm duyệt</span>
          </Link>
          <Link
            href={`/admin/recipes/${recipe.id}`}
            className={cn(
              buttonVariants({ variant: "outline", size: "md" }),
              "min-h-11",
            )}
          >
            <Eye className="h-4 w-4" aria-hidden="true" />
            <span>Xem trang chi tiết</span>
          </Link>
        </div>
      </div>

      {/* Post-Moderation Confirmation Card */}
      {activeSuccess && (
        <div
          role="status"
          className="rounded-[var(--radius-panel)] border border-sage/45 bg-sage-tint/70 p-4 sm:p-5"
        >
          <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            <div className="min-w-0 flex-1 space-y-1">
              <p className="flex items-center gap-2 text-sm font-semibold text-sage-ink">
                <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden="true" />
                <span>
                  {activeSuccess.action === "PUBLISH"
                    ? "Công thức đã được xuất bản thành công"
                    : "Đã ghi nhận quyết định từ chối công thức"}
                </span>
              </p>
              <p className="text-xs leading-relaxed text-text-secondary">
                <strong>{activeSuccess.title}</strong> ({activeSuccess.recipeCode}
                ) hiện ở trạng thái{" "}
                <strong>{getRecipeStatusLabel(activeSuccess.newStatus)}</strong>{" "}
                · <code>v{activeSuccess.newVersion}</code>
                {activeSuccess.newEtag
                  ? ` · ETag mới: ${activeSuccess.newEtag}`
                  : ""}
                . Nhật ký kiểm duyệt và số liệu Dashboard đã được đồng bộ.
              </p>
            </div>
            <div className="flex shrink-0 flex-wrap gap-2">
              <Link
                href="/admin/recipes/review"
                className={cn(
                  buttonVariants({ variant: "primary", size: "sm" }),
                  "min-h-11 whitespace-nowrap",
                )}
              >
                <ArrowLeft className="h-4 w-4" aria-hidden="true" />
                <span>Về Hàng đợi duyệt</span>
              </Link>
            </div>
          </div>
        </div>
      )}

      {/* 412 / 428 / 400 / 422 Conflict & Reload Notice */}
      {activeConflict && (
        <div
          ref={conflictBannerRef}
          tabIndex={-1}
          role="alert"
          aria-live="assertive"
          className={cn(
            "rounded-[var(--radius-panel)] border p-4 focus:outline-2 focus:outline-offset-2 focus:outline-terracotta sm:p-5",
            activeConflict.kind === "PRECONDITION_REQUIRED"
              ? "border-butter bg-butter-tint/80 text-on-butter"
              : "border-danger/45 bg-danger-tint text-danger-ink",
          )}
        >
          <div className="flex flex-col gap-3">
            <div className="flex items-start gap-2.5">
              <AlertTriangle
                className="mt-0.5 h-5 w-5 shrink-0"
                aria-hidden="true"
              />
              <div className="min-w-0 space-y-1.5">
                <div className="flex flex-wrap items-center gap-2">
                  <p className="text-sm font-bold">{activeConflict.title}</p>
                  <Badge variant="outline" className="font-mono text-[11px]">
                    {activeConflict.errorCode}
                  </Badge>
                </div>
                <p className="text-xs leading-relaxed">
                  {activeConflict.message}
                </p>
                <div className="flex flex-wrap items-center gap-2 pt-1 font-mono text-[11px]">
                  {activeConflict.sentIfMatch && (
                    <span className="rounded border border-current/20 bg-surface/80 px-2 py-0.5 text-text-primary">
                      Đã gửi If-Match: {activeConflict.sentIfMatch}
                    </span>
                  )}
                  <span className="rounded border border-current/20 bg-surface/80 px-2 py-0.5 text-text-primary">
                    Mới tải lại:{" "}
                    {activeConflict.reloadedVersion !== null
                      ? `v${activeConflict.reloadedVersion}`
                      : "chưa rõ version"}{" "}
                    •{" "}
                    {activeConflict.reloadedEtag
                      ? `ETag ${activeConflict.reloadedEtag}`
                      : "Thiếu ETag"}
                  </span>
                </div>
                <p className="text-xs font-medium">
                  Hệ thống <strong>KHÔNG</strong> tự động gửi lại thao tác kiểm
                  duyệt cũ.{" "}
                  {activeConflict.keptReason
                    ? "Lý do từ chối bạn đã nhập vẫn được giữ nguyên."
                    : "Vui lòng rà soát dữ liệu mới trước khi xác nhận lại."}
                </p>
              </div>
            </div>

            {activeConflict.reloadedStatus &&
              activeConflict.reloadedStatus !== "PENDING_REVIEW" && (
                <div className="flex flex-wrap items-center justify-between gap-2 border-t border-current/20 pt-3 text-xs">
                  <span>
                    Công thức hiện đã chuyển sang trạng thái{" "}
                    <strong>
                      {getRecipeStatusLabel(activeConflict.reloadedStatus)}
                    </strong>
                    .
                  </span>
                  <div className="flex flex-wrap gap-2">
                    <Link
                      href="/admin/recipes/review"
                      className={cn(
                        buttonVariants({ variant: "outline", size: "sm" }),
                        "min-h-11 bg-surface",
                      )}
                    >
                      Về Hàng đợi duyệt
                    </Link>
                    <Link
                      href={`/admin/recipes/${recipe.id}`}
                      className={cn(
                        buttonVariants({ variant: "outline", size: "sm" }),
                        "min-h-11 bg-surface",
                      )}
                    >
                      Xem chi tiết công thức
                    </Link>
                  </div>
                </div>
              )}
          </div>
        </div>
      )}

      {/* Missing ETag Protocol Error Guard */}
      {isEtagMissingAfterLoad && (
        <FeedbackBanner
          tone="error"
          title="Không đọc được header ETag thực từ máy chủ"
          message="Phản hồi GET /api/v1/admin/recipes/{id} không chứa header HTTP ETag khả dụng (hoặc CORS chưa expose header ETag). Theo quy tắc an toàn, hệ thống không tự dựng ETag từ trường version và tạm khóa nút Xuất bản / Từ chối."
          action={
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 bg-surface"
              onClick={() => void detailQuery.refetch()}
            >
              Thử tải lại để nhận ETag
            </Button>
          }
        />
      )}

      {activeActionError && !activeConflict && (
        <FeedbackBanner
          tone="error"
          title={activeActionError.title}
          message={`${activeActionError.message} (${activeActionError.errorCode})`}
        />
      )}

      {/* Non-Pending Status Notice */}
      {!isPendingReview && !activeSuccess && (
        <FeedbackBanner
          tone="warning"
          title={`Công thức hiện ở trạng thái "${getRecipeStatusLabel(recipe.status)}"`}
          message={
            recipe.status === "DRAFT"
              ? "Công thức đang ở Bản nháp nên không thể thực hiện thao tác Từ chối (chỉ hỗ trợ Xuất bản nếu đã đủ nguyên liệu và bước nấu)."
              : "Chỉ công thức đang Chờ duyệt (PENDING_REVIEW) mới có thể Từ chối hoặc Kiểm duyệt xuất bản. Các thao tác kiểm duyệt không hợp lệ đã bị vô hiệu hóa."
          }
        />
      )}

      {/* Incomplete Recipe Guard */}
      {isIncomplete && isPublishableStatus && (
        <FeedbackBanner
          tone="info"
          title="Chưa đủ điều kiện để xuất bản (422 RECIPE_INCOMPLETE)"
          message={`Công thức cần có ít nhất 1 nguyên liệu (hiện có ${recipe.ingredients.length}) và 1 bước nấu (hiện có ${recipe.cookingSteps.length}) mới có thể Xuất bản. Bạn vẫn có thể Từ chối kèm lý do nếu công thức đang chờ duyệt.`}
        />
      )}

      {/* Main Content + Metadata Sidebar */}
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_320px] lg:items-start">
        <AdminRecipeMainContent recipe={recipe} />

        <AdminRecipeMetadataSidebar
          recipe={recipe}
          etagSlot={
            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5">
              <div className="flex items-center justify-between gap-2 text-xs">
                <span className="font-semibold text-text-secondary">
                  HTTP ETag (GET)
                </span>
                <Badge variant={hasRealServerEtag ? "sage" : "danger"}>
                  {hasRealServerEtag ? "Hợp lệ" : "Thiếu header"}
                </Badge>
              </div>
              <p className="mt-1.5 break-all font-mono text-[11px] text-text-primary">
                {currentEtag ?? "Chưa nhận được ETag từ máy chủ"}
              </p>
              <p className="mt-1 text-[11px] leading-relaxed text-text-muted">
                Được đọc nguyên văn từ header <code>ETag</code> và gửi kèm qua{" "}
                <code>If-Match</code> khi duyệt (không suy diễn từ{" "}
                <code>version</code>).
              </p>
            </div>
          }
          extraFooterSlot={
            <Card>
              <CardContent className="space-y-3 p-5">
                <div className="flex items-center justify-between gap-2">
                  <h2 className="flex items-center gap-2 font-serif text-base font-semibold text-text-primary">
                    <History
                      className="h-4 w-4 text-sage-ink"
                      aria-hidden="true"
                    />
                    <span>Nhật ký gần đây</span>
                  </h2>
                  <Link
                    href={`/admin/recipes/${recipe.id}/history`}
                    className="text-xs font-semibold text-sage-ink underline underline-offset-2 hover:text-text-primary"
                  >
                    Xem toàn bộ
                  </Link>
                </div>

                {recentLogsQuery.isLoading ? (
                  <p className="text-xs text-text-muted">
                    Đang tải lịch sử kiểm duyệt...
                  </p>
                ) : recentLogsQuery.isError ? (
                  <p className="text-xs text-danger-ink">
                    Không tải được tóm tắt lịch sử kiểm duyệt.
                  </p>
                ) : recentLogs.length === 0 ? (
                  <p className="text-xs text-text-muted">
                    Chưa có bản ghi kiểm duyệt nào.
                  </p>
                ) : (
                  <ul className="space-y-2.5 text-xs">
                    {recentLogs.map((log) => {
                      const actionMeta = getModerationActionMeta(log.action);
                      return (
                        <li
                          key={log.id}
                          className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2"
                        >
                          <div className="flex flex-wrap items-center justify-between gap-1.5">
                            <Badge variant={actionMeta.variant}>
                              {actionMeta.label}
                            </Badge>
                            <span className="tabular-nums text-[11px] text-text-muted">
                              {formatAdminRecipeDateTime(log.createdAt)}
                            </span>
                          </div>
                          <p className="mt-1 font-medium text-text-primary">
                            {log.actor?.fullName?.trim() || "Hệ thống"}
                          </p>
                          <p className="text-[11px] text-text-muted">
                            {log.fromStatus
                              ? getRecipeStatusLabel(log.fromStatus)
                              : "Khởi tạo"}{" "}
                            → {getRecipeStatusLabel(log.toStatus)}
                          </p>
                          {log.reason && (
                            <p className="mt-1 line-clamp-2 text-[11px] italic text-danger-ink">
                              “{log.reason}”
                            </p>
                          )}
                        </li>
                      );
                    })}
                  </ul>
                )}
              </CardContent>
            </Card>
          }
        />
      </div>

      {/* Sticky Moderation Decision Footer */}
      <div
        aria-label="Thanh quyết định kiểm duyệt"
        className="sticky bottom-3 z-20 rounded-[var(--radius-panel)] border border-border bg-surface/95 p-4 shadow-[var(--shadow-card)] backdrop-blur-sm"
      >
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div className="min-w-0 space-y-1 text-xs">
            <p className="font-semibold text-text-primary">
              Hồ sơ kiểm duyệt: <span className="font-mono">{recipe.recipeCode}</span>{" "}
              • <span className="font-mono tabular-nums">v{recipe.version}</span>
            </p>
            <p className="truncate font-mono text-[11px] text-text-muted">
              If-Match ETag: {currentEtag ?? "Không khả dụng — cần tải lại"}
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            <Button
              type="button"
              variant="outline"
              size="md"
              disabled={!canReject}
              className="min-h-11 border-danger/45 text-danger-ink hover:bg-danger-tint disabled:border-border disabled:text-text-muted"
              leftIcon={<XCircle className="h-4 w-4" />}
              onClick={(event) => {
                modalTriggerRef.current = event.currentTarget;
                setModalError(null);
                setRejectionFieldError(null);
                setModalKind("reject");
              }}
            >
              Từ chối
            </Button>

            <Button
              type="button"
              variant="primary"
              size="md"
              disabled={!canPublish}
              className="min-h-11"
              leftIcon={<CheckCircle2 className="h-4 w-4" />}
              onClick={(event) => {
                modalTriggerRef.current = event.currentTarget;
                setModalError(null);
                setModalKind("publish");
              }}
            >
              Xuất bản
            </Button>
          </div>
        </div>
      </div>

      {/* Publish Confirmation Dialog */}
      <ConfirmDialog
        isOpen={modalKind === "publish"}
        title="Xác nhận xuất bản công thức?"
        description="Quyết định này gửi PATCH /api/v1/admin/recipes/{id}/publish kèm header If-Match từ ETag thực của máy chủ. Công thức sẽ hiển thị công khai ngay khi thành công."
        confirmLabel="Xác nhận xuất bản"
        confirmLoadingLabel="Đang xuất bản..."
        cancelLabel="Hủy"
        tone="neutral"
        role="alertdialog"
        isConfirming={publishMutation.isPending}
        confirmDisabled={!canPublish}
        returnFocusRef={modalTriggerRef}
        onCancel={() => {
          if (!publishMutation.isPending) {
            setModalKind(null);
            setModalError(null);
          }
        }}
        onConfirm={() => {
          void handleConfirmPublish();
        }}
      >
        <div className="space-y-3">
          <dl className="grid grid-cols-2 gap-2 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3 text-xs">
            <div>
              <dt className="text-text-muted">Mã công thức</dt>
              <dd className="mt-0.5 font-mono font-semibold text-text-primary">
                {recipe.recipeCode}
              </dd>
            </div>
            <div>
              <dt className="text-text-muted">Phiên bản & Trạng thái</dt>
              <dd className="mt-0.5 font-medium text-text-primary tabular-nums">
                v{recipe.version} • {getRecipeStatusLabel(recipe.status)}
              </dd>
            </div>
            <div>
              <dt className="text-text-muted">Thành phần công thức</dt>
              <dd className="mt-0.5 font-medium text-text-primary tabular-nums">
                {recipe.ingredients.length} nguyên liệu •{" "}
                {recipe.cookingSteps.length} bước
              </dd>
            </div>
            <div className="col-span-2 border-t border-border/70 pt-2">
              <dt className="text-text-muted">Header If-Match sẽ gửi</dt>
              <dd className="mt-0.5 break-all font-mono text-[11px] font-semibold text-text-primary">
                {currentEtag ?? "—"}
              </dd>
            </div>
          </dl>

          {modalError && (
            <FeedbackBanner
              tone="error"
              title={modalError.title}
              message={`${modalError.message} (${modalError.errorCode})`}
            />
          )}
        </div>
      </ConfirmDialog>

      {/* Reject Confirmation Dialog */}
      <ConfirmDialog
        isOpen={modalKind === "reject"}
        title="Từ chối công thức"
        description="Vui lòng nhập lý do rõ ràng để tác giả biết nội dung cần chỉnh sửa. Lý do sẽ được lưu vào công thức và nhật ký kiểm duyệt."
        confirmLabel="Xác nhận từ chối"
        confirmLoadingLabel="Đang từ chối..."
        cancelLabel="Hủy"
        tone="danger"
        role="alertdialog"
        isConfirming={rejectMutation.isPending}
        confirmDisabled={!canReject}
        returnFocusRef={modalTriggerRef}
        onCancel={() => {
          if (!rejectMutation.isPending) {
            setModalKind(null);
            setModalError(null);
          }
        }}
        onConfirm={() => {
          void handleConfirmReject();
        }}
      >
        <div className="space-y-3">
          <dl className="grid grid-cols-2 gap-2 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3 text-xs">
            <div>
              <dt className="text-text-muted">Mã công thức</dt>
              <dd className="mt-0.5 font-mono font-semibold text-text-primary">
                {recipe.recipeCode}
              </dd>
            </div>
            <div>
              <dt className="text-text-muted">Phiên bản & Trạng thái</dt>
              <dd className="mt-0.5 font-medium text-text-primary tabular-nums">
                v{recipe.version} • {getRecipeStatusLabel(recipe.status)}
              </dd>
            </div>
            <div className="col-span-2 border-t border-border/70 pt-2">
              <dt className="text-text-muted">Header If-Match sẽ gửi</dt>
              <dd className="mt-0.5 break-all font-mono text-[11px] font-semibold text-text-primary">
                {currentEtag ?? "—"}
              </dd>
            </div>
          </dl>

          <div className="space-y-1.5">
            <label
              htmlFor={rejectReasonId}
              className="block text-xs font-semibold text-text-primary"
            >
              Lý do từ chối <span className="text-danger-ink">*</span>
            </label>
            <Textarea
              ref={rejectReasonRef}
              id={rejectReasonId}
              rows={4}
              value={currentReason}
              invalid={Boolean(rejectionFieldError)}
              aria-required="true"
              aria-describedby={cn(
                rejectCounterId,
                rejectionFieldError && rejectErrorId,
              )}
              placeholder="Ví dụ: Cần bổ sung định lượng cụ thể cho nước dùng và tách bước 2 thành hướng dẫn rõ hơn..."
              onChange={(event) => setCurrentRejectionReason(event.target.value)}
            />
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
              <span
                id={rejectCounterId}
                className={cn(
                  "tabular-nums",
                  currentReason.trim().length > MAX_REJECTION_REASON_LENGTH
                    ? "font-semibold text-danger-ink"
                    : "text-text-muted",
                )}
              >
                {currentReason.length} / {MAX_REJECTION_REASON_LENGTH} ký tự
              </span>
              {rejectionFieldError && (
                <span
                  id={rejectErrorId}
                  role="alert"
                  className="font-medium text-danger-ink"
                >
                  {rejectionFieldError}
                </span>
              )}
            </div>
          </div>

          {modalError && (
            <FeedbackBanner
              tone="error"
              title={modalError.title}
              message={`${modalError.message} (${modalError.errorCode})`}
            />
          )}
        </div>
      </ConfirmDialog>
    </div>
  );
}
