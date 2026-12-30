"use client";

import { ArrowLeft, CalendarClock, Mail, RefreshCw, Shield, User } from "lucide-react";
import Link from "next/link";
import { useAccessibleAnnouncer } from "@/components/admin/admin-recipe-ui";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { ErrorState } from "@/components/ui/error-state";
import { Skeleton } from "@/components/ui/skeleton";
import { mapAdminUserError } from "@/features/admin/admin-users-api";
import type { AdminUserResponse } from "@/features/admin/types";
import { useAdminUserDetailQuery } from "@/features/admin/use-admin-users-query";
import { cn } from "@/lib/cn";
import { AdminUserGovernanceControls } from "./AdminUserGovernanceControls";
import {
  AdminUserAvatar,
  AdminUserRoleBadges,
  AdminUserSelfBadge,
  AdminUserStatusBadge,
  AdminUserVerifiedBadge,
  AdminUserVersionBadge,
  formatAdminUserDateTime,
  formatAdminUserDisplayName,
} from "./admin-user-ui";

function AdminUserDetailSkeleton() {
  return (
    <div
      aria-busy="true"
      aria-label="Đang tải chi tiết người dùng"
      className="space-y-6"
    >
      <div className="flex items-center justify-between gap-4">
        <div className="space-y-2">
          <Skeleton className="h-5 w-44" />
          <Skeleton className="h-9 w-72" />
        </div>
        <Skeleton className="h-11 w-40" />
      </div>
      <div className="grid gap-6 min-[1100px]:grid-cols-[minmax(0,1fr)_400px]">
        <div className="space-y-6">
          <Skeleton className="h-56 w-full" />
          <Skeleton className="h-44 w-full" />
        </div>
        <div className="space-y-4">
          <Skeleton className="h-64 w-full" />
          <Skeleton className="h-56 w-full" />
        </div>
      </div>
    </div>
  );
}

interface AdminUserDetailWorkspaceProps {
  user: AdminUserResponse;
  currentAdminId: string;
  isFetching: boolean;
  onForbidden: () => void;
  onRefetchLatest: () => Promise<AdminUserResponse | undefined>;
}

function AdminUserDetailWorkspace({
  user,
  currentAdminId,
  isFetching,
  onForbidden,
  onRefetchLatest,
}: AdminUserDetailWorkspaceProps) {
  const { announcement, announce, hasSharedLiveRegion } =
    useAccessibleAnnouncer();
  const isSelfAccount = user.id === currentAdminId;
  const displayName = formatAdminUserDisplayName(user);

  return (
    <div className="space-y-6 pb-8">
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

      {/* Header */}
      <div className="flex flex-col gap-4 md:flex-row md:items-start md:justify-between">
        <div className="flex min-w-0 items-start gap-4">
          <AdminUserAvatar user={user} size="lg" />
          <div className="min-w-0 space-y-2">
            <Link
              href="/admin/users"
              className="inline-flex min-h-11 items-center gap-1.5 rounded-[var(--radius-control)] px-2 text-sm font-medium text-text-muted transition-colors hover:bg-surface-tint hover:text-text-primary focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
            >
              <ArrowLeft className="h-4 w-4" aria-hidden="true" />
              <span>Quay lại danh sách người dùng</span>
            </Link>

            <div className="flex flex-wrap items-center gap-2">
              {isSelfAccount && <AdminUserSelfBadge />}
              <AdminUserStatusBadge status={user.status} />
              <AdminUserRoleBadges roles={user.roles} />
              <AdminUserVerifiedBadge verified={user.emailVerified} />
              <AdminUserVersionBadge adminVersion={user.adminVersion} />
            </div>

            <h1 className="typo-h2 break-words text-text-primary">
              {displayName}
            </h1>
            <p className="text-sm text-text-muted">{user.email}</p>
          </div>
        </div>

        <div className="flex shrink-0 flex-wrap items-center gap-2.5">
          <Button
            type="button"
            variant="outline"
            size="md"
            className="min-h-11"
            isLoading={isFetching}
            loadingLabel="Đang đồng bộ..."
            leftIcon={<RefreshCw className="h-4 w-4" />}
            onClick={() => {
              void onRefetchLatest();
            }}
          >
            Tải lại từ máy chủ
          </Button>
        </div>
      </div>

      {/* Main Content + Governance Column (2 columns at >= 1100px, 1 column at 1024px / 834px / 390px) */}
      <div className="grid gap-6 min-[1100px]:grid-cols-[minmax(0,1fr)_400px] min-[1100px]:items-start">
        <div className="min-w-0 space-y-6">
          {/* Identity Info */}
          <Card variant="elevated">
            <CardContent className="space-y-4 p-5 sm:p-6">
              <div className="flex items-center gap-2 border-b border-border pb-3">
                <User className="h-4.5 w-4.5 text-sage-ink" aria-hidden="true" />
                <h2 className="font-serif text-lg font-semibold text-text-primary">
                  Thông tin định danh
                </h2>
              </div>

              <dl className="grid gap-4 text-sm sm:grid-cols-2">
                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Họ và tên
                  </dt>
                  <dd className="mt-1 font-medium text-text-primary">
                    {user.fullName.trim() || "—"}
                  </dd>
                </div>

                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Username
                  </dt>
                  <dd className="mt-1 font-mono text-sm text-text-primary">
                    {user.username ? `@${user.username}` : "Chưa đặt username"}
                  </dd>
                </div>

                <div className="sm:col-span-2">
                  <dt className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-text-muted">
                    <Mail className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>Email đăng nhập</span>
                  </dt>
                  <dd className="mt-1 flex flex-wrap items-center gap-2 break-all font-medium text-text-primary">
                    <span>{user.email}</span>
                    <AdminUserVerifiedBadge verified={user.emailVerified} />
                  </dd>
                </div>

                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Thời điểm xác minh email
                  </dt>
                  <dd className="mt-1 tabular-nums text-text-primary">
                    {formatAdminUserDateTime(user.emailVerifiedAt)}
                  </dd>
                </div>

                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Giới thiệu
                  </dt>
                  <dd className="mt-1 text-text-primary">
                    {user.bio?.trim() || "Chưa có giới thiệu"}
                  </dd>
                </div>
              </dl>
            </CardContent>
          </Card>

          {/* Account & Concurrency Metadata */}
          <Card variant="elevated">
            <CardContent className="space-y-4 p-5 sm:p-6">
              <div className="flex items-center gap-2 border-b border-border pb-3">
                <CalendarClock
                  className="h-4.5 w-4.5 text-sage-ink"
                  aria-hidden="true"
                />
                <h2 className="font-serif text-lg font-semibold text-text-primary">
                  Thông tin tài khoản &amp; Kiểm soát đồng thời
                </h2>
              </div>

              <dl className="grid gap-4 text-sm sm:grid-cols-2">
                <div className="sm:col-span-2">
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Mã tài khoản (UUID)
                  </dt>
                  <dd className="mt-1 break-all font-mono text-xs text-text-primary">
                    {user.id}
                  </dd>
                </div>

                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Ngày tạo tài khoản
                  </dt>
                  <dd className="mt-1 tabular-nums text-text-primary">
                    {formatAdminUserDateTime(user.createdAt)}
                  </dd>
                </div>

                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Cập nhật gần nhất
                  </dt>
                  <dd className="mt-1 tabular-nums text-text-primary">
                    {formatAdminUserDateTime(user.updatedAt)}
                  </dd>
                </div>

                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Đăng nhập cuối
                  </dt>
                  <dd className="mt-1 tabular-nums text-text-primary">
                    {formatAdminUserDateTime(user.lastLoginAt)}
                  </dd>
                </div>

                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wider text-text-muted">
                    Phiên bản quản trị (adminVersion)
                  </dt>
                  <dd className="mt-1">
                    <Badge
                      variant="sage"
                      tabularNums
                      className="font-mono text-xs"
                    >
                      v{user.adminVersion}
                    </Badge>
                  </dd>
                </div>
              </dl>

              <div className="flex items-start gap-2.5 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5 text-xs leading-relaxed text-text-muted">
                <Shield
                  className="mt-0.5 h-4 w-4 shrink-0 text-sage-ink"
                  aria-hidden="true"
                />
                <div className="space-y-1">
                  <p>
                    <strong className="text-text-primary">
                      Phân biệt adminVersion và cơ chế xác thực nội bộ:
                    </strong>{" "}
                    <code>adminVersion</code> chỉ theo dõi thay đổi trạng thái và
                    vai trò quản trị để gửi kèm <code>expectedAdminVersion</code>{" "}
                    và phát hiện <code>409 USER_VERSION_CONFLICT</code>. Đăng nhập
                    thông thường hoặc cập nhật hồ sơ cá nhân không làm tăng giá
                    trị này.
                  </p>
                  <p>
                    Các thông tin nhạy cảm (mật khẩu băm, phiên bản vô hiệu token
                    nội bộ và refresh token) không bao giờ được truy vấn hoặc hiển
                    thị. Màn hình này không hỗ trợ xóa tài khoản hay chỉnh sửa hồ sơ
                    cá nhân của người dùng.
                  </p>
                </div>
              </div>
            </CardContent>
          </Card>
        </div>

        {/* Right Governance Column */}
        <div className="min-w-0">
          <AdminUserGovernanceControls
            user={user}
            currentAdminId={currentAdminId}
            onForbidden={onForbidden}
            onRefetchLatest={onRefetchLatest}
            onAnnounce={announce}
          />
        </div>
      </div>
    </div>
  );
}

export interface AdminUserDetailViewProps {
  userId: string;
}

export function AdminUserDetailView({ userId }: AdminUserDetailViewProps) {
  const { user: currentAdmin, reportBackendForbidden } = useAdminSession();

  const detailQuery = useAdminUserDetailQuery({
    userId: currentAdmin.id,
    targetUserId: userId,
    enabled: Boolean(userId),
    onForbidden: reportBackendForbidden,
  });

  if (detailQuery.isPending) {
    return <AdminUserDetailSkeleton />;
  }

  if (detailQuery.isError) {
    const mapped = mapAdminUserError(detailQuery.error);
    return (
      <ErrorState
        title={mapped.title}
        message={mapped.message}
        retryLabel="Thử lại"
        onRetry={() => void detailQuery.refetch()}
        action={
          <Link
            href="/admin/users"
            className={cn(
              buttonVariants({ variant: "outline", size: "md" }),
              "min-h-11",
            )}
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại danh sách người dùng</span>
          </Link>
        }
      />
    );
  }

  const targetUser =
    detailQuery.data && detailQuery.data.id === userId
      ? detailQuery.data
      : undefined;

  if (!targetUser) {
    return <AdminUserDetailSkeleton />;
  }

  return (
    <AdminUserDetailWorkspace
      key={targetUser.id}
      user={targetUser}
      currentAdminId={currentAdmin.id}
      isFetching={detailQuery.isFetching}
      onForbidden={reportBackendForbidden}
      onRefetchLatest={async () => {
        const result = await detailQuery.refetch();
        if (result.error) {
          throw result.error;
        }
        return result.data;
      }}
    />
  );
}
