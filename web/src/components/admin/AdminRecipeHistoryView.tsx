"use client";

import {
  ArrowLeft,
  ChevronLeft,
  ChevronRight,
  ClipboardCheck,
  History,
  RefreshCw,
} from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import {
  AdminRecipeStatusBadges,
  formatAdminRecipeDateTime,
  getModerationActionMeta,
  getRecipeStatusLabel,
} from "@/components/admin/admin-recipe-ui";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import {
  DEFAULT_ADMIN_MODERATION_LOG_PAGE_SIZE,
  mapAdminRecipeError,
} from "@/features/admin/admin-recipes-api";
import {
  useAdminRecipeDetailQuery,
  useAdminRecipeModerationLogsQuery,
} from "@/features/admin/use-admin-recipes-query";
import { cn } from "@/lib/cn";

export interface AdminRecipeHistoryViewProps {
  recipeId: string;
}

const LOG_PAGE_SIZE_OPTIONS = [10, 20, 50] as const;

export function AdminRecipeHistoryView({
  recipeId,
}: AdminRecipeHistoryViewProps) {
  const { user, reportBackendForbidden } = useAdminSession();

  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_ADMIN_MODERATION_LOG_PAGE_SIZE);

  const detailQuery = useAdminRecipeDetailQuery({
    userId: user.id,
    recipeId,
    enabled: Boolean(recipeId),
    onForbidden: reportBackendForbidden,
  });

  const logsQuery = useAdminRecipeModerationLogsQuery({
    userId: user.id,
    recipeId,
    params: { page, size },
    enabled: Boolean(recipeId),
    onForbidden: reportBackendForbidden,
  });

  const recipe = detailQuery.data;
  const detailMappedError = detailQuery.isError
    ? mapAdminRecipeError(detailQuery.error)
    : null;
  const detailIsSoftDeletedOrMissing = detailMappedError?.kind === "NOT_FOUND";

  const logs = logsQuery.data?.items ?? [];
  const meta = logsQuery.data?.meta ?? null;
  const totalLogs = meta?.totalElements ?? logs.length;
  const mappedLogsError = logsQuery.isError
    ? mapAdminRecipeError(logsQuery.error)
    : null;

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex flex-col gap-4 md:flex-row md:items-start md:justify-between">
        <div className="min-w-0 space-y-2">
          <Link
            href={
              detailIsSoftDeletedOrMissing
                ? "/admin/recipes"
                : `/admin/recipes/${recipeId}`
            }
            className="inline-flex min-h-11 items-center gap-1.5 rounded-[var(--radius-control)] px-2 text-sm font-medium text-text-muted transition-colors hover:bg-surface-tint hover:text-text-primary focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>
              {detailIsSoftDeletedOrMissing
                ? "Quay lại Danh sách công thức"
                : "Quay lại Chi tiết công thức"}
            </span>
          </Link>

          <div className="flex flex-wrap items-center gap-2">
            <Badge variant="outline" className="gap-1.5">
              <History className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Chỉ đọc · Bất biến</span>
            </Badge>
            {recipe && (
              <>
                <span className="rounded-[var(--radius-pill)] border border-border bg-surface-tint px-2.5 py-1 font-mono text-xs font-semibold text-text-primary">
                  {recipe.recipeCode}
                </span>
                <AdminRecipeStatusBadges status={recipe.status} />
              </>
            )}
          </div>

          <Heading variant="h1" as="h1" className="text-text-primary">
            Lịch sử kiểm duyệt
          </Heading>
          <Text variant="body-sm" className="max-w-2xl text-text-muted">
            {recipe ? (
              <>
                Nhật ký chuyển trạng thái bất biến cho công thức{" "}
                <strong className="text-text-primary">{recipe.title}</strong>.
                Bản ghi chỉ đọc, không thể sửa hoặc xóa, sắp xếp mới nhất
                trước.
              </>
            ) : (
              "Nhật ký chuyển trạng thái bất biến theo công thức (GET /api/v1/admin/recipes/{id}/moderation-logs)."
            )}
          </Text>
        </div>

        <div className="flex flex-wrap items-center gap-2.5 shrink-0">
          <Button
            type="button"
            variant="outline"
            size="md"
            className="min-h-11"
            isLoading={logsQuery.isFetching && !logsQuery.isLoading}
            loadingLabel="Đang làm mới..."
            leftIcon={<RefreshCw className="h-4 w-4" />}
            onClick={() => void logsQuery.refetch()}
          >
            Làm mới
          </Button>
          {recipe?.status === "PENDING_REVIEW" && (
            <Link
              href={`/admin/recipes/review/${recipe.id}`}
              className={cn(
                buttonVariants({ variant: "primary", size: "md" }),
                "min-h-11",
              )}
            >
              <ClipboardCheck className="h-4 w-4" aria-hidden="true" />
              <span>Mở kiểm duyệt</span>
            </Link>
          )}
        </div>
      </div>

      {detailIsSoftDeletedOrMissing && (
        <FeedbackBanner
          tone="info"
          title="Công thức hiện không khả dụng ở trang chi tiết thông thường"
          message="Công thức này có thể đã bị xóa mềm; nhật ký kiểm duyệt bất biến vẫn được hệ thống lưu giữ và hiển thị đầy đủ bên dưới."
        />
      )}

      {/* Timeline Card */}
      <Card>
        <CardContent className="space-y-4 p-5 sm:p-6">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border pb-3">
            <h2 className="font-serif text-xl font-semibold text-text-primary">
              Dòng thời gian kiểm duyệt
            </h2>
            <Badge variant="outline" tabularNums>
              {totalLogs} bản ghi
            </Badge>
          </div>

          {logsQuery.isLoading ? (
            <div
              className="space-y-3"
              aria-busy="true"
              aria-label="Đang tải lịch sử kiểm duyệt"
            >
              {Array.from({ length: 4 }).map((_, idx) => (
                <Skeleton key={idx} className="h-24 w-full" />
              ))}
            </div>
          ) : mappedLogsError ? (
            <ErrorState
              title={mappedLogsError.title}
              message={mappedLogsError.message}
              retryLabel="Thử lại"
              onRetry={() => void logsQuery.refetch()}
            />
          ) : logs.length === 0 ? (
            <EmptyState
              title="Chưa có bản ghi kiểm duyệt nào"
              description="Công thức này chưa phát sinh sự kiện chuyển trạng thái nào được ghi trong moderation_logs."
            />
          ) : (
            <ol className="space-y-3" aria-label="Danh sách sự kiện kiểm duyệt">
              {logs.map((entry) => {
                const actionMeta = getModerationActionMeta(entry.action);
                return (
                  <li
                    key={entry.id}
                    className="rounded-[var(--radius-control)] border border-border bg-surface-tint/70 p-4"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex flex-wrap items-center gap-2">
                        <Badge variant={actionMeta.variant}>
                          {actionMeta.label}
                        </Badge>
                        <span className="text-xs font-medium text-text-primary">
                          {entry.fromStatus
                            ? getRecipeStatusLabel(entry.fromStatus)
                            : "Khởi tạo"}{" "}
                          → {getRecipeStatusLabel(entry.toStatus)}
                        </span>
                      </div>
                      <span className="font-mono text-xs tabular-nums text-text-muted">
                        {formatAdminRecipeDateTime(entry.createdAt)}
                      </span>
                    </div>

                    <p className="mt-2 text-sm text-text-primary">
                      <span className="text-text-muted">Người thực hiện: </span>
                      <strong>
                        {entry.actor?.fullName?.trim() || "Hệ thống"}
                      </strong>
                      {entry.actor?.username && (
                        <span className="ml-1.5 font-mono text-xs text-text-muted">
                          (@{entry.actor.username})
                        </span>
                      )}
                    </p>

                    {entry.reason && (
                      <div className="mt-2.5 rounded-[var(--radius-control)] border border-danger/25 bg-danger-tint px-3 py-2 text-xs text-danger-ink">
                        <span className="font-semibold">Lý do: </span>
                        {entry.reason}
                      </div>
                    )}
                  </li>
                );
              })}
            </ol>
          )}

          {/* Pagination */}
          {meta && meta.totalPages > 0 && (
            <div className="flex flex-col gap-3 border-t border-border pt-4 sm:flex-row sm:items-center sm:justify-between">
              <p className="text-xs tabular-nums text-text-muted">
                Trang {meta.page + 1} / {meta.totalPages} • Tổng {meta.totalElements}{" "}
                bản ghi
              </p>

              <div className="flex flex-wrap items-center gap-2">
                <label className="sr-only" htmlFor="history-page-size">
                  Số bản ghi mỗi trang
                </label>
                <Select
                  id="history-page-size"
                  value={String(size)}
                  className="h-11 w-32"
                  onChange={(event) => {
                    const nextSize = Number.parseInt(event.target.value, 10);
                    if (Number.isFinite(nextSize)) {
                      setSize(nextSize);
                      setPage(0);
                    }
                  }}
                >
                  {LOG_PAGE_SIZE_OPTIONS.map((opt) => (
                    <option key={opt} value={opt}>
                      {opt} / trang
                    </option>
                  ))}
                </Select>

                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  disabled={meta.page === 0}
                  leftIcon={<ChevronLeft className="h-4 w-4" />}
                  onClick={() => setPage(Math.max(0, meta.page - 1))}
                >
                  Trước
                </Button>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  disabled={!meta.hasNext && meta.page >= meta.totalPages - 1}
                  rightIcon={<ChevronRight className="h-4 w-4" />}
                  onClick={() => setPage(meta.page + 1)}
                >
                  Sau
                </Button>
              </div>
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
