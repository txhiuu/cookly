"use client";

import {
  Archive,
  ArchiveRestore,
  BookOpen,
  ChevronDown,
  ClipboardCheck,
  Eye,
  Filter,
  Pencil,
  Plus,
  RefreshCw,
  RotateCcw,
} from "lucide-react";
import Link from "next/link";
import { useEffect, useMemo, useRef, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { EmptyState } from "@/components/ui/empty-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Input } from "@/components/ui/input";
import { SearchInput } from "@/components/ui/search-input";
import { Select } from "@/components/ui/select";
import { useToast } from "@/components/ui/toast";
import { Heading, Text } from "@/components/ui/typography";
import {
  ADMIN_RECIPE_SEARCH_MAX_LENGTH,
  DEFAULT_ADMIN_RECIPE_PAGE_SIZE,
  DEFAULT_ADMIN_RECIPE_SORT,
  mapAdminRecipeError,
  sanitizeAdminRecipeKeyword,
  type MappedAdminRecipeError,
} from "@/features/admin/admin-recipes-api";
import {
  ADMIN_RECIPE_DIFFICULTY_OPTIONS,
  ADMIN_RECIPE_SORT_OPTIONS,
  ADMIN_RECIPE_SOURCE_OPTIONS,
  ADMIN_RECIPE_STATUS_OPTIONS,
  type AdminRecipeStatus,
  type AdminRecipeSummaryResponse,
} from "@/features/admin/types";
import { useAdminCategoriesQuery } from "@/features/admin/use-admin-categories-query";
import {
  useAdminRecipesQuery,
  useArchiveAdminRecipeMutation,
  useRestoreAdminRecipeMutation,
  useUnarchiveAdminRecipeMutation,
} from "@/features/admin/use-admin-recipes-query";
import type {
  RecipeDifficulty,
  RecipeSourceType,
} from "@/features/recipes/types";
import { cn } from "@/lib/cn";
import { useAdminSession } from "./AdminAccessGate";
import { AdminDataTable, type AdminDataTableColumn } from "./AdminDataTable";
import {
  AdminRecipeStatusBadges,
  formatAdminRecipeDateParts,
  getRecipeDifficultyLabel,
  getRecipeSourceLabel,
  getRecipeStatusLabel,
  useAccessibleAnnouncer,
} from "./admin-recipe-ui";
import { ConfirmDialog } from "./ConfirmDialog";

const SEARCH_DEBOUNCE_MS = 300;
const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

type LifecycleModalAction =
  | { kind: "archive"; recipe: AdminRecipeSummaryResponse }
  | { kind: "unarchive"; recipe: AdminRecipeSummaryResponse }
  | { kind: "restore"; recipe: AdminRecipeSummaryResponse };

function parseNonNegativeIntInput(raw: string): number | null {
  const trimmed = raw.trim();
  if (!trimmed || !/^\d+$/.test(trimmed)) {
    return null;
  }
  const parsed = Number.parseInt(trimmed, 10);
  return Number.isSafeInteger(parsed) && parsed >= 0 ? parsed : null;
}

export interface AdminRecipesViewProps {
  initialAuthorId?: string | null;
}

export function AdminRecipesView({
  initialAuthorId = null,
}: AdminRecipesViewProps) {
  const { user, reportBackendForbidden } = useAdminSession();
  const { pushToast } = useToast();
  const { announcement, announce, hasSharedLiveRegion } =
    useAccessibleAnnouncer();

  const [searchInput, setSearchInput] = useState("");
  const [debouncedQuery, setDebouncedQuery] = useState("");
  const [statusFilter, setStatusFilter] = useState<string>("ALL");
  const [sourceFilter, setSourceFilter] = useState<string>("ALL");
  const [categoryFilter, setCategoryFilter] = useState<string>("ALL");
  const [difficultyFilter, setDifficultyFilter] = useState<string>("ALL");
  const [maxCookTimeInput, setMaxCookTimeInput] = useState("");
  const [maxCaloriesInput, setMaxCaloriesInput] = useState("");
  const [tagInput, setTagInput] = useState("");
  const [debouncedTag, setDebouncedTag] = useState("");
  const [authorFilterId, setAuthorFilterId] = useState<string | null>(
    initialAuthorId && UUID_PATTERN.test(initialAuthorId.trim())
      ? initialAuthorId.trim()
      : null,
  );
  const [includeDeleted, setIncludeDeleted] = useState(false);
  const [sortOption, setSortOption] = useState<string>(DEFAULT_ADMIN_RECIPE_SORT);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_ADMIN_RECIPE_PAGE_SIZE);
  const [mobileFiltersExpanded, setMobileFiltersExpanded] = useState(false);

  const [lifecycleModal, setLifecycleModal] =
    useState<LifecycleModalAction | null>(null);
  const [dialogError, setDialogError] = useState<MappedAdminRecipeError | null>(
    null,
  );
  const [actionBannerError, setActionBannerError] =
    useState<MappedAdminRecipeError | null>(null);

  const dialogTriggerRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    const trimmed = sanitizeAdminRecipeKeyword(searchInput);
    const timer = setTimeout(() => {
      if (trimmed !== debouncedQuery) {
        setDebouncedQuery(trimmed);
        setPage(0);
      }
    }, SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [debouncedQuery, searchInput]);

  useEffect(() => {
    const trimmed = sanitizeAdminRecipeKeyword(tagInput);
    const timer = setTimeout(() => {
      if (trimmed !== debouncedTag) {
        setDebouncedTag(trimmed);
        setPage(0);
      }
    }, SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [debouncedTag, tagInput]);

  const parsedMaxCookTime = useMemo(
    () => parseNonNegativeIntInput(maxCookTimeInput),
    [maxCookTimeInput],
  );
  const parsedMaxCalories = useMemo(
    () => parseNonNegativeIntInput(maxCaloriesInput),
    [maxCaloriesInput],
  );

  const categoriesLookupQuery = useAdminCategoriesQuery({
    userId: user.id,
    params: {
      page: 0,
      size: 100,
      sort: "sortOrder,asc",
    },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const listQuery = useAdminRecipesQuery({
    userId: user.id,
    params: {
      q: debouncedQuery,
      status:
        statusFilter === "ALL" ? null : (statusFilter as AdminRecipeStatus),
      sourceType:
        sourceFilter === "ALL" ? null : (sourceFilter as RecipeSourceType),
      category: categoryFilter === "ALL" ? null : categoryFilter,
      difficulty:
        difficultyFilter === "ALL"
          ? null
          : (difficultyFilter as RecipeDifficulty),
      maxCookTime: parsedMaxCookTime,
      maxCalories: parsedMaxCalories,
      tag: debouncedTag || null,
      authorId: authorFilterId,
      includeDeleted,
      page,
      size: pageSize,
      sort: sortOption,
    },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const archiveMutation = useArchiveAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });
  const unarchiveMutation = useUnarchiveAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });
  const restoreMutation = useRestoreAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const isMutatingLifecycle =
    archiveMutation.isPending ||
    unarchiveMutation.isPending ||
    restoreMutation.isPending;

  const hasActiveFilters = Boolean(
    debouncedQuery ||
      statusFilter !== "ALL" ||
      sourceFilter !== "ALL" ||
      categoryFilter !== "ALL" ||
      difficultyFilter !== "ALL" ||
      parsedMaxCookTime !== null ||
      parsedMaxCalories !== null ||
      debouncedTag ||
      authorFilterId ||
      includeDeleted ||
      sortOption !== DEFAULT_ADMIN_RECIPE_SORT,
  );

  const resetFilters = () => {
    setSearchInput("");
    setDebouncedQuery("");
    setStatusFilter("ALL");
    setSourceFilter("ALL");
    setCategoryFilter("ALL");
    setDifficultyFilter("ALL");
    setMaxCookTimeInput("");
    setMaxCaloriesInput("");
    setTagInput("");
    setDebouncedTag("");
    setAuthorFilterId(null);
    setIncludeDeleted(false);
    setSortOption(DEFAULT_ADMIN_RECIPE_SORT);
    setPage(0);
    setActionBannerError(null);
    announce("Đã đặt lại toàn bộ bộ lọc danh sách công thức.");
  };

  const openLifecycleDialog = (
    action: LifecycleModalAction,
    triggerEl: HTMLElement,
  ) => {
    dialogTriggerRef.current = triggerEl;
    setDialogError(null);
    setActionBannerError(null);
    setLifecycleModal(action);
  };

  const handleConfirmLifecycle = async () => {
    if (!lifecycleModal) {
      return;
    }
    setDialogError(null);
    const { kind, recipe } = lifecycleModal;
    try {
      if (kind === "archive") {
        await archiveMutation.mutateAsync(recipe.id);
        const msg = `Đã lưu trữ công thức "${recipe.title}". Công thức đã ẩn khỏi trang công khai.`;
        pushToast({ title: "Lưu trữ thành công", message: msg, tone: "success" });
        announce(msg);
      } else if (kind === "unarchive") {
        await unarchiveMutation.mutateAsync(recipe.id);
        const msg = `Đã bỏ lưu trữ công thức "${recipe.title}". Trạng thái hiện tại là Bản nháp (DRAFT).`;
        pushToast({
          title: "Đã đưa về Bản nháp",
          message: msg,
          tone: "success",
        });
        announce(msg);
      } else {
        await restoreMutation.mutateAsync(recipe.id);
        const msg = `Đã khôi phục công thức "${recipe.title}" về trạng thái Bản nháp (DRAFT).`;
        pushToast({
          title: "Khôi phục thành công",
          message: msg,
          tone: "success",
        });
        announce(msg);
      }
      setLifecycleModal(null);
    } catch (err) {
      const mapped = mapAdminRecipeError(err);
      setDialogError(mapped);
      if (mapped.kind === "FORBIDDEN") {
        setLifecycleModal(null);
      }
    }
  };

  const listError = listQuery.isError
    ? mapAdminRecipeError(listQuery.error)
    : null;
  const rows = listQuery.data?.items ?? [];
  const meta = listQuery.data?.meta ?? null;
  const categoryOptions = categoriesLookupQuery.data?.items ?? [];

  const renderRowActions = (row: AdminRecipeSummaryResponse, compact = false) => (
    <div
      className={cn(
        "flex flex-wrap items-center gap-1.5",
        !compact && "justify-end",
      )}
    >
      {row.deleted ? (
        <Button
          type="button"
          variant="outline"
          size="sm"
          className="min-h-11 whitespace-nowrap"
          aria-label={`Khôi phục ${row.title} về Bản nháp`}
          leftIcon={<RotateCcw className="h-3.5 w-3.5" />}
          onClick={(e) =>
            openLifecycleDialog(
              { kind: "restore", recipe: row },
              e.currentTarget,
            )
          }
        >
          Khôi phục
        </Button>
      ) : (
        <>
          <Link
            href={`/admin/recipes/${row.id}`}
            aria-label={`Xem ${row.title}`}
            className={buttonVariants({
              variant: "outline",
              size: "sm",
              className: "min-h-11 whitespace-nowrap",
            })}
          >
            <Eye className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Xem</span>
          </Link>
          <Link
            href={`/admin/recipes/${row.id}/edit`}
            aria-label={`Sửa ${row.title}`}
            className={buttonVariants({
              variant: "outline",
              size: "sm",
              className: "min-h-11 whitespace-nowrap",
            })}
          >
            <Pencil className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Sửa</span>
          </Link>
          {row.status === "PENDING_REVIEW" && (
            <Link
              href={`/admin/recipes/review/${row.id}`}
              aria-label={`Kiểm duyệt ${row.title}`}
              className={buttonVariants({
                variant: "secondary",
                size: "sm",
                className: "min-h-11 whitespace-nowrap",
              })}
            >
              <ClipboardCheck className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Kiểm duyệt</span>
            </Link>
          )}
          {row.status === "PUBLISHED" && (
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 whitespace-nowrap"
              aria-label={`Lưu trữ ${row.title}`}
              leftIcon={<Archive className="h-3.5 w-3.5" />}
              onClick={(e) =>
                openLifecycleDialog(
                  { kind: "archive", recipe: row },
                  e.currentTarget,
                )
              }
            >
              Lưu trữ
            </Button>
          )}
          {row.status === "ARCHIVED" && (
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11 whitespace-nowrap"
              aria-label={`Bỏ lưu trữ ${row.title} về Bản nháp`}
              leftIcon={<ArchiveRestore className="h-3.5 w-3.5" />}
              onClick={(e) =>
                openLifecycleDialog(
                  { kind: "unarchive", recipe: row },
                  e.currentTarget,
                )
              }
            >
              Bỏ lưu trữ
            </Button>
          )}
        </>
      )}
    </div>
  );

  const columns: AdminDataTableColumn<AdminRecipeSummaryResponse>[] = [
    {
      key: "recipe",
      header: "Công thức",
      headerClassName: "w-[25%]",
      renderCell: (row) => (
        <div className="flex min-w-0 items-center gap-3">
          {row.coverImageUrl ? (
            <CloudinaryImage
              src={row.coverImageUrl}
              alt={row.title}
              width={48}
              height={48}
              className="h-11 w-11 shrink-0 rounded-[var(--radius-control)] border border-border object-cover"
            />
          ) : (
            <div
              aria-hidden="true"
              className="flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-text-muted"
            >
              <BookOpen className="h-4.5 w-4.5" />
            </div>
          )}
          <div className="min-w-0">
            {row.deleted ? (
              <p className="truncate font-semibold text-text-primary">
                {row.title}
              </p>
            ) : (
              <Link
                href={`/admin/recipes/${row.id}`}
                className="block truncate font-semibold text-text-primary hover:text-sage-ink hover:underline focus-visible:outline-2 focus-visible:outline-terracotta"
              >
                {row.title}
              </Link>
            )}
            <div className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-text-muted tabular-nums">
              <code className="rounded border border-border bg-surface-tint px-1.5 py-0.5 font-mono text-[11px] font-semibold text-text-primary">
                {row.recipeCode}
              </code>
              <span>v{row.version}</span>
            </div>
          </div>
        </div>
      ),
    },
    {
      key: "category",
      header: "Danh mục",
      headerClassName: "w-[13%]",
      renderCell: (row) => (
        <div className="min-w-0">
          <p className="truncate text-sm text-text-primary">
            {row.category?.name ?? "Chưa phân loại"}
          </p>
          <p className="text-xs text-text-muted">
            {getRecipeDifficultyLabel(row.difficulty)} •{" "}
            <span className="tabular-nums">{row.totalTimeMinutes} ph</span>
          </p>
        </div>
      ),
    },
    {
      key: "author",
      header: "Tác giả",
      headerClassName: "w-[13%]",
      renderCell: (row) => (
        <div className="min-w-0">
          <p className="truncate text-sm text-text-primary">
            {row.author?.fullName?.trim() ||
              row.author?.username?.trim() ||
              "Không rõ"}
          </p>
          {row.author?.id && (
            <button
              type="button"
              onClick={() => {
                setAuthorFilterId(row.author!.id);
                setPage(0);
              }}
              className="mt-0.5 inline-flex min-h-11 items-center text-xs font-medium text-sage-ink underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-terracotta"
            >
              Lọc cùng tác giả
            </button>
          )}
        </div>
      ),
    },
    {
      key: "source",
      header: "Nguồn",
      headerClassName: "w-[10%]",
      renderCell: (row) => (
        <Badge variant="outline">{getRecipeSourceLabel(row.sourceType)}</Badge>
      ),
    },
    {
      key: "status",
      header: "Trạng thái",
      headerClassName: "w-[14%]",
      renderCell: (row) => (
        <AdminRecipeStatusBadges status={row.status} deleted={row.deleted} />
      ),
    },
    {
      key: "updatedAt",
      header: "Cập nhật",
      headerClassName: "w-[11%]",
      renderCell: (row) => {
        const parts = formatAdminRecipeDateParts(row.updatedAt);
        return (
          <div className="text-xs tabular-nums">
            <p className="font-medium text-text-primary">{parts.date}</p>
            <p className="text-text-muted">{parts.time}</p>
          </div>
        );
      },
    },
    {
      key: "actions",
      header: "Thao tác",
      align: "right",
      headerClassName: "w-[20%]",
      renderCell: (row) => renderRowActions(row, false),
    },
  ];

  const renderDialogCopy = () => {
    if (!lifecycleModal) {
      return null;
    }
    const { kind, recipe } = lifecycleModal;
    if (kind === "archive") {
      return {
        title: "Lưu trữ công thức?",
        description: `Công thức "${recipe.title}" (${recipe.recipeCode}) sẽ chuyển từ Đã xuất bản sang Đã lưu trữ và ẩn khỏi khu vực công khai.`,
        confirmLabel: "Xác nhận lưu trữ",
        confirmLoadingLabel: "Đang lưu trữ...",
        tone: "warning" as const,
      };
    }
    if (kind === "unarchive") {
      return {
        title: "Bỏ lưu trữ về Bản nháp?",
        description: `Công thức "${recipe.title}" (${recipe.recipeCode}) sẽ quay về trạng thái Bản nháp (DRAFT), không tự động xuất bản lại.`,
        confirmLabel: "Đưa về Bản nháp",
        confirmLoadingLabel: "Đang xử lý...",
        tone: "neutral" as const,
      };
    }
    return {
      title: "Khôi phục công thức về Bản nháp?",
      description: `Công thức "${recipe.title}" (${recipe.recipeCode}) sẽ được khôi phục về Bản nháp (DRAFT). Backend từ chối nếu slug đã bị công thức khác dùng hoặc danh mục/nguyên liệu tham chiếu đã bị xóa mềm.`,
      confirmLabel: "Khôi phục về Bản nháp",
      confirmLoadingLabel: "Đang khôi phục...",
      tone: "neutral" as const,
    };
  };

  const modalCopy = renderDialogCopy();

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
      <div className="flex flex-col gap-4 md:flex-row md:items-end md:justify-between">
        <div>
          <p className="typo-section text-sage-ink">
            Nội dung • GET /api/v1/admin/recipes
          </p>
          <Heading variant="h1" as="h1" className="mt-1.5 text-text-primary">
            Quản lý công thức
          </Heading>
          <Text variant="body-sm" className="mt-1.5 max-w-2xl text-text-muted">
            Tạo mới, chỉnh sửa chi tiết, sắp xếp bước nấu và ảnh minh họa, hoặc
            lưu trữ / khôi phục công thức trên hệ thống Cookly.
          </Text>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <Button
            type="button"
            variant="outline"
            size="md"
            className="min-h-11"
            isLoading={listQuery.isFetching && !listQuery.isLoading}
            loadingLabel="Đang làm mới..."
            leftIcon={<RefreshCw className="h-4 w-4" />}
            onClick={() => void listQuery.refetch()}
          >
            Làm mới
          </Button>
          <Link
            href="/admin/recipes/review"
            className={buttonVariants({
              variant: "outline",
              size: "md",
              className: "min-h-11",
            })}
          >
            <ClipboardCheck className="h-4 w-4" aria-hidden="true" />
            <span>Hàng đợi duyệt</span>
          </Link>
          <Link
            href="/admin/recipes/new"
            className={buttonVariants({
              variant: "primary",
              size: "md",
              className: "min-h-11",
            })}
          >
            <Plus className="h-4 w-4" aria-hidden="true" />
            <span>Tạo công thức</span>
          </Link>
        </div>
      </div>

      {actionBannerError && (
        <FeedbackBanner
          tone="error"
          title={actionBannerError.title}
          message={`${actionBannerError.message} (${actionBannerError.errorCode})`}
        />
      )}

      {/* Search & Filters */}
      <Card variant="elevated">
        <CardContent className="space-y-4 p-4 sm:p-5">
          <div className="flex flex-col gap-3 md:hidden">
            <div className="flex items-center justify-between gap-2">
              <SearchInput
                id="admin-recipes-search-mobile"
                aria-label="Tìm kiếm công thức"
                value={searchInput}
                maxLength={ADMIN_RECIPE_SEARCH_MAX_LENGTH}
                placeholder="Tên, mã, slug, nguyên liệu..."
                onChange={(e) => setSearchInput(e.target.value)}
                onClear={() => setSearchInput("")}
                className="flex-1"
              />
              <Button
                type="button"
                variant="outline"
                size="md"
                className="min-h-11 shrink-0"
                aria-expanded={mobileFiltersExpanded}
                leftIcon={<Filter className="h-4 w-4" />}
                onClick={() => setMobileFiltersExpanded((prev) => !prev)}
              >
                Bộ lọc
              </Button>
            </div>
          </div>

          <div
            className={cn(
              "grid-cols-1 gap-3.5 sm:grid-cols-2 lg:grid-cols-5",
              mobileFiltersExpanded ? "grid" : "hidden md:grid",
            )}
          >
            <div className="hidden md:block lg:col-span-2">
              <label
                htmlFor="admin-recipes-search"
                className="mb-1.5 block text-xs font-semibold text-text-primary"
              >
                Tìm kiếm
              </label>
              <SearchInput
                id="admin-recipes-search"
                aria-label="Tìm kiếm công thức"
                value={searchInput}
                maxLength={ADMIN_RECIPE_SEARCH_MAX_LENGTH}
                placeholder="Tên món, mã công thức, slug, nguyên liệu..."
                onChange={(e) => setSearchInput(e.target.value)}
                onClear={() => setSearchInput("")}
              />
            </div>

            <div>
              <label
                htmlFor="admin-recipes-status-filter"
                className="mb-1.5 block text-xs font-semibold text-text-primary"
              >
                Trạng thái
              </label>
              <Select
                id="admin-recipes-status-filter"
                value={statusFilter}
                onChange={(e) => {
                  setStatusFilter(e.target.value);
                  setPage(0);
                }}
              >
                <option value="ALL">Tất cả trạng thái</option>
                {ADMIN_RECIPE_STATUS_OPTIONS.map((opt) => (
                  <option key={opt} value={opt}>
                    {getRecipeStatusLabel(opt)}
                  </option>
                ))}
              </Select>
            </div>

            <div>
              <label
                htmlFor="admin-recipes-source-filter"
                className="mb-1.5 block text-xs font-semibold text-text-primary"
              >
                Nguồn tạo
              </label>
              <Select
                id="admin-recipes-source-filter"
                value={sourceFilter}
                onChange={(e) => {
                  setSourceFilter(e.target.value);
                  setPage(0);
                }}
              >
                <option value="ALL">Tất cả nguồn</option>
                {ADMIN_RECIPE_SOURCE_OPTIONS.map((opt) => (
                  <option key={opt} value={opt}>
                    {getRecipeSourceLabel(opt)}
                  </option>
                ))}
              </Select>
            </div>

            <div>
              <label
                htmlFor="admin-recipes-sort"
                className="mb-1.5 block text-xs font-semibold text-text-primary"
              >
                Sắp xếp
              </label>
              <Select
                id="admin-recipes-sort"
                value={sortOption}
                onChange={(e) => {
                  setSortOption(e.target.value);
                  setPage(0);
                }}
              >
                {ADMIN_RECIPE_SORT_OPTIONS.map((opt) => (
                  <option key={opt.value} value={opt.value}>
                    {opt.label}
                  </option>
                ))}
              </Select>
            </div>
          </div>

          <details
            className={cn(
              "rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2",
              mobileFiltersExpanded ? "block" : "hidden md:block",
            )}
          >
            <summary className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-2 text-xs font-semibold text-text-primary">
              <span>Bộ lọc nâng cao (danh mục, độ khó, thời gian nấu, calo, tag)</span>
              <ChevronDown className="h-4 w-4 text-text-muted" aria-hidden="true" />
            </summary>
            <div className="grid grid-cols-1 gap-3.5 pb-2 pt-2 sm:grid-cols-2 lg:grid-cols-5">
              <div>
                <label
                  htmlFor="admin-recipes-category-filter"
                  className="mb-1.5 block text-xs font-semibold text-text-primary"
                >
                  Danh mục
                </label>
                <Select
                  id="admin-recipes-category-filter"
                  value={categoryFilter}
                  onChange={(e) => {
                    setCategoryFilter(e.target.value);
                    setPage(0);
                  }}
                >
                  <option value="ALL">Tất cả danh mục</option>
                  {categoryOptions.map((cat) => (
                    <option key={cat.id} value={cat.slug}>
                      {cat.name}
                      {!cat.active ? " (Đang ẩn)" : ""}
                    </option>
                  ))}
                </Select>
              </div>

              <div>
                <label
                  htmlFor="admin-recipes-difficulty-filter"
                  className="mb-1.5 block text-xs font-semibold text-text-primary"
                >
                  Độ khó
                </label>
                <Select
                  id="admin-recipes-difficulty-filter"
                  value={difficultyFilter}
                  onChange={(e) => {
                    setDifficultyFilter(e.target.value);
                    setPage(0);
                  }}
                >
                  <option value="ALL">Tất cả độ khó</option>
                  {ADMIN_RECIPE_DIFFICULTY_OPTIONS.map((opt) => (
                    <option key={opt} value={opt}>
                      {getRecipeDifficultyLabel(opt)}
                    </option>
                  ))}
                </Select>
              </div>

              <div>
                <label
                  htmlFor="admin-recipes-max-cook-time"
                  className="mb-1.5 block text-xs font-semibold text-text-primary"
                >
                  Thời gian nấu tối đa (phút)
                </label>
                <Input
                  id="admin-recipes-max-cook-time"
                  type="number"
                  min={0}
                  value={maxCookTimeInput}
                  placeholder="vd: 45"
                  onChange={(e) => {
                    setMaxCookTimeInput(e.target.value);
                    setPage(0);
                  }}
                />
              </div>

              <div>
                <label
                  htmlFor="admin-recipes-max-calories"
                  className="mb-1.5 block text-xs font-semibold text-text-primary"
                >
                  Calo tối đa / khẩu phần
                </label>
                <Input
                  id="admin-recipes-max-calories"
                  type="number"
                  min={0}
                  value={maxCaloriesInput}
                  placeholder="vd: 600"
                  onChange={(e) => {
                    setMaxCaloriesInput(e.target.value);
                    setPage(0);
                  }}
                />
              </div>

              <div>
                <label
                  htmlFor="admin-recipes-tag-filter"
                  className="mb-1.5 block text-xs font-semibold text-text-primary"
                >
                  Tag (tên hoặc slug)
                </label>
                <Input
                  id="admin-recipes-tag-filter"
                  type="text"
                  maxLength={ADMIN_RECIPE_SEARCH_MAX_LENGTH}
                  value={tagInput}
                  placeholder="vd: mon-viet"
                  onChange={(e) => setTagInput(e.target.value)}
                />
              </div>
            </div>
          </details>

          <div
            className={cn(
              "flex-wrap items-center justify-between gap-3 pt-1",
              mobileFiltersExpanded ? "flex" : "hidden md:flex",
            )}
          >
            <div className="flex flex-wrap items-center gap-3">
              <div className="min-h-11 flex items-center">
                <Checkbox
                  id="admin-recipes-include-deleted"
                  checked={includeDeleted}
                  onChange={(e) => {
                    setIncludeDeleted(e.target.checked);
                    setPage(0);
                  }}
                  label="Hiện cả công thức đã xóa mềm"
                />
              </div>

              {authorFilterId && (
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  onClick={() => {
                    setAuthorFilterId(null);
                    setPage(0);
                  }}
                >
                  Đang lọc theo tác giả • Bỏ lọc
                </Button>
              )}
            </div>

            {hasActiveFilters && (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                className="min-h-11"
                onClick={resetFilters}
              >
                Đặt lại bộ lọc
              </Button>
            )}
          </div>
        </CardContent>
      </Card>

      {/* Data Table & Responsive Cards */}
      <AdminDataTable
        rows={rows}
        getRowKey={(row) => row.id}
        columns={columns}
        ariaLabel="Bảng quản lý công thức Cookly"
        isLoading={listQuery.isLoading}
        loadingLabel="Đang tải danh sách công thức"
        errorTitle={listError?.title}
        errorMessage={
          listError
            ? `${listError.message} (${listError.errorCode})`
            : null
        }
        onRetry={() => void listQuery.refetch()}
        meta={meta}
        itemUnitLabel="công thức"
        pageSizeOptions={[10, 20, 50]}
        onPageChange={(nextPage) => setPage(nextPage)}
        onPageSizeChange={(nextSize) => {
          setPageSize(nextSize);
          setPage(0);
        }}
        isFetching={listQuery.isFetching}
        emptyState={
          hasActiveFilters ? (
            <EmptyState
              title="Không tìm thấy công thức phù hợp"
              description="Không có công thức nào khớp với điều kiện tìm kiếm hoặc bộ lọc hiện tại."
              action={
                <Button
                  type="button"
                  variant="outline"
                  className="min-h-11"
                  onClick={resetFilters}
                >
                  Xóa bộ lọc
                </Button>
              }
            />
          ) : (
            <EmptyState
              title="Chưa có công thức nào"
              description="Bắt đầu tạo công thức biên tập đầu tiên trên Cookly Admin Studio."
              action={
                <Link
                  href="/admin/recipes/new"
                  className={buttonVariants({
                    variant: "primary",
                    className: "min-h-11",
                  })}
                >
                  <Plus className="h-4 w-4" aria-hidden="true" />
                  <span>Tạo công thức đầu tiên</span>
                </Link>
              }
            />
          )
        }
        renderCard={(row) => {
          const parts = formatAdminRecipeDateParts(row.updatedAt);
          return (
            <article className="flex min-w-0 flex-col justify-between gap-3 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
              <div className="space-y-2.5">
                <div className="flex items-start gap-3">
                  {row.coverImageUrl ? (
                    <CloudinaryImage
                      src={row.coverImageUrl}
                      alt={row.title}
                      width={48}
                      height={48}
                      className="h-12 w-12 shrink-0 rounded-[var(--radius-control)] border border-border object-cover"
                    />
                  ) : (
                    <div
                      aria-hidden="true"
                      className="flex h-12 w-12 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface text-text-muted"
                    >
                      <BookOpen className="h-5 w-5" />
                    </div>
                  )}
                  <div className="min-w-0 flex-1">
                    {row.deleted ? (
                      <h3 className="font-semibold text-text-primary">
                        {row.title}
                      </h3>
                    ) : (
                      <Link
                        href={`/admin/recipes/${row.id}`}
                        className="block font-semibold text-text-primary hover:text-sage-ink hover:underline focus-visible:outline-2 focus-visible:outline-terracotta"
                      >
                        {row.title}
                      </Link>
                    )}
                    <div className="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-text-muted tabular-nums">
                      <code className="max-w-full break-all rounded border border-border bg-surface px-1.5 py-0.5 font-mono text-[11px] font-semibold text-text-primary">
                        {row.recipeCode}
                      </code>
                      <span>v{row.version}</span>
                    </div>
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-1.5">
                  <AdminRecipeStatusBadges
                    status={row.status}
                    deleted={row.deleted}
                  />
                  <Badge variant="outline">
                    {getRecipeSourceLabel(row.sourceType)}
                  </Badge>
                </div>

                <p className="text-xs text-text-muted">
                  {row.category?.name ?? "Chưa phân loại"} •{" "}
                  {row.author?.fullName?.trim() || "Không rõ tác giả"} • Cập nhật{" "}
                  <span className="tabular-nums">
                    {parts.date} {parts.time}
                  </span>
                </p>
              </div>

              {renderRowActions(row, true)}
            </article>
          );
        }}
      />

      {modalCopy && lifecycleModal && (
        <ConfirmDialog
          isOpen={true}
          title={modalCopy.title}
          description={modalCopy.description}
          confirmLabel={modalCopy.confirmLabel}
          confirmLoadingLabel={modalCopy.confirmLoadingLabel}
          cancelLabel="Hủy"
          tone={modalCopy.tone}
          isConfirming={isMutatingLifecycle}
          returnFocusRef={dialogTriggerRef}
          onCancel={() => {
            if (!isMutatingLifecycle) {
              setLifecycleModal(null);
              setDialogError(null);
            }
          }}
          onConfirm={() => void handleConfirmLifecycle()}
        >
          {dialogError && (
            <FeedbackBanner
              tone="error"
              title={dialogError.title}
              message={`${dialogError.message} (${dialogError.errorCode})`}
            />
          )}
        </ConfirmDialog>
      )}
    </div>
  );
}
