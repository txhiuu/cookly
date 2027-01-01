"use client";

import {
  ArrowLeft,
  CheckCircle2,
  ExternalLink,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
} from "lucide-react";
import Link from "next/link";
import { useId, useState } from "react";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { Badge, StatusBadge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { Heading, Text } from "@/components/ui/typography";
import { UserAvatar } from "@/components/ui/user-avatar";
import {
  mapAdminModerationError,
  MAX_MODERATION_NOTE_LENGTH,
  type MappedAdminModerationError,
  validateModerationNoteInput,
} from "@/features/admin/admin-moderation-api";
import {
  useAdminReviewDetailWithEtagQuery,
  useAdminReviewModerationLogsQuery,
  useRestoreAdminReviewMutation,
} from "@/features/admin/use-admin-moderation-query";

export interface AdminReviewModerationViewProps {
  reviewId: string;
}

function formatDateTimeVi(isoDate: string | null | undefined): string {
  if (!isoDate) {
    return "—";
  }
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

export function AdminReviewModerationView({
  reviewId,
}: AdminReviewModerationViewProps) {
  const { user, reportBackendForbidden } = useAdminSession();
  const reasonInputId = useId();

  const detailQuery = useAdminReviewDetailWithEtagQuery({
    userId: user.id,
    reviewId,
    onForbidden: reportBackendForbidden,
  });

  const logsQuery = useAdminReviewModerationLogsQuery({
    userId: user.id,
    reviewId,
    params: { page: 0, size: 20 },
    enabled: Boolean(detailQuery.data?.review),
    onForbidden: reportBackendForbidden,
  });

  const restoreMutation = useRestoreAdminReviewMutation({
    userId: user.id,
    reviewId,
    onForbidden: reportBackendForbidden,
  });

  const [reasonDraft, setReasonDraft] = useState("");
  const [reasonValidationError, setReasonValidationError] = useState<
    string | null
  >(null);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [actionError, setActionError] =
    useState<MappedAdminModerationError | null>(null);
  const [successBanner, setSuccessBanner] = useState<{
    message: string;
    newEtag: string | null;
  } | null>(null);

  const review = detailQuery.data?.review ?? null;
  const currentEtag = detailQuery.data?.etag ?? null;
  const hasRealServerEtag =
    typeof currentEtag === "string" && currentEtag.trim().length > 0;
  const isEtagMissingAfterLoad =
    Boolean(review) && !detailQuery.isFetching && !hasRealServerEtag;

  const isUserDeleted = Boolean(review?.deletedAt);
  const isHiddenByModeration =
    review?.moderationStatus === "HIDDEN_BY_MODERATION";
  const isEligibleForRestore = Boolean(
    review && !isUserDeleted && isHiddenByModeration,
  );

  const isPreconditionOrConflictError = Boolean(
    actionError &&
      (actionError.kind === "PRECONDITION_REQUIRED" ||
        actionError.kind === "PRECONDITION_FAILED" ||
        actionError.kind === "INVALID_IF_MATCH" ||
        actionError.kind === "REVIEW_DELETED_CANNOT_BE_RESTORED" ||
        actionError.kind === "REVIEW_NOT_HIDDEN"),
  );

  const handleReloadLatest = async () => {
    setActionError(null);
    setConfirmOpen(false);
    await Promise.all([detailQuery.refetch(), logsQuery.refetch()]);
  };

  const handleOpenRestoreConfirm = () => {
    if (!isEligibleForRestore || !hasRealServerEtag || restoreMutation.isPending) {
      return;
    }
    const validationErr = validateModerationNoteInput(reasonDraft, false);
    if (validationErr) {
      setReasonValidationError(validationErr);
      return;
    }
    setReasonValidationError(null);
    setConfirmOpen(true);
  };

  const handleConfirmRestore = async () => {
    if (!isEligibleForRestore || !hasRealServerEtag || restoreMutation.isPending) {
      return;
    }

    setActionError(null);
    setSuccessBanner(null);

    try {
      const restored = await restoreMutation.mutateAsync({
        ifMatch: currentEtag,
        payload: {
          reason: reasonDraft.trim() || null,
        },
      });
      setConfirmOpen(false);
      setReasonDraft("");
      setSuccessBanner({
        message:
          "Đã khôi phục đánh giá về trạng thái VISIBLE, tính lại thống kê công thức và ghi nhật ký RESTORE_REVIEW.",
        newEtag: restored.etag,
      });
    } catch (err) {
      setConfirmOpen(false);
      setActionError(mapAdminModerationError(err));
    }
  };

  if (detailQuery.isLoading) {
    return (
      <div aria-busy="true" className="space-y-6">
        <Skeleton className="h-8 w-64" />
        <Skeleton className="h-52 w-full" />
        <Skeleton className="h-44 w-full" />
      </div>
    );
  }

  if (detailQuery.isError || !review) {
    const mapped = mapAdminModerationError(detailQuery.error);
    return (
      <ErrorState
        title={mapped.title}
        message={mapped.message}
        action={
          <div className="flex flex-wrap gap-3">
            <Link
              href="/admin/moderation/reports"
              className={buttonVariants({ variant: "primary", size: "sm" })}
            >
              Quay lại Báo cáo vi phạm
            </Link>
            <Button
              type="button"
              variant="outline"
              size="sm"
              leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
              onClick={() => void handleReloadLatest()}
            >
              Thử lại
            </Button>
          </div>
        }
      />
    );
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <Link
            href="/admin/moderation/reports"
            className="inline-flex min-h-10 items-center gap-1.5 text-sm font-semibold text-sage-ink hover:text-terracotta-ink"
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại Báo cáo vi phạm</span>
          </Link>
          <Heading as="h1" variant="h1" className="mt-2">
            Kiểm duyệt &amp; Khôi phục Đánh giá (R1-OPEN-01)
          </Heading>
          <Text variant="body-sm" muted className="mt-1 text-text-muted">
            Khôi phục có điều kiện bằng Strong HTTP ETag / If-Match. Cấm khôi
            phục đánh giá người dùng đã tự xóa mềm.
          </Text>
        </div>

        <Button
          type="button"
          variant="outline"
          size="sm"
          className="min-h-11"
          leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
          onClick={() => void handleReloadLatest()}
        >
          Tải lại trạng thái &amp; ETag
        </Button>
      </div>

      {successBanner && (
        <FeedbackBanner
          tone="success"
          title="Khôi phục đánh giá thành công"
          message={
            successBanner.newEtag
              ? `${successBanner.message} (ETag mới: ${successBanner.newEtag})`
              : successBanner.message
          }
        />
      )}

      {isEtagMissingAfterLoad && (
        <FeedbackBanner
          tone="error"
          title="Không đọc được header ETag thực từ máy chủ"
          message="Phản hồi GET /api/v1/admin/moderation/reviews/{id} thiếu header ETag khả dụng. Hệ thống tạm khóa thao tác Khôi phục để đảm bảo an toàn đồng bộ (không tự tạo ETag từ version)."
          action={
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => void handleReloadLatest()}
            >
              Thử tải lại ETag
            </Button>
          }
        />
      )}

      {actionError && (
        <FeedbackBanner
          tone="error"
          title={actionError.title}
          message={actionError.message}
          action={
            isPreconditionOrConflictError ? (
              <Button
                type="button"
                variant="outline"
                size="sm"
                leftIcon={<RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
                onClick={() => void handleReloadLatest()}
              >
                Tải lại trạng thái &amp; ETag mới nhất
              </Button>
            ) : undefined
          }
        />
      )}

      <div className="grid gap-6 lg:grid-cols-12">
        {/* Review Details & Restore Form */}
        <div className="space-y-5 lg:col-span-7">
          <Card variant="surface">
            <CardContent className="space-y-4 p-5 sm:p-6">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border pb-4">
                <div className="flex items-center gap-3">
                  <UserAvatar
                    fullName={review.user?.fullName}
                    avatarUrl={review.user?.avatarUrl}
                    size="md"
                  />
                  <div>
                    <p className="text-sm font-semibold text-text-primary">
                      {review.user?.fullName || "Thành viên Cookly"}
                    </p>
                    <p className="text-xs font-semibold text-terracotta-ink tabular-nums">
                      {"★".repeat(review.rating)}
                      {"☆".repeat(Math.max(0, 5 - review.rating))} (
                      {review.rating}/5)
                    </p>
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  <Badge
                    variant={
                      isHiddenByModeration ? "danger" : "sage"
                    }
                  >
                    {review.moderationStatus}
                  </Badge>
                  {isUserDeleted && (
                    <Badge variant="outline">USER SOFT-DELETED</Badge>
                  )}
                </div>
              </div>

              <div>
                <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                  Nội dung nhận xét
                </p>
                <p className="mt-2 whitespace-pre-line rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5 text-sm leading-relaxed text-text-primary">
                  {review.comment?.trim() ||
                    "(Người dùng chỉ chấm sao, không nhập nội dung văn bản)"}
                </p>
              </div>

              {review.moderationReason && (
                <div className="rounded-[var(--radius-control)] border border-border bg-butter-tint/50 p-3 text-xs">
                  <span className="font-semibold text-on-butter">
                    Lý do kiểm duyệt trước đó:
                  </span>{" "}
                  {review.moderationReason} ·{" "}
                  <span className="text-text-muted tabular-nums">
                    {formatDateTimeVi(review.moderatedAt)}
                  </span>
                </div>
              )}

              {/* Strict Eligibility Guard UI */}
              {isUserDeleted ? (
                <FeedbackBanner
                  tone="error"
                  title="Đánh giá đã bị tác giả tự xóa mềm (Không thể khôi phục)"
                  message={`Đánh giá này bị người dùng tự xóa mềm lúc ${formatDateTimeVi(review.deletedAt)}. Theo quy tắc R1-OPEN-01, Admin tuyệt đối không được khôi phục đánh giá do người dùng tự xóa (422 REVIEW_DELETED_CANNOT_BE_RESTORED).`}
                />
              ) : !isHiddenByModeration ? (
                <FeedbackBanner
                  tone="info"
                  title="Đánh giá đang hiển thị công khai (VISIBLE)"
                  message="Đánh giá hiện không ở trạng thái HIDDEN_BY_MODERATION nên không cần khôi phục."
                />
              ) : (
                <div className="space-y-3 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
                  <div className="flex items-start gap-2 text-xs text-sage-ink">
                    <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
                    <p>
                      Đánh giá đang ở trạng thái{" "}
                      <strong>HIDDEN_BY_MODERATION</strong> và chưa bị tác giả
                      xóa mềm (`deletedAt = null`). Có thể khôi phục hợp lệ kèm{" "}
                      <code>If-Match</code>.
                    </p>
                  </div>

                  <div className="space-y-1.5">
                    <div className="flex items-center justify-between gap-2">
                      <label
                        htmlFor={reasonInputId}
                        className="text-sm font-medium text-text-primary"
                      >
                        Lý do khôi phục (ghi nhật ký audit RESTORE_REVIEW, tùy chọn)
                      </label>
                      <span className="text-xs text-text-muted tabular-nums">
                        {reasonDraft.length}/{MAX_MODERATION_NOTE_LENGTH}
                      </span>
                    </div>
                    <Textarea
                      id={reasonInputId}
                      rows={3}
                      value={reasonDraft}
                      maxLength={MAX_MODERATION_NOTE_LENGTH}
                      disabled={restoreMutation.isPending}
                      invalid={Boolean(reasonValidationError)}
                      placeholder="Ví dụ: Đã rà soát lại ngữ cảnh, nội dung không vi phạm tiêu chuẩn cộng đồng..."
                      onChange={(event) => {
                        setReasonDraft(event.target.value);
                        setReasonValidationError(null);
                      }}
                    />
                    {reasonValidationError && (
                      <p role="alert" className="text-xs font-medium text-danger-ink">
                        {reasonValidationError}
                      </p>
                    )}
                  </div>

                  <Button
                    type="button"
                    variant="primary"
                    className="min-h-11"
                    disabled={
                      !hasRealServerEtag ||
                      restoreMutation.isPending ||
                      isPreconditionOrConflictError
                    }
                    isLoading={restoreMutation.isPending}
                    loadingLabel="Đang khôi phục..."
                    leftIcon={<RotateCcw className="h-4 w-4" aria-hidden="true" />}
                    onClick={handleOpenRestoreConfirm}
                  >
                    Khôi phục đánh giá (VISIBLE)
                  </Button>
                </div>
              )}
            </CardContent>
          </Card>
        </div>

        {/* ETag, Recipe Engagement Summary & Audit History */}
        <div className="space-y-5 lg:col-span-5">
          <Card variant="tint">
            <CardContent className="space-y-3 p-5">
              <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
                Giao thức Strong HTTP ETag
              </p>
              <div className="flex items-center justify-between gap-2">
                <span className="text-xs text-text-muted">HTTP ETag (GET)</span>
                <Badge variant={hasRealServerEtag ? "sage" : "danger"}>
                  {hasRealServerEtag ? "Hợp lệ" : "Thiếu header"}
                </Badge>
              </div>
              <code className="block break-all rounded border border-border bg-surface px-3 py-2 text-xs text-text-primary">
                {currentEtag ?? "Chưa nhận được ETag từ máy chủ"}
              </code>
              <p className="text-xs text-text-muted">
                Header <code>If-Match</code> sử dụng nguyên văn giá trị ETag
                này, không suy diễn từ <code>version: {review.version}</code>.
              </p>
            </CardContent>
          </Card>

          <Card variant="surface">
            <CardContent className="space-y-3 p-5">
              <div className="flex items-center justify-between gap-2">
                <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
                  Công thức liên quan
                </p>
                <StatusBadge status={review.recipeStatus} />
              </div>
              <p className="font-serif text-lg font-semibold text-text-primary">
                {review.recipeTitle}
              </p>
              {review.recipeSummary && (
                <p className="text-xs text-text-muted tabular-nums">
                  Thống kê hiển thị hiện tại:{" "}
                  <strong>★ {review.recipeSummary.averageRating}</strong> (
                  {review.recipeSummary.reviewCount} đánh giá VISIBLE)
                </p>
              )}
              <Link
                href={`/admin/recipes/${encodeURIComponent(review.recipeId)}`}
                className={buttonVariants({
                  variant: "outline",
                  size: "sm",
                  className: "min-h-10",
                })}
              >
                <span>Mở công thức trong Admin</span>
                <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
              </Link>
            </CardContent>
          </Card>

          <Card variant="surface">
            <CardContent className="space-y-3 p-5">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Nhật ký bất biến RESTORE_REVIEW ({logsQuery.data?.items.length ?? 0})
              </p>
              {logsQuery.isLoading ? (
                <Skeleton className="h-20 w-full" />
              ) : (logsQuery.data?.items.length ?? 0) === 0 ? (
                <p className="text-xs text-text-muted">
                  Chưa có bản ghi RESTORE_REVIEW nào cho đánh giá này.
                </p>
              ) : (
                <ol className="space-y-2.5">
                  {logsQuery.data?.items.map((log) => (
                    <li
                      key={log.id}
                      className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3 text-xs"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="inline-flex items-center gap-1 font-semibold text-sage-ink">
                          <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                          {log.action} ({log.fromStatus ?? "—"} &rarr; {log.toStatus})
                        </span>
                        <span className="text-text-muted tabular-nums">
                          {formatDateTimeVi(log.createdAt)}
                        </span>
                      </div>
                      <p className="mt-1 text-text-muted">
                        Bởi: <strong>{log.actor?.fullName || "Quản trị viên"}</strong>
                      </p>
                      {log.reason && (
                        <p className="mt-1 text-text-primary">
                          Lý do: {log.reason}
                        </p>
                      )}
                    </li>
                  ))}
                </ol>
              )}
            </CardContent>
          </Card>
        </div>
      </div>

      <ConfirmDialog
        isOpen={confirmOpen}
        title="Xác nhận khôi phục đánh giá?"
        description="Hành động này gửi PATCH /api/v1/admin/moderation/reviews/{id}/restore kèm header If-Match. Hệ thống sẽ chuyển đánh giá sang VISIBLE, tính lại thống kê công thức (không thay đổi recipes.version) và ghi nhật ký bất biến RESTORE_REVIEW."
        confirmLabel="Khôi phục đánh giá"
        confirmLoadingLabel="Đang khôi phục..."
        tone="warning"
        isConfirming={restoreMutation.isPending}
        onCancel={() => {
          if (!restoreMutation.isPending) {
            setConfirmOpen(false);
          }
        }}
        onConfirm={() => void handleConfirmRestore()}
      >
        <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3 text-xs">
          <p className="font-semibold text-text-primary">
            Header If-Match sẽ gửi:
          </p>
          <code className="mt-1 block break-all text-text-muted">
            {currentEtag ?? "—"}
          </code>
        </div>
      </ConfirmDialog>
    </div>
  );
}
