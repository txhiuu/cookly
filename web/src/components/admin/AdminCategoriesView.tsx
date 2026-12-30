"use client";

import {
  Eye,
  EyeOff,
  ListTree,
  Pencil,
  Plus,
  RefreshCw,
  RotateCcw,
  Trash2,
} from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { StatusBadge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { EmptyState } from "@/components/ui/empty-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { SearchInput } from "@/components/ui/search-input";
import { Select } from "@/components/ui/select";
import { useToast } from "@/components/ui/toast";
import { Heading, Text } from "@/components/ui/typography";
import {
  DEFAULT_ADMIN_CATEGORY_PAGE_SIZE,
  DEFAULT_ADMIN_CATEGORY_SORT,
  mapAdminCategoryError,
  sanitizeCategorySearchKeyword,
  type MappedCategoryError,
} from "@/features/admin/admin-categories-api";
import { CATEGORY_LIMITS } from "@/features/admin/admin-category-schemas";
import {
  ADMIN_CATEGORY_SORT_OPTIONS,
  type AdminCategoryActiveFilter,
  type AdminCategoryResponse,
} from "@/features/admin/types";
import {
  useAdminCategoriesQuery,
  useSoftDeleteAdminCategoryMutation,
  useToggleAdminCategoryStatusMutation,
} from "@/features/admin/use-admin-categories-query";
import { useAdminSession } from "./AdminAccessGate";
import { AdminDataTable, type AdminDataTableColumn } from "./AdminDataTable";
import { CategoryFormDrawer } from "./CategoryFormDrawer";
import { ConfirmDialog } from "./ConfirmDialog";

const SEARCH_DEBOUNCE_MS = 300;

const DATE_FORMATTER = new Intl.DateTimeFormat("vi-VN", {
  day: "2-digit",
  month: "2-digit",
  year: "numeric",
});

const TIME_FORMATTER = new Intl.DateTimeFormat("vi-VN", {
  hour: "2-digit",
  minute: "2-digit",
});

function formatDateParts(iso: string): { date: string; time: string } {
  const parsed = new Date(iso);
  if (Number.isNaN(parsed.getTime())) {
    return { date: "—", time: "" };
  }
  return {
    date: DATE_FORMATTER.format(parsed),
    time: TIME_FORMATTER.format(parsed),
  };
}

function getCategoryInitials(category: AdminCategoryResponse): string {
  const words = category.name
    .trim()
    .split(/\s+/)
    .filter((word) => /^[\p{L}\p{N}]/u.test(word));
  if (words.length >= 2) {
    return `${words[0][0]}${words[1][0]}`.toUpperCase();
  }
  return category.code.slice(0, 2).toUpperCase();
}

function mapActiveFilterToParam(filter: AdminCategoryActiveFilter): boolean | null {
  if (filter === "active") return true;
  if (filter === "inactive") return false;
  return null;
}

export function AdminCategoriesView() {
  const { user, reportBackendForbidden } = useAdminSession();
  const { pushToast } = useToast();

  const [searchInput, setSearchInput] = useState("");
  const [debouncedQuery, setDebouncedQuery] = useState("");
  const [activeFilter, setActiveFilter] =
    useState<AdminCategoryActiveFilter>("all");
  const [sortOption, setSortOption] = useState<string>(DEFAULT_ADMIN_CATEGORY_SORT);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_ADMIN_CATEGORY_PAGE_SIZE);

  const [drawerState, setDrawerState] = useState<{
    isOpen: boolean;
    mode: "create" | "edit";
    category: AdminCategoryResponse | null;
  }>({ isOpen: false, mode: "create", category: null });

  const [deleteTarget, setDeleteTarget] = useState<AdminCategoryResponse | null>(
    null,
  );
  const [deleteDialogError, setDeleteDialogError] =
    useState<MappedCategoryError | null>(null);
  const [togglingCategoryId, setTogglingCategoryId] = useState<string | null>(
    null,
  );
  const [actionBannerError, setActionBannerError] =
    useState<MappedCategoryError | null>(null);

  const createTriggerRef = useRef<HTMLButtonElement | null>(null);
  const activeDrawerTriggerRef = useRef<HTMLElement | null>(null);
  const deleteTriggerRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    const trimmed = sanitizeCategorySearchKeyword(searchInput);
    const timer = setTimeout(() => {
      if (trimmed !== debouncedQuery) {
        setDebouncedQuery(trimmed);
        setPage(0);
      }
    }, SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [debouncedQuery, searchInput]);

  const listQuery = useAdminCategoriesQuery({
    userId: user.id,
    params: {
      q: debouncedQuery,
      active: mapActiveFilterToParam(activeFilter),
      page,
      size: pageSize,
      sort: sortOption,
    },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const toggleStatusMutation = useToggleAdminCategoryStatusMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });
  const softDeleteMutation = useSoftDeleteAdminCategoryMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const rows = listQuery.data?.items ?? [];
  const meta = listQuery.data?.meta ?? null;

  const isFiltered =
    Boolean(debouncedQuery) ||
    activeFilter !== "all" ||
    sortOption !== DEFAULT_ADMIN_CATEGORY_SORT;

  const handleOpenCreateDrawer = () => {
    activeDrawerTriggerRef.current = createTriggerRef.current;
    setActionBannerError(null);
    setDrawerState({ isOpen: true, mode: "create", category: null });
  };

  const handleOpenEditDrawer = (
    category: AdminCategoryResponse,
    triggerEl: HTMLElement | null,
  ) => {
    activeDrawerTriggerRef.current = triggerEl;
    setActionBannerError(null);
    setDrawerState({ isOpen: true, mode: "edit", category });
  };

  const handleOpenDeleteDialog = (
    category: AdminCategoryResponse,
    triggerEl: HTMLElement | null,
  ) => {
    deleteTriggerRef.current = triggerEl;
    setDeleteDialogError(null);
    setActionBannerError(null);
    setDeleteTarget(category);
  };

  const handleToggleStatus = async (
    category: AdminCategoryResponse,
    nextActive: boolean,
  ): Promise<boolean> => {
    setActionBannerError(null);
    setTogglingCategoryId(category.id);
    try {
      const updated = await toggleStatusMutation.mutateAsync({
        id: category.id,
        active: nextActive,
      });
      pushToast({
        tone: "success",
        title: updated.active ? "Đã bật hiển thị danh mục" : "Đã ẩn danh mục",
        message: `${updated.name} (${updated.code}) hiện đang ${updated.active ? "hiển thị" : "tạm ẩn"}.`,
      });
      return true;
    } catch (err) {
      const mapped = mapAdminCategoryError(err);
      setActionBannerError(mapped);
      return false;
    } finally {
      setTogglingCategoryId(null);
    }
  };

  const handleConfirmSoftDelete = async () => {
    if (!deleteTarget) {
      return;
    }
    setDeleteDialogError(null);
    try {
      await softDeleteMutation.mutateAsync(deleteTarget.id);
      const deleted = deleteTarget;
      setDeleteTarget(null);
      if (rows.length === 1 && page > 0) {
        setPage((prev) => Math.max(0, prev - 1));
      }
      pushToast({
        tone: "success",
        title: "Đã xóa mềm danh mục",
        message: `${deleted.name} (${deleted.code}) đã được xóa mềm và giải phóng mã/tên/slug.`,
      });
    } catch (err) {
      const mapped = mapAdminCategoryError(err);
      setDeleteDialogError(mapped);
    }
  };

  const handleDeactivateInUseCategory = async () => {
    if (!deleteTarget) {
      return;
    }
    const ok = await handleToggleStatus(deleteTarget, false);
    if (ok) {
      setDeleteTarget(null);
      setDeleteDialogError(null);
    }
  };

  const handleResetFilters = () => {
    setSearchInput("");
    setDebouncedQuery("");
    setActiveFilter("all");
    setSortOption(DEFAULT_ADMIN_CATEGORY_SORT);
    setPage(0);
  };

  const mappedListError = listQuery.isError
    ? mapAdminCategoryError(listQuery.error)
    : null;

  const columns: AdminDataTableColumn<AdminCategoryResponse>[] = [
    {
      key: "category",
      header: "Danh mục",
      headerClassName: "min-w-[190px]",
      renderCell: (row) => (
        <div className="flex items-center gap-2.5">
          {row.imageUrl ? (
            <CloudinaryImage
              src={row.imageUrl}
              alt={row.name}
              aspectRatio="1/1"
              width={40}
              height={40}
              fallbackLabel={getCategoryInitials(row)}
              containerClassName="h-10 w-10 shrink-0"
            />
          ) : (
            <span
              aria-hidden="true"
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-xs font-bold text-text-primary"
            >
              {getCategoryInitials(row)}
            </span>
          )}
          <div className="min-w-0 max-w-[190px] xl:max-w-[210px]">
            <p className="truncate font-semibold text-text-primary">{row.name}</p>
            <p className="truncate text-xs text-text-muted">
              {row.description ?? "Chưa có mô tả"}
            </p>
          </div>
        </div>
      ),
    },
    {
      key: "code",
      header: "Mã (Code)",
      renderCell: (row) => (
        <code className="inline-block rounded border border-border bg-surface-tint px-2 py-0.5 font-mono text-xs font-semibold text-text-primary">
          {row.code}
        </code>
      ),
    },
    {
      key: "slug",
      header: "Slug",
      cellClassName: "max-w-[135px] xl:max-w-[155px]",
      renderCell: (row) => (
        <span
          title={row.slug}
          className="block truncate font-mono text-xs text-text-muted"
        >
          {row.slug}
        </span>
      ),
    },
    {
      key: "sortOrder",
      header: "Thứ tự",
      align: "center",
      cellClassName: "tabular-nums font-semibold text-text-primary",
      renderCell: (row) => row.sortOrder,
    },
    {
      key: "active",
      header: "Trạng thái",
      cellClassName: "whitespace-nowrap",
      renderCell: (row) => (
        <StatusBadge
          status={row.active ? "PUBLISHED" : "DRAFT"}
          label={row.active ? "Hiển thị" : "Đang ẩn"}
        />
      ),
    },
    {
      key: "updatedAt",
      header: "Cập nhật",
      cellClassName: "whitespace-nowrap text-xs text-text-muted tabular-nums",
      renderCell: (row) => {
        const parts = formatDateParts(row.updatedAt);
        return (
          <div className="leading-snug">
            <span className="block font-medium text-text-primary">
              {parts.date}
            </span>
            {parts.time && <span>{parts.time}</span>}
          </div>
        );
      },
    },
    {
      key: "actions",
      header: "Thao tác",
      align: "right",
      cellClassName: "whitespace-nowrap",
      renderCell: (row) => {
        const isRowToggling = togglingCategoryId === row.id;
        return (
          <div className="inline-flex items-center justify-end gap-1.5">
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 px-2.5"
              aria-label={`Sửa danh mục ${row.name}`}
              onClick={(event) => handleOpenEditDrawer(row, event.currentTarget)}
            >
              Sửa
            </Button>
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 px-2.5"
              disabled={isRowToggling}
              isLoading={isRowToggling}
              loadingLabel="..."
              aria-label={`${row.active ? "Ẩn" : "Hiện"} danh mục ${row.name}`}
              onClick={() => void handleToggleStatus(row, !row.active)}
            >
              {row.active ? "Ẩn" : "Hiện"}
            </Button>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              className="min-h-11 border border-danger/25 px-2.5 text-danger-ink hover:bg-danger-tint"
              aria-label={`Xóa mềm danh mục ${row.name}`}
              onClick={(event) => handleOpenDeleteDialog(row, event.currentTarget)}
            >
              Xóa mềm
            </Button>
          </div>
        );
      },
    },
  ];

  const renderCategoryCard = (row: AdminCategoryResponse) => {
    const isRowToggling = togglingCategoryId === row.id;
    const parts = formatDateParts(row.updatedAt);

    return (
      <article className="flex h-full flex-col justify-between gap-3.5 rounded-[var(--radius-card)] border border-border bg-surface p-4 shadow-soft">
        <div className="space-y-2.5">
          <div className="flex items-start justify-between gap-2.5">
            <div className="flex min-w-0 items-center gap-3">
              {row.imageUrl ? (
                <CloudinaryImage
                  src={row.imageUrl}
                  alt={row.name}
                  aspectRatio="1/1"
                  width={44}
                  height={44}
                  fallbackLabel={getCategoryInitials(row)}
                  containerClassName="h-11 w-11 shrink-0"
                />
              ) : (
                <span
                  aria-hidden="true"
                  className="flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-xs font-bold text-text-primary"
                >
                  {getCategoryInitials(row)}
                </span>
              )}
              <div className="min-w-0">
                <h3 className="truncate text-base font-semibold text-text-primary">
                  {row.name}
                </h3>
                <code className="mt-0.5 inline-block rounded border border-border bg-surface-tint px-1.5 py-0.5 font-mono text-[11px] font-semibold text-text-primary">
                  {row.code}
                </code>
              </div>
            </div>

            <StatusBadge
              status={row.active ? "PUBLISHED" : "DRAFT"}
              label={row.active ? "Hiển thị" : "Đang ẩn"}
              className="shrink-0"
            />
          </div>

          <p className="line-clamp-2 text-xs leading-relaxed text-text-muted">
            {row.description ?? "Chưa có mô tả danh mục."}
          </p>

          <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border pt-2 text-xs text-text-muted tabular-nums">
            <span className="truncate font-mono">Slug: {row.slug}</span>
            <span>
              Thứ tự: <strong className="text-text-primary">{row.sortOrder}</strong>
            </span>
          </div>
          <p className="text-[11px] text-text-secondary tabular-nums">
            Cập nhật: {parts.date} {parts.time}
          </p>
        </div>

        <div className="grid grid-cols-3 gap-2 pt-1">
          <Button
            type="button"
            variant="outline"
            size="sm"
            className="min-h-11 px-2"
            leftIcon={<Pencil className="h-3.5 w-3.5" />}
            aria-label={`Sửa danh mục ${row.name}`}
            onClick={(event) => handleOpenEditDrawer(row, event.currentTarget)}
          >
            Sửa
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            className="min-h-11 px-2"
            disabled={isRowToggling}
            isLoading={isRowToggling}
            loadingLabel="..."
            leftIcon={
              row.active ? (
                <EyeOff className="h-3.5 w-3.5" />
              ) : (
                <Eye className="h-3.5 w-3.5" />
              )
            }
            aria-label={`${row.active ? "Ẩn" : "Hiện"} danh mục ${row.name}`}
            onClick={() => void handleToggleStatus(row, !row.active)}
          >
            {row.active ? "Ẩn" : "Hiện"}
          </Button>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className="min-h-11 border border-danger/25 px-2 text-danger-ink hover:bg-danger-tint"
            leftIcon={<Trash2 className="h-3.5 w-3.5" />}
            aria-label={`Xóa mềm danh mục ${row.name}`}
            onClick={(event) => handleOpenDeleteDialog(row, event.currentTarget)}
          >
            Xóa mềm
          </Button>
        </div>
      </article>
    );
  };

  return (
    <div className="space-y-5">
      {/* Header */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="typo-section text-sage-ink">
            Admin Catalog • /api/v1/admin/categories
          </p>
          <Heading variant="h1" as="h1" className="mt-1">
            Danh mục món ăn
          </Heading>
          <Text variant="body-sm" className="mt-1 max-w-2xl text-text-muted">
            Quản lý danh mục phẳng dùng chung cho toàn bộ công thức. Hỗ trợ tìm
            kiếm, lọc hiển thị, tạo/cập nhật, bật/tắt và xóa mềm an toàn.
          </Text>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <Button
            type="button"
            variant="outline"
            size="md"
            className="min-h-11"
            isLoading={listQuery.isFetching && !listQuery.isLoading}
            loadingLabel="Đang tải..."
            leftIcon={<RefreshCw className="h-4 w-4" />}
            onClick={() => void listQuery.refetch()}
          >
            Làm mới
          </Button>
          <Button
            ref={createTriggerRef}
            type="button"
            variant="primary"
            size="md"
            className="min-h-11"
            leftIcon={<Plus className="h-4 w-4" />}
            onClick={handleOpenCreateDrawer}
          >
            Tạo danh mục
          </Button>
        </div>
      </div>

      {/* Action feedback error banner (status toggle errors) */}
      {actionBannerError && (
        <FeedbackBanner
          tone="error"
          title={actionBannerError.title}
          message={actionBannerError.message}
          action={
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => setActionBannerError(null)}
            >
              Đóng
            </Button>
          }
        />
      )}

      {/* Filter Bar */}
      <Card variant="elevated">
        <CardContent className="space-y-3 p-4 sm:p-5">
          <div className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-[minmax(0,1.4fr)_minmax(180px,0.75fr)_minmax(200px,0.85fr)_auto] xl:items-end">
            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="category-search-input"
                className="text-xs font-bold tracking-wider uppercase text-text-muted"
              >
                Từ khóa tìm kiếm
              </label>
              <SearchInput
                id="category-search-input"
                placeholder="Tìm theo tên, mã hoặc slug (tối đa 100 ký tự)..."
                maxLength={CATEGORY_LIMITS.searchKeywordMax}
                value={searchInput}
                onChange={(event) => setSearchInput(event.target.value)}
                onClear={() => {
                  setSearchInput("");
                  setDebouncedQuery("");
                  setPage(0);
                }}
              />
            </div>

            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="category-active-filter"
                className="text-xs font-bold tracking-wider uppercase text-text-muted"
              >
                Trạng thái
              </label>
              <Select
                id="category-active-filter"
                value={activeFilter}
                onChange={(event) => {
                  setActiveFilter(event.target.value as AdminCategoryActiveFilter);
                  setPage(0);
                }}
                options={[
                  { value: "all", label: "Tất cả (bật & ẩn)" },
                  { value: "active", label: "Đang hoạt động" },
                  { value: "inactive", label: "Đã tắt" },
                ]}
              />
            </div>

            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="category-sort-select"
                className="text-xs font-bold tracking-wider uppercase text-text-muted"
              >
                Sắp xếp
              </label>
              <Select
                id="category-sort-select"
                value={sortOption}
                onChange={(event) => {
                  setSortOption(event.target.value);
                  setPage(0);
                }}
                options={ADMIN_CATEGORY_SORT_OPTIONS.map((opt) => ({
                  value: opt.value,
                  label: opt.label,
                }))}
              />
            </div>

            <div>
              <Button
                type="button"
                variant="outline"
                size="md"
                className="min-h-11 w-full xl:w-auto"
                disabled={!isFiltered}
                leftIcon={<RotateCcw className="h-4 w-4" />}
                onClick={handleResetFilters}
              >
                Đặt lại lọc
              </Button>
            </div>
          </div>

          <p className="text-xs text-text-muted">
            Danh sách chỉ hiển thị bản ghi chưa xóa mềm. Các thao tác tách biệt rõ:
            Sửa toàn phần (<code className="font-mono font-semibold">PUT</code>),
            Bật/Tắt (<code className="font-mono font-semibold">PATCH /status</code>),
            Xóa mềm (<code className="font-mono font-semibold">DELETE</code>).
          </p>
        </CardContent>
      </Card>

      {/* Responsive Data Table / Cards */}
      <AdminDataTable
        rows={rows}
        getRowKey={(row) => row.id}
        columns={columns}
        renderCard={renderCategoryCard}
        ariaLabel="Bảng quản lý danh mục món ăn"
        isLoading={listQuery.isLoading}
        loadingLabel="Đang tải danh sách danh mục món ăn"
        errorTitle={mappedListError?.title}
        errorMessage={mappedListError?.message ?? null}
        onRetry={() => void listQuery.refetch()}
        isFetching={listQuery.isFetching}
        meta={meta}
        itemUnitLabel="danh mục chưa xóa"
        onPageChange={(nextPage) => setPage(nextPage)}
        onPageSizeChange={(nextSize) => {
          setPageSize(nextSize);
          setPage(0);
        }}
        emptyState={
          <EmptyState
            icon={<ListTree className="h-5 w-5" />}
            title={
              isFiltered
                ? "Không tìm thấy danh mục phù hợp"
                : "Chưa có danh mục món ăn nào"
            }
            description={
              isFiltered
                ? "Thử đổi từ khóa tìm kiếm hoặc đặt lại bộ lọc trạng thái."
                : "Hãy tạo danh mục món ăn đầu tiên để phân loại công thức trên Cookly."
            }
            action={
              isFiltered ? (
                <Button
                  type="button"
                  variant="outline"
                  size="md"
                  onClick={handleResetFilters}
                >
                  Đặt lại bộ lọc
                </Button>
              ) : (
                <Button
                  type="button"
                  variant="primary"
                  size="md"
                  className="min-h-11"
                  leftIcon={<Plus className="h-4 w-4" />}
                  onClick={handleOpenCreateDrawer}
                >
                  Tạo danh mục đầu tiên
                </Button>
              )
            }
          />
        }
      />

      {/* Create / Edit Category Drawer */}
      <CategoryFormDrawer
        isOpen={drawerState.isOpen}
        mode={drawerState.mode}
        userId={user.id}
        initialCategory={drawerState.category}
        returnFocusRef={activeDrawerTriggerRef}
        onForbidden={reportBackendForbidden}
        onClose={() =>
          setDrawerState((prev) => ({ ...prev, isOpen: false }))
        }
      />

      {/* Soft Delete ConfirmDialog + 409 CATEGORY_IN_USE handling */}
      <ConfirmDialog
        isOpen={Boolean(deleteTarget)}
        title="Xác nhận xóa mềm danh mục"
        description={
          deleteTarget
            ? `Bạn sắp xóa mềm danh mục "${deleteTarget.name}" (${deleteTarget.code}).`
            : undefined
        }
        confirmLabel="Xác nhận xóa mềm"
        confirmLoadingLabel="Đang xóa..."
        cancelLabel="Đóng"
        tone="danger"
        role="alertdialog"
        isConfirming={softDeleteMutation.isPending || toggleStatusMutation.isPending}
        confirmDisabled={deleteDialogError?.kind === "CATEGORY_IN_USE"}
        returnFocusRef={deleteTriggerRef}
        onCancel={() => {
          setDeleteTarget(null);
          setDeleteDialogError(null);
        }}
        onConfirm={() => void handleConfirmSoftDelete()}
      >
        <div className="space-y-3">
          <div className="rounded-[var(--radius-control)] border border-butter/80 bg-butter-tint px-3.5 py-3 text-xs leading-relaxed text-on-butter">
            <ul className="list-disc space-y-1 pl-4">
              <li>
                Thao tác <strong>xóa mềm</strong> sẽ gắn{" "}
                <code className="font-mono font-semibold">deletedAt</code>, đặt{" "}
                <code className="font-mono font-semibold">active = false</code> và{" "}
                <strong>giải phóng mã, tên, slug</strong> để có thể tái sử dụng sau này.
              </li>
              <li>
                Hệ thống hiện <strong>không hỗ trợ Khôi phục (Restore)</strong> sau khi xóa mềm.
              </li>
            </ul>
          </div>

          {deleteDialogError && (
            <FeedbackBanner
              tone="error"
              title={deleteDialogError.title}
              message={deleteDialogError.message}
              action={
                deleteDialogError.kind === "CATEGORY_IN_USE" &&
                deleteTarget?.active ? (
                  <Button
                    type="button"
                    variant="secondary"
                    size="sm"
                    disabled={toggleStatusMutation.isPending}
                    isLoading={toggleStatusMutation.isPending}
                    loadingLabel="Đang ẩn..."
                    onClick={() => void handleDeactivateInUseCategory()}
                  >
                    Tắt hiển thị ngay
                  </Button>
                ) : undefined
              }
            />
          )}
        </div>
      </ConfirmDialog>
    </div>
  );
}
