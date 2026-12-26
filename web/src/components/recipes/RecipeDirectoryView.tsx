import Link from "next/link";
import { RecipeSummaryCard } from "@/components/home/RecipeSummaryCard";
import { buttonVariants } from "@/components/ui/button";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { RecipeCardSkeleton, Skeleton } from "@/components/ui/skeleton";
import type { CategorySummaryResponse } from "@/features/categories/types";
import {
  buildExploreHref,
  buildSearchHref,
  hasActiveExploreFilters,
  type RecipeDirectoryQueryState,
} from "@/features/recipes/recipe-directory-params";
import type { PublicRecipesFetchResult } from "@/features/recipes/types";
import { RecipeDirectoryControls } from "./RecipeDirectoryControls";
import { RecipePagination } from "./RecipePagination";

export function RecipeDirectorySkeleton({ label }: { label: string }) {
  return (
    <section aria-busy="true" aria-label={label} className="py-8 sm:py-10">
      <Container className="space-y-8">
        <div className="space-y-4 rounded-[var(--radius-panel)] border border-border bg-surface p-4 sm:p-6">
          <Skeleton className="h-11 w-full" />
          <div className="grid gap-3 border-t border-border pt-4 sm:grid-cols-2 lg:grid-cols-4">
            <Skeleton className="h-11 w-full" />
            <Skeleton className="h-11 w-full" />
            <Skeleton className="h-11 w-full" />
            <Skeleton className="h-11 w-full" />
          </div>
        </div>

        <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
        </div>
      </Container>
    </section>
  );
}

export interface RecipeDirectoryViewProps {
  mode: "explore" | "search";
  state: RecipeDirectoryQueryState;
  categories: readonly CategorySummaryResponse[];
  categoriesOk: boolean;
  recipesResult: PublicRecipesFetchResult | null;
}

export function RecipeDirectoryView({
  mode,
  state,
  categories,
  categoriesOk,
  recipesResult,
}: RecipeDirectoryViewProps) {
  const hasKeyword = Boolean(state.q);
  const filtersActive = hasActiveExploreFilters(state);

  const renderBody = () => {
    if (mode === "search" && state.qValidationError) {
      return (
        <ErrorState
          title="Từ khóa tìm kiếm chưa hợp lệ"
          message={state.qValidationError}
          action={
            <Link
              href="/search"
              className={buttonVariants({ variant: "outline", size: "sm" })}
            >
              Đặt lại tìm kiếm
            </Link>
          }
        />
      );
    }

    if (mode === "search" && !hasKeyword) {
      const exploreCarryUrl = filtersActive
        ? buildExploreHref({ ...state, page: 0 })
        : "/explore";

      return (
        <EmptyState
          title="Nhập từ khóa để tìm kiếm công thức"
          description="Bạn có thể tìm theo tên món ăn, mô tả tóm tắt, mã công thức hoặc tên nguyên liệu."
          action={
            <Link
              href={exploreCarryUrl}
              className={buttonVariants({ variant: "primary", size: "sm" })}
            >
              {filtersActive
                ? "Khám phá với bộ lọc đã chọn"
                : "Khám phá kho công thức"}
            </Link>
          }
        />
      );
    }

    if (!recipesResult || !recipesResult.ok) {
      const resetHref =
        mode === "search" ? buildSearchHref({ q: state.q }) : "/explore";
      return (
        <ErrorState
          title={
            mode === "search"
              ? "Chưa thể tải kết quả tìm kiếm"
              : "Chưa thể tải danh sách công thức"
          }
          message={
            recipesResult?.errorMessage ??
            "Chưa thể kết nối tới máy chủ công thức lúc này. Vui lòng thử lại sau ít phút."
          }
          action={
            <Link
              href={resetHref}
              className={buttonVariants({ variant: "outline", size: "sm" })}
            >
              Thử tải lại
            </Link>
          }
        />
      );
    }

    if (recipesResult.items.length === 0) {
      const clearActionHref =
        mode === "search"
          ? buildSearchHref({ q: state.q, size: state.size })
          : buildExploreHref({ size: state.size });

      return (
        <EmptyState
          title={
            mode === "search"
              ? `Không tìm thấy công thức cho “${state.q}”`
              : "Chưa có công thức phù hợp"
          }
          description={
            filtersActive
              ? "Thử nới lỏng bộ lọc danh mục, độ khó hoặc thời gian nấu để xem thêm công thức."
              : mode === "search"
                ? "Hãy thử một từ khóa khác ngắn gọn hơn hoặc duyệt toàn bộ công thức trên Cookly."
                : "Các công thức nấu ăn đã xuất bản sẽ hiển thị tại đây ngay khi có dữ liệu từ máy chủ."
          }
          action={
            <>
              {filtersActive && (
                <Link
                  href={clearActionHref}
                  className={buttonVariants({ variant: "primary", size: "sm" })}
                >
                  Xóa bộ lọc
                </Link>
              )}
              {mode === "search" && (
                <Link
                  href="/explore"
                  className={buttonVariants({ variant: "outline", size: "sm" })}
                >
                  Khám phá tất cả công thức
                </Link>
              )}
            </>
          }
        />
      );
    }

    const total = recipesResult.meta?.totalElements ?? recipesResult.items.length;

    return (
      <div className="space-y-8">
        <div className="flex flex-wrap items-center justify-between gap-2 text-sm text-text-muted">
          <p className="tabular-nums">
            {mode === "search" ? (
              <>
                Tìm thấy{" "}
                <span className="font-semibold text-text-primary">{total}</span>{" "}
                công thức cho từ khóa{" "}
                <span className="font-semibold text-text-primary">
                  “{state.q}”
                </span>
              </>
            ) : (
              <>
                Hiển thị{" "}
                <span className="font-semibold text-text-primary">
                  {recipesResult.items.length}
                </span>{" "}
                /{" "}
                <span className="font-semibold text-text-primary">{total}</span>{" "}
                công thức đã xuất bản
              </>
            )}
          </p>
          <p className="text-xs text-text-muted">
            Chọn món ăn để xem chi tiết nguyên liệu và hướng dẫn chế biến.
          </p>
        </div>

        <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
          {recipesResult.items.map((recipe) => (
            <RecipeSummaryCard
              key={recipe.id}
              recipe={recipe}
              variant="compact"
            />
          ))}
        </div>

        {recipesResult.meta && (
          <RecipePagination
            mode={mode}
            state={state}
            meta={recipesResult.meta}
          />
        )}
      </div>
    );
  };

  return (
    <section
      aria-label={
        mode === "search"
          ? "Bộ lọc và kết quả tìm kiếm công thức"
          : "Bộ lọc và danh sách khám phá công thức"
      }
      className="py-8 sm:py-10"
    >
      <Container className="space-y-8">
        <RecipeDirectoryControls
          mode={mode}
          state={state}
          categories={categories}
          categoriesOk={categoriesOk}
        />

        {renderBody()}
      </Container>
    </section>
  );
}
