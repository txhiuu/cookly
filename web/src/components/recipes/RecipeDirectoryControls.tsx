"use client";

import { Refrigerator, SlidersHorizontal, X } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Input } from "@/components/ui/input";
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
  validateNutritionFilterInput,
  validateSearchKeyword,
  type RecipeDirectoryQueryState,
} from "@/features/recipes/recipe-directory-params";

const HAS_NUTRITION_OPTIONS: SelectOption[] = [
  { value: "", label: "Tất cả công thức" },
  { value: "true", label: "Có dữ liệu dinh dưỡng" },
  { value: "false", label: "Chưa có dữ liệu dinh dưỡng" },
];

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

  const nutritionSyncKey = `${state.maxCalories ?? ""}|${state.minProteinG ?? ""}|${state.maxCarbsG ?? ""}|${state.maxFatG ?? ""}`;
  const [prevNutritionSyncKey, setPrevNutritionSyncKey] =
    useState(nutritionSyncKey);
  const [maxCaloriesInput, setMaxCaloriesInput] = useState(
    state.maxCalories !== null ? String(state.maxCalories) : "",
  );
  const [minProteinInput, setMinProteinInput] = useState(
    state.minProteinG !== null ? String(state.minProteinG) : "",
  );
  const [maxCarbsInput, setMaxCarbsInput] = useState(
    state.maxCarbsG !== null ? String(state.maxCarbsG) : "",
  );
  const [maxFatInput, setMaxFatInput] = useState(
    state.maxFatG !== null ? String(state.maxFatG) : "",
  );
  const [nutritionError, setNutritionError] = useState<string | null>(null);
  const [invalidNutritionFields, setInvalidNutritionFields] = useState<{
    maxCalories?: boolean;
    minProteinG?: boolean;
    maxCarbsG?: boolean;
    maxFatG?: boolean;
  }>({});

  // Sync controlled input cleanly when URL navigation (including Browser Back/Forward) changes `state.q`.
  if (prevPropQ !== state.q) {
    setPrevPropQ(state.q);
    setKeywordInput(state.q);
    setFormNotice(null);
  }

  if (prevNutritionSyncKey !== nutritionSyncKey) {
    setPrevNutritionSyncKey(nutritionSyncKey);
    setMaxCaloriesInput(
      state.maxCalories !== null ? String(state.maxCalories) : "",
    );
    setMinProteinInput(
      state.minProteinG !== null ? String(state.minProteinG) : "",
    );
    setMaxCarbsInput(
      state.maxCarbsG !== null ? String(state.maxCarbsG) : "",
    );
    setMaxFatInput(state.maxFatG !== null ? String(state.maxFatG) : "");
    setNutritionError(null);
    setInvalidNutritionFields({});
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

  const handleNutritionSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const calCheck = validateNutritionFilterInput(maxCaloriesInput, {
      integerOnly: true,
      label: "Calo tối đa",
      max: 100_000,
    });
    const proteinCheck = validateNutritionFilterInput(minProteinInput, {
      integerOnly: false,
      label: "Đạm tối thiểu",
    });
    const carbsCheck = validateNutritionFilterInput(maxCarbsInput, {
      integerOnly: false,
      label: "Tinh bột tối đa",
    });
    const fatCheck = validateNutritionFilterInput(maxFatInput, {
      integerOnly: false,
      label: "Chất béo tối đa",
    });

    const firstError =
      calCheck.errorMessage ??
      proteinCheck.errorMessage ??
      carbsCheck.errorMessage ??
      fatCheck.errorMessage ??
      null;

    if (firstError) {
      setNutritionError(firstError);
      setInvalidNutritionFields({
        maxCalories: !calCheck.ok,
        minProteinG: !proteinCheck.ok,
        maxCarbsG: !carbsCheck.ok,
        maxFatG: !fatCheck.ok,
      });
      return;
    }

    setNutritionError(null);
    setInvalidNutritionFields({});
    navigateWithUpdates({
      maxCalories: calCheck.value,
      minProteinG: proteinCheck.value,
      maxCarbsG: carbsCheck.value,
      maxFatG: fatCheck.value,
      page: 0,
    });
  };

  const handleClearFilters = () => {
    setFormNotice(null);
    setMaxCaloriesInput("");
    setMinProteinInput("");
    setMaxCarbsInput("");
    setMaxFatInput("");
    setNutritionError(null);
    setInvalidNutritionFields({});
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

        {mode === "search" && (
          <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-text-muted">
            <span>
              Muốn gợi ý món từ nguyên liệu sẵn có?
            </span>
            <Link
              href="/explore?tab=ingredients"
              className={buttonVariants({ variant: "ghost", size: "sm" })}
            >
              <Refrigerator className="h-3.5 w-3.5 text-sage-ink" aria-hidden="true" />
              Nguyên liệu trong tủ lạnh
            </Link>
          </div>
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

      <form
        aria-label="Bộ lọc dinh dưỡng"
        onSubmit={handleNutritionSubmit}
        noValidate
        className="space-y-3 border-t border-border pt-4"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="text-xs font-semibold tracking-wider text-text-muted uppercase">
            Bộ lọc dinh dưỡng
          </p>
          <span className="text-xs text-text-muted">
            Giá trị từ 0 trở lên; để trống nếu không giới hạn.
          </span>
        </div>

        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
          <div className="space-y-1">
            <label
              htmlFor="filter-max-calories"
              className="block text-xs font-semibold text-text-primary"
            >
              Calo tối đa (kcal)
            </label>
            <Input
              id="filter-max-calories"
              type="text"
              inputMode="numeric"
              value={maxCaloriesInput}
              invalid={Boolean(invalidNutritionFields.maxCalories)}
              placeholder="VD: 500"
              aria-describedby={nutritionError ? "filter-nutrition-error" : undefined}
              onChange={(event) => {
                setMaxCaloriesInput(event.target.value);
                if (nutritionError) {
                  setNutritionError(null);
                  setInvalidNutritionFields({});
                }
              }}
            />
          </div>

          <div className="space-y-1">
            <label
              htmlFor="filter-min-protein"
              className="block text-xs font-semibold text-text-primary"
            >
              Đạm tối thiểu (g)
            </label>
            <Input
              id="filter-min-protein"
              type="text"
              inputMode="decimal"
              value={minProteinInput}
              invalid={Boolean(invalidNutritionFields.minProteinG)}
              placeholder="VD: 20"
              aria-describedby={nutritionError ? "filter-nutrition-error" : undefined}
              onChange={(event) => {
                setMinProteinInput(event.target.value);
                if (nutritionError) {
                  setNutritionError(null);
                  setInvalidNutritionFields({});
                }
              }}
            />
          </div>

          <div className="space-y-1">
            <label
              htmlFor="filter-max-carbs"
              className="block text-xs font-semibold text-text-primary"
            >
              Tinh bột tối đa (g)
            </label>
            <Input
              id="filter-max-carbs"
              type="text"
              inputMode="decimal"
              value={maxCarbsInput}
              invalid={Boolean(invalidNutritionFields.maxCarbsG)}
              placeholder="VD: 45"
              aria-describedby={nutritionError ? "filter-nutrition-error" : undefined}
              onChange={(event) => {
                setMaxCarbsInput(event.target.value);
                if (nutritionError) {
                  setNutritionError(null);
                  setInvalidNutritionFields({});
                }
              }}
            />
          </div>

          <div className="space-y-1">
            <label
              htmlFor="filter-max-fat"
              className="block text-xs font-semibold text-text-primary"
            >
              Chất béo tối đa (g)
            </label>
            <Input
              id="filter-max-fat"
              type="text"
              inputMode="decimal"
              value={maxFatInput}
              invalid={Boolean(invalidNutritionFields.maxFatG)}
              placeholder="VD: 15"
              aria-describedby={nutritionError ? "filter-nutrition-error" : undefined}
              onChange={(event) => {
                setMaxFatInput(event.target.value);
                if (nutritionError) {
                  setNutritionError(null);
                  setInvalidNutritionFields({});
                }
              }}
            />
          </div>

          <div className="space-y-1">
            <label
              htmlFor="filter-has-nutrition"
              className="block text-xs font-semibold text-text-primary"
            >
              Dữ liệu dinh dưỡng
            </label>
            <Select
              id="filter-has-nutrition"
              value={
                state.hasNutrition === true
                  ? "true"
                  : state.hasNutrition === false
                    ? "false"
                    : ""
              }
              options={HAS_NUTRITION_OPTIONS}
              onChange={(event) => {
                const raw = event.target.value;
                navigateWithUpdates({
                  hasNutrition:
                    raw === "true" ? true : raw === "false" ? false : null,
                  page: 0,
                });
              }}
            />
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="min-h-5">
            {nutritionError && (
              <p
                id="filter-nutrition-error"
                role="alert"
                className="text-xs font-medium text-danger-ink"
              >
                {nutritionError}
              </p>
            )}
          </div>

          <Button
            type="submit"
            variant="outline"
            size="sm"
            className="min-h-11 shrink-0"
          >
            Áp dụng dinh dưỡng
          </Button>
        </div>
      </form>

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
              <Badge variant="neutral" tabularNums>
                Calo ≤ {state.maxCalories} kcal
              </Badge>
            )}
            {state.minProteinG !== null && (
              <Badge variant="neutral" tabularNums>
                Đạm ≥ {state.minProteinG} g
              </Badge>
            )}
            {state.maxCarbsG !== null && (
              <Badge variant="neutral" tabularNums>
                Tinh bột ≤ {state.maxCarbsG} g
              </Badge>
            )}
            {state.maxFatG !== null && (
              <Badge variant="neutral" tabularNums>
                Chất béo ≤ {state.maxFatG} g
              </Badge>
            )}
            {state.hasNutrition !== null && (
              <Badge variant="sage">
                {state.hasNutrition
                  ? "Có dữ liệu dinh dưỡng"
                  : "Chưa có dữ liệu dinh dưỡng"}
              </Badge>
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
