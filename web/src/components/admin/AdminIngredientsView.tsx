"use client";

import {
  Eye,
  EyeOff,
  Pencil,
  Plus,
  RefreshCw,
  RotateCcw,
  Sparkles,
  Sprout,
  Trash2,
} from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { Badge, StatusBadge } from "@/components/ui/badge";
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
  evaluateIngredientSearchInput,
  isIngredientPgTrgmMode,
} from "@/features/admin/admin-ingredient-schemas";
import {
  DEFAULT_ADMIN_INGREDIENT_PAGE_SIZE,
  DEFAULT_ADMIN_INGREDIENT_SORT,
  mapAdminIngredientError,
  type MappedIngredientError,
} from "@/features/admin/admin-ingredients-api";
import {
  ADMIN_INGREDIENT_SORT_OPTIONS,
  getIngredientGroupDisplay,
  INGREDIENT_GROUP_META,
  INGREDIENT_GROUPS,
  type AdminIngredientActiveFilter,
  type AdminIngredientResponse,
  type CanonicalIngredientGroup,
} from "@/features/admin/types";
import {
  useAdminIngredientsQuery,
  useSoftDeleteAdminIngredientMutation,
  useToggleAdminIngredientStatusMutation,
} from "@/features/admin/use-admin-ingredients-query";
import { useAdminSession } from "./AdminAccessGate";
import { AdminDataTable, type AdminDataTableColumn } from "./AdminDataTable";
import { ConfirmDialog } from "./ConfirmDialog";
import { IngredientFormDrawer } from "./IngredientFormDrawer";

const SEARCH_DEBOUNCE_MS = 300;
const PG_TRGM_SENTINEL_SORT = "__pg_trgm__";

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

function getIngredientInitials(ingredient: AdminIngredientResponse): string {
  const words = ingredient.name
    .trim()
    .split(/\s+/)
    .filter((word) => /^[\p{L}\p{N}]/u.test(word));
  if (words.length >= 2) {
    return `${words[0][0]}${words[1][0]}`.toUpperCase();
  }
  return ingredient.code.slice(0, 2).toUpperCase();
}

function mapActiveFilterToParam(filter: AdminIngredientActiveFilter): boolean | null {
  if (filter === "active") return true;
  if (filter === "inactive") return false;
  return null;
}

function buildExtraUnitsList(ingredient: AdminIngredientResponse): string[] {
  const defaultLower = ingredient.defaultUnit.trim().toLowerCase();
  return ingredient.allowedUnits.filter(
    (unit) => unit.trim().toLowerCase() !== defaultLower,
  );
}

export function AdminIngredientsView() {
  const { user, reportBackendForbidden } = useAdminSession();
  const { pushToast } = useToast();

  const [searchInput, setSearchInput] = useState("");
  const [debouncedQuery, setDebouncedQuery] = useState("");
  const [groupFilter, setGroupFilter] = useState<string>("ALL");
  const [activeFilter, setActiveFilter] =
    useState<AdminIngredientActiveFilter>("all");
  const [sortOption, setSortOption] = useState<string>(DEFAULT_ADMIN_INGREDIENT_SORT);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_ADMIN_INGREDIENT_PAGE_SIZE);

  const [drawerState, setDrawerState] = useState<{
    isOpen: boolean;
    mode: "create" | "edit";
    ingredient: AdminIngredientResponse | null;
  }>({ isOpen: false, mode: "create", ingredient: null });

  const [deleteTarget, setDeleteTarget] =
    useState<AdminIngredientResponse | null>(null);
  const [deleteDialogError, setDeleteDialogError] =
    useState<MappedIngredientError | null>(null);
  const [togglingIngredientId, setTogglingIngredientId] = useState<
    string | null
  >(null);
  const [actionBannerError, setActionBannerError] =
    useState<MappedIngredientError | null>(null);

  const createTriggerRef = useRef<HTMLButtonElement | null>(null);
  const activeDrawerTriggerRef = useRef<HTMLElement | null>(null);
  const deleteTriggerRef = useRef<HTMLElement | null>(null);

  const searchEvaluation = evaluateIngredientSearchInput(searchInput);

  useEffect(() => {
    const evaluated = evaluateIngredientSearchInput(searchInput);
    if (evaluated.status === "too_short" || evaluated.status === "too_long") {
      // Critical pg_trgm/Backend contract guard: never issue API requests when 1 char or >100 chars.
      return;
    }

    const nextValidQuery = evaluated.query;
    const timer = setTimeout(() => {
      if (nextValidQuery !== debouncedQuery) {
        setDebouncedQuery(nextValidQuery);
        setPage(0);
      }
    }, SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [debouncedQuery, searchInput]);

  const activeBoolParam = mapActiveFilterToParam(activeFilter);
  const groupParam = groupFilter === "ALL" ? null : groupFilter;
  const pgTrgmActive = isIngredientPgTrgmMode(debouncedQuery, activeBoolParam);

  const listQuery = useAdminIngredientsQuery({
    userId: user.id,
    params: {
      q: debouncedQuery,
      ingredientGroup: groupParam,
      active: activeBoolParam,
      page,
      size: pageSize,
      sort: sortOption,
    },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const toggleStatusMutation = useToggleAdminIngredientStatusMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });
  const softDeleteMutation = useSoftDeleteAdminIngredientMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const rows = listQuery.data?.items ?? [];
  const meta = listQuery.data?.meta ?? null;
  const isFiltered = Boolean(
    debouncedQuery ||
      searchInput.trim() ||
      groupFilter !== "ALL" ||
      activeFilter !== "all" ||
      sortOption !== DEFAULT_ADMIN_INGREDIENT_SORT,
  );

  const handleOpenCreateDrawer = () => {
    activeDrawerTriggerRef.current = createTriggerRef.current;
    setActionBannerError(null);
    setDrawerState({ isOpen: true, mode: "create", ingredient: null });
  };

  const handleOpenEditDrawer = (
    ingredient: AdminIngredientResponse,
    triggerEl: HTMLElement,
  ) => {
    activeDrawerTriggerRef.current = triggerEl;
    setActionBannerError(null);
    setDrawerState({ isOpen: true, mode: "edit", ingredient });
  };

  const handleOpenDeleteDialog = (
    ingredient: AdminIngredientResponse,
    triggerEl: HTMLElement,
  ) => {
    deleteTriggerRef.current = triggerEl;
    setDeleteDialogError(null);
    setDeleteTarget(ingredient);
  };

  const handleToggleStatus = async (
    ingredient: AdminIngredientResponse,
    nextActive: boolean,
  ) => {
    setActionBannerError(null);
    setTogglingIngredientId(ingredient.id);
    try {
      const updated = await toggleStatusMutation.mutateAsync({
        id: ingredient.id,
        active: nextActive,
      });
      pushToast({
        tone: "success",
        title: updated.active
          ? "Đã bật hiển thị nguyên liệu"
          : "Đã ẩn nguyên liệu",
        message: `${updated.name} (${updated.code}) hiện đang ${updated.active ? "hiển thị" : "tạm ẩn"}.`,
      });
    } catch (err) {
      setActionBannerError(mapAdminIngredientError(err));
    } finally {
      setTogglingIngredientId(null);
    }
  };

  const handleConfirmSoftDelete = async () => {
    if (!deleteTarget) return;
    setDeleteDialogError(null);
    try {
      await softDeleteMutation.mutateAsync(deleteTarget.id);
      const removedName = deleteTarget.name;
      const removedCode = deleteTarget.code;
      setDeleteTarget(null);
      setDeleteDialogError(null);
      pushToast({
        tone: "success",
        title: "Đã xóa mềm nguyên liệu",
        message: `${removedName} (${removedCode}) đã được xóa mềm và giải phóng mã/tên chuẩn hóa.`,
      });
    } catch (err) {
      setDeleteDialogError(mapAdminIngredientError(err));
    }
  };

  const handleDeactivateInUseIngredient = async () => {
    if (!deleteTarget) return;
    try {
      const updated = await toggleStatusMutation.mutateAsync({
        id: deleteTarget.id,
        active: false,
      });
      setDeleteTarget(null);
      setDeleteDialogError(null);
      pushToast({
        tone: "success",
        title: "Đã ẩn nguyên liệu",
        message: `${updated.name} (${updated.code}) hiện đang tạm ẩn.`,
      });
    } catch (err) {
      setDeleteDialogError(mapAdminIngredientError(err));
    }
  };

  const handleResetFilters = () => {
    setSearchInput("");
    setDebouncedQuery("");
    setGroupFilter("ALL");
    setActiveFilter("all");
    setSortOption(DEFAULT_ADMIN_INGREDIENT_SORT);
    setPage(0);
  };

  const mappedListError = listQuery.isError
    ? mapAdminIngredientError(listQuery.error)
    : null;

  const columns: AdminDataTableColumn<AdminIngredientResponse>[] = [
    {
      key: "ingredient",
      header: "Nguyên liệu",
      headerClassName: "min-w-[210px]",
      renderCell: (row) => (
        <div className="flex items-center gap-2.5">
          {row.imageUrl ? (
            <CloudinaryImage
              src={row.imageUrl}
              alt={row.name}
              aspectRatio="1/1"
              width={40}
              height={40}
              fallbackLabel={getIngredientInitials(row)}
              containerClassName="h-10 w-10 shrink-0"
            />
          ) : (
            <span
              aria-hidden="true"
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-xs font-bold text-text-primary"
            >
              {getIngredientInitials(row)}
            </span>
          )}
          <div className="min-w-0 max-w-[230px]">
            <p className="truncate font-semibold text-text-primary">{row.name}</p>
            <p
              title={`normalizedName: ${row.normalizedName}`}
              className="truncate font-mono text-[11px] text-text-muted"
            >
              {row.normalizedName}
            </p>
            {row.aliases && row.aliases.length > 0 && (
              <div
                className="mt-1 flex flex-wrap items-center gap-1"
                title={`Tên đồng nghĩa: ${row.aliases.join(", ")}`}
              >
                {row.aliases.slice(0, 2).map((alias) => (
                  <span
                    key={alias}
                    className="inline-flex items-center rounded-full border border-border bg-surface-tint px-1.5 py-0.5 text-[10px] font-medium text-text-secondary"
                  >
                    {alias}
                  </span>
                ))}
                {row.aliases.length > 2 && (
                  <span className="inline-flex items-center rounded-full border border-border bg-surface px-1.5 py-0.5 text-[10px] font-semibold text-text-muted tabular-nums">
                    +{row.aliases.length - 2}
                  </span>
                )}
              </div>
            )}
          </div>
        </div>
      ),
    },
    {
      key: "code",
      header: "Mã (Code)",
      renderCell: (row) => (
        <code className="inline-block max-w-[140px] truncate rounded border border-border bg-surface-tint px-2 py-0.5 font-mono text-xs font-semibold text-text-primary">
          {row.code}
        </code>
      ),
    },
    {
      key: "group",
      header: "Nhóm",
      cellClassName: "whitespace-nowrap",
      renderCell: (row) => {
        const groupInfo = getIngredientGroupDisplay(row.ingredientGroup);
        return (
          <Badge variant={groupInfo.badgeVariant} title={groupInfo.code}>
            {groupInfo.label}
          </Badge>
        );
      },
    },
    {
      key: "units",
      header: "Đơn vị tính",
      headerClassName: "min-w-[175px]",
      renderCell: (row) => {
        const extraUnits = buildExtraUnitsList(row);
        const visibleExtras = extraUnits.slice(0, 2);
        const hiddenCount = extraUnits.length - visibleExtras.length;
        return (
          <div
            className="flex max-w-[215px] flex-wrap items-center gap-1"
            title={`Mặc định: ${row.defaultUnit}. Cho phép: ${row.allowedUnits.join(", ")}`}
          >
            <span className="inline-flex items-center gap-1 rounded-full border border-sage/45 bg-sage-tint px-2 py-0.5 text-xs font-semibold text-sage-ink">
              <span>{row.defaultUnit}</span>
            </span>
            {visibleExtras.map((unit) => (
              <span
                key={unit}
                className="inline-flex items-center rounded-full border border-border bg-surface px-2 py-0.5 text-[11px] font-medium text-text-muted"
              >
                {unit}
              </span>
            ))}
            {hiddenCount > 0 && (
              <span className="inline-flex items-center rounded-full border border-border bg-surface-tint px-1.5 py-0.5 text-[11px] font-semibold text-text-secondary tabular-nums">
                +{hiddenCount}
              </span>
            )}
          </div>
        );
      },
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
      key: "actions",
      header: "Thao tác",
      align: "right",
      cellClassName: "whitespace-nowrap",
      renderCell: (row) => {
        const isRowToggling = togglingIngredientId === row.id;
        return (
          <div className="inline-flex items-center justify-end gap-1.5">
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 px-2.5"
              aria-label={`Sửa nguyên liệu ${row.name}`}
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
              aria-label={`${row.active ? "Ẩn" : "Hiện"} nguyên liệu ${row.name}`}
              onClick={() => void handleToggleStatus(row, !row.active)}
            >
              {row.active ? "Ẩn" : "Hiện"}
            </Button>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              className="min-h-11 border border-danger/25 px-2.5 text-danger-ink hover:bg-danger-tint"
              aria-label={`Xóa mềm nguyên liệu ${row.name}`}
              onClick={(event) => handleOpenDeleteDialog(row, event.currentTarget)}
            >
              Xóa mềm
            </Button>
          </div>
        );
      },
    },
  ];

  const renderIngredientCard = (row: AdminIngredientResponse) => {
    const parts = formatDateParts(row.updatedAt);
    const groupInfo = getIngredientGroupDisplay(row.ingredientGroup);
    const extraUnits = buildExtraUnitsList(row);
    const isRowToggling = togglingIngredientId === row.id;

    return (
      <article className="flex flex-col justify-between gap-3.5 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
        <div className="space-y-3">
          <div className="flex items-start justify-between gap-2.5">
            <div className="flex min-w-0 items-center gap-3">
              {row.imageUrl ? (
                <CloudinaryImage
                  src={row.imageUrl}
                  alt={row.name}
                  aspectRatio="1/1"
                  width={44}
                  height={44}
                  fallbackLabel={getIngredientInitials(row)}
                  containerClassName="h-11 w-11 shrink-0"
                />
              ) : (
                <span
                  aria-hidden="true"
                  className="flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface text-xs font-bold text-text-primary"
                >
                  {getIngredientInitials(row)}
                </span>
              )}
              <div className="min-w-0">
                <h2 className="truncate font-serif text-base font-bold text-text-primary">
                  {row.name}
                </h2>
                <p className="truncate font-mono text-[11px] text-text-muted">
                  {row.normalizedName}
                </p>
              </div>
            </div>

            <StatusBadge
              status={row.active ? "PUBLISHED" : "DRAFT"}
              label={row.active ? "Hiển thị" : "Đang ẩn"}
            />
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <code className="inline-block rounded border border-border bg-surface px-2 py-0.5 font-mono text-[11px] font-semibold text-text-primary">
              {row.code}
            </code>
            <Badge variant={groupInfo.badgeVariant}>{groupInfo.label}</Badge>
          </div>

          {row.aliases && row.aliases.length > 0 && (
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="text-[11px] font-semibold text-text-muted">
                Tên khác:
              </span>
              {row.aliases.map((alias) => (
                <span
                  key={alias}
                  className="inline-flex items-center rounded-full border border-border bg-surface px-2 py-0.5 text-xs text-text-secondary"
                >
                  {alias}
                </span>
              ))}
            </div>
          )}

          <div className="space-y-1.5 rounded-[var(--radius-control)] border border-border bg-surface p-2.5">
            <p className="text-[11px] font-bold tracking-wider uppercase text-text-secondary">
              Đơn vị tính
            </p>
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="inline-flex items-center gap-1 rounded-full border border-sage/45 bg-sage-tint px-2.5 py-0.5 text-xs font-semibold text-sage-ink">
                <span>{row.defaultUnit}</span>
                <span className="text-[10px] font-bold uppercase opacity-80">
                  · Mặc định
                </span>
              </span>
              {extraUnits.map((unit) => (
                <span
                  key={unit}
                  className="inline-flex items-center rounded-full border border-border bg-surface-tint px-2 py-0.5 text-xs text-text-muted"
                >
                  {unit}
                </span>
              ))}
            </div>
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
            aria-label={`Sửa nguyên liệu ${row.name}`}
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
            aria-label={`${row.active ? "Ẩn" : "Hiện"} nguyên liệu ${row.name}`}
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
            aria-label={`Xóa mềm nguyên liệu ${row.name}`}
            onClick={(event) => handleOpenDeleteDialog(row, event.currentTarget)}
          >
            Xóa mềm
          </Button>
        </div>
      </article>
    );
  };

  const sortSelectOptions = pgTrgmActive
    ? [
        {
          value: PG_TRGM_SENTINEL_SORT,
          label: "Độ khớp tìm kiếm (pg_trgm)",
        },
        ...ADMIN_INGREDIENT_SORT_OPTIONS.map((opt) => ({
          value: opt.value,
          label: opt.label,
        })),
      ]
    : ADMIN_INGREDIENT_SORT_OPTIONS.map((opt) => ({
        value: opt.value,
        label: opt.label,
      }));

  const searchMessageId = "ingredient-search-guard-message";

  return (
    <div className="space-y-5">
      {/* Header */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="typo-section text-sage-ink">
            Admin Catalog • /api/v1/admin/ingredients
          </p>
          <Heading variant="h1" as="h1" className="mt-1">
            Nguyên liệu chuẩn
          </Heading>
          <Text variant="body-sm" className="mt-1 max-w-2xl text-text-muted">
            Từ điển nguyên liệu chuẩn hóa phục vụ công thức, định lượng theo
            đơn vị cho phép và tìm kiếm tiếng Việt không dấu{" "}
            <code className="font-mono text-xs font-semibold">pg_trgm</code>.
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
            Tạo nguyên liệu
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
          <div className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-[minmax(0,1.4fr)_minmax(185px,0.85fr)_minmax(160px,0.75fr)_minmax(195px,0.9fr)_auto] xl:items-start">
            <div className="flex flex-col gap-1.5 md:col-span-2 xl:col-span-1">
              <label
                htmlFor="ingredient-search-input"
                className="text-xs font-bold tracking-wider uppercase text-text-muted"
              >
                Từ khóa tìm kiếm
              </label>
              <SearchInput
                id="ingredient-search-input"
                placeholder="Tìm theo tên hoặc mã (tối thiểu 2 ký tự)..."
                invalid={searchEvaluation.status === "too_long"}
                aria-invalid={searchEvaluation.status === "too_long" || undefined}
                aria-describedby={
                  searchEvaluation.status === "too_short" ||
                  searchEvaluation.status === "too_long"
                    ? searchMessageId
                    : undefined
                }
                value={searchInput}
                onChange={(event) => setSearchInput(event.target.value)}
                onClear={() => {
                  setSearchInput("");
                  setDebouncedQuery("");
                  setPage(0);
                }}
              />
              {searchEvaluation.status === "too_short" && (
                <p
                  id={searchMessageId}
                  role="status"
                  aria-live="polite"
                  className="text-xs font-medium text-terracotta-ink"
                >
                  {searchEvaluation.hintMessage}
                  {debouncedQuery
                    ? " Đang tạm giữ kết quả hiện tại và không gửi từ khóa 1 ký tự."
                    : ""}
                </p>
              )}
              {searchEvaluation.status === "too_long" && (
                <p
                  id={searchMessageId}
                  role="alert"
                  className="text-xs font-medium text-danger-ink"
                >
                  {searchEvaluation.errorMessage}
                </p>
              )}
            </div>

            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="ingredient-group-filter"
                className="text-xs font-bold tracking-wider uppercase text-text-muted"
              >
                Nhóm nguyên liệu
              </label>
              <Select
                id="ingredient-group-filter"
                value={groupFilter}
                onChange={(event) => {
                  setGroupFilter(event.target.value);
                  setPage(0);
                }}
                options={[
                  { value: "ALL", label: "Tất cả 12 nhóm" },
                  ...INGREDIENT_GROUPS.map((group) => ({
                    value: group,
                    label:
                      INGREDIENT_GROUP_META[group as CanonicalIngredientGroup]
                        .label,
                  })),
                ]}
              />
            </div>

            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="ingredient-active-filter"
                className="text-xs font-bold tracking-wider uppercase text-text-muted"
              >
                Trạng thái
              </label>
              <Select
                id="ingredient-active-filter"
                value={activeFilter}
                onChange={(event) => {
                  setActiveFilter(
                    event.target.value as AdminIngredientActiveFilter,
                  );
                  setPage(0);
                }}
                options={[
                  { value: "all", label: "Tất cả (bật & ẩn)" },
                  { value: "active", label: "Đang hiển thị" },
                  { value: "inactive", label: "Đã tắt (ẩn)" },
                ]}
              />
            </div>

            <div className="flex flex-col gap-1.5">
              <label
                htmlFor="ingredient-sort-select"
                className="text-xs font-bold tracking-wider uppercase text-text-muted"
              >
                Sắp xếp
              </label>
              <Select
                id="ingredient-sort-select"
                disabled={pgTrgmActive}
                aria-describedby={pgTrgmActive ? "pg-trgm-sort-note" : undefined}
                value={pgTrgmActive ? PG_TRGM_SENTINEL_SORT : sortOption}
                onChange={(event) => {
                  if (event.target.value !== PG_TRGM_SENTINEL_SORT) {
                    setSortOption(event.target.value);
                    setPage(0);
                  }
                }}
                options={sortSelectOptions}
              />
            </div>

            <div className="flex flex-col justify-end xl:pt-5.5">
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

          {pgTrgmActive ? (
            <div
              id="pg-trgm-sort-note"
              role="status"
              className="flex flex-wrap items-center gap-2 rounded-[var(--radius-control)] border border-sage/35 bg-sage-tint px-3 py-2 text-xs text-sage-ink"
            >
              <Sparkles className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              <span>
                Đang áp dụng xếp hạng <strong>Độ khớp tìm kiếm (pg_trgm)</strong>{" "}
                cho từ khóa{" "}
                <code className="rounded bg-surface px-1.5 py-0.5 font-mono font-semibold text-text-primary">
                  {debouncedQuery}
                </code>
                . Bộ chọn sắp xếp thông thường tự động khóa và mở lại khi xóa từ khóa hoặc chuyển Trạng thái sang &quot;Đã tắt (ẩn)&quot;.
              </span>
            </div>
          ) : (
            <p className="text-xs text-text-muted">
              Danh sách chỉ hiển thị bản ghi chưa xóa mềm. Các thao tác tách biệt
              rõ: Sửa toàn phần (<code className="font-mono font-semibold">PUT</code>),
              Bật/Tắt (<code className="font-mono font-semibold">PATCH /status</code>),
              Xóa mềm (<code className="font-mono font-semibold">DELETE</code>).
            </p>
          )}
        </CardContent>
      </Card>

      {/* Responsive Data Table / Cards */}
      <AdminDataTable
        rows={rows}
        getRowKey={(row) => row.id}
        columns={columns}
        renderCard={renderIngredientCard}
        ariaLabel="Bảng quản lý nguyên liệu chuẩn"
        isLoading={listQuery.isLoading}
        loadingLabel="Đang tải danh sách nguyên liệu chuẩn"
        errorTitle={mappedListError?.title}
        errorMessage={mappedListError?.message ?? null}
        onRetry={() => void listQuery.refetch()}
        isFetching={listQuery.isFetching}
        meta={meta}
        itemUnitLabel="nguyên liệu chưa xóa"
        onPageChange={(nextPage) => setPage(nextPage)}
        onPageSizeChange={(nextSize) => {
          setPageSize(nextSize);
          setPage(0);
        }}
        emptyState={
          <EmptyState
            icon={<Sprout className="h-5 w-5" />}
            title={
              isFiltered
                ? "Không tìm thấy nguyên liệu phù hợp"
                : "Chưa có nguyên liệu chuẩn nào"
            }
            description={
              isFiltered
                ? "Thử đổi từ khóa tìm kiếm, nhóm nguyên liệu hoặc đặt lại bộ lọc trạng thái."
                : "Hãy tạo nguyên liệu chuẩn đầu tiên để xây dựng từ điển định lượng công thức cho Cookly."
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
                  Tạo nguyên liệu đầu tiên
                </Button>
              )
            }
          />
        }
      />

      {/* Create / Edit Ingredient Drawer */}
      <IngredientFormDrawer
        isOpen={drawerState.isOpen}
        mode={drawerState.mode}
        userId={user.id}
        initialIngredient={drawerState.ingredient}
        returnFocusRef={activeDrawerTriggerRef}
        onForbidden={reportBackendForbidden}
        onClose={() =>
          setDrawerState((prev) => ({ ...prev, isOpen: false }))
        }
      />

      {/* Soft Delete ConfirmDialog + 409 INGREDIENT_IN_USE handling */}
      <ConfirmDialog
        isOpen={Boolean(deleteTarget)}
        title="Xác nhận xóa mềm nguyên liệu"
        description={
          deleteTarget
            ? `Bạn sắp xóa mềm nguyên liệu "${deleteTarget.name}" (${deleteTarget.code}).`
            : undefined
        }
        confirmLabel="Xác nhận xóa mềm"
        confirmLoadingLabel="Đang xóa..."
        cancelLabel="Đóng"
        tone="danger"
        role="alertdialog"
        isConfirming={softDeleteMutation.isPending || toggleStatusMutation.isPending}
        confirmDisabled={deleteDialogError?.kind === "INGREDIENT_IN_USE"}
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
                <strong>giải phóng mã &amp; normalizedName</strong> để có thể tái
                sử dụng sau này.
              </li>
              <li>
                Hệ thống hiện <strong>không hỗ trợ Khôi phục (Restore)</strong>{" "}
                sau khi xóa mềm.
              </li>
            </ul>
          </div>

          {deleteDialogError && (
            <FeedbackBanner
              tone="error"
              title={deleteDialogError.title}
              message={deleteDialogError.message}
              action={
                deleteDialogError.kind === "INGREDIENT_IN_USE" &&
                deleteTarget?.active ? (
                  <Button
                    type="button"
                    variant="secondary"
                    size="sm"
                    disabled={toggleStatusMutation.isPending}
                    isLoading={toggleStatusMutation.isPending}
                    loadingLabel="Đang ẩn..."
                    onClick={() => void handleDeactivateInUseIngredient()}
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
