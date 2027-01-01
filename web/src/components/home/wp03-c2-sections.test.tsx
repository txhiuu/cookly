import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { SiteFooter } from "@/components/layout/SiteFooter";
import type { PublicCategoriesFetchResult } from "@/features/categories/types";
import type {
  PublicRecipesFetchResult,
  RecipeSummaryResponse,
} from "@/features/recipes/types";
import {
  CategoryDiscoveryContent,
  CategoryDiscoverySkeleton,
} from "./CategoryDiscoverySection";
import { CommunityAndNewsletterSection } from "./CommunityAndNewsletterSection";
import { EditorialRecipeRowSkeleton } from "./EditorialRecipeRowSection";
import { EasyRecipesContent, QuickRecipesContent } from "./RecipeDiscoverySections";

function makeRecipe(
  overrides: Partial<RecipeSummaryResponse> = {},
): RecipeSummaryResponse {
  return {
    id: "r1",
    recipeCode: "REC-001",
    title: "Đậu hũ sốt cà chua",
    slug: "dau-hu-sot-ca-chua",
    summary: "Đậu hũ chiên vàng om cà chua chín mềm vừa ăn.",
    category: {
      id: "c1",
      code: "MON_CHAY",
      name: "Món chay",
      slug: "mon-chay",
      description: null,
      imageUrl: null,
      sortOrder: 1,
    },
    author: {
      id: "u1",
      username: "minh",
      fullName: "Đầu bếp Minh",
      avatarUrl: null,
      bio: null,
    },
    difficulty: "EASY",
    prepTimeMinutes: 10,
    cookTimeMinutes: 15,
    totalTimeMinutes: 25,
    servings: 2,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    coverImageUrl: null,
    calories: null,
    tags: [],
    publishedAt: "2026-12-25T07:00:00Z",
    createdAt: "2026-12-24T07:00:00Z",
    updatedAt: "2026-12-25T07:00:00Z",
    ...overrides,
  };
}

describe("WP03-C2 CategoryDiscoverySection", () => {
  it("renders accessible Skeleton state while categories load", () => {
    render(<CategoryDiscoverySkeleton />);

    const section = screen.getByLabelText("Đang tải Khám phá theo danh mục");
    expect(section).toHaveAttribute("aria-busy", "true");
  });

  it("renders active categories with heading hierarchy h2, optional nullable fallback, and no synthetic recipe counts or dead routes", () => {
    const result: PublicCategoriesFetchResult = {
      ok: true,
      items: [
        {
          id: "cat-1",
          code: "MON_NUOC",
          name: "Món nước",
          slug: "mon-nuoc",
          description: "Phở, bún và canh nóng thanh vị.",
          imageUrl:
            "https://res.cloudinary.com/cookly/image/upload/mon-nuoc.jpg",
          sortOrder: 1,
        },
        {
          id: "cat-2",
          code: "BANH_NGOT",
          name: "Bánh ngọt",
          slug: "banh-ngot",
          description: null,
          imageUrl: null,
          sortOrder: 2,
        },
      ],
      meta: null,
      errorCode: null,
      errorMessage: null,
    };

    const { container } = render(<CategoryDiscoveryContent result={result} />);

    expect(container.querySelector("h1")).toBeNull();
    expect(
      screen.getByRole("heading", { level: 2, name: "Khám phá theo danh mục" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { level: 3, name: "Món nước" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Phở, bún và canh nóng thanh vị."),
    ).toBeInTheDocument();
    expect(screen.getByAltText("Món nước")).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { level: 3, name: "Bánh ngọt" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("img", { name: "Bánh ngọt" })).toBeInTheDocument();
    const links = Array.from(container.querySelectorAll("a")).map((a) =>
      a.getAttribute("href"),
    );
    expect(links).toEqual([
      "/explore",
      "/explore?category=mon-nuoc",
      "/explore?category=banh-ngot",
    ]);
    for (const href of links) {
      expect(href).not.toContain("/categories/");
      expect(href).not.toBe("#");
    }
    expect(container.textContent).not.toMatch(/\d+\s+công thức/i);
  });

  it("renders honest EmptyState and ErrorState without crashing", () => {
    const emptyResult: PublicCategoriesFetchResult = {
      ok: true,
      items: [],
      meta: null,
      errorCode: null,
      errorMessage: null,
    };

    const { rerender } = render(
      <CategoryDiscoveryContent result={emptyResult} />,
    );
    expect(screen.getByText("Chưa có danh mục món ăn")).toBeInTheDocument();

    const errResult: PublicCategoriesFetchResult = {
      ok: false,
      items: [],
      meta: null,
      errorCode: "BACKEND_UNAVAILABLE",
      errorMessage: "Chưa thể kết nối tới máy chủ danh mục lúc này.",
    };
    rerender(<CategoryDiscoveryContent result={errResult} />);
    expect(
      screen.getByText("Chưa thể tải danh mục món ăn"),
    ).toBeInTheDocument();
  });
});

describe("WP03-C2 EasyRecipesSection & QuickRecipesSection", () => {
  it("renders accessible Skeleton state for editorial recipe rows", () => {
    render(
      <EditorialRecipeRowSkeleton
        id="quick-recipes"
        ariaLabel="Đang tải Vào bếp nhanh dưới 30 phút"
        tint
      />,
    );

    const section = screen.getByLabelText(
      "Đang tải Vào bếp nhanh dưới 30 phút",
    );
    expect(section).toHaveAttribute("aria-busy", "true");
  });

  it("renders EasyRecipesContent with h2 heading, EASY-only filtering, and zero popularity claims", () => {
    const result: PublicRecipesFetchResult = {
      ok: true,
      items: [
        makeRecipe({
          id: "easy-1",
          title: "Trứng đúc thịt mềm",
          difficulty: "EASY",
        }),
        makeRecipe({
          id: "med-skip",
          title: "Vịt quay Bắc Kinh",
          difficulty: "MEDIUM",
        }),
      ],
      meta: null,
      errorCode: null,
      errorMessage: null,
    };

    const { container } = render(<EasyRecipesContent result={result} />);

    expect(container.querySelector("h1")).toBeNull();
    expect(
      screen.getByRole("heading", { level: 2, name: "Gợi ý dễ nấu mỗi ngày" }),
    ).toBeInTheDocument();
    expect(screen.getByText("Trứng đúc thịt mềm")).toBeInTheDocument();
    expect(screen.queryByText("Vịt quay Bắc Kinh")).not.toBeInTheDocument();
    expect(container.textContent).not.toMatch(/yêu thích nhất|xếp hạng|đánh giá \d/i);
  });

  it("renders QuickRecipesContent enforcing strict totalTimeMinutes <= 30", () => {
    const result: PublicRecipesFetchResult = {
      ok: true,
      items: [
        makeRecipe({
          id: "quick-valid",
          title: "Cải ngọt xào tỏi",
          prepTimeMinutes: 10,
          cookTimeMinutes: 15,
          totalTimeMinutes: 25,
        }),
        makeRecipe({
          id: "long-prep-rejected",
          title: "Sườn rim cần sơ chế lâu",
          prepTimeMinutes: 20,
          cookTimeMinutes: 25,
          totalTimeMinutes: 45,
        }),
      ],
      meta: null,
      errorCode: null,
      errorMessage: null,
    };

    const { container } = render(<QuickRecipesContent result={result} />);

    expect(container.querySelector("h1")).toBeNull();
    expect(
      screen.getByRole("heading", {
        level: 2,
        name: "Vào bếp nhanh dưới 30 phút",
      }),
    ).toBeInTheDocument();
    expect(screen.getByText("Tổng thời gian ≤ 30 phút")).toBeInTheDocument();
    expect(screen.getByText("Cải ngọt xào tỏi")).toBeInTheDocument();
    expect(
      screen.queryByText("Sườn rim cần sơ chế lâu"),
    ).not.toBeInTheDocument();
  });

  it("shows honest EmptyState in QuickRecipesContent if all returned cookTime<=30 items exceed 30m total time", () => {
    const result: PublicRecipesFetchResult = {
      ok: true,
      items: [
        makeRecipe({
          id: "over-total",
          title: "Món chuẩn bị lâu",
          prepTimeMinutes: 25,
          cookTimeMinutes: 20,
          totalTimeMinutes: 45,
        }),
      ],
      meta: null,
      errorCode: null,
      errorMessage: null,
    };

    render(<QuickRecipesContent result={result} />);
    expect(
      screen.getByText("Chưa có món nấu nhanh dưới 30 phút"),
    ).toBeInTheDocument();
  });
});

describe("WP03-C2 CommunityAndNewsletterSection & SiteFooter", () => {
  it("renders live Community Showcase entry link cleanly alongside honest Newsletter teaser without inert email inputs", () => {
    const { container } = render(<CommunityAndNewsletterSection />);

    expect(container.querySelector("h1")).toBeNull();
    expect(
      screen.getByRole("heading", {
        level: 2,
        name: "Câu chuyện cộng đồng Cookly",
      }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: /Khám phá Góc Cộng đồng/i }),
    ).toHaveAttribute("href", "/community");
    expect(
      screen.getByRole("heading", {
        level: 2,
        name: "Bản tin gợi ý vào bếp",
      }),
    ).toBeInTheDocument();
    expect(container.querySelector("input")).toBeNull();
    expect(container.querySelector("form")).toBeNull();
    expect(container.querySelector("button")).toBeNull();
    expect(screen.getByText(/không thu thập địa chỉ email/i)).toBeInTheDocument();
  });

  it("renders complete SiteFooter with real on-page anchor routes, no dead href='#', and exact Cookly tagline", () => {
    render(<SiteFooter />);

    const footer = screen.getByRole("contentinfo");
    expect(within(footer).queryByRole("heading", { level: 1 })).toBeNull();
    expect(within(footer).getByText("COOKLY")).toBeInTheDocument();
    expect(
      within(footer).getByText("Mỗi món ngon – Một câu chuyện"),
    ).toBeInTheDocument();

    const links = within(footer).getAllByRole("link");
    expect(links.length).toBe(18);

    const hrefs = links.map((link) => link.getAttribute("href"));
    expect(hrefs).toEqual([
      "/",
      "/",
      "/explore",
      "/search",
      "/recipes/new",
      "/#featured-recipes",
      "/#categories",
      "/#easy-recipes",
      "/#quick-recipes",
      "/meal-planner",
      "/shopping-lists",
      "/login",
      "/register",
      "/profile",
      "/favorites",
      "/notifications",
      "/community",
      "/#newsletter",
    ]);
    for (const href of hrefs) {
      expect(href).not.toBe("#");
      expect(href).not.toContain("/recipes/pho");
    }

    expect(within(footer).queryByText("WP03-D")).not.toBeInTheDocument();
    expect(within(footer).queryByText("WP03-E")).not.toBeInTheDocument();
    expect(within(footer).queryByText("WP03-F")).not.toBeInTheDocument();
    expect(within(footer).queryByText("WP03-G")).not.toBeInTheDocument();
    expect(within(footer).queryByText("Batch 05")).not.toBeInTheDocument();
    expect(
      within(footer).getByRole("link", { name: "Thực đơn tuần" }),
    ).toHaveAttribute("href", "/meal-planner");
    expect(
      within(footer).getByRole("link", { name: "Danh sách đi chợ" }),
    ).toHaveAttribute("href", "/shopping-lists");
  });
});
