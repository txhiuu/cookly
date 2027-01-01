"use client";

import {
  AlertTriangle,
  Archive,
  CheckCircle2,
  ExternalLink,
  EyeOff,
  Play,
  RefreshCw,
  ShieldAlert,
  XCircle,
} from "lucide-react";
import Link from "next/link";
import { useId, useState } from "react";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { SlideOverDrawer } from "@/components/admin/SlideOverDrawer";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { UserAvatar } from "@/components/ui/user-avatar";
import {
  mapAdminModerationError,
  MAX_MODERATION_NOTE_LENGTH,
  type MappedAdminModerationError,
  validateModerationNoteInput,
} from "@/features/admin/admin-moderation-api";
import {
  useAdminModerationReportDetailWithEtagQuery,
  useModerateAdminReportMutation,
} from "@/features/admin/use-admin-moderation-query";
import {
  REPORT_ACTION_LABELS,
  REPORT_REASON_LABELS,
  REPORT_STATUS_LABELS,
  REPORT_TARGET_TYPE_LABELS,
  type ReportModerationAction,
  type ReportStatus,
} from "@/features/moderation/types";

export interface AdminReportDetailDrawerProps {
  reportId: string | null;
  onClose: () => void;
  onActionSuccess?: (message: string) => void;
}

function getReportStatusBadgeVariant(status: ReportStatus) {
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

export function AdminReportDetailDrawer({
  reportId,
  onClose,
  onActionSuccess,
}: AdminReportDetailDrawerProps) {
  const { user, reportBackendForbidden } = useAdminSession();
  const noteInputId = useId();
  const isOpen = Boolean(reportId);

  const detailQuery = useAdminModerationReportDetailWithEtagQuery({
    userId: user.id,
    reportId: reportId ?? "",
    enabled: isOpen,
    onForbidden: reportBackendForbidden,
  });

  const moderateMutation = useModerateAdminReportMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const [noteDraft, setNoteDraft] = useState("");
  const [noteValidationError, setNoteValidationError] = useState<string | null>(
    null,
  );
  const [pendingConfirmAction, setPendingConfirmAction] =
    useState<ReportModerationAction | null>(null);
  const [actionError, setActionError] =
    useState<MappedAdminModerationError | null>(null);
  const [localSuccess, setLocalSuccess] = useState<string | null>(null);

  const detail = detailQuery.data?.report ?? null;
  const currentEtag = detailQuery.data?.etag ?? null;
  const hasRealServerEtag =
    typeof currentEtag === "string" && currentEtag.trim().length > 0;
  const isEtagMissingAfterLoad =
    isOpen && Boolean(detail) && !detailQuery.isFetching && !hasRealServerEtag;

  const isConflictOrStaleError = Boolean(
    actionError &&
      (actionError.kind === "PRECONDITION_REQUIRED" ||
        actionError.kind === "PRECONDITION_FAILED" ||
        actionError.kind === "INVALID_IF_MATCH" ||
        actionError.kind === "TARGET_ALREADY_MODERATED" ||
        actionError.kind === "INVALID_STATE_TRANSITION"),
  );

  const isResolved = Boolean(
    detail &&
      (detail.status === "RESOLVED_HIDDEN" ||
        detail.status === "RESOLVED_DISMISSED"),
  );

  const canAct = Boolean(
    detail &&
      hasRealServerEtag &&
      !moderateMutation.isPending &&
      !isConflictOrStaleError &&
      !isResolved,
  );

  const handleReloadLatest = async () => {
    setActionError(null);
    setPendingConfirmAction(null);
    await detailQuery.refetch();
  };

  const executeModerationAction = async (action: ReportModerationAction) => {
    if (!reportId || !hasRealServerEtag || moderateMutation.isPending) {
      return;
    }

    const noteErr = validateModerationNoteInput(noteDraft, false);
    if (noteErr) {
      setNoteValidationError(noteErr);
      setPendingConfirmAction(null);
      return;
    }

    setNoteValidationError(null);
    setActionError(null);
    setLocalSuccess(null);

    try {
      const updated = await moderateMutation.mutateAsync({
        reportId,
        ifMatch: currentEtag,
        payload: {
          action,
          note: noteDraft.trim() || null,
        },
      });
      setPendingConfirmAction(null);
      setNoteDraft("");
      const msg = `Đã áp dụng "${REPORT_ACTION_LABELS[action]}" (${updated.report.status}).`;
      setLocalSuccess(msg);
      onActionSuccess?.(msg);
    } catch (err) {
      setPendingConfirmAction(null);
      setActionError(mapAdminModerationError(err));
    }
  };

  const triggerAction = (action: ReportModerationAction) => {
    const noteErr = validateModerationNoteInput(noteDraft, false);
    if (noteErr) {
      setNoteValidationError(noteErr);
      return;
    }
    setNoteValidationError(null);

    if (action === "START_REVIEW") {
      void executeModerationAction(action);
      return;
    }
    setPendingConfirmAction(action);
  };

  const loadError = detailQuery.isError
    ? mapAdminModerationError(detailQuery.error)
    : null;

  return (
    <>
      <SlideOverDrawer
        isOpen={isOpen}
        eyebrow="Hồ sơ kiểm duyệt • ROLE_ADMIN"
        title={
          detail
            ? `Báo cáo #${detail.id.slice(0, 8)}`
            : "Chi tiết báo cáo vi phạm"
        }
        description="Bằng chứng được bảo toàn tại thời điểm báo cáo và đồng bộ khóa lạc quan If-Match / Strong ETag."
        isDirty={Boolean(noteDraft.trim())}
        isSubmitting={moderateMutation.isPending}
        onClose={onClose}
        className="max-w-2xl"
      >
        {detailQuery.isLoading ? (
          <div aria-busy="true" className="space-y-4">
            <Skeleton className="h-24 w-full" />
            <Skeleton className="h-32 w-full" />
            <Skeleton className="h-28 w-full" />
          </div>
        ) : loadError ? (
          <FeedbackBanner
            tone="error"
            title={loadError.title}
            message={loadError.message}
            action={
              <Button
                type="button"
                variant="outline"
                size="sm"
                leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
                onClick={() => void handleReloadLatest()}
              >
                Tải lại
              </Button>
            }
          />
        ) : detail ? (
          <div className="space-y-5">
            {localSuccess && (
              <FeedbackBanner tone="success" message={localSuccess} />
            )}

            {isEtagMissingAfterLoad && (
              <FeedbackBanner
                tone="error"
                title="Thiếu header HTTP ETag từ máy chủ"
                message="Phản hồi GET không chứa header ETag hợp lệ nên thao tác kiểm duyệt tạm khóa (fail-closed, không tự suy diễn ETag từ version)."
                action={
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    onClick={() => void handleReloadLatest()}
                  >
                    Tải lại ETag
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
                  isConflictOrStaleError ? (
                    <Button
                      type="button"
                      variant="outline"
                      size="sm"
                      leftIcon={
                        <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                      }
                      onClick={() => void handleReloadLatest()}
                    >
                      Tải lại trạng thái &amp; ETag mới nhất
                    </Button>
                  ) : undefined
                }
              />
            )}

            {/* Status & HTTP ETag Header */}
            <div className="rounded-[var(--radius-card)] border border-border bg-surface-tint p-4 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-2">
                  <Badge variant="outline">
                    {REPORT_TARGET_TYPE_LABELS[detail.targetType]}
                  </Badge>
                  <Badge variant="terracotta">
                    {REPORT_REASON_LABELS[detail.reasonType]}
                  </Badge>
                </div>
                <Badge variant={getReportStatusBadgeVariant(detail.status)}>
                  {REPORT_STATUS_LABELS[detail.status]}
                </Badge>
              </div>

              <dl className="grid gap-2 text-xs text-text-muted sm:grid-cols-2 tabular-nums">
                <div>
                  <dt className="font-medium">Target ID</dt>
                  <dd className="mt-0.5 break-all font-mono text-text-primary">
                    {detail.targetId}
                  </dd>
                </div>
                <div>
                  <dt className="font-medium">HTTP ETag (If-Match)</dt>
                  <dd className="mt-0.5 break-all font-mono text-text-primary">
                    {currentEtag ?? "Không khả dụng"}
                  </dd>
                </div>
                <div>
                  <dt className="font-medium">Thời điểm báo cáo</dt>
                  <dd className="mt-0.5 text-text-primary">
                    {formatDateTimeVi(detail.createdAt)}
                  </dd>
                </div>
                <div>
                  <dt className="font-medium">Trạng thái mục tiêu hiện tại</dt>
                  <dd className="mt-0.5 font-semibold text-text-primary">
                    {detail.currentTargetState}
                  </dd>
                </div>
              </dl>

              {detail.reasonDetail && (
                <div className="border-t border-border pt-2.5 text-xs">
                  <p className="font-semibold text-text-primary">
                    Mô tả từ người báo cáo:
                  </p>
                  <p className="mt-1 whitespace-pre-line text-text-muted">
                    {detail.reasonDetail}
                  </p>
                </div>
              )}
            </div>

            {/* Reporter & Target Author */}
            <div className="grid gap-3 sm:grid-cols-2">
              <div className="rounded-[var(--radius-control)] border border-border bg-surface p-3.5">
                <p className="text-[11px] font-semibold uppercase tracking-wide text-text-muted">
                  Người gửi báo cáo
                </p>
                <div className="mt-2 flex items-center gap-2.5">
                  <UserAvatar
                    fullName={detail.reporter?.fullName}
                    avatarUrl={detail.reporter?.avatarUrl}
                    size="sm"
                  />
                  <div className="min-w-0">
                    <p className="truncate text-sm font-semibold text-text-primary">
                      {detail.reporter?.fullName || "Không rõ"}
                    </p>
                    {detail.reporter?.username && (
                      <p className="truncate text-xs text-text-muted">
                        @{detail.reporter.username}
                      </p>
                    )}
                  </div>
                </div>
              </div>

              <div className="rounded-[var(--radius-control)] border border-border bg-surface p-3.5">
                <p className="text-[11px] font-semibold uppercase tracking-wide text-text-muted">
                  Tác giả nội dung bị báo cáo
                </p>
                <div className="mt-2 flex items-center gap-2.5">
                  <UserAvatar
                    fullName={detail.targetAuthor?.fullName}
                    avatarUrl={detail.targetAuthor?.avatarUrl}
                    size="sm"
                  />
                  <div className="min-w-0">
                    <p className="truncate text-sm font-semibold text-text-primary">
                      {detail.targetAuthor?.fullName || "Không rõ"}
                    </p>
                    {detail.targetAuthor?.username && (
                      <p className="truncate text-xs text-text-muted">
                        @{detail.targetAuthor.username}
                      </p>
                    )}
                  </div>
                </div>
              </div>
            </div>

            {/* Immutable Snapshot vs Current Target Content */}
            <div className="space-y-3">
              <div className="rounded-[var(--radius-control)] border border-butter/80 bg-butter-tint/55 p-4">
                <div className="flex items-center gap-2 text-xs font-semibold text-on-butter">
                  <ShieldAlert className="h-4 w-4" aria-hidden="true" />
                  <span>
                    Bằng chứng chụp tại thời điểm báo cáo (Bất biến)
                  </span>
                </div>
                <p className="mt-2 whitespace-pre-line text-sm leading-relaxed text-text-primary">
                  {detail.targetContentSnapshot}
                </p>
              </div>

              <div className="rounded-[var(--radius-control)] border border-border bg-surface p-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <p className="text-xs font-semibold text-text-muted">
                    Nội dung hiện tại trên máy chủ ({detail.currentTargetState})
                  </p>
                  {detail.targetType === "REVIEW" && (
                    <Link
                      href={`/admin/moderation/reviews/${encodeURIComponent(detail.targetId)}`}
                      className={buttonVariants({
                        variant: "outline",
                        size: "sm",
                      })}
                    >
                      <span>Mở trang Review &amp; Khôi phục</span>
                      <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
                    </Link>
                  )}
                  {detail.targetType === "RECIPE" && (
                    <Link
                      href={`/admin/recipes/${encodeURIComponent(detail.targetId)}`}
                      className={buttonVariants({
                        variant: "outline",
                        size: "sm",
                      })}
                    >
                      <span>Xem công thức trong Admin</span>
                      <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
                    </Link>
                  )}
                </div>
                <p className="mt-2 whitespace-pre-line text-sm leading-relaxed text-text-primary">
                  {detail.currentTargetContent?.trim() ||
                    "(Không còn nội dung hiển thị công khai hoặc đã bị xóa)"}
                </p>
                {detail.targetReviewEtag && (
                  <p className="mt-2 text-[11px] font-mono text-text-muted">
                    Review ETag: {detail.targetReviewEtag}
                  </p>
                )}
              </div>
            </div>

            {/* Moderation Note & Actions */}
            {!isResolved ? (
              <div className="space-y-3 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
                <div className="flex items-center justify-between gap-2">
                  <label
                    htmlFor={noteInputId}
                    className="text-sm font-semibold text-text-primary"
                  >
                    Ghi chú xử lý kiểm duyệt (tùy chọn)
                  </label>
                  <span className="text-xs text-text-muted tabular-nums">
                    {noteDraft.length}/{MAX_MODERATION_NOTE_LENGTH}
                  </span>
                </div>
                <Textarea
                  id={noteInputId}
                  rows={3}
                  value={noteDraft}
                  maxLength={MAX_MODERATION_NOTE_LENGTH}
                  disabled={moderateMutation.isPending}
                  invalid={Boolean(noteValidationError)}
                  placeholder="Ghi lý do tiếp nhận, ẩn nội dung hoặc từ chối báo cáo (được ghi vào report_moderation_logs)..."
                  onChange={(event) => {
                    setNoteDraft(event.target.value);
                    setNoteValidationError(null);
                  }}
                />
                {noteValidationError && (
                  <p role="alert" className="text-xs font-medium text-danger-ink">
                    {noteValidationError}
                  </p>
                )}

                <div className="flex flex-wrap items-center gap-2.5 pt-1">
                  {detail.status === "OPEN" && (
                    <Button
                      type="button"
                      variant="secondary"
                      size="sm"
                      className="min-h-11"
                      disabled={!canAct}
                      isLoading={moderateMutation.isPending}
                      leftIcon={<Play className="h-4 w-4" aria-hidden="true" />}
                      onClick={() => triggerAction("START_REVIEW")}
                    >
                      Tiếp nhận xem xét (START_REVIEW)
                    </Button>
                  )}

                  {detail.targetType === "RECIPE" ? (
                    <Button
                      type="button"
                      variant="danger"
                      size="sm"
                      className="min-h-11"
                      disabled={!canAct}
                      leftIcon={<Archive className="h-4 w-4" aria-hidden="true" />}
                      onClick={() => triggerAction("ARCHIVE_RECIPE")}
                    >
                      Lưu trữ công thức (ARCHIVE_RECIPE)
                    </Button>
                  ) : (
                    <Button
                      type="button"
                      variant="danger"
                      size="sm"
                      className="min-h-11"
                      disabled={!canAct}
                      leftIcon={<EyeOff className="h-4 w-4" aria-hidden="true" />}
                      onClick={() => triggerAction("HIDE_TARGET")}
                    >
                      Ẩn nội dung vi phạm (HIDE_TARGET)
                    </Button>
                  )}

                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11"
                    disabled={!canAct}
                    leftIcon={<XCircle className="h-4 w-4" aria-hidden="true" />}
                    onClick={() => triggerAction("DISMISS")}
                  >
                    Từ chối báo cáo (DISMISS)
                  </Button>
                </div>
              </div>
            ) : (
              <div className="rounded-[var(--radius-control)] border border-sage/35 bg-sage-tint/70 p-4 text-sm text-sage-ink">
                <div className="flex items-start gap-2.5">
                  <CheckCircle2 className="mt-0.5 h-5 w-5 shrink-0" aria-hidden="true" />
                  <div>
                    <p className="font-semibold">
                      Báo cáo đã kết thúc xử lý (
                      {detail.resolutionAction
                        ? REPORT_ACTION_LABELS[detail.resolutionAction]
                        : detail.status}
                      )
                    </p>
                    <p className="mt-1 text-xs">
                      Xử lý bởi: {detail.resolvedBy?.fullName || "Quản trị viên"} ·{" "}
                      {formatDateTimeVi(detail.resolvedAt)}
                    </p>
                    {detail.resolutionNote && (
                      <p className="mt-1.5 text-xs">
                        Ghi chú: {detail.resolutionNote}
                      </p>
                    )}
                  </div>
                </div>
              </div>
            )}

            {/* Immutable Report Moderation Audit Timeline */}
            <div className="space-y-2.5">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-muted">
                Nhật ký kiểm duyệt bất biến ({detail.logs.length})
              </p>
              {detail.logs.length === 0 ? (
                <p className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5 text-xs text-text-muted">
                  Chưa có thao tác xử lý nào được ghi nhận trên báo cáo này.
                </p>
              ) : (
                <ol className="space-y-2.5">
                  {detail.logs.map((entry) => (
                    <li
                      key={entry.id}
                      className="rounded-[var(--radius-control)] border border-border bg-surface p-3 text-xs"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="font-semibold text-text-primary">
                          {REPORT_ACTION_LABELS[entry.action]} (
                          {entry.fromStatus ?? "—"} &rarr; {entry.toStatus})
                        </span>
                        <span className="text-text-muted tabular-nums">
                          {formatDateTimeVi(entry.createdAt)}
                        </span>
                      </div>
                      <p className="mt-1 text-text-muted">
                        Thực hiện bởi:{" "}
                        <strong>{entry.actor?.fullName || "Quản trị viên"}</strong>
                      </p>
                      {entry.note && (
                        <p className="mt-1 text-text-primary">
                          Ghi chú: {entry.note}
                        </p>
                      )}
                    </li>
                  ))}
                </ol>
              )}
            </div>
          </div>
        ) : null}
      </SlideOverDrawer>

      <ConfirmDialog
        isOpen={Boolean(pendingConfirmAction)}
        title={
          pendingConfirmAction
            ? `Xác nhận ${REPORT_ACTION_LABELS[pendingConfirmAction]}?`
            : "Xác nhận kiểm duyệt"
        }
        description={
          pendingConfirmAction === "ARCHIVE_RECIPE"
            ? "Công thức sẽ chuyển sang trạng thái ARCHIVED (ghi đồng bộ moderation_logs và report_moderation_logs), đồng thời đóng các báo cáo đang mở cùng mục tiêu."
            : pendingConfirmAction === "HIDE_TARGET"
              ? "Nội dung vi phạm sẽ chuyển sang HIDDEN_BY_MODERATION (nếu là Đánh giá, hệ thống tự động tính lại điểm trung bình công thức) và đóng các báo cáo liên quan."
              : "Báo cáo sẽ chuyển sang RESOLVED_DISMISSED và giữ nguyên nội dung gốc."
        }
        confirmLabel={
          pendingConfirmAction
            ? REPORT_ACTION_LABELS[pendingConfirmAction]
            : "Xác nhận"
        }
        confirmLoadingLabel="Đang gửi quyết định..."
        tone={pendingConfirmAction === "DISMISS" ? "warning" : "danger"}
        isConfirming={moderateMutation.isPending}
        onCancel={() => {
          if (!moderateMutation.isPending) {
            setPendingConfirmAction(null);
          }
        }}
        onConfirm={() => {
          if (pendingConfirmAction) {
            void executeModerationAction(pendingConfirmAction);
          }
        }}
      >
        <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3 text-xs">
          <div className="flex items-start gap-2">
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-terracotta-ink" aria-hidden="true" />
            <div className="space-y-1">
              <p className="font-semibold text-text-primary">
                Header If-Match sẽ gửi:
              </p>
              <code className="block break-all text-text-muted">
                {currentEtag ?? "—"}
              </code>
            </div>
          </div>
        </div>
      </ConfirmDialog>
    </>
  );
}
