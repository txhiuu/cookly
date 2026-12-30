"use client";

import {
  CheckCircle2,
  ShieldAlert,
  ShieldCheck,
  UserCog,
} from "lucide-react";
import { useId, useRef, useState } from "react";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { useToast } from "@/components/ui/toast";
import {
  areRoleSetsEqual,
  mapAdminUserError,
  sortNormalizedRoles,
  USER_ROLE_META,
  USER_STATUS_META,
  type MappedAdminUserError,
} from "@/features/admin/admin-users-api";
import {
  ADMIN_USER_ROLE_OPTIONS,
  ADMIN_USER_STATUS_OPTIONS,
  type AdminUserResponse,
} from "@/features/admin/types";
import {
  useReplaceAdminUserRolesMutation,
  useUpdateAdminUserStatusMutation,
} from "@/features/admin/use-admin-users-query";
import type { RoleName, UserStatus } from "@/features/auth/types";
import { cn } from "@/lib/cn";
import {
  AdminUserConflictPanel,
  type UserConflictOperation,
  type UserVersionConflictState,
} from "./AdminUserConflictPanel";
import {
  AdminUserRoleBadges,
  AdminUserStatusBadge,
  AdminUserVersionBadge,
  formatAdminUserDisplayName,
  formatRolesListLabel,
  formatUserStatusLabel,
} from "./admin-user-ui";

type PendingConfirmAction =
  | {
      kind: "SAVE_STATUS";
      targetStatus: UserStatus;
      expectedAdminVersion: number;
    }
  | {
      kind: "SAVE_ROLES";
      targetRoles: RoleName[];
      expectedAdminVersion: number;
    };

interface SuccessNoticeState {
  kind: "STATUS" | "ROLES";
  newAdminVersion: number;
  summary: string;
  sessionImpact: string;
}

export interface AdminUserGovernanceControlsProps {
  user: AdminUserResponse;
  currentAdminId: string;
  onForbidden?: () => void;
  onRefetchLatest: () => Promise<AdminUserResponse | undefined>;
  onAnnounce: (message: string) => void;
  mode?: "all" | "status" | "roles";
}

export function AdminUserGovernanceControls({
  user,
  currentAdminId,
  onForbidden,
  onRefetchLatest,
  onAnnounce,
  mode = "all",
}: AdminUserGovernanceControlsProps) {
  const { pushToast } = useToast();

  // Draft overrides preserve user's unsaved choices cleanly even across refetches on 409 conflicts.
  const [draftStatusOverride, setDraftStatusOverride] =
    useState<UserStatus | null>(null);
  const [draftRolesOverride, setDraftRolesOverride] = useState<
    RoleName[] | null
  >(null);
  const [rolesValidationError, setRolesValidationError] = useState<
    string | null
  >(null);
  const [pendingConfirm, setPendingConfirm] =
    useState<PendingConfirmAction | null>(null);
  const [lastConfirmKind, setLastConfirmKind] = useState<
    "SAVE_STATUS" | "SAVE_ROLES"
  >("SAVE_STATUS");
  const [conflictState, setConflictState] =
    useState<UserVersionConflictState | null>(null);
  const [mutationError, setMutationError] =
    useState<MappedAdminUserError | null>(null);
  const [successNotice, setSuccessNotice] =
    useState<SuccessNoticeState | null>(null);

  const selfNoteId = useId();
  const statusSectionId = useId();
  const rolesSectionId = useId();
  const roleErrorId = useId();
  const conflictPanelRef = useRef<HTMLDivElement | null>(null);
  const saveStatusTriggerRef = useRef<HTMLButtonElement | null>(null);
  const saveRolesTriggerRef = useRef<HTMLButtonElement | null>(null);

  const statusMutation = useUpdateAdminUserStatusMutation({
    userId: currentAdminId,
    onForbidden,
  });
  const rolesMutation = useReplaceAdminUserRolesMutation({
    userId: currentAdminId,
    onForbidden,
  });

  const isMutating = statusMutation.isPending || rolesMutation.isPending;
  const isSelfAccount = user.id === currentAdminId;
  const displayName = formatAdminUserDisplayName(user);

  const activeStatus: UserStatus = draftStatusOverride ?? user.status;
  const activeRoles: RoleName[] = sortNormalizedRoles(
    draftRolesOverride ?? user.roles,
  );

  const hasStatusChanged = activeStatus !== user.status;
  const hasRolesChanged = !areRoleSetsEqual(activeRoles, user.roles);

  function handleSelectStatus(nextStatus: UserStatus) {
    if (isMutating) {
      return;
    }
    if (isSelfAccount && nextStatus !== "ACTIVE") {
      return;
    }
    setMutationError(null);
    setSuccessNotice(null);
    setDraftStatusOverride(nextStatus === user.status ? null : nextStatus);
  }

  function handleToggleRole(role: RoleName) {
    if (isMutating) {
      return;
    }
    if (isSelfAccount && role === "ADMIN") {
      return;
    }
    setRolesValidationError(null);
    setMutationError(null);
    setSuccessNotice(null);

    const exists = activeRoles.includes(role);
    const nextRoles = exists
      ? activeRoles.filter((item) => item !== role)
      : sortNormalizedRoles([...activeRoles, role]);
    setDraftRolesOverride(nextRoles);
  }

  async function handleConflictFailure(
    mapped: MappedAdminUserError,
    operation: UserConflictOperation,
  ) {
    // 1. Preserve local edits (draftStatusOverride / draftRolesOverride untouched).
    // 2. Keep dialog closed so user sees full User Detail / Drawer + Conflict Panel.
    setPendingConfirm(null);
    setMutationError(null);
    setSuccessNotice(null);
    setConflictState({
      targetUserId: user.id,
      operation,
      serverMessage: mapped.message,
      reloadedUser: null,
      refetchError: null,
      isRefetching: true,
    });

    onAnnounce(
      `Xung đột 409 USER_VERSION_CONFLICT trên ${displayName}. Đang tải lại trạng thái mới nhất; thay đổi của bạn vẫn được giữ nguyên.`,
    );

    window.requestAnimationFrame(() => {
      conflictPanelRef.current?.focus();
    });

    // 3. Refetch latest User detail + newest adminVersion without ever resending mutation.
    try {
      const freshUser = await onRefetchLatest();
      setConflictState((prev) =>
        prev
          ? {
              ...prev,
              reloadedUser: freshUser ?? null,
              refetchError: freshUser
                ? null
                : "Không nhận được dữ liệu người dùng mới nhất từ máy chủ.",
              isRefetching: false,
            }
          : null,
      );
      if (freshUser) {
        onAnnounce(
          `Đã tải lại bản mới nhất: ${formatUserStatusLabel(freshUser.status)}, vai trò ${formatRolesListLabel(freshUser.roles)}, adminVersion v${freshUser.adminVersion}. Chọn Áp dụng lại hoặc Hủy thay đổi để tiếp tục.`,
        );
      }
    } catch (refetchErr) {
      const mappedRefetch = mapAdminUserError(refetchErr);
      setConflictState((prev) =>
        prev
          ? {
              ...prev,
              reloadedUser: null,
              refetchError: mappedRefetch.message,
              isRefetching: false,
            }
          : null,
      );
    }
  }

  async function executeStatusMutation(
    targetStatus: UserStatus,
    expectedAdminVersion: number,
  ) {
    const baseServerStatus =
      conflictState?.operation.kind === "STATUS"
        ? conflictState.operation.baseServerStatus
        : user.status;

    setMutationError(null);
    try {
      const updated = await statusMutation.mutateAsync({
        targetUserId: user.id,
        payload: {
          status: targetStatus,
          expectedAdminVersion,
        },
      });
      setPendingConfirm(null);
      setConflictState(null);
      setDraftStatusOverride(null);

      const unchanged = updated.adminVersion === expectedAdminVersion;
      const sessionImpact = unchanged
        ? "Không có thay đổi trạng thái (no-op): adminVersion giữ nguyên và không thu hồi phiên."
        : updated.status === "ACTIVE"
          ? "Kích hoạt lại tài khoản không thu hồi các phiên đang hợp lệ."
          : "Toàn bộ Refresh Token và Access Token cũ của người dùng này đã bị Backend thu hồi (ADMIN_STATUS_CHANGE). Phiên quản trị của bạn vẫn giữ nguyên.";
      const summary = unchanged
        ? `Trạng thái của ${displayName} giữ nguyên ${formatUserStatusLabel(updated.status)} (v${updated.adminVersion}).`
        : `Đã chuyển trạng thái của ${displayName} sang ${formatUserStatusLabel(updated.status)} (adminVersion v${updated.adminVersion}).`;

      setSuccessNotice({
        kind: "STATUS",
        newAdminVersion: updated.adminVersion,
        summary,
        sessionImpact,
      });
      pushToast({
        tone: "success",
        title: "Cập nhật trạng thái thành công",
        message: summary,
      });
      onAnnounce(summary);
    } catch (error) {
      const mapped = mapAdminUserError(error);
      if (mapped.kind === "USER_VERSION_CONFLICT") {
        await handleConflictFailure(mapped, {
          kind: "STATUS",
          proposedStatus: targetStatus,
          attemptedAdminVersion: expectedAdminVersion,
          baseServerStatus,
        });
        return;
      }

      setPendingConfirm(null);
      if (mapped.kind !== "FORBIDDEN") {
        setMutationError(mapped);
        onAnnounce(`${mapped.title}: ${mapped.message}`);
      }
    }
  }

  async function executeRolesMutation(
    targetRoles: RoleName[],
    expectedAdminVersion: number,
  ) {
    const normalizedRoles = sortNormalizedRoles(targetRoles);
    const baseServerRoles =
      conflictState?.operation.kind === "ROLES"
        ? conflictState.operation.baseServerRoles
        : user.roles;

    setMutationError(null);
    setRolesValidationError(null);

    try {
      const updated = await rolesMutation.mutateAsync({
        targetUserId: user.id,
        payload: {
          roles: normalizedRoles,
          expectedAdminVersion,
        },
      });
      setPendingConfirm(null);
      setConflictState(null);
      setDraftRolesOverride(null);

      const unchanged = updated.adminVersion === expectedAdminVersion;
      const sessionImpact = unchanged
        ? "Tập vai trò không đổi (no-op): adminVersion, authVersion và các phiên cũ giữ nguyên."
        : isSelfAccount
          ? "Vai trò của chính tài khoản bạn đang đăng nhập đã thay đổi: Backend đã tăng authVersion nội bộ và thu hồi Refresh Token (ADMIN_ROLE_CHANGE), yêu cầu xác thực lại."
          : "Toàn bộ Refresh Token và Access Token cũ của tài khoản đích đã bị thu hồi (ADMIN_ROLE_CHANGE). Phiên quản trị của bạn không bị ảnh hưởng.";
      const summary = unchanged
        ? `Vai trò của ${displayName} giữ nguyên ${formatRolesListLabel(updated.roles)} (v${updated.adminVersion}).`
        : `Đã cập nhật vai trò của ${displayName} thành ${formatRolesListLabel(updated.roles)} (adminVersion v${updated.adminVersion}).`;

      setSuccessNotice({
        kind: "ROLES",
        newAdminVersion: updated.adminVersion,
        summary,
        sessionImpact,
      });
      pushToast({
        tone: "success",
        title: "Cập nhật vai trò thành công",
        message: summary,
      });
      onAnnounce(summary);
    } catch (error) {
      const mapped = mapAdminUserError(error);
      if (mapped.kind === "USER_VERSION_CONFLICT") {
        await handleConflictFailure(mapped, {
          kind: "ROLES",
          proposedRoles: normalizedRoles,
          attemptedAdminVersion: expectedAdminVersion,
          baseServerRoles,
        });
        return;
      }

      setPendingConfirm(null);
      if (mapped.kind !== "FORBIDDEN") {
        setMutationError(mapped);
        onAnnounce(`${mapped.title}: ${mapped.message}`);
      }
    }
  }

  function handleRequestSaveStatus() {
    if (isMutating || !hasStatusChanged) {
      return;
    }
    if (isSelfAccount && activeStatus !== "ACTIVE") {
      return;
    }
    setMutationError(null);
    setLastConfirmKind("SAVE_STATUS");
    setPendingConfirm({
      kind: "SAVE_STATUS",
      targetStatus: activeStatus,
      expectedAdminVersion: user.adminVersion,
    });
  }

  function handleRequestSaveRoles(event?: React.FormEvent) {
    event?.preventDefault();
    if (isMutating) {
      return;
    }
    if (activeRoles.length === 0) {
      const msg = "Tài khoản bắt buộc phải có ít nhất 1 vai trò (USER hoặc ADMIN).";
      setRolesValidationError(msg);
      onAnnounce(msg);
      return;
    }
    if (!hasRolesChanged) {
      return;
    }
    if (isSelfAccount && !activeRoles.includes("ADMIN")) {
      return;
    }
    setRolesValidationError(null);
    setMutationError(null);
    setLastConfirmKind("SAVE_ROLES");
    setPendingConfirm({
      kind: "SAVE_ROLES",
      targetRoles: activeRoles,
      expectedAdminVersion: user.adminVersion,
    });
  }

  async function handleRetryRefetchInConflict() {
    setConflictState((prev) =>
      prev ? { ...prev, isRefetching: true, refetchError: null } : null,
    );
    try {
      const freshUser = await onRefetchLatest();
      setConflictState((prev) =>
        prev
          ? {
              ...prev,
              reloadedUser: freshUser ?? null,
              refetchError: freshUser
                ? null
                : "Không nhận được dữ liệu người dùng mới nhất.",
              isRefetching: false,
            }
          : null,
      );
    } catch (err) {
      const mapped = mapAdminUserError(err);
      setConflictState((prev) =>
        prev
          ? {
              ...prev,
              reloadedUser: null,
              refetchError: mapped.message,
              isRefetching: false,
            }
          : null,
      );
    }
  }

  async function handleConfirmReapply(latestAdminVersion: number) {
    if (!conflictState) {
      return;
    }
    if (conflictState.operation.kind === "STATUS") {
      await executeStatusMutation(
        conflictState.operation.proposedStatus,
        latestAdminVersion,
      );
      return;
    }
    await executeRolesMutation(
      conflictState.operation.proposedRoles,
      latestAdminVersion,
    );
  }

  async function handleConfirmDiscard() {
    const fresh = await onRefetchLatest();
    setDraftStatusOverride(null);
    setDraftRolesOverride(null);
    setRolesValidationError(null);
    setMutationError(null);
    setConflictState(null);
    if (fresh) {
      onAnnounce(
        `Đã hủy thay đổi chưa lưu và tải lại trạng thái mới nhất (adminVersion v${fresh.adminVersion}).`,
      );
    }
  }

  const showStatusCard = mode === "all" || mode === "status";
  const showRolesCard = mode === "all" || mode === "roles";

  return (
    <div className="space-y-4">
      {/* Self-Protection Notice */}
      {isSelfAccount && (
        <div
          id={selfNoteId}
          role="note"
          className="flex items-start gap-2.5 rounded-[var(--radius-control)] border border-sage/40 bg-sage-tint/70 p-3.5 text-xs leading-relaxed text-text-primary"
        >
          <ShieldAlert
            className="mt-0.5 h-4 w-4 shrink-0 text-sage-ink"
            aria-hidden="true"
          />
          <div>
            <p className="font-semibold text-sage-ink">
              Tài khoản đang đăng nhập — Tự bảo vệ được kích hoạt
            </p>
            <p className="mt-1 text-text-secondary">
              Các tùy chọn tự khóa (LOCKED), tự vô hiệu hóa (DISABLED) và bỏ vai
              trò ADMIN đã bị vô hiệu hóa ở giao diện để tránh tự khóa khỏi hệ
              thống. Backend luôn là lớp thực thi có thẩm quyền tối hậu (
              <code>422 SELF_ADMIN_ACTION_NOT_ALLOWED</code> /{" "}
              <code>409 LAST_ACTIVE_ADMIN_REQUIRED</code>).
            </p>
          </div>
        </div>
      )}

      {/* 409 USER_VERSION_CONFLICT Recovery Panel */}
      {conflictState && conflictState.targetUserId === user.id && (
        <AdminUserConflictPanel
          ref={conflictPanelRef}
          conflict={conflictState}
          currentAdminId={currentAdminId}
          isSubmittingMutation={isMutating}
          onRetryRefetchLatest={handleRetryRefetchInConflict}
          onConfirmReapply={handleConfirmReapply}
          onConfirmDiscard={handleConfirmDiscard}
        />
      )}

      {/* Non-Conflict Error Banner (409 LAST_ACTIVE_ADMIN_REQUIRED, 422 SELF_ADMIN_ACTION_NOT_ALLOWED, 400, 429, 5xx) */}
      {mutationError && (
        <FeedbackBanner
          tone="error"
          title={mutationError.title}
          message={`${mutationError.message} (${mutationError.errorCode})`}
        />
      )}

      {/* Mutation Success Summary */}
      {successNotice && !conflictState && !mutationError && (
        <div
          role="status"
          className="flex items-start gap-2.5 rounded-[var(--radius-control)] border border-sage/45 bg-sage-tint/70 p-3.5 text-xs text-text-primary"
        >
          <CheckCircle2
            className="mt-0.5 h-4 w-4 shrink-0 text-sage-ink"
            aria-hidden="true"
          />
          <div className="space-y-1">
            <p className="font-semibold text-sage-ink">
              {successNotice.summary}
            </p>
            <p className="text-text-secondary">{successNotice.sessionImpact}</p>
          </div>
        </div>
      )}

      {/* Account Status Card */}
      {showStatusCard && (
        <Card variant="elevated">
          <CardContent className="space-y-4 p-5">
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div className="space-y-1">
                <h2
                  id={statusSectionId}
                  className="font-serif text-lg font-semibold text-text-primary"
                >
                  Trạng thái tài khoản
                </h2>
                <p className="text-xs text-text-muted">
                  Mọi thay đổi yêu cầu khớp phiên bản quản trị hiện tại trên
                  máy chủ.
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-1.5">
                <AdminUserStatusBadge status={user.status} />
                <AdminUserVersionBadge adminVersion={user.adminVersion} />
              </div>
            </div>

            <fieldset
              aria-labelledby={statusSectionId}
              className="space-y-2 border-0 p-0"
            >
              <legend className="sr-only">Chọn trạng thái tài khoản</legend>
              {ADMIN_USER_STATUS_OPTIONS.map((statusOption) => {
                const meta = USER_STATUS_META[statusOption];
                const isDisabled =
                  isMutating ||
                  (isSelfAccount && statusOption !== "ACTIVE");
                const isSelected = activeStatus === statusOption;

                return (
                  <label
                    key={statusOption}
                    className={cn(
                      "flex min-h-11 items-start gap-3 rounded-[var(--radius-control)] border px-3.5 py-2.5 transition-colors",
                      isDisabled
                        ? "cursor-not-allowed border-border bg-surface-tint opacity-65"
                        : "cursor-pointer",
                      !isDisabled && isSelected
                        ? "border-sage bg-sage-tint/50"
                        : !isDisabled && "border-border bg-surface hover:border-sage/70",
                    )}
                  >
                    <input
                      type="radio"
                      name={`admin-user-status-${user.id}`}
                      value={statusOption}
                      checked={isSelected}
                      disabled={isDisabled}
                      aria-describedby={
                        isSelfAccount && statusOption !== "ACTIVE"
                          ? selfNoteId
                          : undefined
                      }
                      onChange={() => handleSelectStatus(statusOption)}
                      className="mt-1 h-4 w-4 shrink-0 accent-sage-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
                    />
                    <span className="min-w-0 flex-1">
                      <span className="flex flex-wrap items-center gap-2 text-sm font-semibold text-text-primary">
                        <span>{meta.label}</span>
                        <code className="font-mono text-[11px] font-medium text-text-muted">
                          {statusOption}
                        </code>
                        {user.status === statusOption && (
                          <Badge variant="outline" className="text-[11px]">
                            Hiện tại
                          </Badge>
                        )}
                      </span>
                      <span className="mt-0.5 block text-xs leading-relaxed text-text-muted">
                        {meta.description}
                      </span>
                    </span>
                  </label>
                );
              })}
            </fieldset>

            {isSelfAccount && (
              <p className="text-xs text-text-muted">
                Khóa và Vô hiệu hóa bị vô hiệu hóa đối với tài khoản bạn đang
                đăng nhập (<code>422 SELF_ADMIN_ACTION_NOT_ALLOWED</code>).
              </p>
            )}

            <div className="flex flex-wrap items-center justify-between gap-2.5 border-t border-border pt-3">
              <div className="text-xs text-text-muted">
                {hasStatusChanged ? (
                  <Badge variant="butter">
                    Chưa lưu: {formatUserStatusLabel(user.status)} →{" "}
                    {formatUserStatusLabel(activeStatus)}
                  </Badge>
                ) : (
                  <span>Chưa có thay đổi trạng thái</span>
                )}
              </div>

              <Button
                ref={saveStatusTriggerRef}
                type="button"
                variant="primary"
                size="md"
                className="min-h-11"
                disabled={
                  !hasStatusChanged ||
                  isMutating ||
                  (conflictState?.targetUserId === user.id &&
                    conflictState.operation.kind === "STATUS") ||
                  (isSelfAccount && activeStatus !== "ACTIVE")
                }
                isLoading={statusMutation.isPending}
                loadingLabel="Đang cập nhật..."
                leftIcon={<UserCog className="h-4 w-4" />}
                onClick={handleRequestSaveStatus}
              >
                Cập nhật trạng thái
              </Button>
            </div>
          </CardContent>
        </Card>
      )}

      {/* Roles Governance Card */}
      {showRolesCard && (
        <Card variant="elevated">
          <CardContent className="space-y-4 p-5">
            <div className="flex flex-wrap items-start justify-between gap-2">
              <div className="space-y-1">
                <h2
                  id={rolesSectionId}
                  className="font-serif text-lg font-semibold text-text-primary"
                >
                  Phân quyền RBAC
                </h2>
                <p className="text-xs text-text-muted">
                  Tài khoản cần ít nhất 1 vai trò; thay đổi vai trò thu hồi toàn
                  bộ phiên hiện tại của người dùng đích.
                </p>
              </div>
              <div className="flex flex-wrap items-center gap-1.5">
                <AdminUserRoleBadges roles={user.roles} />
              </div>
            </div>

            <form
              onSubmit={handleRequestSaveRoles}
              className="space-y-4"
              noValidate
            >
              <fieldset
                aria-labelledby={rolesSectionId}
                className="space-y-2 border-0 p-0"
              >
                <legend className="sr-only">Vai trò RBAC được gán</legend>
                {ADMIN_USER_ROLE_OPTIONS.map((roleOption) => {
                  const meta = USER_ROLE_META[roleOption];
                  const isChecked = activeRoles.includes(roleOption);
                  const isDisabled =
                    isMutating || (isSelfAccount && roleOption === "ADMIN");

                  return (
                    <div
                      key={roleOption}
                      className={cn(
                        "flex min-h-11 items-center rounded-[var(--radius-control)] border px-3.5 py-2.5 transition-colors",
                        isDisabled
                          ? "border-border bg-surface-tint opacity-70"
                          : isChecked
                            ? "border-sage bg-sage-tint/45"
                            : "border-border bg-surface hover:border-sage/70",
                      )}
                    >
                      <Checkbox
                        label={meta.label}
                        description={meta.description}
                        checked={isChecked}
                        disabled={isDisabled}
                        invalid={Boolean(rolesValidationError)}
                        aria-describedby={
                          isSelfAccount && roleOption === "ADMIN"
                            ? selfNoteId
                            : rolesValidationError
                              ? roleErrorId
                              : undefined
                        }
                        onChange={() => handleToggleRole(roleOption)}
                      />
                    </div>
                  );
                })}
              </fieldset>

              {isSelfAccount && (
                <p className="text-xs text-text-muted">
                  Checkbox <code>ADMIN</code> bị khóa để tránh tự hạ quyền; bật/tắt{" "}
                  <code>USER</code> trên chính bạn vẫn hợp lệ nhưng sẽ kết thúc
                  phiên đăng nhập hiện tại ngay sau khi lưu.
                </p>
              )}

              {rolesValidationError && (
                <p
                  id={roleErrorId}
                  role="alert"
                  className="text-xs font-medium text-danger-ink"
                >
                  {rolesValidationError}
                </p>
              )}

              <div className="flex flex-wrap items-center justify-between gap-2.5 border-t border-border pt-3">
                <div className="text-xs text-text-muted">
                  {hasRolesChanged ? (
                    <Badge variant="butter">
                      Chưa lưu: {formatRolesListLabel(activeRoles)}
                    </Badge>
                  ) : (
                    <span>Vai trò trùng khớp với máy chủ</span>
                  )}
                </div>

                <Button
                  ref={saveRolesTriggerRef}
                  type="submit"
                  variant="primary"
                  size="md"
                  className="min-h-11"
                  disabled={
                    !hasRolesChanged ||
                    isMutating ||
                    (conflictState?.targetUserId === user.id &&
                      conflictState.operation.kind === "ROLES")
                  }
                  isLoading={rolesMutation.isPending}
                  loadingLabel="Đang lưu vai trò..."
                  leftIcon={<ShieldCheck className="h-4 w-4" />}
                >
                  Lưu vai trò
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>
      )}

      {/* Explicit Confirmation Dialog before submitting Status or Role mutation */}
      <ConfirmDialog
        isOpen={pendingConfirm !== null}
        title={
          pendingConfirm?.kind === "SAVE_STATUS"
            ? `Xác nhận đổi trạng thái tài khoản "${displayName}"?`
            : `Xác nhận cập nhật vai trò cho "${displayName}"?`
        }
        description={
          pendingConfirm?.kind === "SAVE_STATUS"
            ? `Yêu cầu sẽ gửi kèm expectedAdminVersion = ${pendingConfirm.expectedAdminVersion}.`
            : pendingConfirm?.kind === "SAVE_ROLES"
              ? `Yêu cầu thay thế toàn bộ vai trò sẽ gửi kèm expectedAdminVersion = ${pendingConfirm.expectedAdminVersion}.`
              : undefined
        }
        confirmLabel={
          pendingConfirm?.kind === "SAVE_STATUS"
            ? "Xác nhận đổi trạng thái"
            : "Xác nhận lưu vai trò"
        }
        confirmLoadingLabel="Đang gửi yêu cầu..."
        cancelLabel="Hủy bỏ"
        tone={
          pendingConfirm?.kind === "SAVE_STATUS" &&
          pendingConfirm.targetStatus === "DISABLED"
            ? "danger"
            : "warning"
        }
        isConfirming={isMutating}
        returnFocusRef={
          lastConfirmKind === "SAVE_STATUS"
            ? saveStatusTriggerRef
            : saveRolesTriggerRef
        }
        onCancel={() => {
          if (!isMutating) {
            setPendingConfirm(null);
          }
        }}
        onConfirm={() => {
          if (!pendingConfirm || isMutating) {
            return;
          }
          if (pendingConfirm.kind === "SAVE_STATUS") {
            void executeStatusMutation(
              pendingConfirm.targetStatus,
              pendingConfirm.expectedAdminVersion,
            );
          } else {
            void executeRolesMutation(
              pendingConfirm.targetRoles,
              pendingConfirm.expectedAdminVersion,
            );
          }
        }}
      >
        {pendingConfirm?.kind === "SAVE_STATUS" && (
          <div className="space-y-2.5 text-xs">
            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3">
              <p className="text-text-muted">Thay đổi trạng thái:</p>
              <p className="mt-1 font-semibold text-text-primary">
                {formatUserStatusLabel(user.status)} →{" "}
                {formatUserStatusLabel(pendingConfirm.targetStatus)} (
                <code>v{pendingConfirm.expectedAdminVersion}</code>)
              </p>
            </div>
            <p className="leading-relaxed text-text-secondary">
              {pendingConfirm.targetStatus === "ACTIVE"
                ? "Tài khoản sẽ được kích hoạt trở lại; các phiên chưa hết hạn không bị thu hồi thêm."
                : "Tài khoản sẽ bị chặn đăng nhập và toàn bộ Refresh Token cùng JWT hiện tại của người dùng này sẽ bị thu hồi ngay lập tức."}
            </p>
          </div>
        )}

        {pendingConfirm?.kind === "SAVE_ROLES" && (
          <div className="space-y-2.5 text-xs">
            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3">
              <p className="text-text-muted">Thay đổi vai trò:</p>
              <p className="mt-1 font-semibold text-text-primary">
                {formatRolesListLabel(user.roles)} →{" "}
                {formatRolesListLabel(pendingConfirm.targetRoles)} (
                <code>v{pendingConfirm.expectedAdminVersion}</code>)
              </p>
            </div>
            <p className="leading-relaxed text-text-secondary">
              {isSelfAccount
                ? "CẢNH BÁO: Thay đổi vai trò trên chính tài khoản đang đăng nhập sẽ làm tăng auth_version và thu hồi phiên hiện tại, hệ thống sẽ yêu cầu bạn đăng nhập lại ngay sau khi lưu."
                : "Backend sẽ thu hồi toàn bộ Refresh Token và vô hiệu JWT cũ của tài khoản đích ngay sau khi đổi vai trò. Phiên quản trị của bạn vẫn giữ nguyên."}
            </p>
          </div>
        )}
      </ConfirmDialog>
    </div>
  );
}
