import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import type {
  PublicRecipesFetchResult,
  RecipeSummaryResponse,
} from "@/features/recipes/types";
import {
  FeaturedRecipesContent,
  FeaturedRecipesSkeleton,
} from "./FeaturedRecipesSection";

const MOCK_RECIPES: RecipeSummaryResponse[] = [
  {
    id: "r1",
    recipeCode: "REC-001",
    title: "Phở bò Hà Nội gia truyền",
    slug: "pho-bo-ha-noi-gia-truyen",
    summary: "Nước dùng ninh xương ống đậm vị thảo mộc cùng thịt bò thái mỏng.",
    category: {
      id: "c1",
      code: "MON_NUOC",
      name: "Món nước",
      slug: "mon-nuoc",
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
    difficulty: "MEDIUM",
    prepTimeMinutes: 25,
    cookTimeMinutes: 120,
    totalTimeMinutes: 145,
    servings: 4,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    coverImageUrl: "https://res.cloudinary.com/cookly/image/upload/pho.jpg",
    calories: 510,
    tags: [{ id: "t1", name: "Bữa sáng", slug: "bua-sang" }],
    publishedAt: "2026-12-25T07:00:00Z",
    createdAt: "2026-12-24T07:00:00Z",
    updatedAt: "2026-12-25T07:00:00Z",
  },
  {
    id: "r2",
    recipeCode: "REC-002",
    title: "Bún chả nướng than hoa",
    slug: "bun-cha-nuong",
    summary: "Chả thịt băm nướng thơm lừng chấm nước mắm chua ngọt.",
    category: {
      id: "c2",
      code: "BUN_PHO",
      name: "Bún phở",
      slug: "bun-pho",
      description: null,
      imageUrl: null,
      sortOrder: 2,
    },
    author: null,
    difficulty: "EASY",
    prepTimeMinutes: 15,
    cookTimeMinutes: 25,
    totalTimeMinutes: 40,
    servings: 2,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    coverImageUrl: null,
    calories: null,
    tags: [],
    publishedAt: "2026-12-24T09:00:00Z",
    createdAt: "2026-12-23T09:00:00Z",
    updatedAt: "2026-12-24T09:00:00Z",
  },
];

describe("FeaturedRecipesSection & RecipeSummaryCard", () => {
  it("renders accessible Skeleton state while streaming", () => {
    render(<FeaturedRecipesSkeleton />);

    const section = screen.getByLabelText("Đang tải Món ngon hôm nay");
    expect(section).toHaveAttribute("aria-busy", "true");
  });

  it("renders published Backend recipes without synthetic rating/view metrics or dead detail links", () => {
    const result: PublicRecipesFetchResult = {
      ok: true,
      items: MOCK_RECIPES,
      meta: {
        page: 0,
        size: 5,
        totalElements: 2,
        totalPages: 1,
        hasNext: false,
      },
      errorCode: null,
      errorMessage: null,
    };

    render(<FeaturedRecipesContent result={result} />);

    expect(
      screen.getByRole("heading", { level: 2, name: "Món ngon hôm nay" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Những gợi ý đầy cảm hứng cho bữa ăn của bạn."),
    ).toBeInTheDocument();

    expect(screen.getByText("Phở bò Hà Nội gia truyền")).toBeInTheDocument();
    expect(screen.getByText("Bún chả nướng than hoa")).toBeInTheDocument();
    expect(screen.getByText("145 phút")).toBeInTheDocument();
    expect(screen.getByText("4 phần")).toBeInTheDocument();
    expect(screen.getByText("510 kcal")).toBeInTheDocument();
    expect(screen.getByText("Đầu bếp Minh")).toBeInTheDocument();
    expect(screen.getByText("Trung bình")).toBeInTheDocument();
    expect(screen.getByText("Dễ")).toBeInTheDocument();

    // Must not inject synthetic popularity metrics while linking cards cleanly to /recipes/[slug].
    expect(
      screen.queryByText(/đánh giá|lượt xem|yêu thích nhất/i),
    ).not.toBeInTheDocument();
    const links = screen.getAllByRole("link");
    expect(links.map((link) => link.getAttribute("href"))).toEqual([
      "/recipes/pho-bo-ha-noi-gia-truyen",
      "/recipes/bun-cha-nuong",
    ]);
  });

  it("renders EmptyState cleanly when no published recipes exist", () => {
    render(
      <FeaturedRecipesContent
        result={{
          ok: true,
          items: [],
          meta: {
            page: 0,
            size: 5,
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
      screen.getByRole("heading", { name: "Chưa có công thức nổi bật" }),
    ).toBeInTheDocument();
  });

  it("renders friendly ErrorState when Backend API is unavailable", () => {
    render(
      <FeaturedRecipesContent
        result={{
          ok: false,
          items: [],
          meta: null,
          errorCode: "BACKEND_UNAVAILABLE",
          errorMessage:
            "Chưa thể kết nối tới máy chủ công thức lúc này. Vui lòng thử lại sau ít phút.",
        }}
      />,
    );

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Chưa thể tải món ngon hôm nay",
    );
    expect(screen.getByRole("alert")).toHaveTextContent(
      "Chưa thể kết nối tới máy chủ công thức lúc này",
    );
  });
});
