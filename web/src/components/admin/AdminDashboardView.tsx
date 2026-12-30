"use client";

import {
  ArrowRight,
  BookOpen,
  Image as ImageIcon,
  ListTree,
  RefreshCw,
  Sprout,
  Users,
} from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { Badge, StatusBadge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { Heading, Text } from "@/components/ui/typography";
import { mapAdminDashboardError, sanitizeAdminQueueLimit } from "@/features/admin/admin-dashboard-api";
import {
  ADMIN_QUEUE_LIMIT_OPTIONS,
  DEFAULT_ADMIN_QUEUE_LIMIT,
  type AdminPendingRecipeSummary,
  type AdminQueueLimit,
} from "@/features/admin/types";
import { useAdminDashboardSummary } from "@/features/admin/use-admin-dashboard-query";
import { ApiError } from "@/lib/errors";
import { useAdminSession } from "./AdminAccessGate";
import { AdminDashboardSkeleton } from "./AdminDashboardSkeleton";

const INTEGER_FORMATTER = new Intl.NumberFormat("vi-VN");
const DATETIME_FORMATTER = new Intl.DateTimeFormat("vi-VN", {
  day: "2-digit",
  month: "2-digit",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
});

function formatMetricCount(value: number | null | undefined): string {
  if (typeof value === "number" && Number.isFinite(value)) {
    return INTEGER_FORMATTER.format(value);
  }
  return "Không khả dụng";
}

function formatQueueTimestamp(iso: string | null | undefined): string {
  if (!iso) {
    return "Không rõ thời gian";
  }
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return "Không rõ thời gian";
  }
  return DATETIME_FORMATTER.format(date);
}

function formatAuthorLabel(item: AdminPendingRecipeSummary): string {
  const fullName = item.author?.fullName?.trim();
  if (fullName) {
    return fullName;
  }
  const username = item.author?.username?.trim();
  if (username) {
    return username;
  }
  return "Không rõ tác giả";
}

function computeSumIfAvailable(
  a: number | null | undefined,
  b: number | null | undefined,
): number | null {
  if (typeof a === "number" && Number.isFinite(a) && typeof b === "number" && Number.isFinite(b)) {
    return a + b;
  }
  return null;
}

export function AdminDashboardView() {
  const { user, reportBackendForbidden } = useAdminSession();
  const [queueLimit, setQueueLimit] = useState<AdminQueueLimit>(
    DEFAULT_ADMIN_QUEUE_LIMIT,
  );

  const dashboardQuery = useAdminDashboardSummary({
    userId: user.id,
    queueLimit,
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const handleQueueLimitChange = (rawValue: string) => {
    const parsed = Number.parseInt(rawValue, 10);
    setQueueLimit(sanitizeAdminQueueLimit(parsed));
  };

  const handleRefresh = () => {
    void dashboardQuery.refetch();
  };

  const isForbiddenError =
    dashboardQuery.isError &&
    dashboardQuery.error instanceof ApiError &&
    dashboardQuery.error.status === 403;

  const summary = !isForbiddenError ? dashboardQuery.data : undefined;
  const recipes = summary?.recipes ?? null;
  const users = summary?.users ?? null;
  const catalog = summary?.catalog ?? null;
  const media = summary?.media ?? null;
  const pendingQueue = summary?.pendingReviewQueue ?? null;

  const deleteFailedCount = media?.deleteFailed ?? null;
  const deletePendingCount = media?.deletePending ?? null;
  const showMediaWarning =
    (typeof deleteFailedCount === "number" && deleteFailedCount > 0) ||
    (typeof deletePendingCount === "number" && deletePendingCount > 0);

  const sourceStats = recipes?.bySource ?? null;
  const sourceTotal =
    sourceStats &&
    typeof sourceStats.manual === "number" &&
    typeof sourceStats.imported === "number" &&
    typeof sourceStats.userSubmission === "number"
      ? sourceStats.manual + sourceStats.imported + sourceStats.userSubmission
      : null;

  const pctManual =
    sourceTotal && sourceTotal > 0 && typeof sourceStats?.manual === "number"
      ? Math.round((sourceStats.manual / sourceTotal) * 100)
      : 0;
  const pctImport =
    sourceTotal && sourceTotal > 0 && typeof sourceStats?.imported === "number"
      ? Math.round((sourceStats.imported / sourceTotal) * 100)
      : 0;
  const pctUser =
    sourceTotal && sourceTotal > 0 ? Math.max(0, 100 - pctManual - pctImport) : 0;

  const catalogCombinedTotal = computeSumIfAvailable(
    catalog?.totalCategories,
    catalog?.totalIngredients,
  );

  const mappedError =
    dashboardQuery.isError && !isForbiddenError
      ? mapAdminDashboardError(dashboardQuery.error)
      : null;

  return (
    <div className="space-y-6">
      {/* Section A — Header */}
      <div className="flex flex-col gap-4 md:flex-row md:items-end md:justify-between">
        <div>
          <p className="typo-section text-sage-ink">
            Admin Overview • GET /api/v1/admin/dashboard/summary
          </p>
          <Heading variant="h1" as="h1" className="mt-1">
            Tổng quan
          </Heading>
          <Text variant="body-sm" className="mt-1 max-w-2xl text-text-muted">
            Theo dõi số liệu tổng hợp công thức, người dùng, danh mục chuẩn, tài
            nguyên Cloudinary và hàng đợi chờ kiểm duyệt.
          </Text>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <div className="w-48">
            <label htmlFor="dashboard-queue-limit" className="sr-only">
              Giới hạn hàng đợi kiểm duyệt
            </label>
            <Select
              id="dashboard-queue-limit"
              value={String(queueLimit)}
              onChange={(e) => handleQueueLimitChange(e.target.value)}
              options={ADMIN_QUEUE_LIMIT_OPTIONS.map((limit) => ({
                value: String(limit),
                label: `Hàng đợi: ${limit} món`,
              }))}
            />
          </div>

          <Button
            type="button"
            variant="outline"
            size="md"
            isLoading={dashboardQuery.isFetching && !dashboardQuery.isLoading}
            loadingLabel="Đang làm mới..."
            leftIcon={<RefreshCw className="h-4 w-4" />}
            onClick={handleRefresh}
          >
            Làm mới số liệu
          </Button>
        </div>
      </div>

      {/* States: Loading / Error / Ready */}
      {dashboardQuery.isLoading || isForbiddenError ? (
        <AdminDashboardSkeleton />
      ) : mappedError ? (
        <ErrorState
          title={mappedError.title}
          message={mappedError.message}
          retryLabel="Thử lại"
          onRetry={handleRefresh}
        />
      ) : (
        <>
          {/* Section B — Media Warning Banner */}
          {showMediaWarning && media && (
            <FeedbackBanner
              tone="warning"
              title="Cảnh báo vòng đời tài nguyên Cloudinary"
              message={`Delete Failed: ${formatMetricCount(media.deleteFailed)} asset lỗi cần kiểm tra xử lý • Delete Pending: ${formatMetricCount(media.deletePending)} asset đang chờ cleanup worker.`}
              action={
                <Badge variant="butter" tabularNums>
                  Tổng Media: {formatMetricCount(media.totalAssets)}
                </Badge>
              }
            />
          )}

          {/* Section C — Four KPI Cards */}
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
            {/* KPI 1: Recipes + Source Breakdown */}
            <Card variant="elevated">
              <CardContent className="flex h-full flex-col justify-between gap-3.5 p-5">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="text-xs font-bold tracking-wider uppercase text-text-muted">
                      Công thức (chưa xóa)
                    </p>
                    <p className="mt-1.5 font-serif text-3xl font-semibold text-text-primary tabular-nums">
                      {formatMetricCount(recipes?.totalNonDeleted)}
                    </p>
                  </div>
                  <div
                    aria-hidden="true"
                    className="flex h-9.5 w-9.5 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-text-primary"
                  >
                    <BookOpen className="h-4.5 w-4.5" />
                  </div>
                </div>

                <div className="flex flex-wrap gap-1.5">
                  <Badge variant="sage" tabularNums>
                    Xuất bản: {formatMetricCount(recipes?.published)}
                  </Badge>
                  <Badge variant="butter" tabularNums>
                    Chờ duyệt: {formatMetricCount(recipes?.pendingReview)}
                  </Badge>
                  <Badge variant="neutral" tabularNums>
                    Nháp: {formatMetricCount(recipes?.draft)}
                  </Badge>
                  <Badge variant="danger" tabularNums>
                    Từ chối: {formatMetricCount(recipes?.rejected)}
                  </Badge>
                  <Badge variant="outline" tabularNums>
                    Lưu trữ: {formatMetricCount(recipes?.archived)}
                  </Badge>
                </div>

                <div className="space-y-2 border-t border-border pt-2.5 text-xs text-text-muted">
                  <div className="flex items-center justify-between tabular-nums">
                    <span>Nguồn tạo</span>
                    <span>
                      Đã xóa mềm: {formatMetricCount(recipes?.softDeleted)}
                    </span>
                  </div>

                  <div
                    aria-label="Tỷ lệ nguồn tạo công thức"
                    className="flex h-2 w-full overflow-hidden rounded-full border border-border bg-surface-tint"
                  >
                    {sourceTotal !== null && sourceTotal > 0 && (
                      <>
                        <div
                          style={{ width: `${pctManual}%` }}
                          className="bg-sage"
                          title={`MANUAL: ${sourceStats?.manual}`}
                        />
                        <div
                          style={{ width: `${pctImport}%` }}
                          className="bg-butter"
                          title={`IMPORT: ${sourceStats?.imported}`}
                        />
                        <div
                          style={{ width: `${pctUser}%` }}
                          className="bg-terracotta"
                          title={`USER_SUBMISSION: ${sourceStats?.userSubmission}`}
                        />
                      </>
                    )}
                  </div>

                  <div className="flex flex-wrap gap-x-3 gap-y-1 tabular-nums">
                    <span className="whitespace-nowrap">
                      Thủ công: <strong>{formatMetricCount(sourceStats?.manual)}</strong>
                    </span>
                    <span className="whitespace-nowrap">
                      Import: <strong>{formatMetricCount(sourceStats?.imported)}</strong>
                    </span>
                    <span className="whitespace-nowrap">
                      Cộng đồng:{" "}
                      <strong>{formatMetricCount(sourceStats?.userSubmission)}</strong>
                    </span>
                  </div>
                </div>
              </CardContent>
            </Card>

            {/* KPI 2: Users */}
            <Card variant="elevated">
              <CardContent className="flex h-full flex-col justify-between gap-3.5 p-5">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="text-xs font-bold tracking-wider uppercase text-text-muted">
                      Người dùng
                    </p>
                    <p className="mt-1.5 font-serif text-3xl font-semibold text-text-primary tabular-nums">
                      {formatMetricCount(users?.total)}
                    </p>
                  </div>
                  <div
                    aria-hidden="true"
                    className="flex h-9.5 w-9.5 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-text-primary"
                  >
                    <Users className="h-4.5 w-4.5" />
                  </div>
                </div>

                <div className="flex flex-wrap gap-1.5">
                  <Badge variant="sage" tabularNums>
                    Hoạt động: {formatMetricCount(users?.active)}
                  </Badge>
                  <Badge variant="terracotta" tabularNums>
                    Admin: {formatMetricCount(users?.activeAdmins)}
                  </Badge>
                  <Badge variant="butter" tabularNums>
                    Tạm khóa: {formatMetricCount(users?.locked)}
                  </Badge>
                  <Badge variant="danger" tabularNums>
                    Vô hiệu: {formatMetricCount(users?.disabled)}
                  </Badge>
                </div>

                <p className="border-t border-border pt-2.5 text-xs text-text-muted tabular-nums">
                  Đã xác minh email:{" "}
                  <strong className="text-text-primary">
                    {formatMetricCount(users?.emailVerified)}
                  </strong>{" "}
                  / {formatMetricCount(users?.total)} tài khoản
                </p>
              </CardContent>
            </Card>

            {/* KPI 3: Categories & Ingredients */}
            <Card variant="elevated">
              <CardContent className="flex h-full flex-col justify-between gap-3.5 p-5">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="text-xs font-bold tracking-wider uppercase text-text-muted">
                      Danh mục &amp; Nguyên liệu
                    </p>
                    <p className="mt-1.5 font-serif text-3xl font-semibold text-text-primary tabular-nums">
                      {formatMetricCount(catalogCombinedTotal)}
                    </p>
                  </div>
                  <div
                    aria-hidden="true"
                    className="flex h-9.5 w-9.5 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-text-primary"
                  >
                    <Sprout className="h-4.5 w-4.5" />
                  </div>
                </div>

                <div className="space-y-2 text-xs">
                  <div className="flex items-center justify-between gap-2 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2">
                    <span className="font-medium text-text-primary">
                      Danh mục món ăn
                    </span>
                    <span className="text-text-muted tabular-nums">
                      <strong className="text-text-primary">
                        {formatMetricCount(catalog?.activeCategories)}
                      </strong>{" "}
                      bật / {formatMetricCount(catalog?.inactiveCategories)} ẩn
                    </span>
                  </div>
                  <div className="flex items-center justify-between gap-2 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2">
                    <span className="font-medium text-text-primary">
                      Nguyên liệu chuẩn
                    </span>
                    <span className="text-text-muted tabular-nums">
                      <strong className="text-text-primary">
                        {formatMetricCount(catalog?.activeIngredients)}
                      </strong>{" "}
                      bật / {formatMetricCount(catalog?.inactiveIngredients)} ẩn
                    </span>
                  </div>
                </div>

                <p className="border-t border-border pt-2.5 text-xs text-text-muted tabular-nums">
                  Tổng số: {formatMetricCount(catalog?.totalCategories)} danh mục •{" "}
                  {formatMetricCount(catalog?.totalIngredients)} nguyên liệu
                </p>
              </CardContent>
            </Card>

            {/* KPI 4: Cloudinary Resources */}
            <Card variant="elevated">
              <CardContent className="flex h-full flex-col justify-between gap-3.5 p-5">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="text-xs font-bold tracking-wider uppercase text-text-muted">
                      Cloudinary Resources
                    </p>
                    <p className="mt-1.5 font-serif text-3xl font-semibold text-text-primary tabular-nums">
                      {formatMetricCount(media?.totalAssets)}
                    </p>
                  </div>
                  <div
                    aria-hidden="true"
                    className="flex h-9.5 w-9.5 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-text-primary"
                  >
                    <ImageIcon className="h-4.5 w-4.5" />
                  </div>
                </div>

                <div className="flex flex-wrap gap-1.5">
                  <Badge variant="sage" tabularNums>
                    Attached: {formatMetricCount(media?.attached)}
                  </Badge>
                  <Badge variant="butter" tabularNums>
                    Staged: {formatMetricCount(media?.staged)}
                  </Badge>
                  <Badge variant="neutral" tabularNums>
                    Upload Pending: {formatMetricCount(media?.uploadPending)}
                  </Badge>
                  <Badge variant="outline" tabularNums>
                    Deleted: {formatMetricCount(media?.deleted)}
                  </Badge>
                  {typeof media?.deletePending === "number" &&
                    media.deletePending > 0 && (
                      <Badge variant="butter" tabularNums>
                        Delete Pending: {formatMetricCount(media.deletePending)}
                      </Badge>
                    )}
                  {typeof media?.deleteFailed === "number" &&
                    media.deleteFailed > 0 && (
                      <Badge variant="danger" tabularNums>
                        Delete Failed: {formatMetricCount(media.deleteFailed)}
                      </Badge>
                    )}
                </div>

                <p className="border-t border-border pt-2.5 text-xs text-text-muted">
                  Theo dõi vòng đời STAGED → ATTACHED &amp; Cleanup Worker.
                </p>
              </CardContent>
            </Card>
          </div>

          {/* Section D & E — Two-Column Split (Pending Review Queue + Quick Actions) */}
          <div className="grid grid-cols-1 gap-5 xl:grid-cols-[minmax(0,1.9fr)_minmax(290px,0.85fr)] xl:items-start">
            {/* Pending Review Queue (Read-only) */}
            <Card variant="elevated" className="overflow-hidden">
              <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border px-5 py-4">
                <div>
                  <Heading variant="h2" as="h2" className="text-xl">
                    Hàng đợi chờ duyệt
                  </Heading>
                  <Text variant="body-sm" className="mt-0.5 text-text-muted">
                    Hiển thị tối đa {queueLimit} công thức{" "}
                    <code className="rounded bg-surface-tint px-1.5 py-0.5 font-mono text-xs font-semibold text-text-primary">
                      PENDING_REVIEW
                    </code>{" "}
                    được gửi sớm nhất.
                  </Text>
                </div>
                <Badge variant="butter" tabularNums>
                  {pendingQueue !== null
                    ? `${INTEGER_FORMATTER.format(pendingQueue.length)} mục`
                    : "Không khả dụng"}
                </Badge>
              </div>

              {pendingQueue === null ? (
                <div className="p-6">
                  <FeedbackBanner
                    tone="info"
                    title="Dữ liệu hàng đợi chưa khả dụng"
                    message="Phản hồi từ máy chủ không bao gồm danh sách pendingReviewQueue."
                  />
                </div>
              ) : pendingQueue.length === 0 ? (
                <div className="p-5">
                  <EmptyState
                    title="Chưa có công thức nào chờ duyệt"
                    description="Hàng đợi PENDING_REVIEW hiện đang trống."
                    className="border-none bg-transparent py-8"
                  />
                </div>
              ) : (
                <>
                  {/* Desktop Table */}
                  <div className="hidden overflow-x-auto lg:block">
                    <table className="w-full border-collapse text-left text-sm">
                      <thead>
                        <tr className="border-b border-border bg-surface-tint text-xs font-bold tracking-wider uppercase text-text-muted">
                          <th className="px-4 py-3 whitespace-nowrap">Công thức</th>
                          <th className="px-4 py-3 whitespace-nowrap">
                            Danh mục &amp; Tác giả
                          </th>
                          <th className="px-4 py-3 whitespace-nowrap">
                            Nguồn &amp; Thời gian
                          </th>
                          <th className="px-4 py-3 text-right whitespace-nowrap">
                            Trạng thái
                          </th>
                        </tr>
                      </thead>
                      <tbody>
                        {pendingQueue.map((item) => (
                          <tr
                            key={item.id}
                            className="border-b border-border transition-colors last:border-b-0 hover:bg-surface-tint"
                          >
                            <td className="px-4 py-3.5 align-middle">
                              <p className="font-semibold text-text-primary">
                                {item.title}
                              </p>
                              <code className="mt-1 inline-block rounded border border-border bg-surface-tint px-1.5 py-0.5 font-mono text-xs font-semibold text-text-primary">
                                {item.recipeCode}
                              </code>
                            </td>
                            <td className="px-4 py-3.5 align-middle">
                              <p className="text-text-primary">
                                {item.category?.name ?? "Chưa phân loại"}
                              </p>
                              <p className="text-xs text-text-muted">
                                {formatAuthorLabel(item)}
                              </p>
                            </td>
                            <td className="px-4 py-3.5 align-middle">
                              <Badge variant="neutral">{item.sourceType}</Badge>
                              <p className="mt-1 text-xs text-text-muted tabular-nums whitespace-nowrap">
                                {formatMetricCount(item.totalTimeMinutes)} phút •{" "}
                                {formatQueueTimestamp(item.createdAt)}
                              </p>
                            </td>
                            <td className="px-4 py-3.5 text-right align-middle whitespace-nowrap">
                              <StatusBadge status="PENDING_REVIEW" />
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>

                  {/* Mobile / Tablet Stacked Cards */}
                  <div className="grid grid-cols-1 gap-3 p-4 sm:grid-cols-2 lg:hidden">
                    {pendingQueue.map((item) => (
                      <article
                        key={item.id}
                        className="flex flex-col gap-2 rounded-[var(--radius-card)] border border-border bg-surface-tint p-3.5"
                      >
                        <div className="flex items-start justify-between gap-2">
                          <h3 className="text-sm font-semibold text-text-primary">
                            {item.title}
                          </h3>
                          <StatusBadge
                            status="PENDING_REVIEW"
                            className="shrink-0"
                          />
                        </div>
                        <div className="flex flex-wrap items-center gap-1.5">
                          <code className="rounded border border-border bg-surface px-1.5 py-0.5 font-mono text-xs font-semibold text-text-primary">
                            {item.recipeCode}
                          </code>
                          <Badge variant="outline">{item.sourceType}</Badge>
                        </div>
                        <p className="text-xs text-text-muted tabular-nums">
                          {item.category?.name ?? "Chưa phân loại"} •{" "}
                          {formatAuthorLabel(item)} •{" "}
                          {formatMetricCount(item.totalTimeMinutes)} phút
                        </p>
                        <p className="text-xs text-text-muted tabular-nums">
                          Gửi lúc: {formatQueueTimestamp(item.createdAt)}
                        </p>
                      </article>
                    ))}
                  </div>
                </>
              )}

              <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border bg-surface-tint px-5 py-3 text-xs text-text-muted">
                <span>
                  Read-only preview — thao tác kiểm duyệt thuộc WP04-E.
                </span>
                <Badge variant="outline">Chỉ xem</Badge>
              </div>
            </Card>

            {/* Quick Actions (Disabled safely for WP04-D2) + Roadmap */}
            <aside aria-label="Điều hướng nhanh và lộ trình" className="space-y-4">
              <Card variant="elevated">
                <CardContent className="space-y-3 p-5">
                  <div>
                    <Heading variant="h2" as="h2" className="text-lg">
                      Quản lý Catalog
                    </Heading>
                    <Text variant="body-sm" className="mt-1 text-text-muted">
                      Quản lý Danh mục món ăn đã sẵn sàng; Nguyên liệu chuẩn sẽ
                      mở khóa ở bước tiếp theo.
                    </Text>
                  </div>

                  <Link
                    href="/admin/categories"
                    className="flex min-h-11 w-full items-center justify-between gap-2 rounded-[var(--radius-control)] border border-sage/35 bg-sage-tint px-3.5 py-2.5 text-sm font-semibold text-sage-ink transition-colors hover:bg-sage-tint/80 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
                  >
                    <span className="flex items-center gap-2">
                      <ListTree className="h-4 w-4 shrink-0" aria-hidden="true" />
                      <span>Danh mục món ăn</span>
                    </span>
                    <ArrowRight className="h-4 w-4 shrink-0" aria-hidden="true" />
                  </Link>

                  <button
                    type="button"
                    disabled
                    aria-disabled="true"
                    title="Quản lý Nguyên liệu chuẩn sắp triển khai ở WP04-D2B"
                    className="flex min-h-11 w-full cursor-not-allowed flex-col gap-1 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5 text-left text-sm font-medium text-text-secondary opacity-85"
                  >
                    <span className="flex w-full items-center justify-between gap-2">
                      <span className="flex items-center gap-2 font-semibold text-text-primary">
                        <Sprout className="h-4 w-4 shrink-0" aria-hidden="true" />
                        <span>Nguyên liệu chuẩn</span>
                      </span>
                      <Badge
                        variant="neutral"
                        className="shrink-0 whitespace-nowrap text-[11px]"
                      >
                        WP04-D2B
                      </Badge>
                    </span>
                    <span className="pl-6 text-xs text-text-muted">
                      Sắp triển khai WP04-D2B
                    </span>
                  </button>
                </CardContent>
              </Card>

              <Card variant="tint">
                <CardContent className="space-y-2 p-4">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-sm font-semibold text-text-primary">
                      Phạm vi các đợt tiếp theo
                    </span>
                    <Badge variant="outline">Roadmap</Badge>
                  </div>
                  <p className="text-xs leading-relaxed text-text-muted">
                    <strong className="text-text-primary">WP04-E:</strong> Quản
                    lý &amp; kiểm duyệt Công thức, Moderation Log, Tài khoản.
                    <br />
                    <strong className="text-text-primary">WP04-F:</strong> Import
                    Excel/ZIP 4 sheet (Preview 2 pha &amp; Confirm).
                  </p>
                </CardContent>
              </Card>
            </aside>
          </div>
        </>
      )}
    </div>
  );
}
