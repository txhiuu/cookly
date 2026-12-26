"use client";

import { SlidersHorizontal, X } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { SearchInput } from "@/components/ui/search-input";
import { Select, type SelectOption } from "@/components/ui/select";
import type { CategorySummaryResponse } from "@/features/categories/types";
import {
  buildExploreHref,
  buildSearchHref,
  COOK_TIME_FILTER_OPTIONS,
  DEFAULT_RECIPE_SORT,
  DIFFICULTY_FILTER_OPTIONS,
  hasActiveExploreFilters,
  MAX_RECIPE_SEARCH_QUERY_LENGTH,
  normalizeDifficultyParam,
  normalizeSortParam,
  RECIPE_SORT_OPTIONS,
  validateSearchKeyword,
  type RecipeDirectoryQueryState,
} from "@/features/recipes/recipe-directory-params";

export interface RecipeDirectoryControlsProps {
  mode: "explore" | "search";
  state: RecipeDirectoryQueryState;
  categories: readonly CategorySummaryResponse[];
  categoriesOk: boolean;
}

export function RecipeDirectoryControls({
  mode,
  state,
  categories,
  categoriesOk,
}: RecipeDirectoryControlsProps) {
  const router = useRouter();
  const [prevPropQ, setPrevPropQ] = useState(state.q);
  const [keywordInput, setKeywordInput] = useState(state.q);
  const [formNotice, setFormNotice] = useState<string | null>(null);
  const [formNoticeTone, setFormNoticeTone] = useState<"info" | "error">(
    "info",
  );

  // Sync controlled input cleanly when URL navigation (including Browser Back/Forward) changes `state.q`.
  if (prevPropQ !== state.q) {
    setPrevPropQ(state.q);
    setKeywordInput(state.q);
    setFormNotice(null);
  }

  const navigateWithUpdates = (
    updates: Partial<RecipeDirectoryQueryState>,
    targetMode: "explore" | "search" = mode,
  ) => {
    const nextState: RecipeDirectoryQueryState = {
      ...state,
      ...updates,
    };
    const href =
      targetMode === "search"
        ? buildSearchHref(nextState)
        : buildExploreHref(nextState);
    router.push(href);
  };

  const handleSearchSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const validation = validateSearchKeyword(keywordInput);
    if (!validation.ok) {
      setFormNotice(validation.errorMessage);
      setFormNoticeTone(validation.reason === "TOO_LONG" ? "error" : "info");
      return;
    }

    setFormNotice(null);
    router.push(
      buildSearchHref({
        ...state,
        q: validation.normalized,
        page: 0,
      }),
    );
  };

  const categoryOptions: SelectOption[] = [
    { value: "", label: "Tất cả danh mục" },
    ...categories.map((cat) => ({
      value: cat.slug,
      label: cat.name,
    })),
  ];
  if (
    state.category &&
    !categories.some(
      (cat) =>
        cat.slug.toLowerCase() === state.category.toLowerCase() ||
        cat.code.toLowerCase() === state.category.toLowerCase() ||
        cat.id === state.category,
    )
  ) {
    categoryOptions.push({
      value: state.category,
      label: state.category,
    });
  }

  const cookTimeOptions: SelectOption[] = [...COOK_TIME_FILTER_OPTIONS];
  if (
    state.maxCookTime !== null &&
    !cookTimeOptions.some((opt) => opt.value === String(state.maxCookTime))
  ) {
    cookTimeOptions.push({
      value: String(state.maxCookTime),
      label: `Nấu ≤ ${state.maxCookTime} phút`,
    });
  }

  const sortOptions: SelectOption[] = [...RECIPE_SORT_OPTIONS];
  if (!sortOptions.some((opt) => opt.value === state.sort)) {
    sortOptions.push({
      value: state.sort,
      label: state.sort,
    });
  }

  const selectedCategoryValue = (() => {
    if (!state.category) {
      return "";
    }
    const matched = categories.find(
      (cat) =>
        cat.slug.toLowerCase() === state.category.toLowerCase() ||
        cat.code.toLowerCase() === state.category.toLowerCase() ||
        cat.id === state.category,
    );
    return matched ? matched.slug : state.category;
  })();

  const selectedCategoryLabel =
    categories.find((cat) => cat.slug === selectedCategoryValue)?.name ??
    state.category;
  const activeFiltersExist = hasActiveExploreFilters(state);

  const handleClearFilters = () => {
    setFormNotice(null);
    if (mode === "search") {
      router.push(
        buildSearchHref({
          q: state.q,
          size: state.size,
        }),
      );
      return;
    }
    router.push(
      buildExploreHref({
        size: state.size,
      }),
    );
  };

  return (
    <div className="space-y-4 rounded-[var(--radius-panel)] border border-border bg-surface p-4 shadow-soft sm:p-6">
      <form
        role="search"
        aria-label="Tìm kiếm công thức nấu ăn"
        onSubmit={handleSearchSubmit}
        className="space-y-3"
      >
        <div className="flex flex-col gap-2.5 sm:flex-row sm:items-center">
          <div className="min-w-0 flex-1">
            <label htmlFor="directory-search-input" className="sr-only">
              Tìm kiếm theo tên món ăn, tóm tắt, mã công thức hoặc nguyên liệu
            </label>
            <SearchInput
              id="directory-search-input"
              name="q"
              value={keywordInput}
              maxLength={MAX_RECIPE_SEARCH_QUERY_LENGTH}
              onChange={(event) => {
                setKeywordInput(event.target.value);
                if (formNotice) {
                  setFormNotice(null);
                }
              }}
              onClear={() => {
                setKeywordInput("");
                setFormNotice(null);
              }}
              placeholder="Tìm tên món, nguyên liệu hoặc mã công thức..."
              aria-label="Tìm kiếm công thức nấu ăn"
            />
          </div>

          <Button
            type="submit"
            variant="primary"
            size="md"
            className="w-full shrink-0 sm:w-auto"
          >
            Tìm công thức
          </Button>
        </div>

        {formNotice && (
          <FeedbackBanner tone={formNoticeTone} message={formNotice} />
        )}
      </form>

      <div className="border-t border-border pt-4">
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <p className="inline-flex items-center gap-1.5 text-xs font-semibold tracking-wider text-text-muted uppercase">
            <SlidersHorizontal className="h-3.5 w-3.5 text-sage-ink" aria-hidden="true" />
            Bộ lọc công thức
          </p>
          {!categoriesOk && (
            <span className="text-xs text-text-muted">
              Danh sách danh mục tạm thời chưa đồng bộ từ máy chủ.
            </span>
          )}
        </div>

        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <div className="space-y-1">
            <label
              htmlFor="filter-category"
              className="block text-xs font-semibold text-text-primary"
            >
              Danh mục
            </label>
            <Select
              id="filter-category"
              value={selectedCategoryValue}
              options={categoryOptions}
              onChange={(event) =>
                navigateWithUpdates({
                  category: event.target.value,
                  page: 0,
                })
              }
            />
          </div>

          <div className="space-y-1">
            <label
              htmlFor="filter-difficulty"
              className="block text-xs font-semibold text-text-primary"
            >
              Độ khó
            </label>
            <Select
              id="filter-difficulty"
              value={state.difficulty ?? ""}
              options={DIFFICULTY_FILTER_OPTIONS}
              onChange={(event) =>
                navigateWithUpdates({
                  difficulty: normalizeDifficultyParam(event.target.value),
                  page: 0,
                })
              }
            />
          </div>

          <div className="space-y-1">
            <label
              htmlFor="filter-cook-time"
              className="block text-xs font-semibold text-text-primary"
            >
              Thời gian nấu
            </label>
            <Select
              id="filter-cook-time"
              value={state.maxCookTime !== null ? String(state.maxCookTime) : ""}
              options={cookTimeOptions}
              onChange={(event) => {
                const raw = event.target.value;
                navigateWithUpdates({
                  maxCookTime: raw ? Number.parseInt(raw, 10) : null,
                  page: 0,
                });
              }}
            />
          </div>

          <div className="space-y-1">
            <label
              htmlFor="filter-sort"
              className="block text-xs font-semibold text-text-primary"
            >
              Sắp xếp
            </label>
            <Select
              id="filter-sort"
              value={state.sort}
              options={sortOptions}
              onChange={(event) =>
                navigateWithUpdates({
                  sort: normalizeSortParam(event.target.value),
                  page: 0,
                })
              }
            />
          </div>
        </div>
      </div>

      {activeFiltersExist && (
        <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border pt-3.5">
          <div className="flex flex-wrap items-center gap-2">
            {state.category && (
              <Badge variant="sage">Danh mục: {selectedCategoryLabel}</Badge>
            )}
            {state.difficulty && (
              <Badge variant="butter">
                Độ khó:{" "}
                {DIFFICULTY_FILTER_OPTIONS.find(
                  (d) => d.value === state.difficulty,
                )?.label ?? state.difficulty}
              </Badge>
            )}
            {state.maxCookTime !== null && (
              <Badge variant="terracotta">
                Nấu ≤ {state.maxCookTime} phút
              </Badge>
            )}
            {state.maxCalories !== null && (
              <Badge variant="neutral">≤ {state.maxCalories} kcal</Badge>
            )}
            {state.tag && <Badge variant="neutral">Thẻ: #{state.tag}</Badge>}
            {state.sort !== DEFAULT_RECIPE_SORT && (
              <Badge variant="outline">
                Sắp xếp:{" "}
                {RECIPE_SORT_OPTIONS.find((s) => s.value === state.sort)
                  ?.label ?? state.sort}
              </Badge>
            )}
          </div>

          <Button
            type="button"
            variant="outline"
            size="sm"
            leftIcon={<X className="h-3.5 w-3.5" />}
            onClick={handleClearFilters}
          >
            Xóa bộ lọc
          </Button>
        </div>
      )}
    </div>
  );
}
