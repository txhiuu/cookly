"use client";

import { AlertTriangle, CheckCircle2, RefreshCw, RotateCcw } from "lucide-react";
import { forwardRef, useRef, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import {
  areRoleSetsEqual,
  sortNormalizedRoles,
} from "@/features/admin/admin-users-api";
import type { AdminUserResponse } from "@/features/admin/types";
import type { RoleName, UserStatus } from "@/features/auth/types";
import {
  AdminUserRoleBadges,
  AdminUserStatusBadge,
  formatAdminUserDateTime,
  formatRolesListLabel,
  formatUserStatusLabel,
} from "./admin-user-ui";

export type UserConflictOperation =
  | {
      kind: "ROLES";
      proposedRoles: RoleName[];
      attemptedAdminVersion: number;
      baseServerRoles: RoleName[];
    }
  | {
      kind: "STATUS";
      proposedStatus: UserStatus;
      attemptedAdminVersion: number;
      baseServerStatus: UserStatus;
    };

export interface UserVersionConflictState {
  targetUserId: string;
  operation: UserConflictOperation;
  serverMessage: string;
  reloadedUser: AdminUserResponse | null;
  refetchError: string | null;
  isRefetching: boolean;
}

export interface AdminUserConflictPanelProps {
  conflict: UserVersionConflictState;
  currentAdminId: string;
  isSubmittingMutation: boolean;
  onRetryRefetchLatest: () => Promise<void> | void;
  onConfirmReapply: (expectedAdminVersion: number) => Promise<void> | void;
  onConfirmDiscard: () => Promise<void> | void;
}

function isSelfForbiddenOnLatest(
  reloadedUser: AdminUserResponse | null,
  currentAdminId: string,
  operation: UserConflictOperation,
): boolean {
  if (!reloadedUser || reloadedUser.id !== currentAdminId) {
    return false;
  }
  if (operation.kind === "STATUS") {
    return operation.proposedStatus !== "ACTIVE";
  }
  return !operation.proposedRoles.includes("ADMIN");
}

function isProposalAlreadyMatchedOnServer(
  reloadedUser: AdminUserResponse | null,
  operation: UserConflictOperation,
): boolean {
  if (!reloadedUser) {
    return false;
  }
  if (operation.kind === "STATUS") {
    return reloadedUser.status === operation.proposedStatus;
  }
  return areRoleSetsEqual(reloadedUser.roles, operation.proposedRoles);
}

export const AdminUserConflictPanel = forwardRef<
  HTMLDivElement,
  AdminUserConflictPanelProps
>(function AdminUserConflictPanel(
  {
    conflict,
    currentAdminId,
    isSubmittingMutation,
    onRetryRefetchLatest,
    onConfirmReapply,
    onConfirmDiscard,
  },
  ref,
) {
  const [confirmKind, setConfirmKind] = useState<"reapply" | "discard" | null>(
    null,
  );
  const reapplyTriggerRef = useRef<HTMLButtonElement | null>(null);
  const discardTriggerRef = useRef<HTMLButtonElement | null>(null);

  const reloaded = conflict.reloadedUser;
  const op = conflict.operation;
  const proposedMatchesLatest = isProposalAlreadyMatchedOnServer(reloaded, op);
  const blockedBySelfRule = isSelfForbiddenOnLatest(
    reloaded,
    currentAdminId,
    op,
  );
  const canReapply = Boolean(
    reloaded &&
      !conflict.isRefetching &&
      !isSubmittingMutation &&
      !proposedMatchesLatest &&
      !blockedBySelfRule,
  );

  const isRoleOp = op.kind === "ROLES";
  const normalizedProposedRoles = isRoleOp
    ? sortNormalizedRoles(op.proposedRoles)
    : [];

  return (
    <section
      ref={ref}
      tabIndex={-1}
      role="alert"
      aria-live="assertive"
      aria-labelledby="user-version-conflict-title"
      className="space-y-4 rounded-[var(--radius-panel)] border-2 border-danger/55 bg-danger-tint/75 p-4 text-danger-ink shadow-soft focus:outline-2 focus:outline-offset-2 focus:outline-terracotta sm:p-5"
    >
      <div className="flex items-start gap-3">
        <span
          aria-hidden="true"
          className="mt-0.5 flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-surface text-danger"
        >
          <AlertTriangle className="h-5 w-5" />
        </span>

        <div className="min-w-0 flex-1 space-y-2.5">
          <div className="flex flex-wrap items-center gap-2">
            <h3
              id="user-version-conflict-title"
              className="font-serif text-lg font-semibold text-text-primary"
            >
              Xung đột phiên bản quản trị (409 USER_VERSION_CONFLICT)
            </h3>
            <Badge variant="danger" className="font-mono text-[11px]">
              USER_VERSION_CONFLICT
            </Badge>
          </div>

          <p className="text-sm leading-relaxed text-text-primary">
            {conflict.serverMessage}
          </p>

          <p className="text-xs font-semibold text-danger-ink">
            Yêu cầu cũ gửi kèm{" "}
            <code className="rounded bg-surface px-1.5 py-0.5 font-mono text-text-primary">
              expectedAdminVersion: {op.attemptedAdminVersion}
            </code>{" "}
            đã bị máy chủ từ chối hoàn toàn. Hệ thống <strong>KHÔNG</strong> tự
            động gửi lại và toàn bộ lựa chọn của bạn vẫn được giữ nguyên.
          </p>

          {/* Proposed vs Latest Server Diff Grid */}
          <div className="grid gap-3 pt-1 md:grid-cols-2">
            {/* Proposed Local Changes */}
            <div className="rounded-[var(--radius-control)] border border-butter bg-surface p-3.5 text-text-primary">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-xs font-bold tracking-wider uppercase text-on-butter">
                  Đề xuất của bạn (chưa lưu)
                </span>
                <Badge variant="butter" className="font-mono text-[11px]">
                  Đã gửi v{op.attemptedAdminVersion}
                </Badge>
              </div>

              <div className="mt-2.5 space-y-2 text-xs">
                {isRoleOp ? (
                  <>
                    <div>
                      <span className="text-text-muted">Vai trò đề xuất:</span>
                      <div className="mt-1">
                        <AdminUserRoleBadges roles={normalizedProposedRoles} />
                      </div>
                    </div>
                    <p className="text-text-muted">
                      So với bản ban đầu bạn xem:{" "}
                      <span className="font-medium text-text-primary">
                        {formatRolesListLabel(op.baseServerRoles)} →{" "}
                        {formatRolesListLabel(normalizedProposedRoles)}
                      </span>
                    </p>
                  </>
                ) : (
                  <>
                    <div>
                      <span className="text-text-muted">Trạng thái đề xuất:</span>
                      <div className="mt-1">
                        <AdminUserStatusBadge status={op.proposedStatus} />
                      </div>
                    </div>
                    <p className="text-text-muted">
                      So với bản ban đầu bạn xem:{" "}
                      <span className="font-medium text-text-primary">
                        {formatUserStatusLabel(op.baseServerStatus)} →{" "}
                        {formatUserStatusLabel(op.proposedStatus)}
                      </span>
                    </p>
                  </>
                )}
              </div>
            </div>

            {/* Latest Reloaded Server State */}
            <div className="rounded-[var(--radius-control)] border border-border bg-surface p-3.5 text-text-primary">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-xs font-bold tracking-wider uppercase text-sage-ink">
                  Trạng thái mới nhất trên máy chủ
                </span>
                {reloaded ? (
                  <Badge
                    variant="sage"
                    tabularNums
                    className="font-mono text-[11px]"
                  >
                    adminVersion v{reloaded.adminVersion}
                  </Badge>
                ) : (
                  <Badge variant="neutral">Đang đồng bộ...</Badge>
                )}
              </div>

              {conflict.isRefetching ? (
                <p className="mt-2.5 text-xs text-text-muted">
                  Đang tải lại dữ liệu mới nhất từ GET /api/v1/admin/users/...
                </p>
              ) : reloaded ? (
                <div className="mt-2.5 space-y-2 text-xs">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-text-muted">Trạng thái hiện tại:</span>
                    <AdminUserStatusBadge status={reloaded.status} />
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-text-muted">Vai trò hiện tại:</span>
                    <AdminUserRoleBadges roles={reloaded.roles} />
                  </div>
                  <p className="text-text-muted tabular-nums">
                    Cập nhật lần cuối:{" "}
                    <strong className="text-text-primary">
                      {formatAdminUserDateTime(reloaded.updatedAt)}
                    </strong>
                  </p>
                </div>
              ) : (
                <div className="mt-2.5 space-y-2 text-xs">
                  <p className="font-medium text-danger-ink">
                    {conflict.refetchError ??
                      "Chưa thể tải lại bản mới nhất từ máy chủ."}
                  </p>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11"
                    leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
                    onClick={() => {
                      void onRetryRefetchLatest();
                    }}
                  >
                    Tải lại dữ liệu máy chủ
                  </Button>
                </div>
              )}
            </div>
          </div>

          {proposedMatchesLatest && reloaded && (
            <div className="flex items-start gap-2 rounded-[var(--radius-control)] border border-sage/40 bg-sage-tint/70 p-3 text-xs text-sage-ink">
              <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              <span>
                Bản mới nhất trên máy chủ (
                <code>v{reloaded.adminVersion}</code>) hiện đã có đúng giá trị
                bạn đề xuất. Không cần gửi lại thay đổi; bạn có thể xác nhận hủy
                trạng thái nháp để đồng bộ màn hình.
              </span>
            </div>
          )}

          {blockedBySelfRule && (
            <p className="text-xs font-medium text-danger-ink">
              Tài khoản này là chính bạn nên thao tác tự khóa, tự vô hiệu hóa
              hoặc tự gỡ quyền ADMIN không được phép áp dụng lại.
            </p>
          )}

          {/* Explicit Recovery Actions */}
          <div className="flex flex-wrap items-center gap-2.5 pt-1">
            {reloaded && !proposedMatchesLatest && !blockedBySelfRule && (
              <Button
                ref={reapplyTriggerRef}
                type="button"
                variant="secondary"
                size="md"
                className="min-h-11"
                disabled={!canReapply}
                leftIcon={<CheckCircle2 className="h-4 w-4" />}
                onClick={() => setConfirmKind("reapply")}
              >
                {`Áp dụng lại thay đổi với adminVersion v${reloaded.adminVersion}`}
              </Button>
            )}

            <Button
              ref={discardTriggerRef}
              type="button"
              variant="outline"
              size="md"
              className="min-h-11 bg-surface"
              disabled={isSubmittingMutation}
              leftIcon={<RotateCcw className="h-4 w-4" />}
              onClick={() => setConfirmKind("discard")}
            >
              Hủy thay đổi &amp; tải lại bản máy chủ
            </Button>
          </div>
        </div>
      </div>

      {/* Explicit Reapply Confirmation Dialog */}
      <ConfirmDialog
        isOpen={confirmKind === "reapply" && Boolean(reloaded)}
        title="Xác nhận áp dụng lại trên phiên bản mới nhất?"
        description={`Bạn sắp gửi một yêu cầu mới kèm expectedAdminVersion = ${
          reloaded?.adminVersion ?? 0
        } sau khi đã đối chiếu thay đổi trước đó trên máy chủ.`}
        confirmLabel={`Xác nhận gửi với v${reloaded?.adminVersion ?? 0}`}
        confirmLoadingLabel="Đang gửi yêu cầu mới..."
        cancelLabel="Quay lại đối chiếu"
        tone="warning"
        isConfirming={isSubmittingMutation}
        returnFocusRef={reapplyTriggerRef}
        onCancel={() => {
          if (!isSubmittingMutation) {
            setConfirmKind(null);
          }
        }}
        onConfirm={() => {
          if (!reloaded || isSubmittingMutation) {
            return;
          }
          void (async () => {
            await onConfirmReapply(reloaded.adminVersion);
            setConfirmKind(null);
          })();
        }}
      >
        {reloaded && (
          <div className="space-y-2.5 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-semibold text-text-muted">
                Máy chủ hiện tại (v{reloaded.adminVersion}):
              </span>
              <span className="font-semibold text-text-primary">
                {isRoleOp
                  ? formatRolesListLabel(reloaded.roles)
                  : formatUserStatusLabel(reloaded.status)}
              </span>
            </div>
            <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border pt-2">
              <span className="font-semibold text-text-muted">
                Thay đổi bạn áp dụng:
              </span>
              <span className="font-semibold text-terracotta-ink">
                {isRoleOp
                  ? formatRolesListLabel(normalizedProposedRoles)
                  : formatUserStatusLabel(op.proposedStatus)}
              </span>
            </div>
          </div>
        )}
      </ConfirmDialog>

      {/* Explicit Discard & Reload Confirmation Dialog */}
      <ConfirmDialog
        isOpen={confirmKind === "discard"}
        title="Hủy lựa chọn chưa lưu và đồng bộ bản máy chủ?"
        description="Toàn bộ lựa chọn trạng thái hoặc vai trò bạn đang giữ sẽ bị bỏ qua để hiển thị đúng trạng thái mới nhất từ Backend."
        confirmLabel="Xác nhận hủy thay đổi"
        cancelLabel="Giữ nguyên để xem tiếp"
        tone="danger"
        isConfirming={conflict.isRefetching}
        returnFocusRef={discardTriggerRef}
        onCancel={() => {
          if (!conflict.isRefetching) {
            setConfirmKind(null);
          }
        }}
        onConfirm={() => {
          void (async () => {
            await onConfirmDiscard();
            setConfirmKind(null);
          })();
        }}
      />
    </section>
  );
});
