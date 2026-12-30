"use client";

import { ChevronLeft, ChevronRight } from "lucide-react";
import type { ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { ErrorState } from "@/components/ui/error-state";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/cn";
import type { PageMeta } from "@/types/api";

export interface AdminDataTableColumn<T> {
  key: string;
  header: string;
  align?: "left" | "center" | "right";
  headerClassName?: string;
  cellClassName?: string;
  renderCell: (row: T) => ReactNode;
}

export interface AdminDataTableProps<T> {
  rows: readonly T[];
  getRowKey: (row: T) => string;
  columns: readonly AdminDataTableColumn<T>[];
  renderCard: (row: T) => ReactNode;
  ariaLabel: string;
  isLoading?: boolean;
  loadingLabel?: string;
  loadingRowCount?: number;
  errorTitle?: string;
  errorMessage?: string | null;
  onRetry?: () => void;
  emptyState: ReactNode;
  meta?: PageMeta | null;
  itemUnitLabel?: string;
  pageSizeOptions?: readonly number[];
  onPageChange?: (nextPage: number) => void;
  onPageSizeChange?: (nextSize: number) => void;
  isFetching?: boolean;
  tableFooterNote?: string;
}

const DEFAULT_PAGE_SIZE_OPTIONS = [10, 20, 50] as const;
const INTEGER_FORMATTER = new Intl.NumberFormat("vi-VN");

function buildPageNumbers(currentPage: number, totalPages: number): number[] {
  if (totalPages <= 1) {
    return [0];
  }
  const maxVisible = 5;
  let start = Math.max(0, currentPage - 2);
  const end = Math.min(totalPages - 1, start + maxVisible - 1);
  start = Math.max(0, end - maxVisible + 1);
  const pages: number[] = [];
  for (let p = start; p <= end; p += 1) {
    pages.push(p);
  }
  return pages;
}

function AdminDataTableSkeleton({
  rowCount = 5,
  loadingLabel = "Đang tải dữ liệu...",
}: {
  rowCount?: number;
  loadingLabel?: string;
}) {
  return (
    <Card
      variant="elevated"
      aria-busy="true"
      aria-label={loadingLabel}
      className="overflow-hidden"
    >
      <div className="hidden space-y-3 p-5 xl:block">
        <Skeleton className="h-9 w-full" />
        {Array.from({ length: rowCount }).map((_, idx) => (
          <div
            key={idx}
            className="flex items-center justify-between gap-4 border-t border-border pt-3"
          >
            <div className="flex items-center gap-3">
              <Skeleton className="h-10 w-10 shrink-0" />
              <div className="space-y-1.5">
                <Skeleton className="h-4 w-44" />
                <Skeleton className="h-3 w-56" />
              </div>
            </div>
            <Skeleton className="h-6 w-24" />
            <Skeleton className="h-5 w-32" />
            <Skeleton className="h-6 w-20" />
            <Skeleton className="h-9 w-40" />
          </div>
        ))}
      </div>

      <div className="grid grid-cols-1 gap-3.5 p-4 md:grid-cols-2 xl:hidden">
        {Array.from({ length: Math.min(rowCount, 4) }).map((_, idx) => (
          <div
            key={idx}
            className="space-y-3 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4"
          >
            <div className="flex items-start justify-between gap-2">
              <div className="flex items-center gap-3">
                <Skeleton className="h-10 w-10" />
                <div className="space-y-1.5">
                  <Skeleton className="h-4 w-32" />
                  <Skeleton className="h-3 w-20" />
                </div>
              </div>
              <Skeleton rounded="full" className="h-6 w-16" />
            </div>
            <Skeleton className="h-4 w-full" />
            <div className="grid grid-cols-3 gap-2 pt-1">
              <Skeleton className="h-11 w-full" />
              <Skeleton className="h-11 w-full" />
              <Skeleton className="h-11 w-full" />
            </div>
          </div>
        ))}
      </div>
    </Card>
  );
}

/**
 * Shared responsive admin data presentation:
 * - Desktop (`>= xl`, >= 1280px): clean, zero-overflow data table alongside fixed sidebar.
 * - Tablet & compact laptop (`md..xl-1`, 768px..1279px): 2-column responsive card grid.
 * - Mobile (`< md`, < 768px): stacked cards.
 * - Includes server-driven pagination, loading skeleton, error retry, and empty state.
 */
export function AdminDataTable<T>({
  rows,
  getRowKey,
  columns,
  renderCard,
  ariaLabel,
  isLoading = false,
  loadingLabel = "Đang tải dữ liệu...",
  loadingRowCount = 5,
  errorTitle = "Không thể tải dữ liệu",
  errorMessage,
  onRetry,
  emptyState,
  meta,
  itemUnitLabel = "mục",
  pageSizeOptions = DEFAULT_PAGE_SIZE_OPTIONS,
  onPageChange,
  onPageSizeChange,
  isFetching = false,
  tableFooterNote,
}: AdminDataTableProps<T>) {
  if (isLoading) {
    return (
      <AdminDataTableSkeleton
        rowCount={loadingRowCount}
        loadingLabel={loadingLabel}
      />
    );
  }

  if (errorMessage) {
    return (
      <ErrorState
        title={errorTitle}
        message={errorMessage}
        retryLabel="Thử lại"
        onRetry={onRetry}
      />
    );
  }

  if (rows.length === 0) {
    return <>{emptyState}</>;
  }

  const totalPages = meta ? Math.max(1, meta.totalPages) : 1;
  const currentPage = meta ? Math.min(Math.max(0, meta.page), totalPages - 1) : 0;
  const pageNumbers = buildPageNumbers(currentPage, totalPages);

  return (
    <Card variant="elevated" className="overflow-hidden">
      {/* Desktop DataTable */}
      <div className="hidden overflow-x-auto xl:block">
        <table
          aria-label={ariaLabel}
          className="w-full border-collapse text-left text-sm"
        >
          <thead>
            <tr className="border-b border-border bg-surface-tint text-xs font-bold tracking-wider uppercase text-text-muted">
              {columns.map((col) => (
                <th
                  key={col.key}
                  scope="col"
                  className={cn(
                    "px-2.5 py-3 whitespace-nowrap first:pl-4 last:pr-4",
                    col.align === "right" && "text-right",
                    col.align === "center" && "text-center",
                    col.headerClassName,
                  )}
                >
                  {col.header}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className={cn(isFetching && "opacity-75 transition-opacity")}>
            {rows.map((row) => (
              <tr
                key={getRowKey(row)}
                className="border-b border-border transition-colors last:border-b-0 hover:bg-surface-tint/80"
              >
                {columns.map((col) => (
                  <td
                    key={col.key}
                    className={cn(
                      "px-2.5 py-3 align-middle first:pl-4 last:pr-4",
                      col.align === "right" && "text-right",
                      col.align === "center" && "text-center",
                      col.cellClassName,
                    )}
                  >
                    {col.renderCell(row)}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {/* Tablet & Compact Laptop Card Grid (md..xl-1) & Mobile Stacked Cards (< md) */}
      <div
        className={cn(
          "grid grid-cols-1 gap-3.5 p-4 md:grid-cols-2 xl:hidden",
          isFetching && "opacity-75 transition-opacity",
        )}
      >
        {rows.map((row) => (
          <div key={getRowKey(row)} className="min-w-0">
            {renderCard(row)}
          </div>
        ))}
      </div>

      {/* Server-Side Pagination & Summary Footer */}
      {(meta || tableFooterNote) && (
        <div className="flex flex-col gap-3 border-t border-border bg-surface-tint px-4 py-3 sm:flex-row sm:items-center sm:justify-between sm:px-5">
          <div className="flex flex-wrap items-center gap-3 text-xs text-text-muted tabular-nums">
            {meta ? (
              <span>
                Trang{" "}
                <strong className="text-text-primary">
                  {INTEGER_FORMATTER.format(currentPage + 1)}
                </strong>{" "}
                / {INTEGER_FORMATTER.format(totalPages)} • Tổng{" "}
                <strong className="text-text-primary">
                  {INTEGER_FORMATTER.format(meta.totalElements)}
                </strong>{" "}
                {itemUnitLabel}
              </span>
            ) : (
              tableFooterNote && <span>{tableFooterNote}</span>
            )}

            {meta && onPageSizeChange && (
              <div className="flex items-center gap-2">
                <label
                  htmlFor="admin-table-page-size"
                  className="whitespace-nowrap text-xs font-medium text-text-muted"
                >
                  Hiển thị
                </label>
                <div className="w-28">
                  <Select
                    id="admin-table-page-size"
                    aria-label="Số dòng mỗi trang"
                    value={String(meta.size)}
                    disabled={isFetching}
                    onChange={(event) => {
                      const next = Number.parseInt(event.target.value, 10);
                      if (Number.isInteger(next) && next >= 1) {
                        onPageSizeChange(next);
                      }
                    }}
                    options={pageSizeOptions.map((size) => ({
                      value: String(size),
                      label: `${size} / trang`,
                    }))}
                  />
                </div>
              </div>
            )}
          </div>

          {meta && onPageChange && (
            <nav
              aria-label="Phân trang danh sách"
              className="flex flex-wrap items-center gap-1.5"
            >
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11 px-3"
                disabled={isFetching || currentPage <= 0}
                leftIcon={<ChevronLeft className="h-4 w-4" />}
                onClick={() => onPageChange(currentPage - 1)}
              >
                Trước
              </Button>

              {pageNumbers.map((pageIndex) => {
                const isActive = pageIndex === currentPage;
                return (
                  <button
                    key={pageIndex}
                    type="button"
                    disabled={isFetching}
                    aria-label={`Trang ${pageIndex + 1}`}
                    aria-current={isActive ? "page" : undefined}
                    onClick={() => onPageChange(pageIndex)}
                    className={cn(
                      "inline-flex min-h-11 min-w-11 items-center justify-center rounded-[var(--radius-control)] border px-3 text-xs font-semibold tabular-nums transition-colors cursor-pointer disabled:cursor-not-allowed disabled:opacity-60 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
                      isActive
                        ? "border-action-primary bg-action-primary text-on-action-primary"
                        : "border-border bg-surface text-text-primary hover:bg-background",
                    )}
                  >
                    {INTEGER_FORMATTER.format(pageIndex + 1)}
                  </button>
                );
              })}

              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11 px-3"
                disabled={isFetching || !meta.hasNext}
                rightIcon={<ChevronRight className="h-4 w-4" />}
                onClick={() => onPageChange(currentPage + 1)}
              >
                Sau
              </Button>
            </nav>
          )}
        </div>
      )}
    </Card>
  );
}
