import { fireEvent, render, screen, within } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { CategorySummaryResponse } from "@/features/categories/types";
import type {
  PublicRecipesFetchResult,
  RecipeSummaryResponse,
} from "@/features/recipes/types";
import {
  DEFAULT_RECIPE_SORT,
  parseRecipeDirectoryQuery,
} from "@/features/recipes/recipe-directory-params";

const routerPushMock = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: routerPushMock }),
}));

const mockFetchPublicCategories = vi.fn();
const mockFetchPublicRecipes = vi.fn();

vi.mock("@/features/categories/public-categories-api", async (importOriginal) => {
  const actual =
    await importOriginal<
      typeof import("@/features/categories/public-categories-api")
    >();
  return {
    ...actual,
    fetchPublicCategories: (...args: unknown[]) =>
      mockFetchPublicCategories(...args),
  };
});

vi.mock("@/features/recipes/public-recipes-api", async (importOriginal) => {
  const actual =
    await importOriginal<
      typeof import("@/features/recipes/public-recipes-api")
    >();
  return {
    ...actual,
    fetchPublicRecipes: (...args: unknown[]) => mockFetchPublicRecipes(...args),
  };
});

import ExplorePage from "@/app/explore/page";
import SearchPage from "@/app/search/page";
import { RecipeDirectoryControls } from "./RecipeDirectoryControls";
import {
  RecipeDirectorySkeleton,
  RecipeDirectoryView,
} from "./RecipeDirectoryView";

const SAMPLE_CATEGORIES: CategorySummaryResponse[] = [
  {
    id: "cat-1",
    code: "MON_NUOC",
    name: "Món nước",
    slug: "mon-nuoc",
    description: "Phở, bún và canh nóng.",
    imageUrl: null,
    sortOrder: 1,
  },
  {
    id: "cat-2",
    code: "MON_XAO",
    name: "Món xào",
    slug: "mon-xao",
    description: "Món xào nhanh cho bữa tối.",
    imageUrl: null,
    sortOrder: 2,
  },
];

function makeRecipe(
  overrides: Partial<RecipeSummaryResponse> = {},
): RecipeSummaryResponse {
  return {
    id: "rec-1",
    recipeCode: "REC-001",
    title: "Phở bò Hà Nội",
    slug: "pho-bo-ha-noi",
    summary: "Nước dùng ninh xương ngọt thanh truyền thống.",
    category: SAMPLE_CATEGORIES[0],
    author: {
      id: "user-1",
      username: "minh",
      fullName: "Đầu bếp Minh",
      avatarUrl: null,
      bio: null,
    },
    difficulty: "MEDIUM",
    prepTimeMinutes: 25,
    cookTimeMinutes: 120,
    totalTimeMinutes: 145,
    servings: 4,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    coverImageUrl: "https://res.cloudinary.com/cookly/image/upload/pho.jpg",
    calories: 510,
    tags: [{ id: "tag-1", name: "Bữa sáng", slug: "bua-sang" }],
    publishedAt: "2026-12-25T07:00:00Z",
    createdAt: "2026-12-24T07:00:00Z",
    updatedAt: "2026-12-25T07:00:00Z",
    ...overrides,
  };
}

describe("WP03-D Explore & Search Directories", () => {
  beforeEach(() => {
    routerPushMock.mockReset();
    mockFetchPublicCategories.mockReset();
    mockFetchPublicRecipes.mockReset();
  });

  it("renders accessible Skeleton state for directory Suspense fallback", () => {
    render(
      <RecipeDirectorySkeleton label="Đang tải danh sách khám phá công thức" />,
    );

    const section = screen.getByLabelText(
      "Đang tải danh sách khám phá công thức",
    );
    expect(section).toHaveAttribute("aria-busy", "true");
  });

  it("renders Explore populated results linking cards to /recipes/[slug] and pagination preserving active filters", () => {
    const state = parseRecipeDirectoryQuery({
      category: "mon-nuoc",
      difficulty: "EASY",
      maxCookTime: "30",
      sort: "cookTimeMinutes,asc",
      page: "1",
    });

    const recipesResult: PublicRecipesFetchResult = {
      ok: true,
      items: [
        makeRecipe({
          id: "r1",
          title: "Canh chua cá lóc",
          difficulty: "EASY",
          cookTimeMinutes: 25,
          totalTimeMinutes: 35,
        }),
      ],
      meta: {
        page: 1,
        size: 12,
        totalElements: 30,
        totalPages: 3,
        hasNext: true,
      },
      errorCode: null,
      errorMessage: null,
    };

    const { container } = render(
      <RecipeDirectoryView
        mode="explore"
        state={state}
        categories={SAMPLE_CATEGORIES}
        categoriesOk
        recipesResult={recipesResult}
      />,
    );

    expect(screen.getByText("Canh chua cá lóc")).toBeInTheDocument();
    expect(container.textContent).not.toMatch(/lượt xem|đánh giá|yêu thích/i);

    const recipeCardLink = container.querySelector(
      'a[href="/recipes/pho-bo-ha-noi"]',
    );
    expect(recipeCardLink).toBeInTheDocument();

    const links = container.querySelectorAll("a");
    for (const anchor of links) {
      const href = anchor.getAttribute("href") ?? "";
      expect(href).not.toBe("#");
    }

    const paginationNav = screen.getByRole("navigation", {
      name: "Phân trang công thức",
    });
    const nextLink = within(paginationNav).getByRole("link", {
      name: /Trang sau/i,
    });
    const nextHref = nextLink.getAttribute("href") ?? "";
    expect(nextHref).toContain("category=mon-nuoc");
    expect(nextHref).toContain("difficulty=EASY");
    expect(nextHref).toContain("maxCookTime=30");
    expect(nextHref).toContain("sort=cookTimeMinutes%2Casc");
    expect(nextHref).toContain("page=2");

    const currentPageLink = within(paginationNav).getByRole("link", {
      name: "Trang 2",
    });
    expect(currentPageLink).toHaveAttribute("aria-current", "page");
  });

  it("handles Search empty query without displaying all recipes, plus empty results and API errors distinctly", () => {
    const emptyQueryState = parseRecipeDirectoryQuery({});
    const { rerender } = render(
      <RecipeDirectoryView
        mode="search"
        state={emptyQueryState}
        categories={SAMPLE_CATEGORIES}
        categoriesOk
        recipesResult={null}
      />,
    );

    expect(
      screen.getByText("Nhập từ khóa để tìm kiếm công thức"),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Khám phá kho công thức" })).toHaveAttribute(
      "href",
      "/explore",
    );

    const noResultState = parseRecipeDirectoryQuery({
      q: "từ-khóa-không-có",
      difficulty: "HARD",
    });
    rerender(
      <RecipeDirectoryView
        mode="search"
        state={noResultState}
        categories={SAMPLE_CATEGORIES}
        categoriesOk
        recipesResult={{
          ok: true,
          items: [],
          meta: {
            page: 0,
            size: 12,
            totalElements: 0,
            totalPages: 0,
            hasNext: false,
          },
          errorCode: null,
          errorMessage: null,
        }}
      />,
    );

    expect(
      screen.getByText("Không tìm thấy công thức cho “từ-khóa-không-có”"),
    ).toBeInTheDocument();

    rerender(
      <RecipeDirectoryView
        mode="search"
        state={noResultState}
        categories={SAMPLE_CATEGORIES}
        categoriesOk={false}
        recipesResult={{
          ok: false,
          items: [],
          meta: null,
          errorCode: "BACKEND_UNAVAILABLE",
          errorMessage: "Chưa thể kết nối tới máy chủ công thức lúc này.",
        }}
      />,
    );

    expect(
      screen.getByRole("alert"),
    ).toHaveTextContent(/Chưa thể tải kết quả tìm kiếm/i);
  });

  it("navigates via router.push on search submit, filter updates, clear filters, and syncs Browser Back/Forward props", () => {
    const initialExplore = parseRecipeDirectoryQuery({});
    const { rerender } = render(
      <RecipeDirectoryControls
        mode="explore"
        state={initialExplore}
        categories={SAMPLE_CATEGORIES}
        categoriesOk
      />,
    );

    const input = screen.getByRole("searchbox", {
      name: "Tìm kiếm công thức nấu ăn",
    });
    fireEvent.change(input, { target: { value: "  phở bò  " } });
    fireEvent.submit(input.closest("form") as HTMLFormElement);
    expect(routerPushMock).toHaveBeenCalledWith("/search?q=ph%E1%BB%9F+b%C3%B2");

    fireEvent.change(screen.getByLabelText("Danh mục"), {
      target: { value: "mon-xao" },
    });
    expect(routerPushMock).toHaveBeenCalledWith("/explore?category=mon-xao");

    fireEvent.change(screen.getByLabelText("Độ khó"), {
      target: { value: "EASY" },
    });
    expect(routerPushMock).toHaveBeenCalledWith("/explore?difficulty=EASY");

    fireEvent.change(screen.getByLabelText("Thời gian nấu"), {
      target: { value: "30" },
    });
    expect(routerPushMock).toHaveBeenCalledWith("/explore?maxCookTime=30");

    fireEvent.change(screen.getByLabelText("Sắp xếp"), {
      target: { value: "title,asc" },
    });
    expect(routerPushMock).toHaveBeenCalledWith("/explore?sort=title%2Casc");

    // Simulate Clear filters on Search keeping keyword `q`.
    const filteredSearch = parseRecipeDirectoryQuery({
      q: "phở",
      category: "mon-nuoc",
      difficulty: "EASY",
    });
    rerender(
      <RecipeDirectoryControls
        mode="search"
        state={filteredSearch}
        categories={SAMPLE_CATEGORIES}
        categoriesOk
      />,
    );
    expect(input).toHaveValue("phở");

    fireEvent.click(screen.getByRole("button", { name: "Xóa bộ lọc" }));
    expect(routerPushMock).toHaveBeenLastCalledWith("/search?q=ph%E1%BB%9F");

    // Simulate Browser Back/Forward prop change back to Explore root.
    rerender(
      <RecipeDirectoryControls
        mode="explore"
        state={{
          ...initialExplore,
          sort: DEFAULT_RECIPE_SORT,
        }}
        categories={SAMPLE_CATEGORIES}
        categoriesOk
      />,
    );
    expect(input).toHaveValue("");
  });

  it("validates empty and >120 char queries cleanly without invoking router.push", () => {
    render(
      <RecipeDirectoryControls
        mode="search"
        state={parseRecipeDirectoryQuery({ q: "bún" })}
        categories={SAMPLE_CATEGORIES}
        categoriesOk
      />,
    );

    const input = screen.getByRole("searchbox", {
      name: "Tìm kiếm công thức nấu ăn",
    });
    fireEvent.change(input, { target: { value: "   " } });
    fireEvent.submit(input.closest("form") as HTMLFormElement);

    expect(routerPushMock).not.toHaveBeenCalled();
    expect(screen.getByRole("status")).toHaveTextContent(/Vui lòng nhập/);

    fireEvent.change(input, { target: { value: "a".repeat(125) } });
    fireEvent.submit(input.closest("form") as HTMLFormElement);
    expect(routerPushMock).not.toHaveBeenCalled();
    expect(screen.getByRole("alert")).toHaveTextContent(/120 ký tự/);
  });

  it("SearchPage does NOT call fetchPublicRecipes on empty query while ExplorePage fetches filtered dataset", async () => {
    mockFetchPublicCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    mockFetchPublicRecipes.mockResolvedValue({
      ok: true,
      items: [],
      meta: {
        page: 0,
        size: 12,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
      },
      errorCode: null,
      errorMessage: null,
    });

    const searchElement = SearchPage({
      searchParams: Promise.resolve({ q: "   " }),
    });
    // Render nested Server Component loader directly to verify data-fetch contract.
    const suspenseChild = (
      searchElement.props.children as unknown[]
    )[1] as React.ReactElement<{
      children: React.ReactElement;
    }>;
    const loaderEl = suspenseChild.props.children;
    const loaderType = loaderEl.type as (props: {
      searchParams: Promise<Record<string, string>>;
    }) => Promise<React.ReactElement>;
    await loaderType({ searchParams: Promise.resolve({ q: "   " }) });
    expect(mockFetchPublicRecipes).not.toHaveBeenCalled();

    const exploreElement = ExplorePage({
      searchParams: Promise.resolve({ category: "mon-nuoc", difficulty: "EASY" }),
    });
    const exploreSuspenseChild = (
      exploreElement.props.children as unknown[]
    )[1] as React.ReactElement<{
      children: React.ReactElement;
    }>;
    const exploreLoader = exploreSuspenseChild.props.children;
    const exploreLoaderType = exploreLoader.type as (props: {
      searchParams: Promise<Record<string, string>>;
    }) => Promise<React.ReactElement>;
    await exploreLoaderType({
      searchParams: Promise.resolve({ category: "mon-nuoc", difficulty: "EASY" }),
    });
    expect(mockFetchPublicRecipes).toHaveBeenCalledWith({
      category: "mon-nuoc",
      difficulty: "EASY",
      page: 0,
      size: 12,
      sort: "publishedAt,desc",
    });
  });
});
