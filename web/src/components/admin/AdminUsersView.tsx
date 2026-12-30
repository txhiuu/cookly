"use client";

import {
  ArrowRight,
  ChevronDown,
  Eye,
  Filter,
  RotateCcw,
  ShieldCheck,
  UserCog,
  Users,
} from "lucide-react";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { useAccessibleAnnouncer } from "@/components/admin/admin-recipe-ui";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import { AdminDataTable, type AdminDataTableColumn } from "@/components/admin/AdminDataTable";
import { SlideOverDrawer } from "@/components/admin/SlideOverDrawer";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { SearchInput } from "@/components/ui/search-input";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import {
  ADMIN_USER_SEARCH_MAX_LENGTH,
  DEFAULT_ADMIN_USER_PAGE_SIZE,
  DEFAULT_ADMIN_USER_SORT,
  mapAdminUserError,
  sanitizeAdminUserKeyword,
} from "@/features/admin/admin-users-api";
import {
  ADMIN_USER_ROLE_OPTIONS,
  ADMIN_USER_SORT_OPTIONS,
  ADMIN_USER_STATUS_OPTIONS,
  type AdminUserResponse,
} from "@/features/admin/types";
import {
  useAdminUserDetailQuery,
  useAdminUsersQuery,
} from "@/features/admin/use-admin-users-query";
import type { RoleName, UserStatus } from "@/features/auth/types";
import { cn } from "@/lib/cn";
import { AdminUserGovernanceControls } from "./AdminUserGovernanceControls";
import {
  AdminUserAvatar,
  AdminUserRoleBadges,
  AdminUserSelfBadge,
  AdminUserStatusBadge,
  AdminUserVerifiedBadge,
  AdminUserVersionBadge,
  formatAdminUserDateParts,
  formatAdminUserDateTime,
  formatAdminUserDisplayName,
} from "./admin-user-ui";

const SEARCH_DEBOUNCE_MS = 300;

interface QuickGovernanceDrawerState {
  targetUserId: string;
  mode: "status" | "roles";
  initialSnapshot: AdminUserResponse;
}

export function AdminUsersView() {
  const { user: currentAdmin, reportBackendForbidden } = useAdminSession();
  const { announcement, announce, hasSharedLiveRegion } =
    useAccessibleAnnouncer();

  const [searchInput, setSearchInput] = useState("");
  const [debouncedQuery, setDebouncedQuery] = useState("");
  const [roleFilter, setRoleFilter] = useState<string>("ALL");
  const [statusFilter, setStatusFilter] = useState<string>("ALL");
  const [emailVerifiedFilter, setEmailVerifiedFilter] = useState<string>("ALL");
  const [sortOption, setSortOption] = useState<string>(DEFAULT_ADMIN_USER_SORT);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_ADMIN_USER_PAGE_SIZE);
  const [mobileFiltersExpanded, setMobileFiltersExpanded] = useState(false);

  const [drawerState, setDrawerState] =
    useState<QuickGovernanceDrawerState | null>(null);
  const drawerTriggerRef = useRef<HTMLButtonElement | null>(null);

  useEffect(() => {
    const trimmed = sanitizeAdminUserKeyword(searchInput);
    const timer = setTimeout(() => {
      if (trimmed !== debouncedQuery) {
        setDebouncedQuery(trimmed);
        setPage(0);
      }
    }, SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [debouncedQuery, searchInput]);

  const emailVerifiedParam: boolean | null =
    emailVerifiedFilter === "true"
      ? true
      : emailVerifiedFilter === "false"
        ? false
        : null;

  const listQuery = useAdminUsersQuery({
    userId: currentAdmin.id,
    params: {
      q: debouncedQuery,
      role: roleFilter === "ALL" ? null : (roleFilter as RoleName),
      status: statusFilter === "ALL" ? null : (statusFilter as UserStatus),
      emailVerified: emailVerifiedParam,
      page,
      size: pageSize,
      sort: sortOption,
    },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const drawerDetailQuery = useAdminUserDetailQuery({
    userId: currentAdmin.id,
    targetUserId: drawerState?.targetUserId ?? null,
    enabled: Boolean(drawerState?.targetUserId),
    onForbidden: reportBackendForbidden,
  });

  const hasActiveFilters = Boolean(
    debouncedQuery ||
      roleFilter !== "ALL" ||
      statusFilter !== "ALL" ||
      emailVerifiedFilter !== "ALL" ||
      sortOption !== DEFAULT_ADMIN_USER_SORT,
  );

  function handleResetFilters() {
    setSearchInput("");
    setDebouncedQuery("");
    setRoleFilter("ALL");
    setStatusFilter("ALL");
    setEmailVerifiedFilter("ALL");
    setSortOption(DEFAULT_ADMIN_USER_SORT);
    setPage(0);
    announce("Đã đặt lại toàn bộ bộ lọc người dùng.");
  }

  function openQuickGovernanceDrawer(
    target: AdminUserResponse,
    mode: "status" | "roles",
    triggerEl: HTMLButtonElement | null,
  ) {
    drawerTriggerRef.current = triggerEl;
    setDrawerState({
      targetUserId: target.id,
      mode,
      initialSnapshot: target,
    });
  }

  const rows = listQuery.data?.items ?? [];
  const meta = listQuery.data?.meta ?? null;
  const listMappedError = listQuery.isError
    ? mapAdminUserError(listQuery.error)
    : null;

  function renderRowActions(row: AdminUserResponse, cardLayout: boolean) {
    const displayName = formatAdminUserDisplayName(row);
    return (
      <div
        className={cn(
          "flex flex-wrap items-center gap-1.5",
          cardLayout ? "justify-start pt-1" : "justify-end",
        )}
      >
        <Link
          href={`/admin/users/${row.id}`}
          aria-label={`Xem chi tiết ${displayName}`}
          className={buttonVariants({
            variant: "outline",
            size: "sm",
            className: "min-h-11 whitespace-nowrap",
          })}
        >
          <Eye className="h-3.5 w-3.5" aria-hidden="true" />
          <span>Chi tiết</span>
        </Link>

        <Button
          type="button"
          variant="outline"
          size="sm"
          className="min-h-11 whitespace-nowrap"
          aria-label={`Quản lý vai trò ${displayName}`}
          leftIcon={<ShieldCheck className="h-3.5 w-3.5" />}
          onClick={(e) =>
            openQuickGovernanceDrawer(row, "roles", e.currentTarget)
          }
        >
          Vai trò
        </Button>

        <Button
          type="button"
          variant="outline"
          size="sm"
          className="min-h-11 whitespace-nowrap"
          aria-label={`Đổi trạng thái ${displayName}`}
          leftIcon={<UserCog className="h-3.5 w-3.5" />}
          onClick={(e) =>
            openQuickGovernanceDrawer(row, "status", e.currentTarget)
          }
        >
          Trạng thái
        </Button>
      </div>
    );
  }

  const columns: AdminDataTableColumn<AdminUserResponse>[] = [
    {
      key: "user",
      header: "Người dùng",
      headerClassName: "w-[23%]",
      renderCell: (row) => {
        const displayName = formatAdminUserDisplayName(row);
        const isSelf = row.id === currentAdmin.id;
        return (
          <div className="flex min-w-0 items-center gap-3">
            <AdminUserAvatar user={row} size="sm" />
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-1.5">
                <Link
                  href={`/admin/users/${row.id}`}
                  className="truncate font-semibold text-text-primary hover:text-sage-ink hover:underline focus-visible:outline-2 focus-visible:outline-terracotta"
                >
                  {displayName}
                </Link>
                {isSelf && <AdminUserSelfBadge />}
              </div>
              <p className="truncate font-mono text-xs text-text-muted">
                {row.username ? `@${row.username}` : "Chưa đặt username"}
              </p>
            </div>
          </div>
        );
      },
    },
    {
      key: "email",
      header: "Email & Xác minh",
      headerClassName: "w-[22%]",
      renderCell: (row) => (
        <div className="min-w-0 space-y-1">
          <p className="truncate text-sm font-medium text-text-primary">
            {row.email}
          </p>
          <AdminUserVerifiedBadge verified={row.emailVerified} />
        </div>
      ),
    },
    {
      key: "roles",
      header: "Vai trò",
      headerClassName: "w-[11%]",
      renderCell: (row) => <AdminUserRoleBadges roles={row.roles} />,
    },
    {
      key: "status",
      header: "Trạng thái & Version",
      headerClassName: "w-[14%]",
      renderCell: (row) => (
        <div className="flex flex-col items-start gap-1">
          <AdminUserStatusBadge status={row.status} />
          <span className="font-mono text-[11px] font-medium text-text-muted tabular-nums">
            v{row.adminVersion}
          </span>
        </div>
      ),
    },
    {
      key: "lastLoginAt",
      header: "Đăng nhập cuối",
      headerClassName: "w-[11%]",
      renderCell: (row) => {
        const parts = formatAdminUserDateParts(row.lastLoginAt);
        return (
          <div className="text-xs tabular-nums">
            <p className="font-medium text-text-primary">{parts.date}</p>
            {parts.time && <p className="text-text-muted">{parts.time}</p>}
          </div>
        );
      },
    },
    {
      key: "actions",
      header: "Thao tác",
      align: "right",
      headerClassName: "w-[19%]",
      renderCell: (row) => renderRowActions(row, false),
    },
  ];

  const activeDrawerUser: AdminUserResponse | null =
    drawerState &&
    drawerDetailQuery.data &&
    drawerDetailQuery.data.id === drawerState.targetUserId
      ? drawerDetailQuery.data
      : null;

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

      {/* Header */}
      <div className="flex flex-col gap-3 md:flex-row md:items-end md:justify-between">
        <div>
          <p className="typo-section text-sage-ink">
            Tài khoản • GET /api/v1/admin/users
          </p>
          <Heading variant="h1" as="h1" className="mt-1">
            Quản lý người dùng
          </Heading>
          <Text variant="body-sm" className="mt-1 max-w-2xl text-text-muted">
            Tra cứu tài khoản, phân quyền RBAC và cập nhật trạng thái hoạt động
            với kiểm soát đồng thời <code>adminVersion</code>. Không hỗ trợ xóa
            tài khoản.
          </Text>
        </div>
      </div>

      {/* Filters Card */}
      <Card variant="elevated">
        <CardContent className="p-4 sm:p-5">
          <form
            role="search"
            aria-label="Tìm kiếm và lọc người dùng"
            onSubmit={(e) => e.preventDefault()}
            className="space-y-3"
          >
            <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
              <div className="min-w-0 flex-1">
                <label htmlFor="admin-users-search" className="sr-only">
                  Tìm kiếm người dùng theo tên, username hoặc email
                </label>
                <SearchInput
                  id="admin-users-search"
                  value={searchInput}
                  maxLength={ADMIN_USER_SEARCH_MAX_LENGTH}
                  placeholder="Tìm theo tên hiển thị, username hoặc email..."
                  clearLabel="Xóa từ khóa tìm kiếm người dùng"
                  onClear={() => {
                    setSearchInput("");
                    setDebouncedQuery("");
                    setPage(0);
                  }}
                  onChange={(e) => setSearchInput(e.target.value)}
                />
              </div>

              <Button
                type="button"
                variant="outline"
                size="md"
                className="min-h-11 sm:hidden"
                aria-expanded={mobileFiltersExpanded}
                leftIcon={<Filter className="h-4 w-4" />}
                rightIcon={
                  <ChevronDown
                    className={cn(
                      "h-4 w-4 transition-transform",
                      mobileFiltersExpanded && "rotate-180",
                    )}
                  />
                }
                onClick={() => setMobileFiltersExpanded((prev) => !prev)}
              >
                {mobileFiltersExpanded ? "Ẩn bộ lọc" : "Hiện bộ lọc"}
              </Button>
            </div>

            <div
              className={cn(
                "grid gap-3 pt-1 sm:grid-cols-2 lg:grid-cols-4",
                !mobileFiltersExpanded && "hidden sm:grid",
              )}
            >
              <div>
                <label
                  htmlFor="admin-users-role-filter"
                  className="mb-1 block text-xs font-semibold text-text-secondary"
                >
                  Vai trò
                </label>
                <Select
                  id="admin-users-role-filter"
                  value={roleFilter}
                  onChange={(e) => {
                    setRoleFilter(e.target.value);
                    setPage(0);
                  }}
                  options={[
                    { value: "ALL", label: "Tất cả vai trò" },
                    ...ADMIN_USER_ROLE_OPTIONS.map((role) => ({
                      value: role,
                      label: role,
                    })),
                  ]}
                />
              </div>

              <div>
                <label
                  htmlFor="admin-users-status-filter"
                  className="mb-1 block text-xs font-semibold text-text-secondary"
                >
                  Trạng thái
                </label>
                <Select
                  id="admin-users-status-filter"
                  value={statusFilter}
                  onChange={(e) => {
                    setStatusFilter(e.target.value);
                    setPage(0);
                  }}
                  options={[
                    { value: "ALL", label: "Tất cả trạng thái" },
                    ...ADMIN_USER_STATUS_OPTIONS.map((status) => ({
                      value: status,
                      label:
                        status === "ACTIVE"
                          ? "Hoạt động (ACTIVE)"
                          : status === "LOCKED"
                            ? "Đã khóa (LOCKED)"
                            : "Vô hiệu hóa (DISABLED)",
                    })),
                  ]}
                />
              </div>

              <div>
                <label
                  htmlFor="admin-users-verified-filter"
                  className="mb-1 block text-xs font-semibold text-text-secondary"
                >
                  Xác minh email
                </label>
                <Select
                  id="admin-users-verified-filter"
                  value={emailVerifiedFilter}
                  onChange={(e) => {
                    setEmailVerifiedFilter(e.target.value);
                    setPage(0);
                  }}
                  options={[
                    { value: "ALL", label: "Tất cả" },
                    { value: "true", label: "Đã xác minh" },
                    { value: "false", label: "Chưa xác minh" },
                  ]}
                />
              </div>

              <div>
                <label
                  htmlFor="admin-users-sort"
                  className="mb-1 block text-xs font-semibold text-text-secondary"
                >
                  Sắp xếp
                </label>
                <Select
                  id="admin-users-sort"
                  value={sortOption}
                  onChange={(e) => {
                    setSortOption(e.target.value);
                    setPage(0);
                  }}
                  options={ADMIN_USER_SORT_OPTIONS.map((opt) => ({
                    value: opt.value,
                    label: opt.label,
                  }))}
                />
              </div>
            </div>

            {hasActiveFilters && (
              <div className="flex flex-wrap items-center justify-end gap-2 pt-1">
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  className="min-h-11"
                  leftIcon={<RotateCcw className="h-3.5 w-3.5" />}
                  onClick={handleResetFilters}
                >
                  Đặt lại bộ lọc
                </Button>
              </div>
            )}
          </form>
        </CardContent>
      </Card>

      {/* Users Table / Card List */}
      <AdminDataTable<AdminUserResponse>
        ariaLabel="Danh sách người dùng"
        rows={rows}
        getRowKey={(row) => row.id}
        columns={columns}
        isLoading={listQuery.isLoading}
        loadingLabel="Đang tải danh sách người dùng..."
        errorTitle={listMappedError?.title}
        errorMessage={listMappedError?.message ?? null}
        onRetry={() => void listQuery.refetch()}
        isFetching={listQuery.isFetching}
        meta={meta}
        itemUnitLabel="người dùng"
        onPageChange={(nextPage) => setPage(nextPage)}
        onPageSizeChange={(nextSize) => {
          setPageSize(nextSize);
          setPage(0);
        }}
        emptyState={
          <EmptyState
            icon={<Users className="h-6 w-6" />}
            title={
              hasActiveFilters
                ? "Không có người dùng khớp bộ lọc"
                : "Chưa có tài khoản người dùng"
            }
            description={
              hasActiveFilters
                ? "Thử thay đổi từ khóa tìm kiếm, vai trò, trạng thái hoặc xác minh email."
                : "Hệ thống chưa ghi nhận tài khoản người dùng nào."
            }
            action={
              hasActiveFilters ? (
                <Button
                  type="button"
                  variant="outline"
                  size="md"
                  className="min-h-11"
                  leftIcon={<RotateCcw className="h-4 w-4" />}
                  onClick={handleResetFilters}
                >
                  Xóa bộ lọc
                </Button>
              ) : undefined
            }
          />
        }
        renderCard={(row) => {
          const displayName = formatAdminUserDisplayName(row);
          const isSelf = row.id === currentAdmin.id;
          return (
            <article className="flex flex-col justify-between gap-3 rounded-[var(--radius-card)] border border-border bg-surface p-4 shadow-soft">
              <div className="space-y-2.5">
                <div className="flex items-start gap-3">
                  <AdminUserAvatar user={row} size="md" />
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Link
                        href={`/admin/users/${row.id}`}
                        className="truncate font-semibold text-text-primary hover:text-sage-ink hover:underline focus-visible:outline-2 focus-visible:outline-terracotta"
                      >
                        {displayName}
                      </Link>
                      {isSelf && <AdminUserSelfBadge />}
                    </div>
                    <p className="truncate font-mono text-xs text-text-muted">
                      {row.username ? `@${row.username}` : "Chưa đặt username"}
                    </p>
                    <p className="mt-0.5 truncate text-xs text-text-secondary">
                      {row.email}
                    </p>
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-1.5">
                  <AdminUserRoleBadges roles={row.roles} />
                  <AdminUserStatusBadge status={row.status} />
                  <AdminUserVerifiedBadge verified={row.emailVerified} />
                  <AdminUserVersionBadge adminVersion={row.adminVersion} />
                </div>

                <div className="grid grid-cols-2 gap-2 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2 text-xs tabular-nums">
                  <div>
                    <span className="text-text-muted">Ngày tạo</span>
                    <p className="font-medium text-text-primary">
                      {formatAdminUserDateTime(row.createdAt)}
                    </p>
                  </div>
                  <div>
                    <span className="text-text-muted">Đăng nhập cuối</span>
                    <p className="font-medium text-text-primary">
                      {formatAdminUserDateTime(row.lastLoginAt)}
                    </p>
                  </div>
                </div>
              </div>

              {renderRowActions(row, true)}
            </article>
          );
        }}
      />

      {/* Quick Role / Status Drawer sharing the exact same concurrency & self-protection engine */}
      <SlideOverDrawer
        isOpen={drawerState !== null}
        eyebrow={
          drawerState?.mode === "roles"
            ? "Phân quyền RBAC • PUT /roles"
            : "Trạng thái tài khoản • PATCH /status"
        }
        title={
          drawerState
            ? drawerState.mode === "roles"
              ? `Quản lý vai trò: ${formatAdminUserDisplayName(drawerState.initialSnapshot)}`
              : `Đổi trạng thái: ${formatAdminUserDisplayName(drawerState.initialSnapshot)}`
            : "Quản trị người dùng"
        }
        description={
          drawerState?.initialSnapshot.email
        }
        returnFocusRef={drawerTriggerRef}
        onClose={() => setDrawerState(null)}
        footer={({ requestClose }) => (
          <>
            {drawerState && (
              <Link
                href={`/admin/users/${drawerState.targetUserId}`}
                onClick={requestClose}
                className={buttonVariants({
                  variant: "outline",
                  size: "md",
                  className: "min-h-11",
                })}
              >
                <span>Mở trang chi tiết đầy đủ</span>
                <ArrowRight className="h-4 w-4" aria-hidden="true" />
              </Link>
            )}
            <Button
              type="button"
              variant="ghost"
              size="md"
              className="min-h-11"
              onClick={requestClose}
            >
              Đóng
            </Button>
          </>
        )}
      >
        {drawerState && (
          <div className="space-y-4">
            {drawerDetailQuery.isPending && !drawerDetailQuery.data && (
              <div
                aria-busy="true"
                aria-label="Đang tải dữ liệu mới nhất từ máy chủ"
                className="space-y-3"
              >
                <Skeleton className="h-12 w-full" />
                <Skeleton className="h-44 w-full" />
              </div>
            )}

            {drawerDetailQuery.isError && (
              <ErrorState
                title={mapAdminUserError(drawerDetailQuery.error).title}
                message={mapAdminUserError(drawerDetailQuery.error).message}
                retryLabel="Thử tải lại"
                onRetry={() => void drawerDetailQuery.refetch()}
              />
            )}

            {activeDrawerUser && (
              <AdminUserGovernanceControls
                key={`${activeDrawerUser.id}-${drawerState.mode}`}
                user={activeDrawerUser}
                currentAdminId={currentAdmin.id}
                onForbidden={reportBackendForbidden}
                onRefetchLatest={async () => {
                  const res = await drawerDetailQuery.refetch();
                  if (res.error) {
                    throw res.error;
                  }
                  return res.data;
                }}
                onAnnounce={announce}
                mode={drawerState.mode}
              />
            )}
          </div>
        )}
      </SlideOverDrawer>
    </div>
  );
}
