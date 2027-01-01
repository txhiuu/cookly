import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { CategorySummaryResponse } from "@/features/categories/types";
import type { IngredientSummaryResponse } from "@/features/recipes/ingredients-api";
import type {
  PublicRecipeDetail,
  PublicRecipesFetchResult,
  RecipeSummaryResponse,
  SmartIngredientSearchResult,
} from "@/features/recipes/types";

const routerPushMock = vi.fn();
const mockSearchPublicIngredients = vi.fn();
const mockExecuteSmartIngredientSearch = vi.fn();
const mockFetchPublicCategories = vi.fn();
const mockFetchPublicRecipes = vi.fn();

vi.mock("next/navigation", async (importOriginal) => {
  const actual = await importOriginal<typeof import("next/navigation")>();
  return {
    ...actual,
    useRouter: () => ({ push: routerPushMock }),
  };
});

vi.mock("@/features/recipes/ingredients-api", async (importOriginal) => {
  const actual =
    await importOriginal<
      typeof import("@/features/recipes/ingredients-api")
    >();
  return {
    ...actual,
    searchPublicIngredients: (...args: unknown[]) =>
      mockSearchPublicIngredients(...args),
  };
});

vi.mock("@/features/recipes/public-recipes-api", async (importOriginal) => {
  const actual =
    await importOriginal<
      typeof import("@/features/recipes/public-recipes-api")
    >();
  return {
    ...actual,
    executeSmartIngredientSearch: (...args: unknown[]) =>
      mockExecuteSmartIngredientSearch(...args),
    fetchPublicRecipes: (...args: unknown[]) =>
      mockFetchPublicRecipes(...args),
  };
});

vi.mock("@/features/categories/public-categories-api", () => ({
  fetchPublicCategories: (...args: unknown[]) =>
    mockFetchPublicCategories(...args),
}));

import ExplorePage from "@/app/explore/page";
import { RecipeSummaryCard } from "@/components/home/RecipeSummaryCard";
import { RecipeDetailView } from "@/components/recipes/RecipeDetailView";
import { RecipeDirectoryControls } from "@/components/recipes/RecipeDirectoryControls";
import { RecipeDirectoryView } from "@/components/recipes/RecipeDirectoryView";
import { SmartIngredientSearchPanel } from "@/components/recipes/SmartIngredientSearchPanel";
import { SmartSearchRecipeCard } from "@/components/recipes/SmartSearchRecipeCard";
import { parseRecipeDirectoryQuery } from "@/features/recipes/recipe-directory-params";

function makeDeferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

const SAMPLE_CATEGORIES: CategorySummaryResponse[] = [
  {
    id: "cat-1",
    code: "MON_CANH",
    name: "Món canh",
    slug: "mon-canh",
    description: null,
    imageUrl: null,
    sortOrder: 1,
  },
];

const ING_EGG: IngredientSummaryResponse = {
  id: "ing-egg-1",
  code: "TRUNG_GA",
  name: "Trứng gà",
  ingredientGroup: "DAIRY_EGG",
  defaultUnit: "quả",
  allowedUnits: ["quả"],
  imageUrl: null,
  aliases: ["Hột gà"],
};

const ING_PINEAPPLE: IngredientSummaryResponse = {
  id: "ing-dua-1",
  code: "DUA_THOM",
  name: "Dứa",
  ingredientGroup: "VEGETABLE_FRUIT",
  defaultUnit: "quả",
  allowedUnits: ["quả", "gram"],
  imageUrl: null,
  aliases: ["Thơm", "Khóm"],
};

const ING_TOMATO: IngredientSummaryResponse = {
  id: "ing-ca-chua-1",
  code: "CA_CHUA",
  name: "Cà chua",
  ingredientGroup: "VEGETABLE_FRUIT",
  defaultUnit: "quả",
  allowedUnits: ["quả", "gram"],
  imageUrl: null,
  aliases: [],
};

function makeRecipeSummary(
  overrides: Partial<RecipeSummaryResponse> = {},
): RecipeSummaryResponse {
  return {
    id: "rec-1",
    recipeCode: "REC-001",
    title: "Canh chua cá lóc miền Tây",
    slug: "canh-chua-ca-loc-mien-tay",
    summary: "Vị chua thanh từ dứa và cà chua tươi.",
    category: SAMPLE_CATEGORIES[0],
    author: null,
    difficulty: "EASY",
    prepTimeMinutes: 15,
    cookTimeMinutes: 25,
    totalTimeMinutes: 40,
    servings: 4,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    coverImageUrl: null,
    calories: 210,
    tags: [],
    publishedAt: "2026-12-26T08:00:00Z",
    createdAt: "2026-12-25T08:00:00Z",
    updatedAt: "2026-12-26T08:00:00Z",
    ...overrides,
  };
}

function makeSmartResult(
  overrides: Partial<SmartIngredientSearchResult> = {},
): SmartIngredientSearchResult {
  return {
    recipe: makeRecipeSummary(),
    matchedCount: 2,
    totalRequiredIngredients: 3,
    missingCount: 1,
    matchRatio: 0.6667,
    matchedIngredients: ["Dứa", "Cà chua"],
    missingIngredients: ["Cá lóc đồng"],
    resolvedByAliases: [
      {
        input: "Thơm",
        ingredientId: "ing-dua-1",
        canonicalName: "Dứa",
        matchedTerm: "Thơm",
      },
    ],
    unrecognizedInputs: ["Hành tây tím"],
    ...overrides,
  };
}

function makeRecipeDetail(
  overrides: Partial<PublicRecipeDetail> = {},
): PublicRecipeDetail {
  return {
    id: "rec-det-1",
    recipeCode: "DET-001",
    title: "Nước lọc thảo mộc thanh mát",
    slug: "nuoc-loc-thao-moc",
    summary: "Công thức không năng lượng (0 kcal).",
    description: "Pha cùng lá bạc hà tươi.",
    category: SAMPLE_CATEGORIES[0],
    author: null,
    difficulty: "EASY",
    prepTimeMinutes: 5,
    cookTimeMinutes: 0,
    totalTimeMinutes: 5,
    servings: 1,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    publishedAt: "2026-12-26T08:00:00Z",
    createdAt: "2026-12-25T08:00:00Z",
    updatedAt: "2026-12-26T08:00:00Z",
    ingredients: [
      {
        id: "ri-1",
        ingredientId: null,
        ingredientName: "Nước tinh khiết",
        groupName: null,
        quantity: 500,
        unit: "ml",
        preparationNote: null,
        optional: false,
        sortOrder: 0,
      },
    ],
    cookingSteps: [
      {
        id: "step-1",
        stepNumber: 1,
        title: "Rót nước",
        instruction: "Rót nước và thêm lá bạc hà.",
        durationSeconds: null,
        tip: null,
      },
    ],
    images: [],
    nutrition: {
      calories: 0,
      proteinG: 0,
      carbsG: null,
      fatG: null,
      fiberG: null,
      sugarG: null,
      sodiumMg: null,
      servingUnit: "1 ly",
    },
    tags: [],
    ...overrides,
  };
}

describe("WP05-5.2B Smart Ingredient Search & Nutrition Filters", () => {
  beforeEach(() => {
    routerPushMock.mockReset();
    mockSearchPublicIngredients.mockReset();
    mockExecuteSmartIngredientSearch.mockReset();
    mockFetchPublicCategories.mockReset();
    mockFetchPublicRecipes.mockReset();
    mockSearchPublicIngredients.mockResolvedValue({ items: [], meta: null });
  });

  // Cases 1, 2, 3, 4, 5
  it("supports canonical & alias autocomplete, multi-chip selection, duplicate canonical+alias block, remove chip & clear all", async () => {
    mockSearchPublicIngredients.mockImplementation(
      async ({ q }: { q?: string }) => {
        if (q === "trứng") {
          return { items: [ING_EGG], meta: null };
        }
        if (q === "thơm") {
          return { items: [ING_PINEAPPLE], meta: null };
        }
        return { items: [ING_EGG, ING_PINEAPPLE, ING_TOMATO], meta: null };
      },
    );
    mockExecuteSmartIngredientSearch.mockResolvedValue({
      items: [makeSmartResult()],
      meta: {
        page: 0,
        size: 12,
        totalElements: 1,
        totalPages: 1,
        hasNext: false,
      },
    });

    render(<SmartIngredientSearchPanel />);

    const input = screen.getByRole("combobox");
    // #1 Canonical autocomplete
    fireEvent.focus(input);
    fireEvent.change(input, { target: { value: "trứng" } });
    await screen.findByText("Trứng gà", {}, { timeout: 1000 });
    fireEvent.click(screen.getByRole("button", { name: /Trứng gà/i }));

    const chipList = screen.getByRole("list", {
      name: /Nguyên liệu đã chọn/i,
    });
    expect(within(chipList).getByText("Trứng gà")).toBeInTheDocument();

    // #2 Alias -> Canonical autocomplete ("thơm" -> "Dứa")
    fireEvent.change(input, { target: { value: "thơm" } });
    await screen.findByText(/khớp “thơm”|khớp "thơm"/i, {}, { timeout: 1000 });
    expect(screen.getByText(/Tên khác: Thơm, Khóm/i)).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: /Dứa/i }));
    expect(within(chipList).getByText("Dứa")).toBeInTheDocument();

    // #4 Duplicate prevention across canonical ("Dứa") and alias ("Thơm")
    fireEvent.change(input, { target: { value: "Thơm" } });
    fireEvent.click(screen.getByRole("button", { name: "Thêm nguyên liệu" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(/Dứa.*đã có/i);

    // #3 Free-text mixed with catalog IDs + submit POST
    fireEvent.change(input, { target: { value: "Hành tây tím" } });
    fireEvent.click(screen.getByRole("button", { name: "Thêm nguyên liệu" }));
    expect(within(chipList).getByText("Hành tây tím")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Tìm món ngay" }));
    await waitFor(() =>
      expect(mockExecuteSmartIngredientSearch).toHaveBeenCalledWith(
        {
          ingredientIds: ["ing-egg-1", "ing-dua-1"],
          ingredientNames: ["Hành tây tím"],
        },
        expect.objectContaining({ page: 0, size: 12 }),
      ),
    );

    // #5 Remove single chip & clear all
    fireEvent.click(
      screen.getByRole("button", { name: "Xóa nguyên liệu Trứng gà" }),
    );
    expect(within(chipList).queryByText("Trứng gà")).not.toBeInTheDocument();
    expect(within(chipList).getByText("Dứa")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Xóa tất cả" }));
    expect(screen.queryByRole("list", { name: /Nguyên liệu đã chọn/i })).toBeNull();
  });

  // Cases 6, 7, 8, 14
  it("guards empty/1-char inputs, handles empty & error results preserving chips/results, and never exposes includeOptionalIngredients", async () => {
    const firstSubmit = makeSmartResult({
      recipe: makeRecipeSummary({ id: "rec-prev", title: "Món giữ lại khi lỗi" }),
    });
    mockExecuteSmartIngredientSearch
      .mockResolvedValueOnce({
        items: [],
        meta: { page: 0, size: 12, totalElements: 0, totalPages: 0, hasNext: false },
      })
      .mockResolvedValueOnce({
        items: [firstSubmit],
        meta: { page: 0, size: 12, totalElements: 1, totalPages: 1, hasNext: false },
      })
      .mockRejectedValueOnce(new Error("Bạn thao tác quá nhanh, vui lòng chờ 15 giây."));

    const { container } = render(<SmartIngredientSearchPanel />);

    // #14 Never exposes includeOptionalIngredients control or wording
    expect(container.textContent).not.toMatch(/includeOptionalIngredients/i);
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();

    // #6 Empty submit guard
    fireEvent.click(screen.getByRole("button", { name: "Tìm món ngay" }));
    expect(screen.getByRole("alert")).toHaveTextContent(/ít nhất 1 nguyên liệu/i);
    expect(mockExecuteSmartIngredientSearch).not.toHaveBeenCalled();

    // #6 1-char guard
    const input = screen.getByRole("combobox");
    fireEvent.focus(input);
    fireEvent.change(input, { target: { value: "a" } });
    expect(
      await screen.findByText(/Nhập ít nhất 2 ký tự để gợi ý nguyên liệu/i),
    ).toBeInTheDocument();
    expect(mockSearchPublicIngredients).not.toHaveBeenCalledWith(
      expect.objectContaining({ q: "a" }),
    );

    // #7 Empty search result state
    fireEvent.change(input, { target: { value: "Nấm truffle" } });
    fireEvent.click(screen.getByRole("button", { name: "Thêm nguyên liệu" }));
    fireEvent.click(screen.getByRole("button", { name: "Tìm món ngay" }));
    await screen.findByText(
      "Chưa tìm thấy công thức phù hợp với nguyên liệu hiện có",
    );

    // Second successful search -> populate prior results
    fireEvent.click(screen.getByRole("button", { name: "Tìm món ngay" }));
    await screen.findByText("Món giữ lại khi lỗi");

    // #8 Error preserves chips AND prior results
    fireEvent.change(input, { target: { value: "Cà chua" } });
    fireEvent.click(screen.getByRole("button", { name: "Thêm nguyên liệu" }));
    fireEvent.click(screen.getByRole("button", { name: "Tìm món ngay" }));
    await screen.findByText(/vui lòng chờ 15 giây/i);
    const chipListAfterError = screen.getByRole("list", {
      name: /Nguyên liệu đã chọn/i,
    });
    expect(within(chipListAfterError).getByText("Nấm truffle")).toBeInTheDocument();
    expect(within(chipListAfterError).getByText("Cà chua")).toBeInTheDocument();
    expect(screen.getByText("Món giữ lại khi lỗi")).toBeInTheDocument();
  });

  // Cases 9, 10, 11, 12, 13, 14
  it("renders matchRatio %, required breakdown, matched/missing pills, alias explanation, unrecognized inputs, and pagination", async () => {
    mockExecuteSmartIngredientSearch
      .mockResolvedValueOnce({
        items: [makeSmartResult()],
        meta: {
          page: 0,
          size: 12,
          totalElements: 15,
          totalPages: 2,
          hasNext: true,
        },
      })
      .mockResolvedValueOnce({
        items: [
          makeSmartResult({
            recipe: makeRecipeSummary({
              id: "rec-page-2",
              title: "Salad Dứa trang 2",
              calories: 0,
            }),
            matchedCount: 1,
            totalRequiredIngredients: 2,
            missingCount: 1,
            matchRatio: 0.5,
            resolvedByAliases: [],
            unrecognizedInputs: [],
          }),
        ],
        meta: {
          page: 1,
          size: 12,
          totalElements: 15,
          totalPages: 2,
          hasNext: false,
        },
      });

    render(<SmartIngredientSearchPanel />);

    const input = screen.getByRole("combobox");
    fireEvent.change(input, { target: { value: "Thơm" } });
    fireEvent.click(screen.getByRole("button", { name: "Thêm nguyên liệu" }));
    fireEvent.click(screen.getByRole("button", { name: "Tìm món ngay" }));

    // #9, #10, #11, #12
    await screen.findByText("67% khớp");
    expect(
      screen.getByText("Khớp 2/3 nguyên liệu bắt buộc"),
    ).toBeInTheDocument();
    expect(screen.getByText("Thiếu 1 nguyên liệu")).toBeInTheDocument();
    expect(screen.getByText("Cá lóc đồng")).toBeInTheDocument();
    expect(screen.getByText(/Chuẩn hóa tên gọi:/i)).toBeInTheDocument();
    expect(screen.getByText("Hành tây tím")).toBeInTheDocument();

    // #13 Pagination page 2
    fireEvent.click(screen.getByRole("button", { name: "Trang sau" }));
    await waitFor(() =>
      expect(mockExecuteSmartIngredientSearch).toHaveBeenLastCalledWith(
        expect.anything(),
        expect.objectContaining({ page: 1, size: 12 }),
      ),
    );
    await screen.findByText("50% khớp");
    expect(screen.getByText("0 kcal")).toBeInTheDocument();
  });

  // Case 15: Stale autocomplete race protection
  it("prevents stale slow autocomplete response for 'th' from overwriting newer 'cà' suggestions", async () => {
    const slowThDeferred = makeDeferred<{
      items: IngredientSummaryResponse[];
      meta: null;
    }>();

    mockSearchPublicIngredients.mockImplementation(
      ({ q }: { q?: string }) => {
        if (q === "th") {
          return slowThDeferred.promise;
        }
        if (q === "cà") {
          return Promise.resolve({ items: [ING_TOMATO], meta: null });
        }
        return Promise.resolve({ items: [], meta: null });
      },
    );

    render(<SmartIngredientSearchPanel />);
    const input = screen.getByRole("combobox");
    fireEvent.focus(input);
    fireEvent.change(input, { target: { value: "th" } });

    await waitFor(
      () =>
        expect(mockSearchPublicIngredients).toHaveBeenCalledWith(
          expect.objectContaining({ q: "th" }),
        ),
      { timeout: 1000 },
    );

    fireEvent.change(input, { target: { value: "cà" } });
    await screen.findByText("Cà chua", {}, { timeout: 1000 });

    // Resolve slow 'th' response AFTER 'cà' completed
    await act(async () => {
      slowThDeferred.resolve({
        items: [
          {
            ...ING_EGG,
            id: "stale-beef",
            code: "THIT_BO",
            name: "Thịt bò thăn",
            aliases: [],
          },
        ],
        meta: null,
      });
    });

    expect(screen.getByText("Cà chua")).toBeInTheDocument();
    expect(screen.queryByText("Thịt bò thăn")).not.toBeInTheDocument();
  });

  // Cases 16, 17, 18, 19, 20, 21, 25, 26
  it("validates nutrition filters client-side (accepting 0/0.00, rejecting negatives/malformed), updates URL filters & clears cleanly", () => {
    const searchState = parseRecipeDirectoryQuery({
      q: "phở",
      category: "mon-canh",
      maxCalories: "0",
      minProteinG: "15",
    });

    render(
      <RecipeDirectoryControls
        mode="search"
        state={searchState}
        categories={SAMPLE_CATEGORIES}
        categoriesOk
      />,
    );

    const calInput = screen.getByLabelText("Calo tối đa (kcal)");
    const proteinInput = screen.getByLabelText("Đạm tối thiểu (g)");
    const carbsInput = screen.getByLabelText("Tinh bột tối đa (g)");
    const fatInput = screen.getByLabelText("Chất béo tối đa (g)");
    const hasNutrSelect = screen.getByLabelText("Dữ liệu dinh dưỡng");

    // #20 Explicit zero renders faithfully in hydrated filter input & badge
    expect(calInput).toHaveValue("0");
    expect(screen.getByText("Calo ≤ 0 kcal")).toBeInTheDocument();

    // #21 Negative & malformed rejection before router.push
    fireEvent.change(calInput, { target: { value: "-5" } });
    fireEvent.click(
      screen.getByRole("button", { name: "Áp dụng dinh dưỡng" }),
    );
    expect(screen.getByRole("alert")).toHaveTextContent(/không được là số âm/i);
    expect(routerPushMock).not.toHaveBeenCalled();

    fireEvent.change(calInput, { target: { value: "0" } });
    fireEvent.change(proteinInput, { target: { value: "abc" } });
    fireEvent.click(
      screen.getByRole("button", { name: "Áp dụng dinh dưỡng" }),
    );
    expect(screen.getByRole("alert")).toHaveTextContent(/không âm/i);
    expect(routerPushMock).not.toHaveBeenCalled();

    // #16, #17, #18, #20, #25 Valid explicit 0 + combined filters
    fireEvent.change(proteinInput, { target: { value: "0.00" } });
    fireEvent.change(carbsInput, { target: { value: "45.5" } });
    fireEvent.change(fatInput, { target: { value: "12" } });
    fireEvent.click(
      screen.getByRole("button", { name: "Áp dụng dinh dưỡng" }),
    );
    expect(routerPushMock).toHaveBeenCalledWith(
      "/search?q=ph%E1%BB%9F&category=mon-canh&maxCalories=0&minProteinG=0&maxCarbsG=45.5&maxFatG=12",
    );

    // #19 hasNutrition=true & hasNutrition=false
    fireEvent.change(hasNutrSelect, { target: { value: "true" } });
    expect(routerPushMock).toHaveBeenCalledWith(
      "/search?q=ph%E1%BB%9F&category=mon-canh&maxCalories=0&minProteinG=15&hasNutrition=true",
    );
    fireEvent.change(hasNutrSelect, { target: { value: "false" } });
    expect(routerPushMock).toHaveBeenCalledWith(
      "/search?q=ph%E1%BB%9F&category=mon-canh&maxCalories=0&minProteinG=15&hasNutrition=false",
    );

    // #26 Clear filters resets nutrition params while keeping search `q`
    fireEvent.click(screen.getByRole("button", { name: "Xóa bộ lọc" }));
    expect(routerPushMock).toHaveBeenLastCalledWith("/search?q=ph%E1%BB%9F");
  });

  // Cases 22, 23, 24: Zero vs NULL nutrition semantics
  it("distinguishes explicit 0 nutrition from NULL across summary cards, Smart Search cards, and Detail/Cooking views", () => {
    const zeroSummary = makeRecipeSummary({ id: "rec-zero", calories: 0 });
    const nullSummary = makeRecipeSummary({
      id: "rec-null",
      title: "Món chưa có dinh dưỡng",
      calories: null,
    });

    const { rerender } = render(<RecipeSummaryCard recipe={zeroSummary} />);
    expect(screen.getByText("0 kcal")).toBeInTheDocument();
    expect(
      screen.queryByText("Chưa có dữ liệu dinh dưỡng"),
    ).not.toBeInTheDocument();

    rerender(<RecipeSummaryCard recipe={nullSummary} />);
    expect(screen.getByText("Chưa có dữ liệu dinh dưỡng")).toBeInTheDocument();
    expect(screen.queryByText("0 kcal")).not.toBeInTheDocument();

    // SmartSearchRecipeCard NULL calories
    rerender(
      <SmartSearchRecipeCard item={makeSmartResult({ recipe: nullSummary })} />,
    );
    expect(screen.getByText("Chưa có dữ liệu dinh dưỡng")).toBeInTheDocument();
    expect(screen.queryByText("0 kcal")).not.toBeInTheDocument();

    // Detail + Cooking partial nutrition: 0 vs null
    rerender(<RecipeDetailView recipe={makeRecipeDetail()} />);
    expect(screen.getAllByText(/0 kcal/).length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText("0 g")).toBeInTheDocument();
    expect(screen.getAllByText("Chưa có dữ liệu").length).toBe(5);

    // Detail with completely NULL nutrition: no 0 kcal, shows neutral notice, keeps heading absent
    rerender(<RecipeDetailView recipe={makeRecipeDetail({ nutrition: null })} />);
    expect(
      screen.getByText("Chưa có dữ liệu dinh dưỡng"),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("heading", { name: "Thông tin dinh dưỡng" }),
    ).not.toBeInTheDocument();
    expect(screen.queryByText("0 kcal")).not.toBeInTheDocument();
  });

  // Cases 27, 28, 29, 30: Tab navigation, Server skip for ?tab=ingredients, non-persistence
  it("switches /explore tabs, skips fetchPublicRecipes on ?tab=ingredients, and persists nothing to Web Storage", async () => {
    const setItemSpy = vi.spyOn(Storage.prototype, "setItem");
    mockFetchPublicCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    const emptyFetch: PublicRecipesFetchResult = {
      ok: true,
      items: [],
      meta: null,
      errorCode: null,
      errorMessage: null,
    };

    try {
      const smartTabState = parseRecipeDirectoryQuery({ tab: "ingredients" });
      render(
        <RecipeDirectoryView
          mode="explore"
          state={smartTabState}
          categories={SAMPLE_CATEGORIES}
          categoriesOk
          recipesResult={emptyFetch}
        />,
      );

      expect(
        screen.getByRole("tab", { name: "Tìm theo bộ lọc" }),
      ).toHaveAttribute("href", "/explore");
      const activeTab = screen.getByRole("tab", {
        name: "Nguyên liệu trong tủ lạnh",
      });
      expect(activeTab).toHaveAttribute("aria-selected", "true");
      expect(activeTab).toHaveAttribute("href", "/explore?tab=ingredients");
      expect(
        screen.getByRole("heading", { name: "Nguyên liệu trong tủ lạnh" }),
      ).toBeInTheDocument();

      // ExplorePage Loader skips fetchPublicRecipes when tab=ingredients
      const exploreEl = ExplorePage({
        searchParams: Promise.resolve({ tab: "ingredients" }),
      });
      const suspenseEl = (
        exploreEl.props.children as unknown[]
      )[1] as React.ReactElement<{ children: React.ReactElement }>;
      const loaderEl = suspenseEl.props.children;
      const loaderType = loaderEl.type as (props: {
        searchParams: Promise<Record<string, string>>;
      }) => Promise<React.ReactElement>;
      await loaderType({ searchParams: Promise.resolve({ tab: "ingredients" }) });
      expect(mockFetchPublicRecipes).not.toHaveBeenCalled();
      expect(setItemSpy).not.toHaveBeenCalled();
    } finally {
      setItemSpy.mockRestore();
    }
  });
});
