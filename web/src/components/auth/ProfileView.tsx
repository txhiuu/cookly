"use client";

import { useQuery } from "@tanstack/react-query";
import {
  ArrowRight,
  BookOpen,
  CalendarClock,
  CheckCircle2,
  Clock,
  LogIn,
  LogOut,
  Mail,
  MonitorOff,
  RefreshCw,
  Shield,
  UserCheck,
  UserPlus,
} from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge, type BadgeVariant } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Container } from "@/components/ui/container";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import { mapAuthApiError } from "@/features/auth/auth-schemas";
import { fetchCurrentUser } from "@/features/auth/auth-service";
import type { RoleName, UserStatus } from "@/features/auth/types";
import { queryKeys } from "@/lib/query-keys";

interface ActionNotice {
  tone: "success" | "warning" | "error";
  title: string;
  message: string;
}

const ROLE_LABELS: Record<RoleName, { label: string; variant: BadgeVariant }> = {
  ADMIN: { label: "Quản trị viên", variant: "terracotta" },
  USER: { label: "Thành viên", variant: "sage" },
};

const STATUS_LABELS: Record<UserStatus, { label: string; variant: BadgeVariant }> = {
  ACTIVE: { label: "Đang hoạt động", variant: "sage" },
  LOCKED: { label: "Đang tạm khóa", variant: "butter" },
  DISABLED: { label: "Đã vô hiệu hóa", variant: "danger" },
};

function getInitials(fullName: string): string {
  const parts = fullName.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return "CK";
  }
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

function formatProfileTimestamp(iso: string | null): string {
  if (!iso) {
    return "Chưa ghi nhận";
  }
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return "Chưa ghi nhận";
  }
  return new Intl.DateTimeFormat("vi-VN", {
    dateStyle: "medium",
    timeStyle: "short",
  }).format(date);
}

export function ProfileSkeleton() {
  return (
    <section
      aria-busy="true"
      aria-label="Đang khôi phục phiên tài khoản"
      className="py-10 sm:py-14"
    >
      <Container size="narrow">
        <Card variant="elevated">
          <CardContent className="space-y-6 p-6 sm:p-8">
            <div className="flex items-center gap-4">
              <Skeleton rounded="full" className="h-16 w-16 shrink-0" />
              <div className="flex-1 space-y-2">
                <Skeleton className="h-7 w-48" />
                <Skeleton className="h-4 w-64" />
              </div>
            </div>
            <Skeleton className="h-24 w-full" />
            <Skeleton className="h-32 w-full" />
          </CardContent>
        </Card>
      </Container>
    </section>
  );
}

export function ProfileView() {
  const { user, isAuthenticated, isHydrating, authError, logout, logoutAll } =
    useAuth();

  const [isLoggingOut, setIsLoggingOut] = useState(false);
  const [isLoggingOutAll, setIsLoggingOutAll] = useState(false);
  const [confirmLogoutAll, setConfirmLogoutAll] = useState(false);
  const [actionNotice, setActionNotice] = useState<ActionNotice | null>(null);

  const profileQuery = useQuery({
    queryKey: queryKeys.auth.currentUser(),
    queryFn: ({ signal }) => fetchCurrentUser(signal),
    enabled: Boolean(isAuthenticated && !isHydrating && user),
    initialData: user ?? undefined,
    initialDataUpdatedAt: 0,
    staleTime: 30_000,
    retry: false,
  });

  if (isHydrating) {
    return <ProfileSkeleton />;
  }

  // Strictly suppress cached query user data as soon as session is no longer authenticated.
  const profileUser = isAuthenticated && user ? (profileQuery.data ?? user) : null;
  const visibleGuestNotice = !profileUser ? actionNotice : null;

  const handleLogout = async () => {
    if (isLoggingOut || isLoggingOutAll) {
      return;
    }
    setIsLoggingOut(true);
    setActionNotice(null);
    setConfirmLogoutAll(false);
    try {
      const result = await logout();
      if (result.serverRevoked) {
        setActionNotice({
          tone: "success",
          title: "Đã đăng xuất",
          message:
            "Phiên đăng nhập hiện tại trên trình duyệt đã được thu hồi an toàn.",
        });
      } else {
        setActionNotice({
          tone: "warning",
          title: "Đã xóa phiên cục bộ",
          message:
            result.error?.message ??
            "Phiên trên trình duyệt đã được xóa nhưng chưa thể xác nhận thu hồi với máy chủ.",
        });
      }
    } finally {
      setIsLoggingOut(false);
    }
  };

  const handleLogoutAll = async () => {
    if (isLoggingOut || isLoggingOutAll) {
      return;
    }
    setIsLoggingOutAll(true);
    setActionNotice(null);
    try {
      const result = await logoutAll();
      setConfirmLogoutAll(false);
      if (result.serverRevoked) {
        const countText =
          typeof result.revokedSessions === "number"
            ? `${result.revokedSessions} phiên đăng nhập`
            : "toàn bộ phiên đăng nhập";
        setActionNotice({
          tone: "success",
          title: "Đã đăng xuất trên tất cả thiết bị",
          message: `Hệ thống đã thu hồi ${countText} của tài khoản này.`,
        });
      } else {
        setActionNotice({
          tone: "warning",
          title: "Đã xóa phiên cục bộ",
          message:
            result.error?.message ??
            "Phiên trên thiết bị này đã được xóa nhưng không thể thu hồi toàn bộ phiên từ xa.",
        });
      }
    } finally {
      setIsLoggingOutAll(false);
    }
  };

  if (!profileUser) {
    const authGateError =
      !visibleGuestNotice && authError && !authError.isAborted
        ? mapAuthApiError(authError, "profile")
        : null;

    return (
      <section className="py-10 sm:py-14">
        <Container size="narrow">
          <div className="space-y-5">
            {visibleGuestNotice && (
              <FeedbackBanner
                tone={visibleGuestNotice.tone}
                title={visibleGuestNotice.title}
                message={visibleGuestNotice.message}
              />
            )}

            {authGateError && (
              <FeedbackBanner
                tone={authGateError.tone}
                title={authGateError.bannerTitle}
                message={authGateError.bannerMessage}
              />
            )}

            <Card variant="elevated">
              <CardContent className="space-y-5 p-6 sm:p-8">
                <Badge variant="outline">Trang cần đăng nhập</Badge>
                <div className="space-y-2">
                  <Heading variant="h1" as="h1">
                    Hồ sơ cá nhân Cookly
                  </Heading>
                  <Text variant="body" muted>
                    Bạn chưa đăng nhập. Hãy đăng nhập hoặc tạo tài khoản mới để
                    xem thông tin tài khoản và quản lý phiên đăng nhập trên các
                    thiết bị của bạn.
                  </Text>
                </div>

                <div className="flex flex-wrap items-center gap-3 pt-1">
                  <Link
                    href="/login?redirect=%2Fprofile"
                    className={buttonVariants({ variant: "primary", size: "md" })}
                  >
                    <LogIn className="h-4 w-4" aria-hidden="true" />
                    Đăng nhập
                  </Link>
                  <Link
                    href="/register?redirect=%2Fprofile"
                    className={buttonVariants({ variant: "outline", size: "md" })}
                  >
                    <UserPlus className="h-4 w-4" aria-hidden="true" />
                    Đăng ký tài khoản
                  </Link>
                  <Link
                    href="/explore"
                    className={buttonVariants({ variant: "ghost", size: "md" })}
                  >
                    Khám phá công thức
                    <ArrowRight className="h-4 w-4" aria-hidden="true" />
                  </Link>
                </div>
              </CardContent>
            </Card>
          </div>
        </Container>
      </section>
    );
  }

  const statusMeta = STATUS_LABELS[profileUser.status];
  const syncErrorMapped = profileQuery.error
    ? mapAuthApiError(profileQuery.error, "profile")
    : null;

  return (
    <section className="py-8 sm:py-12">
      <Container>
        <div className="mx-auto max-w-4xl space-y-6">
          {syncErrorMapped && (
            <FeedbackBanner
              tone="warning"
              title="Chưa thể đồng bộ dữ liệu mới nhất"
              message={syncErrorMapped.bannerMessage}
              action={
                <Button
                  variant="outline"
                  size="sm"
                  onClick={() => void profileQuery.refetch()}
                  isLoading={profileQuery.isFetching}
                  loadingLabel="Đang đồng bộ..."
                >
                  Thử lại
                </Button>
              }
            />
          )}

          {/* Profile Summary Card */}
          <Card variant="elevated">
            <CardHeader className="border-b border-border">
              <div className="flex flex-col gap-5 sm:flex-row sm:items-center sm:justify-between">
                <div className="flex items-center gap-4">
                  {profileUser.avatarUrl ? (
                    <CloudinaryImage
                      src={profileUser.avatarUrl}
                      alt={`Ảnh đại diện của ${profileUser.fullName}`}
                      aspectRatio="1/1"
                      width={72}
                      height={72}
                      containerClassName="h-18 w-18 shrink-0 rounded-full border border-border"
                    />
                  ) : (
                    <span
                      aria-hidden="true"
                      className="flex h-18 w-18 shrink-0 items-center justify-center rounded-full border border-sage/35 bg-sage-tint font-serif text-xl font-bold text-sage-ink"
                    >
                      {getInitials(profileUser.fullName)}
                    </span>
                  )}

                  <div className="min-w-0 space-y-1.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <Badge variant="outline">Hồ sơ chỉ đọc</Badge>
                      <Badge variant={statusMeta.variant}>
                        {statusMeta.label}
                      </Badge>
                    </div>
                    <Heading variant="h1" as="h1" className="truncate">
                      {profileUser.fullName}
                    </Heading>
                    <p className="text-sm text-text-muted">
                      {profileUser.username
                        ? `@${profileUser.username}`
                        : profileUser.email}
                    </p>
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-2.5">
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => void profileQuery.refetch()}
                    isLoading={profileQuery.isFetching}
                    loadingLabel="Đang làm mới..."
                    disabled={isLoggingOut || isLoggingOutAll}
                    leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
                  >
                    Làm mới từ máy chủ
                  </Button>
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => void handleLogout()}
                    isLoading={isLoggingOut}
                    loadingLabel="Đang đăng xuất..."
                    disabled={isLoggingOutAll}
                    leftIcon={<LogOut className="h-3.5 w-3.5" />}
                  >
                    Đăng xuất
                  </Button>
                </div>
              </div>
            </CardHeader>

            <CardContent className="grid gap-6 pt-6 md:grid-cols-2">
              <div className="space-y-4">
                <h2 className="typo-section text-text-muted">
                  Thông tin tài khoản
                </h2>

                <dl className="space-y-3 rounded-[var(--radius-control)] border border-border bg-surface-tint p-4 text-sm">
                  <div className="flex flex-col gap-0.5">
                    <dt className="flex items-center gap-1.5 text-xs font-semibold text-text-muted">
                      <Mail className="h-3.5 w-3.5" aria-hidden="true" />
                      Địa chỉ email
                    </dt>
                    <dd className="font-medium text-text-primary break-all">
                      {profileUser.email}
                    </dd>
                  </div>

                  <div className="flex flex-col gap-0.5 border-t border-border pt-3">
                    <dt className="flex items-center gap-1.5 text-xs font-semibold text-text-muted">
                      <UserCheck className="h-3.5 w-3.5" aria-hidden="true" />
                      Tên người dùng (Username)
                    </dt>
                    <dd className="font-medium text-text-primary">
                      {profileUser.username
                        ? `@${profileUser.username}`
                        : "Chưa thiết lập"}
                    </dd>
                  </div>

                  <div className="flex flex-col gap-0.5 border-t border-border pt-3">
                    <dt className="flex items-center gap-1.5 text-xs font-semibold text-text-muted">
                      <Shield className="h-3.5 w-3.5" aria-hidden="true" />
                      Vai trò hệ thống
                    </dt>
                    <dd className="mt-1 flex flex-wrap gap-1.5">
                      {profileUser.roles.map((role) => {
                        const meta = ROLE_LABELS[role] ?? {
                          label: role,
                          variant: "neutral" as const,
                        };
                        return (
                          <Badge key={role} variant={meta.variant}>
                            {meta.label}
                          </Badge>
                        );
                      })}
                    </dd>
                  </div>

                  <div className="flex flex-col gap-0.5 border-t border-border pt-3">
                    <dt className="text-xs font-semibold text-text-muted">
                      Giới thiệu
                    </dt>
                    <dd className="leading-relaxed text-text-muted">
                      {profileUser.bio || "Chưa có phần giới thiệu cá nhân."}
                    </dd>
                  </div>
                </dl>
              </div>

              <div className="space-y-4">
                <h2 className="typo-section text-text-muted">
                  Bảo mật & hoạt động
                </h2>

                <dl className="space-y-3 rounded-[var(--radius-control)] border border-border bg-surface-tint p-4 text-sm">
                  <div className="flex flex-col gap-1">
                    <dt className="flex items-center gap-1.5 text-xs font-semibold text-text-muted">
                      <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                      Trạng thái xác minh email
                    </dt>
                    <dd className="flex flex-wrap items-center gap-2">
                      <Badge
                        variant={profileUser.emailVerified ? "sage" : "butter"}
                      >
                        {profileUser.emailVerified
                          ? "Đã xác minh email"
                          : "Chưa xác minh email"}
                      </Badge>
                      {profileUser.emailVerifiedAt && (
                        <span className="text-xs text-text-muted">
                          ({formatProfileTimestamp(profileUser.emailVerifiedAt)})
                        </span>
                      )}
                    </dd>
                  </div>

                  <div className="flex flex-col gap-0.5 border-t border-border pt-3">
                    <dt className="flex items-center gap-1.5 text-xs font-semibold text-text-muted">
                      <Clock className="h-3.5 w-3.5" aria-hidden="true" />
                      Lần đăng nhập gần nhất
                    </dt>
                    <dd className="font-medium text-text-primary tabular-nums">
                      {formatProfileTimestamp(profileUser.lastLoginAt)}
                    </dd>
                  </div>

                  <div className="flex flex-col gap-0.5 border-t border-border pt-3">
                    <dt className="flex items-center gap-1.5 text-xs font-semibold text-text-muted">
                      <CalendarClock
                        className="h-3.5 w-3.5"
                        aria-hidden="true"
                      />
                      Ngày tạo tài khoản
                    </dt>
                    <dd className="font-medium text-text-primary tabular-nums">
                      {formatProfileTimestamp(profileUser.createdAt)}
                    </dd>
                  </div>

                  <div className="flex flex-col gap-0.5 border-t border-border pt-3">
                    <dt className="text-xs font-semibold text-text-muted">
                      Cập nhật gần nhất
                    </dt>
                    <dd className="font-medium text-text-primary tabular-nums">
                      {formatProfileTimestamp(profileUser.updatedAt)}
                    </dd>
                  </div>
                </dl>
              </div>
            </CardContent>

            <CardFooter className="flex flex-col gap-3 bg-surface-tint sm:flex-row sm:items-center sm:justify-between">
              <div className="space-y-0.5">
                <p className="text-sm font-semibold text-text-primary">
                  Thu hồi phiên trên mọi thiết bị
                </p>
                <p className="text-xs text-text-muted">
                  Đăng xuất ngay lập tức tất cả trình duyệt và thiết bị đang
                  lưu Refresh Token của tài khoản này.
                </p>
              </div>

              {!confirmLogoutAll ? (
                <Button
                  variant="danger"
                  size="sm"
                  className="shrink-0 whitespace-nowrap"
                  disabled={isLoggingOut || isLoggingOutAll}
                  leftIcon={<MonitorOff className="h-3.5 w-3.5" />}
                  onClick={() => setConfirmLogoutAll(true)}
                >
                  Đăng xuất tất cả thiết bị
                </Button>
              ) : (
                <div className="flex flex-wrap items-center gap-2">
                  <Button
                    variant="danger"
                    size="sm"
                    isLoading={isLoggingOutAll}
                    loadingLabel="Đang thu hồi..."
                    onClick={() => void handleLogoutAll()}
                  >
                    Xác nhận thu hồi tất cả
                  </Button>
                  <Button
                    variant="outline"
                    size="sm"
                    disabled={isLoggingOutAll}
                    onClick={() => setConfirmLogoutAll(false)}
                  >
                    Hủy
                  </Button>
                </div>
              )}
            </CardFooter>
          </Card>

          {/* Honest Scope Disclosure: Deferred Backend Endpoints */}
          <div className="grid gap-4 md:grid-cols-2">
            <Card variant="tint">
              <CardContent className="space-y-2 p-5 sm:p-6">
                <div className="flex items-center justify-between gap-2">
                  <Heading variant="h3" as="h2">
                    Chỉnh sửa hồ sơ & ảnh đại diện
                  </Heading>
                  <Badge variant="neutral" className="shrink-0">
                    Đang chờ Backend API
                  </Badge>
                </div>
                <Text variant="body-sm" muted>
                  Thông tin tài khoản hiện được hiển thị ở chế độ chỉ đọc trực
                  tiếp từ phiên xác thực hiện tại. Tính năng cập nhật họ tên,
                  tiểu sử và ảnh đại diện sẽ được mở khi Backend hoàn thiện
                  endpoint quản lý hồ sơ người dùng.
                </Text>
              </CardContent>
            </Card>

            <Card variant="tint">
              <CardContent className="space-y-3 p-5 sm:p-6">
                <div className="flex items-center justify-between gap-2">
                  <Heading variant="h3" as="h2">
                    Công thức của tôi
                  </Heading>
                  <Badge variant="butter" className="shrink-0">
                    Tính năng sắp ra mắt
                  </Badge>
                </div>
                <Text variant="body-sm" muted>
                  Không gian quản lý công thức cá nhân sẽ ra mắt ở bước tiếp
                  theo khi API danh sách công thức của tác giả được bổ sung.
                </Text>
                <div>
                  <Link
                    href="/explore"
                    className={buttonVariants({ variant: "outline", size: "sm" })}
                  >
                    <BookOpen className="h-3.5 w-3.5" aria-hidden="true" />
                    Khám phá công thức công khai
                  </Link>
                </div>
              </CardContent>
            </Card>
          </div>
        </div>
      </Container>
    </section>
  );
}
