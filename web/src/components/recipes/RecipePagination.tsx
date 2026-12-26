import { ChevronLeft, ChevronRight } from "lucide-react";
import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import {
  buildExploreHref,
  buildSearchHref,
  type RecipeDirectoryQueryState,
} from "@/features/recipes/recipe-directory-params";
import { cn } from "@/lib/cn";
import type { PageMeta } from "@/types/api";

export interface RecipePaginationProps {
  mode: "explore" | "search";
  state: RecipeDirectoryQueryState;
  meta: PageMeta;
}

function getVisiblePageNumbers(currentPage: number, totalPages: number): number[] {
  const maxVisible = 5;
  if (totalPages <= maxVisible) {
    return Array.from({ length: totalPages }, (_, index) => index);
  }

  let start = Math.max(0, currentPage - 2);
  const end = Math.min(totalPages - 1, start + maxVisible - 1);
  if (end - start + 1 < maxVisible) {
    start = Math.max(0, end - maxVisible + 1);
  }

  const pages: number[] = [];
  for (let p = start; p <= end; p += 1) {
    pages.push(p);
  }
  return pages;
}

export function RecipePagination({ mode, state, meta }: RecipePaginationProps) {
  if (meta.totalElements <= 0) {
    return null;
  }

  const totalPages = Math.max(1, meta.totalPages);
  const buildPageUrl = (targetPage: number) =>
    mode === "search"
      ? buildSearchHref({ ...state, page: targetPage })
      : buildExploreHref({ ...state, page: targetPage });

  const hasPrevious = meta.page > 0;
  const hasNext = meta.hasNext && meta.page + 1 < totalPages;
  const visiblePages = getVisiblePageNumbers(meta.page, totalPages);

  return (
    <div className="flex flex-col items-center justify-between gap-4 border-t border-border pt-6 sm:flex-row">
      <p className="text-sm text-text-muted tabular-nums">
        Trang{" "}
        <span className="font-semibold text-text-primary">{meta.page + 1}</span>{" "}
        / {totalPages} •{" "}
        <span className="font-semibold text-text-primary">
          {meta.totalElements}
        </span>{" "}
        công thức
      </p>

      {totalPages > 1 && (
        <nav
          aria-label="Phân trang công thức"
          className="flex flex-wrap items-center justify-center gap-1.5"
        >
          {hasPrevious ? (
            <Link
              href={buildPageUrl(meta.page - 1)}
              className={buttonVariants({
                variant: "outline",
                size: "sm",
                className: "gap-1",
              })}
            >
              <ChevronLeft className="h-4 w-4" aria-hidden="true" />
              <span>Trang trước</span>
            </Link>
          ) : (
            <span
              aria-disabled="true"
              className={cn(
                buttonVariants({
                  variant: "outline",
                  size: "sm",
                  className: "pointer-events-none gap-1 opacity-50",
                }),
              )}
            >
              <ChevronLeft className="h-4 w-4" aria-hidden="true" />
              <span>Trang trước</span>
            </span>
          )}

          {visiblePages.map((pageIndex) => {
            const isCurrent = pageIndex === meta.page;
            return (
              <Link
                key={pageIndex}
                href={buildPageUrl(pageIndex)}
                aria-current={isCurrent ? "page" : undefined}
                aria-label={`Trang ${pageIndex + 1}`}
                className={cn(
                  buttonVariants({
                    variant: isCurrent ? "primary" : "outline",
                    size: "sm",
                    className: "min-w-9 px-3 tabular-nums",
                  }),
                )}
              >
                {pageIndex + 1}
              </Link>
            );
          })}

          {hasNext ? (
            <Link
              href={buildPageUrl(meta.page + 1)}
              className={buttonVariants({
                variant: "outline",
                size: "sm",
                className: "gap-1",
              })}
            >
              <span>Trang sau</span>
              <ChevronRight className="h-4 w-4" aria-hidden="true" />
            </Link>
          ) : (
            <span
              aria-disabled="true"
              className={cn(
                buttonVariants({
                  variant: "outline",
                  size: "sm",
                  className: "pointer-events-none gap-1 opacity-50",
                }),
              )}
            >
              <span>Trang sau</span>
              <ChevronRight className="h-4 w-4" aria-hidden="true" />
            </span>
          )}
        </nav>
      )}
    </div>
  );
}
