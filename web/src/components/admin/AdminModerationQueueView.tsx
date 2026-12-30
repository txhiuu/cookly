"use client";

import {
  BookOpen,
  ClipboardCheck,
  Eye,
  Filter,
  RefreshCw,
} from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import { AdminDataTable, type AdminDataTableColumn } from "@/components/admin/AdminDataTable";
import {
  AdminRecipeStatusBadges,
  formatAdminRecipeDateParts,
  getRecipeDifficultyLabel,
  getRecipeSourceLabel,
} from "@/components/admin/admin-recipe-ui";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { EmptyState } from "@/components/ui/empty-state";
import { SearchInput } from "@/components/ui/search-input";
import { Select } from "@/components/ui/select";
import { Heading, Text } from "@/components/ui/typography";
import {
  ADMIN_RECIPE_SEARCH_MAX_LENGTH,
  DEFAULT_ADMIN_MODERATION_QUEUE_SORT,
  DEFAULT_ADMIN_RECIPE_PAGE_SIZE,
  mapAdminRecipeError,
  sanitizeAdminRecipeKeyword,
} from "@/features/admin/admin-recipes-api";
import {
  ADMIN_MODERATION_QUEUE_SORT_OPTIONS,
  ADMIN_RECIPE_DIFFICULTY_OPTIONS,
  ADMIN_RECIPE_SOURCE_OPTIONS,
  type AdminModerationQueueSortOptionValue,
  type AdminRecipeSummaryResponse,
} from "@/features/admin/types";
import { useAdminCategoriesQuery } from "@/features/admin/use-admin-categories-query";
import { useAdminRecipesQuery } from "@/features/admin/use-admin-recipes-query";
import type { RecipeDifficulty, RecipeSourceType } from "@/features/recipes/types";
import { cn } from "@/lib/cn";

export function AdminModerationQueueView() {
  const { user, reportBackendForbidden } = useAdminSession();

  const [searchInput, setSearchInput] = useState("");
  const [debouncedQuery, setDebouncedQuery] = useState("");
  const [categoryFilter, setCategoryFilter] = useState("");
  const [difficultyFilter, setDifficultyFilter] = useState<RecipeDifficulty | "">(
    "",
  );
  const [sourceFilter, setSourceFilter] = useState<RecipeSourceType | "">("");
  const [sortOption, setSortOption] =
    useState<AdminModerationQueueSortOptionValue>(
      DEFAULT_ADMIN_MODERATION_QUEUE_SORT,
    );
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_ADMIN_RECIPE_PAGE_SIZE);
  const [showMobileFilters, setShowMobileFilters] = useState(false);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      const sanitized = sanitizeAdminRecipeKeyword(searchInput);
      setDebouncedQuery((prev) => {
        if (prev !== sanitized) {
          setPage(0);
        }
        return sanitized;
      });
    }, 300);

    return () => window.clearTimeout(timer);
  }, [searchInput]);

  const categoriesLookupQuery = useAdminCategoriesQuery({
    userId: user.id,
    params: { page: 0, size: 100, sort: "sortOrder,asc" },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const queueQuery = useAdminRecipesQuery({
    userId: user.id,
    params: {
      q: debouncedQuery || undefined,
      status: "PENDING_REVIEW",
      category: categoryFilter || null,
      difficulty: difficultyFilter || null,
      sourceType: sourceFilter || null,
      includeDeleted: false,
      page,
      size,
      sort: sortOption,
    },
    enabled: true,
    onForbidden: reportBackendForbidden,
  });

  const hasActiveFilters = Boolean(
    debouncedQuery || categoryFilter || difficultyFilter || sourceFilter,
  );

  function resetFilters() {
    setSearchInput("");
    setDebouncedQuery("");
    setCategoryFilter("");
    setDifficultyFilter("");
    setSourceFilter("");
    setSortOption(DEFAULT_ADMIN_MODERATION_QUEUE_SORT);
    setPage(0);
  }

  const rows = queueQuery.data?.items ?? [];
  const meta = queueQuery.data?.meta ?? null;
  const totalPending = meta?.totalElements ?? rows.length;
  const mappedError = queueQuery.isError
    ? mapAdminRecipeError(queueQuery.error)
    : null;
  const categoryOptions = categoriesLookupQuery.data?.items ?? [];

  const renderRowActions = (row: AdminRecipeSummaryResponse, compact = false) => (
    <div
      className={cn(
        "flex flex-wrap items-center gap-2",
        !compact && "justify-end",
      )}
    >
      <Link
        href={`/admin/recipes/${row.id}`}
        aria-label={`Xem ${row.title}`}
        className={buttonVariants({
          variant: "outline",
          size: "sm",
          className: "min-h-11 whitespace-nowrap",
        })}
      >
        <Eye className="h-4 w-4" aria-hidden="true" />
        <span>Xem</span>
      </Link>
      <Link
        href={`/admin/recipes/review/${row.id}`}
        aria-label={`Kiểm duyệt ${row.title}`}
        className={buttonVariants({
          variant: "primary",
          size: "sm",
          className: "min-h-11 whitespace-nowrap",
        })}
      >
        <ClipboardCheck className="h-4 w-4" aria-hidden="true" />
        <span>Kiểm duyệt</span>
      </Link>
    </div>
  );

  const columns: AdminDataTableColumn<AdminRecipeSummaryResponse>[] = [
    {
      key: "recipe",
      header: "Công thức",
      headerClassName: "w-[30%]",
      renderCell: (row) => (
        <div className="flex min-w-0 items-center gap-3">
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
              className="flex h-12 w-12 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface-tint text-text-muted"
            >
              <BookOpen className="h-5 w-5" />
            </div>
          )}
          <div className="min-w-0">
            <Link
              href={`/admin/recipes/review/${row.id}`}
              className="block truncate font-semibold text-text-primary hover:text-sage-ink hover:underline focus-visible:outline-2 focus-visible:outline-terracotta"
            >
              {row.title}
            </Link>
            <div className="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-text-muted tabular-nums">
              <code className="rounded border border-border bg-surface-tint px-1.5 py-0.5 font-mono text-[11px] font-semibold text-text-primary">
                {row.recipeCode}
              </code>
              <span>v{row.version}</span>
              <span>•</span>
              <span>{getRecipeDifficultyLabel(row.difficulty)}</span>
            </div>
          </div>
        </div>
      ),
    },
    {
      key: "category",
      header: "Danh mục",
      renderCell: (row) => (
        <span className="text-sm text-text-primary">
          {row.category?.name ?? "Chưa phân loại"}
        </span>
      ),
    },
    {
      key: "author",
      header: "Tác giả",
      renderCell: (row) => (
        <div className="min-w-0">
          <p className="truncate font-medium text-text-primary">
            {row.author?.fullName?.trim() || "Không rõ tác giả"}
          </p>
          {row.author?.username && (
            <p className="truncate font-mono text-xs text-text-muted">
              @{row.author.username}
            </p>
          )}
        </div>
      ),
    },
    {
      key: "source",
      header: "Nguồn",
      renderCell: (row) => (
        <Badge variant="outline">{getRecipeSourceLabel(row.sourceType)}</Badge>
      ),
    },
    {
      key: "status",
      header: "Trạng thái",
      renderCell: (row) => <AdminRecipeStatusBadges status={row.status} />,
    },
    {
      key: "createdAt",
      header: "Ngày tạo",
      renderCell: (row) => {
        const parts = formatAdminRecipeDateParts(row.createdAt);
        return (
          <div className="text-xs tabular-nums whitespace-nowrap">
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
      renderCell: (row) => renderRowActions(row, false),
    },
  ];

  const emptyState = hasActiveFilters ? (
    <EmptyState
      title="Không tìm thấy công thức chờ duyệt phù hợp"
      description="Không có công thức PENDING_REVIEW nào khớp với bộ lọc hiện tại."
      action={
        <Button
          type="button"
          variant="outline"
          size="md"
          className="min-h-11"
          onClick={resetFilters}
        >
          Xóa bộ lọc
        </Button>
      }
    />
  ) : (
    <EmptyState
      title="Không có công thức chờ duyệt"
      description="Hàng đợi PENDING_REVIEW hiện đang trống. Mọi bài gửi duyệt đã được xử lý."
      action={
        <Link
          href="/admin/recipes"
          className={buttonVariants({
            variant: "outline",
            size: "md",
            className: "min-h-11",
          })}
        >
          Xem tất cả công thức
        </Link>
      }
    />
  );

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex flex-col gap-4 md:flex-row md:items-end md:justify-between">
        <div>
          <p className="typo-section text-sage-ink">
            Kiểm duyệt • GET /api/v1/admin/recipes?status=PENDING_REVIEW
          </p>
          <div className="mt-1.5 flex flex-wrap items-center gap-2.5">
            <Heading variant="h1" as="h1" className="text-text-primary">
              Hàng đợi duyệt
            </Heading>
            <Badge variant="butter" tabularNums>
              {totalPending} chờ duyệt
            </Badge>
          </div>
          <Text variant="body-sm" className="mt-1.5 max-w-2xl text-text-muted">
            Mặc định sắp xếp theo <strong>Ngày tạo</strong> (<code>createdAt,asc</code>{" "}
            — tạo sớm nhất trước). API danh sách hiện không có trường{" "}
            <code>submittedAt</code> riêng nên hiển thị thời điểm tạo công thức.
          </Text>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <Button
            type="button"
            variant="outline"
            size="md"
            className="min-h-11"
            isLoading={queueQuery.isFetching && !queueQuery.isLoading}
            loadingLabel="Đang làm mới..."
            leftIcon={<RefreshCw className="h-4 w-4" />}
            onClick={() => void queueQuery.refetch()}
          >
            Làm mới
          </Button>
          <Link
            href="/admin/recipes"
            className={buttonVariants({
              variant: "outline",
              size: "md",
              className: "min-h-11",
            })}
          >
            <BookOpen className="h-4 w-4" aria-hidden="true" />
            <span>Tất cả công thức</span>
          </Link>
        </div>
      </div>

      {/* Filters Card */}
      <Card>
        <CardContent className="p-4 sm:p-5">
          <form
            role="search"
            aria-label="Lọc hàng đợi duyệt công thức"
            className="space-y-3"
            onSubmit={(event) => {
              event.preventDefault();
              setDebouncedQuery(sanitizeAdminRecipeKeyword(searchInput));
              setPage(0);
            }}
          >
            <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
              <div className="min-w-0 flex-1">
                <label
                  htmlFor="queue-search-q"
                  className="mb-1.5 block text-xs font-semibold uppercase tracking-wide text-text-secondary"
                >
                  Tìm kiếm trong hàng đợi
                </label>
                <SearchInput
                  id="queue-search-q"
                  value={searchInput}
                  maxLength={ADMIN_RECIPE_SEARCH_MAX_LENGTH}
                  placeholder="Tên công thức, mã, slug, nguyên liệu..."
                  aria-label="Tìm kiếm công thức chờ duyệt"
                  onChange={(event) => setSearchInput(event.target.value)}
                  onClear={() => {
                    setSearchInput("");
                    setDebouncedQuery("");
                    setPage(0);
                  }}
                />
              </div>

              <div className="flex items-center gap-2 sm:hidden">
                <Button
                  type="button"
                  variant="outline"
                  size="md"
                  className="min-h-11 flex-1"
                  aria-expanded={showMobileFilters}
                  leftIcon={<Filter className="h-4 w-4" />}
                  onClick={() => setShowMobileFilters((prev) => !prev)}
                >
                  {showMobileFilters ? "Ẩn bộ lọc" : "Bộ lọc & sắp xếp"}
                </Button>
                {hasActiveFilters && (
                  <Button
                    type="button"
                    variant="ghost"
                    size="md"
                    className="min-h-11"
                    onClick={resetFilters}
                  >
                    Xóa lọc
                  </Button>
                )}
              </div>
            </div>

            <div
              className={cn(
                "grid gap-3 pt-1 sm:grid-cols-2 lg:grid-cols-4",
                !showMobileFilters && "hidden sm:grid",
              )}
            >
              <div>
                <label
                  htmlFor="queue-category-filter"
                  className="mb-1.5 block text-xs font-semibold uppercase tracking-wide text-text-secondary"
                >
                  Danh mục
                </label>
                <Select
                  id="queue-category-filter"
                  value={categoryFilter}
                  onChange={(event) => {
                    setCategoryFilter(event.target.value);
                    setPage(0);
                  }}
                >
                  <option value="">Tất cả danh mục</option>
                  {categoryOptions.map((cat) => (
                    <option key={cat.id} value={cat.slug}>
                      {cat.name}
                    </option>
                  ))}
                </Select>
              </div>

              <div>
                <label
                  htmlFor="queue-difficulty-filter"
                  className="mb-1.5 block text-xs font-semibold uppercase tracking-wide text-text-secondary"
                >
                  Độ khó
                </label>
                <Select
                  id="queue-difficulty-filter"
                  value={difficultyFilter}
                  onChange={(event) => {
                    setDifficultyFilter(
                      event.target.value as RecipeDifficulty | "",
                    );
                    setPage(0);
                  }}
                >
                  <option value="">Tất cả độ khó</option>
                  {ADMIN_RECIPE_DIFFICULTY_OPTIONS.map((difficulty) => (
                    <option key={difficulty} value={difficulty}>
                      {getRecipeDifficultyLabel(difficulty)}
                    </option>
                  ))}
                </Select>
              </div>

              <div>
                <label
                  htmlFor="queue-source-filter"
                  className="mb-1.5 block text-xs font-semibold uppercase tracking-wide text-text-secondary"
                >
                  Nguồn
                </label>
                <Select
                  id="queue-source-filter"
                  value={sourceFilter}
                  onChange={(event) => {
                    setSourceFilter(
                      event.target.value as RecipeSourceType | "",
                    );
                    setPage(0);
                  }}
                >
                  <option value="">Tất cả nguồn</option>
                  {ADMIN_RECIPE_SOURCE_OPTIONS.map((source) => (
                    <option key={source} value={source}>
                      {getRecipeSourceLabel(source)}
                    </option>
                  ))}
                </Select>
              </div>

              <div>
                <label
                  htmlFor="queue-sort-select"
                  className="mb-1.5 block text-xs font-semibold uppercase tracking-wide text-text-secondary"
                >
                  Sắp xếp
                </label>
                <Select
                  id="queue-sort-select"
                  value={sortOption}
                  onChange={(event) => {
                    setSortOption(
                      event.target.value as AdminModerationQueueSortOptionValue,
                    );
                    setPage(0);
                  }}
                >
                  {ADMIN_MODERATION_QUEUE_SORT_OPTIONS.map((opt) => (
                    <option key={opt.value} value={opt.value}>
                      {opt.label}
                    </option>
                  ))}
                </Select>
              </div>
            </div>

            {hasActiveFilters && (
              <div className="hidden items-center justify-end sm:flex">
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  className="min-h-11"
                  onClick={resetFilters}
                >
                  Đặt lại bộ lọc
                </Button>
              </div>
            )}
          </form>
        </CardContent>
      </Card>

      {/* Queue Table */}
      <AdminDataTable<AdminRecipeSummaryResponse>
        rows={rows}
        getRowKey={(row) => row.id}
        columns={columns}
        ariaLabel="Danh sách công thức chờ kiểm duyệt"
        isLoading={queueQuery.isLoading}
        loadingLabel="Đang tải hàng đợi kiểm duyệt"
        errorTitle={mappedError?.title}
        errorMessage={mappedError?.message ?? null}
        onRetry={() => void queueQuery.refetch()}
        emptyState={emptyState}
        meta={meta}
        itemUnitLabel="công thức chờ duyệt"
        isFetching={queueQuery.isFetching}
        onPageChange={(nextPage) => setPage(nextPage)}
        onPageSizeChange={(nextSize) => {
          setSize(nextSize);
          setPage(0);
        }}
        renderCard={(row) => {
          const parts = formatAdminRecipeDateParts(row.createdAt);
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
                    <Link
                      href={`/admin/recipes/review/${row.id}`}
                      className="block font-semibold break-words text-text-primary hover:text-sage-ink hover:underline focus-visible:outline-2 focus-visible:outline-terracotta"
                    >
                      {row.title}
                    </Link>
                    <div className="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-text-muted tabular-nums">
                      <code className="max-w-full break-all rounded border border-border bg-surface px-1.5 py-0.5 font-mono text-[11px] font-semibold text-text-primary">
                        {row.recipeCode}
                      </code>
                      <span>v{row.version}</span>
                    </div>
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-1.5">
                  <AdminRecipeStatusBadges status={row.status} />
                  <Badge variant="outline">
                    {getRecipeSourceLabel(row.sourceType)}
                  </Badge>
                </div>

                <p className="text-xs text-text-muted">
                  {row.category?.name ?? "Chưa phân loại"} •{" "}
                  {row.author?.fullName?.trim() || "Không rõ tác giả"} • Ngày tạo{" "}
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
    </div>
  );
}
