import { fireEvent, render, screen, within } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { PublicRecipeDetail } from "@/features/recipes/types";

const mockFetchPublicRecipeDetail = vi.fn();
const mockNotFound = vi.fn(() => {
  throw new Error("NEXT_NOT_FOUND");
});

vi.mock("@/features/recipes/public-recipes-api", async (importOriginal) => {
  const actual =
    await importOriginal<
      typeof import("@/features/recipes/public-recipes-api")
    >();
  return {
    ...actual,
    fetchPublicRecipeDetail: (...args: unknown[]) =>
      mockFetchPublicRecipeDetail(...args),
  };
});

vi.mock("next/navigation", async (importOriginal) => {
  const actual = await importOriginal<typeof import("next/navigation")>();
  return {
    ...actual,
    notFound: () => mockNotFound(),
  };
});

import RecipeDetailPage, { generateMetadata } from "@/app/recipes/[slug]/page";
import { RecipeSummaryCard } from "@/components/home/RecipeSummaryCard";
import { RecipeDetailSkeleton, RecipeDetailView } from "./RecipeDetailView";

function makePublicDetail(
  overrides: Partial<PublicRecipeDetail> = {},
): PublicRecipeDetail {
  return {
    id: "rec-1",
    recipeCode: "PHO-001",
    title: "Phở bò Hà Nội gia truyền",
    slug: "pho-bo-ha-noi-gia-truyen",
    summary: "Nước dùng ninh xương ống thơm mùi quế hồi, thịt bò mềm ngọt.",
    description:
      "Phở bò Hà Nội là món ăn buổi sáng quen thuộc mang đậm hương vị truyền thống.",
    category: {
      id: "cat-1",
      code: "MON_NUOC",
      name: "Món nước",
      slug: "mon-nuoc",
      description: null,
      imageUrl: null,
      sortOrder: 1,
    },
    author: {
      id: "user-1",
      username: "minh_chef",
      fullName: "Đầu bếp Minh",
      avatarUrl: null,
      bio: null,
    },
    difficulty: "MEDIUM",
    prepTimeMinutes: 30,
    cookTimeMinutes: 120,
    totalTimeMinutes: 150,
    servings: 4,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    publishedAt: "2026-12-25T07:00:00Z",
    createdAt: "2026-12-24T07:00:00Z",
    updatedAt: "2026-12-25T07:00:00Z",
    ingredients: [
      {
        id: "ing-1",
        ingredientId: "master-1",
        ingredientName: "Xương ống bò",
        groupName: "Nước dùng",
        quantity: 1000,
        unit: "g",
        preparationNote: "rửa sạch, chần nước sôi",
        optional: false,
        sortOrder: 0,
      },
      {
        id: "ing-2",
        ingredientId: "master-2",
        ingredientName: "Bánh phở tươi",
        groupName: "Thịt & Bánh phở",
        quantity: 500,
        unit: "g",
        preparationNote: null,
        optional: false,
        sortOrder: 1,
      },
      {
        id: "ing-3",
        ingredientId: null,
        ingredientName: "Quẩy giòn",
        groupName: "Thịt & Bánh phở",
        quantity: null,
        unit: null,
        preparationNote: "ăn kèm tùy thích",
        optional: true,
        sortOrder: 2,
      },
    ],
    cookingSteps: [
      {
        id: "step-1",
        stepNumber: 1,
        title: "Chần xương và nướng gia vị",
        instruction: "Chần xương bò 5 phút, nướng thơm hành tây, gừng và hồi quế.",
        durationSeconds: 900,
        tip: "Nướng gừng xém vỏ giúp nước dùng thơm hơn.",
      },
      {
        id: "step-2",
        stepNumber: 2,
        title: "Ninh nước dùng",
        instruction: "Hầm xương lửa nhỏ trong 2 giờ, thường xuyên hớt bọt.",
        durationSeconds: 7200,
        tip: null,
      },
      {
        id: "step-3",
        stepNumber: 3,
        title: "Trình bày tô phở",
        instruction: "Trụng bánh phở, xếp thịt bò thái mỏng và chan nước dùng sôi.",
        durationSeconds: null,
        tip: null,
      },
    ],
    images: [
      {
        id: "img-cover",
        imageType: "COVER",
        cookingStepId: null,
        stepNumber: null,
        cloudinaryPublicId: "cookly/pho-cover",
        imageUrl: "https://res.cloudinary.com/cookly/image/upload/pho.jpg",
        altText: "Tô phở bò Hà Nội nóng hổi",
        primary: true,
        sortOrder: 0,
      },
      {
        id: "img-gallery",
        imageType: "GALLERY",
        cookingStepId: null,
        stepNumber: null,
        cloudinaryPublicId: "cookly/pho-gal",
        imageUrl: "https://res.cloudinary.com/cookly/image/upload/pho-2.jpg",
        altText: "Đĩa rau thơm ăn kèm phở",
        primary: false,
        sortOrder: 1,
      },
      {
        id: "img-step-1",
        imageType: "STEP",
        cookingStepId: "step-1",
        stepNumber: 1,
        cloudinaryPublicId: "cookly/pho-step1",
        imageUrl: "https://res.cloudinary.com/cookly/image/upload/step1.jpg",
        altText: "Nướng hành gừng thơm",
        primary: false,
        sortOrder: 2,
      },
    ],
    nutrition: {
      calories: 520,
      proteinG: 29.5,
      carbsG: 58,
      fatG: 16,
      fiberG: 2.5,
      sugarG: 4,
      sodiumMg: 890,
      servingUnit: "1 tô",
    },
    tags: [{ id: "tag-1", name: "Bữa sáng", slug: "bua-sang" }],
    ...overrides,
  };
}

describe("WP03-E Recipe Detail & Cooking Experience", () => {
  beforeEach(() => {
    mockFetchPublicRecipeDetail.mockReset();
    mockNotFound.mockClear();
  });

  it("renders accessible Skeleton state while Recipe Detail loads", () => {
    render(<RecipeDetailSkeleton />);

    const skeleton = screen.getByLabelText("Đang tải chi tiết công thức");
    expect(skeleton).toHaveAttribute("aria-busy", "true");
  });

  it("renders complete Recipe Detail DTO sections, breadcrumb, metadata, nutrition, gallery, and zero fabricated metrics", () => {
    const recipe = makePublicDetail();
    const { container } = render(<RecipeDetailView recipe={recipe} />);

    // Single H1
    const h1s = container.querySelectorAll("h1");
    expect(h1s).toHaveLength(1);
    expect(h1s[0]).toHaveTextContent("Phở bò Hà Nội gia truyền");

    // Breadcrumb navigation
    const breadcrumb = screen.getByRole("navigation", {
      name: "Đường dẫn trang",
    });
    expect(
      within(breadcrumb).getByRole("link", { name: "Trang chủ" }),
    ).toHaveAttribute("href", "/");
    expect(
      within(breadcrumb).getByRole("link", { name: "Khám phá công thức" }),
    ).toHaveAttribute("href", "/explore");

    // Metadata & category/tag links
    expect(screen.getByText("30 phút")).toBeInTheDocument();
    expect(screen.getAllByText("120 phút").length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText("150 phút")).toBeInTheDocument();
    expect(screen.getByText("4 phần")).toBeInTheDocument();
    expect(screen.getAllByText(/520 kcal/).length).toBeGreaterThanOrEqual(2);
    expect(
      screen.getByRole("link", { name: "Món nước" }),
    ).toHaveAttribute("href", "/explore?category=mon-nuoc");
    expect(
      screen.getByRole("link", { name: "#Bữa sáng" }),
    ).toHaveAttribute("href", "/explore?tag=bua-sang");

    // Gallery & Step images
    expect(
      screen.getByAltText("Tô phở bò Hà Nội nóng hổi"),
    ).toBeInTheDocument();
    expect(
      screen.getByAltText("Đĩa rau thơm ăn kèm phở"),
    ).toBeInTheDocument();
    expect(screen.getAllByAltText("Nướng hành gừng thơm").length).toBeGreaterThan(
      0,
    );

    // Nutrition card rendered cleanly
    expect(
      screen.getByRole("heading", { name: "Thông tin dinh dưỡng" }),
    ).toBeInTheDocument();
    expect(screen.getByText("29.5 g")).toBeInTheDocument();

    // No synthetic views metrics; Favorite, Community link & Report trigger present
    expect(container.textContent).not.toMatch(/lượt xem/i);
    const cookingModeLinks = screen.getAllByRole("link", {
      name: /Chế độ nấu tập trung/i,
    });
    expect(cookingModeLinks.length).toBeGreaterThanOrEqual(1);
    for (const link of cookingModeLinks) {
      expect(link).toHaveAttribute(
        "href",
        "/recipes/pho-bo-ha-noi-gia-truyen/cooking",
      );
    }
    expect(
      screen.getByRole("button", { name: /Lưu công thức/i }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: /Xem thành phẩm cộng đồng/i }),
    ).toHaveAttribute("href", "/community?recipeId=rec-1");
    expect(
      screen.getByRole("button", { name: /Báo cáo công thức/i }),
    ).toBeInTheDocument();
  });

  it("omits optional missing fields cleanly (null category/nutrition/description/coverImage fallback)", () => {
    const minimal = makePublicDetail({
      summary: null,
      description: null,
      category: null,
      author: null,
      publishedAt: null,
      nutrition: null,
      images: [],
      tags: [],
    });

    render(<RecipeDetailView recipe={minimal} />);

    expect(
      screen.queryByRole("heading", { name: "Thông tin dinh dưỡng" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("heading", { name: "Cảm hứng từ gian bếp" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("heading", { name: "Hình ảnh món ăn" }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByText("Chưa có ảnh bìa cho Phở bò Hà Nội gia truyền"),
    ).toBeInTheDocument();
  });

  it("supports accessible local Ingredient Checklist and localStorage/sessionStorage non-persistence", () => {
    const recipe = makePublicDetail();
    const setItemSpy = vi.spyOn(Storage.prototype, "setItem");

    try {
      render(<RecipeDetailView recipe={recipe} />);

      expect(screen.getByText("Đã chuẩn bị 0/3")).toBeInTheDocument();
      expect(screen.getByText("1000 g")).toBeInTheDocument();
      expect(screen.getByText("Tùy chọn")).toBeInTheDocument();

      const firstCheckbox = screen.getByRole("checkbox", {
        name: "Đánh dấu nguyên liệu Xương ống bò",
      });
      fireEvent.click(firstCheckbox);
      expect(firstCheckbox).toBeChecked();
      expect(screen.getByText("Đã chuẩn bị 1/3")).toBeInTheDocument();

      fireEvent.click(screen.getByRole("button", { name: "Bỏ chọn tất cả" }));
      expect(firstCheckbox).not.toBeChecked();
      expect(screen.getByText("Đã chuẩn bị 0/3")).toBeInTheDocument();
      expect(setItemSpy).not.toHaveBeenCalled();
    } finally {
      setItemSpy.mockRestore();
    }
  });

  it("supports Cooking Step Previous/Next navigation, step completion, progressbar, and reset", () => {
    const recipe = makePublicDetail();
    render(<RecipeDetailView recipe={recipe} />);

    const progressbar = screen.getByRole("progressbar", {
      name: "Tiến độ các bước thực hiện",
    });
    expect(progressbar).toHaveAttribute("aria-valuenow", "0");
    expect(progressbar).toHaveAttribute("aria-valuemax", "3");

    const prevBtn = screen.getByRole("button", { name: "Bước trước" });
    const nextBtn = screen.getByRole("button", { name: "Bước tiếp theo" });
    expect(prevBtn).toBeDisabled();
    expect(nextBtn).toBeEnabled();

    // Mark step 1 done in spotlight card
    fireEvent.click(
      screen.getByRole("button", { name: "Đánh dấu xong bước 1" }),
    );
    expect(progressbar).toHaveAttribute("aria-valuenow", "1");
    expect(screen.getByText("Hoàn thành 1/3")).toBeInTheDocument();

    // Move to step 2 via Next
    fireEvent.click(nextBtn);
    expect(prevBtn).toBeEnabled();
    const step2Spotlight = screen.getByLabelText(
      "Bước nấu đang tập trung: Bước 2",
    );
    expect(step2Spotlight).toHaveTextContent("Ninh nước dùng");
    expect(within(step2Spotlight).getByText("Bước 2 / 3")).toBeInTheDocument();

    // Move to step 3 via Next -> Next disabled on final step
    fireEvent.click(nextBtn);
    expect(
      within(
        screen.getByLabelText("Bước nấu đang tập trung: Bước 3"),
      ).getByText("Bước 3 / 3"),
    ).toBeInTheDocument();
    expect(nextBtn).toBeDisabled();

    // Jump back via Prev
    fireEvent.click(prevBtn);
    expect(
      within(
        screen.getByLabelText("Bước nấu đang tập trung: Bước 2"),
      ).getByText("Bước 2 / 3"),
    ).toBeInTheDocument();

    // Direct jump to Step 3 from ordered step list & completion toggle from list
    fireEvent.click(screen.getByRole("button", { name: /^Bước 3$/i }));
    expect(
      screen.getByLabelText("Bước nấu đang tập trung: Bước 3"),
    ).toHaveTextContent("Trình bày tô phở");

    fireEvent.click(screen.getByRole("button", { name: "Hoàn thành bước 2" }));
    expect(progressbar).toHaveAttribute("aria-valuenow", "2");

    // Reset progress restores Step 1 and 0% progress
    fireEvent.click(screen.getByRole("button", { name: "Đặt lại tiến độ" }));
    expect(progressbar).toHaveAttribute("aria-valuenow", "0");
    expect(
      within(
        screen.getByLabelText("Bước nấu đang tập trung: Bước 1"),
      ).getByText("Bước 1 / 3"),
    ).toBeInTheDocument();
  });

  it("wires RecipeSummaryCard safely to /recipes/[slug] and suppresses invalid slugs", () => {
    const validSummary = {
      id: "r1",
      recipeCode: "REC-001",
      title: "Phở bò Hà Nội",
      slug: "pho-bo-ha-noi",
      summary: "Ngon chuẩn vị.",
      category: null,
      author: null,
      difficulty: "EASY" as const,
      prepTimeMinutes: 10,
      cookTimeMinutes: 20,
      totalTimeMinutes: 30,
      servings: 2,
      status: "PUBLISHED" as const,
      sourceType: "MANUAL" as const,
      coverImageUrl: null,
      calories: null,
      tags: [],
      publishedAt: null,
      createdAt: "2026-12-25T00:00:00Z",
      updatedAt: "2026-12-25T00:00:00Z",
    };

    const { rerender } = render(
      <RecipeSummaryCard recipe={validSummary} variant="compact" />,
    );
    expect(
      screen.getByRole("link", { name: /Phở bò Hà Nội/i }),
    ).toHaveAttribute("href", "/recipes/pho-bo-ha-noi");

    rerender(
      <RecipeSummaryCard
        recipe={{ ...validSummary, slug: "invalid slug!" }}
        variant="compact"
      />,
    );
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("handles RecipeDetailPage states distinctly: populated, invalid slug, 404 notFound(), and Backend offline", async () => {
    // 1. Metadata & populated detail
    mockFetchPublicRecipeDetail.mockResolvedValueOnce({
      ok: true,
      fetchStatus: "OK",
      recipe: makePublicDetail(),
      errorCode: null,
      errorMessage: null,
    });
    const meta = await generateMetadata({
      params: Promise.resolve({ slug: "pho-bo-ha-noi-gia-truyen" }),
    });
    expect(meta.title).toBe("Phở bò Hà Nội gia truyền");
    expect(meta.robots).toBeUndefined();

    // 2. Invalid slug metadata sets robots noindex/nofollow without Backend lookup
    mockFetchPublicRecipeDetail.mockResolvedValueOnce({
      ok: false,
      fetchStatus: "INVALID_SLUG",
      recipe: null,
      errorCode: "INVALID_RECIPE_SLUG",
      errorMessage: "Đường dẫn công thức không hợp lệ.",
    });
    const invalidMeta = await generateMetadata({
      params: Promise.resolve({ slug: "bad$$slug" }),
    });
    expect(invalidMeta.title).toBe("Đường dẫn công thức không hợp lệ");
    expect(invalidMeta.robots).toEqual({ index: false, follow: false });

    // 3. Unknown valid slug metadata & Backend unavailable metadata
    mockFetchPublicRecipeDetail.mockResolvedValueOnce({
      ok: false,
      fetchStatus: "NOT_FOUND",
      recipe: null,
      errorCode: "RESOURCE_NOT_FOUND",
      errorMessage: "Không tìm thấy công thức.",
    });
    const notFoundMeta = await generateMetadata({
      params: Promise.resolve({ slug: "mon-khong-ton-tai" }),
    });
    expect(notFoundMeta.title).toBe("Không tìm thấy công thức");

    mockFetchPublicRecipeDetail.mockResolvedValueOnce({
      ok: false,
      fetchStatus: "ERROR",
      recipe: null,
      errorCode: "BACKEND_UNAVAILABLE",
      errorMessage: "Chưa thể kết nối tới máy chủ.",
    });
    const unavailableMeta = await generateMetadata({
      params: Promise.resolve({ slug: "pho-bo-ha-noi" }),
    });
    expect(unavailableMeta.title).toBe("Chi tiết công thức");
    expect(unavailableMeta.robots).toBeUndefined();

    const loaderWrapper = RecipeDetailPage({
      params: Promise.resolve({ slug: "pho-bo-ha-noi-gia-truyen" }),
    });
    const loaderEl = loaderWrapper.props.children as React.ReactElement<{
      params: Promise<{ slug: string }>;
    }>;
    const loaderFn = loaderEl.type as (props: {
      params: Promise<{ slug: string }>;
    }) => Promise<React.ReactElement>;

    mockFetchPublicRecipeDetail.mockResolvedValueOnce({
      ok: true,
      fetchStatus: "OK",
      recipe: makePublicDetail(),
      errorCode: null,
      errorMessage: null,
    });
    const populatedUi = await loaderFn({
      params: Promise.resolve({ slug: "pho-bo-ha-noi-gia-truyen" }),
    });
    render(populatedUi);
    expect(
      screen.getByRole("heading", { level: 1, name: "Phở bò Hà Nội gia truyền" }),
    ).toBeInTheDocument();

    // 2. Invalid slug state
    mockFetchPublicRecipeDetail.mockResolvedValueOnce({
      ok: false,
      fetchStatus: "INVALID_SLUG",
      recipe: null,
      errorCode: "INVALID_RECIPE_SLUG",
      errorMessage: "Đường dẫn công thức không hợp lệ.",
    });
    const invalidUi = await loaderFn({
      params: Promise.resolve({ slug: "bad$$slug" }),
    });
    render(invalidUi);
    expect(
      screen.getByText("Đường dẫn công thức không hợp lệ"),
    ).toBeInTheDocument();
    expect(mockNotFound).not.toHaveBeenCalled();

    // 3. Genuine 404 Not Found -> calls Next.js notFound()
    mockFetchPublicRecipeDetail.mockResolvedValueOnce({
      ok: false,
      fetchStatus: "NOT_FOUND",
      recipe: null,
      errorCode: "RESOURCE_NOT_FOUND",
      errorMessage: "Không tìm thấy công thức.",
    });
    await expect(
      loaderFn({ params: Promise.resolve({ slug: "mon-khong-ton-tai" }) }),
    ).rejects.toThrow("NEXT_NOT_FOUND");
    expect(mockNotFound).toHaveBeenCalledTimes(1);

    // 4. Backend offline error -> safe ErrorState (does NOT trigger notFound)
    mockFetchPublicRecipeDetail.mockResolvedValueOnce({
      ok: false,
      fetchStatus: "ERROR",
      recipe: null,
      errorCode: "BACKEND_UNAVAILABLE",
      errorMessage:
        "Chưa thể kết nối tới máy chủ công thức lúc này. Vui lòng thử lại sau ít phút.",
    });
    const offlineUi = await loaderFn({
      params: Promise.resolve({ slug: "pho-bo-ha-noi" }),
    });
    render(offlineUi);
    expect(
      screen.getByText("Chưa thể tải chi tiết công thức"),
    ).toBeInTheDocument();
  });
});
