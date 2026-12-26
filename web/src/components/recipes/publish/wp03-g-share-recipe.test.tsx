import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { StrictMode, useEffect } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { UserResponse } from "@/features/auth/types";
import type { CategorySummaryResponse } from "@/features/categories/types";
import type { MediaUploadResponse } from "@/features/media/media-api";
import type { RecipeDetailResponse } from "@/features/recipes/types";
import { ApiError } from "@/lib/errors";
import { installEarlyPopStateGuardSlot } from "@/lib/history-navigation-guard";

const mockUseAuth = vi.fn();
const mockRouterReplace = vi.fn();
const mockRouterPush = vi.fn();
const mockFetchCategories = vi.fn();
const mockSearchIngredients = vi.fn();
const mockUploadImage = vi.fn();
const mockDiscardStagedImage = vi.fn();
const mockCreateRecipeDraft = vi.fn();
const mockSubmitForReview = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockRouterReplace, push: mockRouterPush }),
}));

vi.mock("@/components/providers/AuthProvider", () => ({
  useAuth: () => mockUseAuth(),
}));

vi.mock("@/features/categories/public-categories-api", () => ({
  fetchPublicCategories: (...args: unknown[]) => mockFetchCategories(...args),
}));

vi.mock("@/features/recipes/ingredients-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/recipes/ingredients-api")>();
  return {
    ...actual,
    searchPublicIngredients: (...args: unknown[]) =>
      mockSearchIngredients(...args),
  };
});

vi.mock("@/features/media/media-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/media/media-api")>();
  return {
    ...actual,
    uploadRecipeImageToStaging: (...args: unknown[]) => mockUploadImage(...args),
    discardStagedRecipeImage: (...args: unknown[]) =>
      mockDiscardStagedImage(...args),
  };
});

vi.mock("@/features/recipes/recipe-publish-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/recipes/recipe-publish-api")>();
  return {
    ...actual,
    createRecipeDraft: (...args: unknown[]) => mockCreateRecipeDraft(...args),
    submitRecipeForReview: (...args: unknown[]) => mockSubmitForReview(...args),
  };
});

import { ShareRecipeForm } from "./ShareRecipeForm";

const SAMPLE_USER: UserResponse = {
  id: "user-1111",
  email: "minh@cookly.vn",
  username: "minh_cookly",
  fullName: "Nguyễn Minh",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-26T09:00:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T09:00:00Z",
  updatedAt: "2026-12-26T09:00:00Z",
};

const SAMPLE_CATEGORIES: CategorySummaryResponse[] = [
  {
    id: "11111111-1111-1111-1111-111111111111",
    code: "MON_NUOC",
    name: "Món nước",
    slug: "mon-nuoc",
    description: null,
    imageUrl: null,
    sortOrder: 1,
  },
];

const SAMPLE_RECIPE_DETAIL: RecipeDetailResponse = {
  id: "99999999-9999-9999-9999-999999999999",
  recipeCode: "REC-001",
  title: "Phở bò Hà Nội",
  slug: "pho-bo-ha-noi",
  summary: "Nước dùng trong ngọt",
  description: null,
  category: SAMPLE_CATEGORIES[0],
  author: {
    id: SAMPLE_USER.id,
    username: SAMPLE_USER.username,
    fullName: SAMPLE_USER.fullName,
    avatarUrl: null,
    bio: null,
  },
  difficulty: "MEDIUM",
  prepTimeMinutes: 30,
  cookTimeMinutes: 120,
  totalTimeMinutes: 150,
  servings: 4,
  status: "DRAFT",
  sourceType: "USER_SUBMISSION",
  publishedAt: null,
  createdAt: "2026-12-26T10:00:00Z",
  updatedAt: "2026-12-26T10:00:00Z",
  ingredients: [
    {
      id: "ri-1",
      ingredientId: "22222222-2222-2222-2222-222222222222",
      ingredientName: "Thịt bò",
      groupName: null,
      quantity: 300,
      unit: "g",
      preparationNote: null,
      optional: false,
      sortOrder: 0,
    },
  ],
  cookingSteps: [
    {
      id: "cs-1",
      stepNumber: 1,
      title: "Hầm xương",
      instruction: "Đun sôi nhẹ và hớt bọt.",
      durationSeconds: 1800,
      tip: null,
    },
  ],
  images: [],
  nutrition: null,
  tags: [],
};

function renderWithQuery(ui: ReactNode) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>{ui}</QueryClientProvider>,
  );
}

function makeFakePngFile(name = "pho.png") {
  const bytes = new Uint8Array([
    0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d,
  ]);
  return new File([bytes], name, { type: "image/png" });
}

describe("WP03-G ShareRecipeForm Component & Workflow", () => {
  afterEach(() => {
    mockUseAuth.mockReset();
    mockRouterReplace.mockReset();
    mockRouterPush.mockReset();
    mockFetchCategories.mockReset();
    mockSearchIngredients.mockReset();
    mockUploadImage.mockReset();
    mockDiscardStagedImage.mockReset();
    mockCreateRecipeDraft.mockReset();
    mockSubmitForReview.mockReset();
    window.localStorage.clear();
    window.sessionStorage.clear();
  });

  it("redirects guest users cleanly and renders protected login gate preserving /recipes/new", () => {
    mockUseAuth.mockReturnValue({
      user: null,
      isAuthenticated: false,
      isHydrating: false,
    });

    renderWithQuery(<ShareRecipeForm />);

    expect(
      screen.getByRole("heading", {
        level: 1,
        name: "Chia sẻ công thức của bạn",
      }),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Đăng nhập" })).toHaveAttribute(
      "href",
      "/login?redirect=%2Frecipes%2Fnew",
    );
    expect(mockRouterReplace).toHaveBeenCalledWith(
      "/login?redirect=%2Frecipes%2Fnew",
    );
  });

  it("validates required fields locally and enforces completeness on Submit for Review vs Draft", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });

    renderWithQuery(<ShareRecipeForm />);

    await screen.findByRole("option", { name: "Món nước" });

    fireEvent.click(screen.getByRole("button", { name: "Gửi kiểm duyệt" }));

    expect(
      await screen.findByText("Vui lòng nhập tên món ăn."),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Vui lòng chọn danh mục món ăn hợp lệ."),
    ).toBeInTheDocument();
    expect(mockCreateRecipeDraft).not.toHaveBeenCalled();

    // Remove initial empty ingredient & step -> Submit for Review requires >=1 each
    fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));
    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Nước dùng cơ bản" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: SAMPLE_CATEGORIES[0].id },
    });
    fireEvent.click(screen.getByRole("button", { name: "Gửi kiểm duyệt" }));

    expect(
      await screen.findByText(
        "Cần ít nhất 1 nguyên liệu để gửi công thức đi duyệt.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Cần ít nhất 1 bước nấu để gửi công thức đi duyệt."),
    ).toBeInTheDocument();
    expect(mockCreateRecipeDraft).not.toHaveBeenCalled();

    // Saving Draft with 0 ingredients & 0 steps is allowed by Backend CreateRecipeRequest!
    mockCreateRecipeDraft.mockResolvedValueOnce({
      ...SAMPLE_RECIPE_DETAIL,
      title: "Nước dùng cơ bản",
      ingredients: [],
      cookingSteps: [],
      status: "DRAFT",
    });
    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));

    await waitFor(() => expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1));
    expect(mockSubmitForReview).not.toHaveBeenCalled();
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Đã lưu bản nháp công thức",
      }),
    ).toBeInTheDocument();
  });

  it("supports ingredient catalog search, step reordering with attached step images, media staging/cleanup, and PENDING_REVIEW submit", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    mockSearchIngredients.mockResolvedValue({
      items: [
        {
          id: "22222222-2222-2222-2222-222222222222",
          code: "THIT_BO",
          name: "Thịt bò thăn",
          ingredientGroup: "MEAT_SEAFOOD",
          defaultUnit: "g",
          allowedUnits: ["g", "kg"],
          imageUrl: null,
        },
      ],
      meta: null,
    });

    const coverStaged: MediaUploadResponse = {
      assetId: "44444444-4444-4444-4444-444444444444",
      publicId: "cookly/dev/recipes/cover-1",
      imageUrl:
        "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/cover-1.png",
      format: "png",
      width: 1200,
      height: 900,
      bytes: 120_000,
      scope: "RECIPE_IMAGE",
      status: "STAGED",
      stagedExpiresAt: "2026-12-27T12:00:00Z",
    };
    const stepTwoStaged: MediaUploadResponse = {
      assetId: "55555555-5555-5555-5555-555555555555",
      publicId: "cookly/dev/recipes/step-2-img",
      imageUrl:
        "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/step-2-img.png",
      format: "png",
      width: 800,
      height: 600,
      bytes: 80_000,
      scope: "RECIPE_IMAGE",
      status: "STAGED",
      stagedExpiresAt: "2026-12-27T12:00:00Z",
    };

    mockUploadImage
      .mockResolvedValueOnce(coverStaged)
      .mockResolvedValueOnce(stepTwoStaged);
    mockDiscardStagedImage.mockResolvedValue(undefined);
    mockCreateRecipeDraft.mockResolvedValueOnce(SAMPLE_RECIPE_DETAIL);
    mockSubmitForReview.mockResolvedValueOnce({
      ...SAMPLE_RECIPE_DETAIL,
      status: "PENDING_REVIEW",
    });

    renderWithQuery(<ShareRecipeForm />);
    await screen.findByRole("option", { name: "Món nước" });

    // Basic info
    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Phở bò Hà Nội" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: SAMPLE_CATEGORIES[0].id },
    });

    // Ingredient 1: catalog selection
    const ingInput = screen.getByLabelText(/Tên nguyên liệu/i);
    fireEvent.focus(ingInput);
    fireEvent.change(ingInput, { target: { value: "thit bo" } });
    const optionBtn = await screen.findByRole("option", {
      name: /Thịt bò thăn/i,
    });
    fireEvent.click(optionBtn);

    fireEvent.change(screen.getByLabelText("Định lượng"), {
      target: { value: "300" },
    });

    // Cover image upload
    const coverInput = document.getElementById(
      "cover-image-upload-input",
    ) as HTMLInputElement;
    fireEvent.change(coverInput, { target: { files: [makeFakePngFile("cover.png")] } });
    await screen.findByAltText("Ảnh bìa món ăn");

    // Step 1 & Step 2 with Step 2 image -> reorder Step 2 up to Step 1
    fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
      target: { value: "Bước gốc ban đầu" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Thêm bước nấu" }));
    const stepTextareas = screen.getAllByLabelText(/Hướng dẫn thực hiện/i);
    fireEvent.change(stepTextareas[1], {
      target: { value: "Ninh xương làm nước dùng" },
    });

    const step2FileInput = document.querySelectorAll('input[type="file"]')[1] as HTMLInputElement;
    fireEvent.change(step2FileInput, {
      target: { files: [makeFakePngFile("step2.png")] },
    });
    await screen.findByRole("button", { name: "Gỡ ảnh bước" });

    // Move Step 2 UP -> becomes Step 1!
    fireEvent.click(screen.getByRole("button", { name: "Di chuyển bước 2 lên" }));

    // Add & test tag
    const tagInput = screen.getByLabelText("Nhập thẻ phân loại mới");
    fireEvent.change(tagInput, { target: { value: "Món sáng" } });
    fireEvent.click(screen.getByRole("button", { name: "Thêm thẻ" }));
    expect(screen.getByText("#Món sáng")).toBeInTheDocument();

    // Submit for review
    fireEvent.click(screen.getByRole("button", { name: "Gửi kiểm duyệt" }));

    await waitFor(() => expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1));
    const submittedPayload = mockCreateRecipeDraft.mock.calls[0][0];

    expect(submittedPayload.cookingSteps[0]).toMatchObject({
      stepNumber: 1,
      instruction: "Ninh xương làm nước dùng",
    });
    expect(submittedPayload.images).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          imageType: "COVER",
          primary: true,
          stepNumber: null,
          cloudinaryPublicId: "cookly/dev/recipes/cover-1",
        }),
        expect.objectContaining({
          imageType: "STEP",
          primary: false,
          stepNumber: 1, // Rebound accurately to moved step 1!
          cloudinaryPublicId: "cookly/dev/recipes/step-2-img",
        }),
      ]),
    );
    expect(submittedPayload.tags).toEqual(["Món sáng"]);

    await waitFor(() =>
      expect(mockSubmitForReview).toHaveBeenCalledWith(SAMPLE_RECIPE_DETAIL.id),
    );
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Đã gửi công thức chờ kiểm duyệt",
      }),
    ).toBeInTheDocument();
    expect(screen.getByText("PENDING_REVIEW")).toBeInTheDocument();
    expect(screen.queryByText(/Đã xuất bản/i)).not.toBeInTheDocument();
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
  });

  it("handles media upload failure safely and retries submit-review without creating duplicate recipes", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    mockUploadImage.mockRejectedValueOnce(
      new ApiError({
        status: 503,
        errorCode: "MEDIA_STORAGE_UNAVAILABLE",
        message: "Media storage disabled",
      }),
    );

    renderWithQuery(<ShareRecipeForm />);
    await screen.findByRole("option", { name: "Món nước" });

    // Upload fails with 503 -> displays clear warning without breaking form
    const coverInput = document.getElementById(
      "cover-image-upload-input",
    ) as HTMLInputElement;
    fireEvent.change(coverInput, { target: { files: [makeFakePngFile("cover.png")] } });
    expect(
      await screen.findByText(/Cloudinary Media hiện chưa được kích hoạt/i),
    ).toBeInTheDocument();

    // Fill minimal valid recipe without images
    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Canh chua cá lóc" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: SAMPLE_CATEGORIES[0].id },
    });
    fireEvent.change(screen.getByLabelText(/Tên nguyên liệu/i), {
      target: { value: "Cá lóc" },
    });
    fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
      target: { value: "Nấu sôi nước me rồi cho cá vào." },
    });

    // createRecipeDraft succeeds (201), submitForReview fails once (503), retry succeeds
    mockCreateRecipeDraft.mockResolvedValueOnce(SAMPLE_RECIPE_DETAIL);
    mockSubmitForReview
      .mockRejectedValueOnce(
        new ApiError({
          status: 503,
          errorCode: "SERVICE_UNAVAILABLE",
          message: "Temporary error",
        }),
      )
      .mockResolvedValueOnce({
        ...SAMPLE_RECIPE_DETAIL,
        status: "PENDING_REVIEW",
      });

    fireEvent.click(screen.getByRole("button", { name: "Gửi kiểm duyệt" }));

    expect(
      await screen.findByRole("button", { name: "Thử gửi kiểm duyệt lại" }),
    ).toBeInTheDocument();
    expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1);

    fireEvent.click(
      screen.getByRole("button", { name: "Thử gửi kiểm duyệt lại" }),
    );
    await waitFor(() => expect(mockSubmitForReview).toHaveBeenCalledTimes(2));
    // Must NEVER re-create duplicate draft!
    expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1);
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Đã gửi công thức chờ kiểm duyệt",
      }),
    ).toBeInTheDocument();
  });

  it("discards owned unattached staged assets cleanly on explicit cleanup or cover removal", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    mockUploadImage.mockResolvedValueOnce({
      assetId: "66666666-6666-6666-6666-666666666666",
      publicId: "cookly/dev/recipes/temp-cover",
      imageUrl:
        "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/temp-cover.png",
      format: "png",
      width: 600,
      height: 400,
      bytes: 50_000,
      scope: "RECIPE_IMAGE",
      status: "STAGED",
      stagedExpiresAt: "2026-12-27T12:00:00Z",
    });
    mockDiscardStagedImage.mockResolvedValue(undefined);

    renderWithQuery(<ShareRecipeForm />);
    await screen.findByRole("option", { name: "Món nước" });

    const coverInput = document.getElementById(
      "cover-image-upload-input",
    ) as HTMLInputElement;
    fireEvent.change(coverInput, { target: { files: [makeFakePngFile("temp.png")] } });
    await screen.findByAltText("Ảnh bìa món ăn");

    fireEvent.click(screen.getByRole("button", { name: "Dọn ảnh tạm" }));
    await waitFor(() =>
      expect(mockDiscardStagedImage).toHaveBeenCalledWith(
        "66666666-6666-6666-6666-666666666666",
      ),
    );
    expect(
      screen.getByText(/Đã dọn các ảnh tạm chưa gắn/i),
    ).toBeInTheDocument();
  });

  it("recovers cleanly on definitive 400 validation failure and blocks double-clicks while POST /recipes is in flight", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });

    renderWithQuery(<ShareRecipeForm />);
    await screen.findByRole("option", { name: "Món nước" });

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Phở bò tái chín" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: SAMPLE_CATEGORIES[0].id },
    });
    fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));

    // 1) Definitive 400 VALIDATION_ERROR preserves inputs and allows retry after correction.
    mockCreateRecipeDraft.mockRejectedValueOnce(
      new ApiError({
        status: 400,
        errorCode: "VALIDATION_ERROR",
        message: "Dữ liệu không hợp lệ",
        fieldErrors: [{ field: "title", message: "Tiêu đề đã tồn tại hoặc chưa đạt chuẩn" }],
      }),
    );

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
    expect(
      await screen.findByText("Tiêu đề đã tồn tại hoặc chưa đạt chuẩn"),
    ).toBeInTheDocument();
    expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Phở bò tái chín");
    expect(screen.getByRole("button", { name: "Lưu bản nháp" })).not.toBeDisabled();

    // 2) Double-click prevention while POST /recipes is in-flight.
    let resolveCreate!: (value: RecipeDetailResponse) => void;
    mockCreateRecipeDraft.mockImplementationOnce(
      () =>
        new Promise<RecipeDetailResponse>((resolve) => {
          resolveCreate = resolve;
        }),
    );

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Phở bò gầu giòn" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));

    await waitFor(() => expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(2));

    // Rapid second & third clicks / direct form submit while pending must NOT trigger extra POST /recipes.
    const saveBtn = screen.getByRole("button", { name: "Đang lưu bản nháp..." });
    const submitBtn = screen.getByRole("button", { name: "Gửi kiểm duyệt" });
    expect(saveBtn).toBeDisabled();
    expect(submitBtn).toBeDisabled();
    fireEvent.click(saveBtn);
    fireEvent.click(submitBtn);
    const form = saveBtn.closest("form");
    if (form) {
      fireEvent.submit(form);
    }
    expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(2);

    resolveCreate({ ...SAMPLE_RECIPE_DETAIL, title: "Phở bò gầu giòn" });
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Đã lưu bản nháp công thức",
      }),
    ).toBeInTheDocument();
  });

  it("enters UNKNOWN_CREATE_OUTCOME on POST /recipes network timeout, preserves all form & media state, blocks retry and DELETE staged media", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    mockUploadImage
      .mockResolvedValueOnce({
        assetId: "77777777-7777-7777-7777-777777777771",
        publicId: "cookly/dev/recipes/ambiguous-cover",
        imageUrl:
          "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/ambiguous-cover.png",
        format: "png",
        width: 800,
        height: 600,
        bytes: 40_000,
        scope: "RECIPE_IMAGE",
        status: "STAGED",
        stagedExpiresAt: "2026-12-27T12:00:00Z",
      })
      .mockResolvedValueOnce({
        assetId: "77777777-7777-7777-7777-777777777772",
        publicId: "cookly/dev/recipes/ambiguous-gallery",
        imageUrl:
          "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/ambiguous-gallery.png",
        format: "png",
        width: 800,
        height: 600,
        bytes: 41_000,
        scope: "RECIPE_IMAGE",
        status: "STAGED",
        stagedExpiresAt: "2026-12-27T12:00:00Z",
      })
      .mockResolvedValueOnce({
        assetId: "77777777-7777-7777-7777-777777777773",
        publicId: "cookly/dev/recipes/ambiguous-step",
        imageUrl:
          "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/ambiguous-step.png",
        format: "png",
        width: 800,
        height: 600,
        bytes: 42_000,
        scope: "RECIPE_IMAGE",
        status: "STAGED",
        stagedExpiresAt: "2026-12-27T12:00:00Z",
      });

    mockCreateRecipeDraft.mockRejectedValueOnce(
      new ApiError({
        status: 0,
        errorCode: "NETWORK_ERROR",
        message: "timeout of 10000ms exceeded",
        isNetworkError: true,
      }),
    );

    renderWithQuery(<ShareRecipeForm />);
    await screen.findByRole("option", { name: "Món nước" });

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Mì Quảng tôm thịt" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: SAMPLE_CATEGORIES[0].id },
    });
    fireEvent.change(screen.getByLabelText(/Tóm tắt ngắn/i), {
      target: { value: "Sợi mì vàng óng cùng nước dùng đậm đà" },
    });
    fireEvent.change(screen.getByLabelText(/Tên nguyên liệu/i), {
      target: { value: "Mì Quảng" },
    });
    fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
      target: { value: "Xào tôm thịt với củ nén thơm." },
    });

    const coverInput = document.getElementById(
      "cover-image-upload-input",
    ) as HTMLInputElement;
    fireEvent.change(coverInput, { target: { files: [makeFakePngFile("c.png")] } });
    await screen.findByAltText("Ảnh bìa món ăn");

    const galleryInput = document.getElementById(
      "gallery-image-upload-input",
    ) as HTMLInputElement;
    fireEvent.change(galleryInput, { target: { files: [makeFakePngFile("g.png")] } });
    await screen.findByAltText("Ảnh món ăn #1");

    const stepInput = document.querySelector(
      'input[id^="step-image-input-"]',
    ) as HTMLInputElement;
    fireEvent.change(stepInput, { target: { files: [makeFakePngFile("s.png")] } });
    await screen.findByAltText("Minh họa bước 1");

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));

    // Must enter UNKNOWN_CREATE_OUTCOME cleanly with accurate explanation & safe links.
    expect(
      await screen.findByText("Không thể xác định công thức đã được lưu hay chưa"),
    ).toBeInTheDocument();
    expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1);

    // Must NEVER display false DRAFT / PENDING_REVIEW success states!
    expect(
      screen.queryByRole("heading", { level: 1, name: "Đã lưu bản nháp công thức" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("heading", { level: 1, name: "Đã gửi công thức chờ kiểm duyệt" }),
    ).not.toBeInTheDocument();
    expect(screen.queryByText(/^Bản nháp$/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/^Chờ duyệt$/i)).not.toBeInTheDocument();

    // All user-entered data & uploaded previews must stay preserved cleanly.
    expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Mì Quảng tôm thịt");
    expect(screen.getByLabelText(/Tóm tắt ngắn/i)).toHaveValue(
      "Sợi mì vàng óng cùng nước dùng đậm đà",
    );
    expect(screen.getByLabelText(/Tên nguyên liệu/i)).toHaveValue("Mì Quảng");
    expect(screen.getByLabelText(/Hướng dẫn thực hiện/i)).toHaveValue(
      "Xào tôm thịt với củ nén thơm.",
    );
    expect(screen.getByAltText("Ảnh bìa món ăn")).toBeInTheDocument();
    expect(screen.getByAltText("Ảnh món ăn #1")).toBeInTheDocument();
    expect(screen.getByAltText("Minh họa bước 1")).toBeInTheDocument();

    // Safe navigation actions available without forcing destructive retry.
    expect(
      screen.getByRole("link", { name: "Hồ sơ cá nhân" }),
    ).toHaveAttribute("href", "/profile");
    expect(
      screen.getByRole("link", { name: "Khám phá công thức" }),
    ).toHaveAttribute("href", "/explore");

    // Submit buttons & all staged media delete actions MUST be disabled & blocked!
    const draftBtn = screen.getByRole("button", { name: "Lưu bản nháp" });
    const reviewBtn = screen.getByRole("button", { name: "Gửi kiểm duyệt" });
    const cleanupBtn = screen.getByRole("button", { name: "Dọn ảnh tạm" });
    const removeCoverBtn = screen.getByRole("button", { name: /Gỡ ảnh bìa/i });
    const removeGalleryBtn = screen.getByRole("button", {
      name: "Xóa ảnh thư viện 1",
    });
    const removeStepImgBtn = screen.getByRole("button", {
      name: /Gỡ ảnh bước/i,
    });

    expect(draftBtn).toBeDisabled();
    expect(reviewBtn).toBeDisabled();
    expect(cleanupBtn).toBeDisabled();
    expect(removeCoverBtn).toBeDisabled();
    expect(removeGalleryBtn).toBeDisabled();
    expect(removeStepImgBtn).toBeDisabled();

    // Even forced clicks or direct form submit must cause 0 extra POST /recipes and 0 DELETE staged!
    fireEvent.click(draftBtn);
    fireEvent.click(reviewBtn);
    fireEvent.click(cleanupBtn);
    fireEvent.click(removeCoverBtn);
    fireEvent.click(removeGalleryBtn);
    fireEvent.click(removeStepImgBtn);
    const form = draftBtn.closest("form");
    if (form) {
      fireEvent.submit(form);
    }

    expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1);
    expect(mockDiscardStagedImage).not.toHaveBeenCalled();
  });

  it("retries ONLY submitForReview when POST /recipes succeeds before submit-review experiences a network timeout", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });

    renderWithQuery(<ShareRecipeForm />);
    await screen.findByRole("option", { name: "Món nước" });

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Hủ tiếu Nam Vang" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: SAMPLE_CATEGORIES[0].id },
    });
    fireEvent.change(screen.getByLabelText(/Tên nguyên liệu/i), {
      target: { value: "Hủ tiếu dai" },
    });
    fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
      target: { value: "Trụng hủ tiếu và chan nước dùng nóng." },
    });

    mockCreateRecipeDraft.mockResolvedValueOnce({
      ...SAMPLE_RECIPE_DETAIL,
      id: "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa9",
      recipeCode: "REC-KNOWN-9",
      title: "Hủ tiếu Nam Vang",
    });
    mockSubmitForReview
      .mockRejectedValueOnce(
        new ApiError({
          status: 0,
          errorCode: "NETWORK_ERROR",
          message: "timeout of 10000ms exceeded",
          isNetworkError: true,
        }),
      )
      .mockResolvedValueOnce({
        ...SAMPLE_RECIPE_DETAIL,
        id: "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa9",
        recipeCode: "REC-KNOWN-9",
        title: "Hủ tiếu Nam Vang",
        status: "PENDING_REVIEW",
      });

    fireEvent.click(screen.getByRole("button", { name: "Gửi kiểm duyệt" }));

    expect(
      await screen.findByText(/Đã lưu bản nháp \(REC-KNOWN-9\) nhưng bước gửi duyệt chưa hoàn tất/),
    ).toBeInTheDocument();
    expect(
      screen.queryByText("Không thể xác định công thức đã được lưu hay chưa"),
    ).not.toBeInTheDocument();

    fireEvent.click(
      screen.getByRole("button", { name: "Thử gửi kiểm duyệt lại" }),
    );
    await waitFor(() => expect(mockSubmitForReview).toHaveBeenCalledTimes(2));
    expect(mockSubmitForReview).toHaveBeenCalledWith(
      "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa9",
    );
    expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1);
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Đã gửi công thức chờ kiểm duyệt",
      }),
    ).toBeInTheDocument();
  });

  it("handles pre-dispatch vs post-dispatch cancellation distinctly and warns explicitly before leaving during UNKNOWN_CREATE_OUTCOME", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });

    renderWithQuery(<ShareRecipeForm />);
    await screen.findByRole("option", { name: "Món nước" });

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Bánh cuốn Thanh Trì" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: SAMPLE_CATEGORIES[0].id },
    });
    fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));

    // 1) Cancellation proven BEFORE dispatch -> stays editable (IDLE), shows calm info, allows sending.
    mockCreateRecipeDraft.mockRejectedValueOnce(
      new ApiError({
        status: 0,
        errorCode: "REQUEST_ABORTED",
        message: "Yêu cầu đã được hủy.",
        isAborted: true,
        wasDispatched: false,
        hasBackendErrorContract: false,
      }),
    );

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
    expect(
      await screen.findByText("Yêu cầu đã được hủy trước khi gửi"),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Lưu bản nháp" })).not.toBeDisabled();
    expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Bánh cuốn Thanh Trì");

    // 2) Cancellation AFTER dispatch (wasDispatched: true) -> enters UNKNOWN_CREATE_OUTCOME!
    mockCreateRecipeDraft.mockRejectedValueOnce(
      new ApiError({
        status: 0,
        errorCode: "REQUEST_ABORTED",
        message: "Yêu cầu đã được hủy.",
        isAborted: true,
        wasDispatched: true,
        hasBackendErrorContract: false,
      }),
    );

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
    expect(
      await screen.findByText("Không thể xác định công thức đã được lưu hay chưa"),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Lưu bản nháp" })).toBeDisabled();
    expect(screen.getByText(/chỉ tồn tại trong bộ nhớ trang hiện tại/i)).toBeInTheDocument();

    // 3) Refresh / close tab guard via beforeunload calls preventDefault.
    const beforeUnloadEvent = new Event("beforeunload", { cancelable: true });
    window.dispatchEvent(beforeUnloadEvent);
    expect(beforeUnloadEvent.defaultPrevented).toBe(true);

    // 4) Clicking Profile or Explore triggers explicit leave warning instead of silent wipe.
    fireEvent.click(screen.getByRole("link", { name: "Hồ sơ cá nhân" }));
    expect(
      await screen.findByText("Xác nhận rời khỏi trang soạn công thức"),
    ).toBeInTheDocument();
    expect(mockRouterPush).not.toHaveBeenCalled();

    // Stay cancels warning cleanly and preserves form values.
    fireEvent.click(screen.getByRole("button", { name: "Ở lại giữ dữ liệu" }));
    expect(
      screen.queryByText("Xác nhận rời khỏi trang soạn công thức"),
    ).not.toBeInTheDocument();
    expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Bánh cuốn Thanh Trì");

    // Confirmed leave proceeds cleanly via router.push.
    fireEvent.click(screen.getByRole("link", { name: "Khám phá công thức" }));
    expect(
      await screen.findByText("Xác nhận rời khỏi trang soạn công thức"),
    ).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Rời khỏi trang" }));
    expect(mockRouterPush).toHaveBeenCalledWith("/explore");
  });

  it("guards Browser Back/Forward popstate only during UNKNOWN_CREATE_OUTCOME, keeps IDLE and KNOWN_DRAFT normal, and handles Stay / Leave / repeated Back", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    mockUploadImage.mockResolvedValueOnce({
      assetId: "99999999-9999-9999-9999-999999999911",
      publicId: "cookly/dev/recipes/back-guard-cover",
      imageUrl:
        "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/back-guard-cover.png",
      format: "png",
      width: 800,
      height: 600,
      bytes: 33_000,
      scope: "RECIPE_IMAGE",
      status: "STAGED",
      stagedExpiresAt: "2026-12-27T12:00:00Z",
    });

    const pushStateSpy = vi.spyOn(window.history, "pushState");
    const historyGoSpy = vi
      .spyOn(window.history, "go")
      .mockImplementation(() => {});
    const bubblePopstateCalls: number[] = [];
    const bubbleListener = () => {
      bubblePopstateCalls.push(1);
    };
    window.addEventListener("popstate", bubbleListener);

    let navIndex = 1;
    const origNav = (window as unknown as Record<string, unknown>).navigation;
    Object.defineProperty(window, "navigation", {
      configurable: true,
      value: {
        get currentEntry() {
          return { index: navIndex };
        },
      },
    });

    try {
      renderWithQuery(<ShareRecipeForm />);
      await screen.findByRole("option", { name: "Món nước" });

      // 1) IDLE state: popstate must pass through to Next.js bubble listener untouched!
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      expect(bubblePopstateCalls).toHaveLength(1);
      expect(historyGoSpy).not.toHaveBeenCalled();

      // Upload image & populate recipe
      fireEvent.change(
        document.getElementById("cover-image-upload-input") as HTMLInputElement,
        { target: { files: [makeFakePngFile("back-guard.png")] } },
      );
      await screen.findByAltText("Ảnh bìa món ăn");

      fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
        target: { value: "Bún thang Hà Nội" },
      });
      fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
        target: { value: SAMPLE_CATEGORIES[0].id },
      });
      fireEvent.change(screen.getByLabelText(/Tên nguyên liệu/i), {
        target: { value: "Trứng gà tráng mỏng" },
      });
      fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
        target: { value: "Ninh nước dùng gà trong và thái sợi nhỏ." },
      });

      // Trigger UNKNOWN_CREATE_OUTCOME
      mockCreateRecipeDraft.mockRejectedValueOnce(
        new ApiError({
          status: 503,
          errorCode: "SERVICE_UNAVAILABLE",
          message: "Upstream unavailable",
        }),
      );
      const pushCallsBeforeUnknown = pushStateSpy.mock.calls.length;
      fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
      expect(
        await screen.findByText("Không thể xác định công thức đã được lưu hay chưa"),
      ).toBeInTheDocument();

      // Must NOT push extra sentinel history entries!
      expect(pushStateSpy.mock.calls.length).toBe(pushCallsBeforeUnknown);
      const guardedToken = (window.history.state as { __cooklyGuardToken?: string })
        ?.__cooklyGuardToken;
      expect(guardedToken).toBeTruthy();

      // 2) Simulated Browser Back (index 1 -> 0): must stop bubble listener & call go(+1)
      navIndex = 0;
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      expect(bubblePopstateCalls).toHaveLength(1);
      expect(historyGoSpy).toHaveBeenLastCalledWith(1);
      expect(
        await screen.findByText("Xác nhận rời khỏi trang soạn công thức"),
      ).toBeInTheDocument();
      expect(screen.getByText(/điều hướng lịch sử trình duyệt/i)).toBeInTheDocument();

      // Settling restoration popstate on guarded index 1 stops cleanly
      navIndex = 1;
      window.dispatchEvent(
        new PopStateEvent("popstate", {
          state: { __NA: true, __cooklyGuardToken: guardedToken },
        }),
      );
      expect(bubblePopstateCalls).toHaveLength(1);

      // 3) Choose "Ở lại giữ dữ liệu" -> keeps form, previews, disabled lock, 0 extra POST/DELETE
      fireEvent.click(screen.getByRole("button", { name: "Ở lại giữ dữ liệu" }));
      expect(
        screen.queryByText("Xác nhận rời khỏi trang soạn công thức"),
      ).not.toBeInTheDocument();
      expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Bún thang Hà Nội");
      expect(screen.getByLabelText(/Tên nguyên liệu/i)).toHaveValue(
        "Trứng gà tráng mỏng",
      );
      expect(screen.getByAltText("Ảnh bìa món ăn")).toBeInTheDocument();
      expect(screen.getByRole("button", { name: "Lưu bản nháp" })).toBeDisabled();
      expect(screen.getByRole("button", { name: "Dọn ảnh tạm" })).toBeDisabled();
      expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1);
      expect(mockDiscardStagedImage).not.toHaveBeenCalled();

      // 4) Repeated Back attempts (twice rapidly) do not cause infinite loops or bypass guard
      const goCallsBeforeRepeat = historyGoSpy.mock.calls.length;
      navIndex = 0;
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      navIndex = 1;
      window.dispatchEvent(
        new PopStateEvent("popstate", {
          state: { __NA: true, __cooklyGuardToken: guardedToken },
        }),
      );
      navIndex = 0;
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      expect(historyGoSpy.mock.calls.length - goCallsBeforeRepeat).toBe(2);
      expect(bubblePopstateCalls).toHaveLength(1);
      expect(
        await screen.findByText("Xác nhận rời khỏi trang soạn công thức"),
      ).toBeInTheDocument();

      // Settle back on index 1 and test Forward navigation guard (index 1 -> 2)
      navIndex = 1;
      window.dispatchEvent(
        new PopStateEvent("popstate", {
          state: { __NA: true, __cooklyGuardToken: guardedToken },
        }),
      );
      navIndex = 2;
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      expect(historyGoSpy).toHaveBeenLastCalledWith(-1);
      expect(bubblePopstateCalls).toHaveLength(1);

      // Stay, then press Back once more and choose "Rời khỏi trang" -> resumes go(-1) exactly once
      navIndex = 1;
      window.dispatchEvent(
        new PopStateEvent("popstate", {
          state: { __NA: true, __cooklyGuardToken: guardedToken },
        }),
      );
      navIndex = 0;
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      navIndex = 1;
      window.dispatchEvent(
        new PopStateEvent("popstate", {
          state: { __NA: true, __cooklyGuardToken: guardedToken },
        }),
      );
      const goBeforeConfirmLeave = historyGoSpy.mock.calls.length;
      fireEvent.click(screen.getByRole("button", { name: "Rời khỏi trang" }));
      expect(historyGoSpy.mock.calls.length - goBeforeConfirmLeave).toBe(1);
      expect(historyGoSpy).toHaveBeenLastCalledWith(-1);

      // Resuming popstate after Leave lets Next.js bubble listener run unhindered
      navIndex = 0;
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      expect(bubblePopstateCalls).toHaveLength(2);
      expect(mockCreateRecipeDraft).toHaveBeenCalledTimes(1);
      expect(mockDiscardStagedImage).not.toHaveBeenCalled();
    } finally {
      window.removeEventListener("popstate", bubbleListener);
      pushStateSpy.mockRestore();
      historyGoSpy.mockRestore();
      if (origNav === undefined) {
        delete (window as unknown as Record<string, unknown>).navigation;
      } else {
        Object.defineProperty(window, "navigation", {
          configurable: true,
          value: origNav,
        });
      }
    }
  });

  it("leaves Browser Back completely normal when KNOWN_DRAFT exists after 201 Create + failed submit-review", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    const historyGoSpy = vi
      .spyOn(window.history, "go")
      .mockImplementation(() => {});
    const bubblePopstateCalls: number[] = [];
    const bubbleListener = () => bubblePopstateCalls.push(1);
    window.addEventListener("popstate", bubbleListener);

    try {
      renderWithQuery(<ShareRecipeForm />);
      await screen.findByRole("option", { name: "Món nước" });

      fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
        target: { value: "Chả giò rế" },
      });
      fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
        target: { value: SAMPLE_CATEGORIES[0].id },
      });
      fireEvent.change(screen.getByLabelText(/Tên nguyên liệu/i), {
        target: { value: "Thịt heo xay" },
      });
      fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
        target: { value: "Cuốn nhân thịt vào bánh tráng rế và chiên giòn." },
      });

      mockCreateRecipeDraft.mockResolvedValueOnce({
        ...SAMPLE_RECIPE_DETAIL,
        id: "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb1",
        recipeCode: "REC-KNOWN-BACK",
      });
      mockSubmitForReview.mockRejectedValueOnce(
        new ApiError({
          status: 503,
          errorCode: "SERVICE_UNAVAILABLE",
          message: "Temp submit error",
        }),
      );

      fireEvent.click(screen.getByRole("button", { name: "Gửi kiểm duyệt" }));
      expect(
        await screen.findByRole("button", { name: "Thử gửi kiểm duyệt lại" }),
      ).toBeInTheDocument();

      // Browser Back on KNOWN_DRAFT does NOT hijack popstate or call history.go
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      expect(bubblePopstateCalls).toHaveLength(1);
      expect(historyGoSpy).not.toHaveBeenCalled();
    } finally {
      window.removeEventListener("popstate", bubbleListener);
      historyGoSpy.mockRestore();
    }
  });

  it("cancels Navigation API traverse events before popstate via preventDefault and prioritizes pre-registered AppProviders popstate slot ahead of AppRouter", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });

    // Install root popstate slot BEFORE simulated AppRouter listener (reproduces real Next.js mount order!).
    const uninstallSlot = installEarlyPopStateGuardSlot();
    const appRouterBubbleCalls: number[] = [];
    const simulatedAppRouterPopState = () => appRouterBubbleCalls.push(1);
    window.addEventListener("popstate", simulatedAppRouterPopState, false);

    const historyGoSpy = vi
      .spyOn(window.history, "go")
      .mockImplementation(() => {});

    type NavigateListener = (evt: {
      navigationType: string;
      cancelable: boolean;
      destination: { index: number };
      preventDefault: () => void;
    }) => void;
    const navListeners = new Set<NavigateListener>();
    let navIndex = 2;
    const origNav = (window as unknown as Record<string, unknown>).navigation;
    Object.defineProperty(window, "navigation", {
      configurable: true,
      value: {
        get currentEntry() {
          return { index: navIndex };
        },
        addEventListener: (_type: string, cb: NavigateListener) =>
          navListeners.add(cb),
        removeEventListener: (_type: string, cb: NavigateListener) =>
          navListeners.delete(cb),
      },
    });

    try {
      renderWithQuery(<ShareRecipeForm />);
      await screen.findByRole("option", { name: "Món nước" });

      fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
        target: { value: "Mì vịt tiềm" },
      });
      fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
        target: { value: SAMPLE_CATEGORIES[0].id },
      });
      fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
      fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));

      mockCreateRecipeDraft.mockRejectedValueOnce(
        new ApiError({
          status: 500,
          errorCode: "INTERNAL_SERVER_ERROR",
          message: "Internal error",
        }),
      );
      fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
      expect(
        await screen.findByText("Không thể xác định công thức đã được lưu hay chưa"),
      ).toBeInTheDocument();

      // 1) Navigation API traverse (Back: index 2 -> 1) cancels immediately via preventDefault() with 0 history.go hops!
      let prevented = false;
      for (const listener of navListeners) {
        listener({
          navigationType: "traverse",
          cancelable: true,
          destination: { index: 1 },
          preventDefault: () => {
            prevented = true;
          },
        });
      }
      expect(prevented).toBe(true);
      expect(historyGoSpy).not.toHaveBeenCalled();
      expect(
        await screen.findByText("Xác nhận rời khỏi trang soạn công thức"),
      ).toBeInTheDocument();

      // Stay preserves data and lock
      fireEvent.click(screen.getByRole("button", { name: "Ở lại giữ dữ liệu" }));
      expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Mì vịt tiềm");

      // 2) Fallback pre-AppRouter popstate slot (even registered BEFORE AppRouter) blocks simulatedAppRouterPopState!
      navIndex = 1;
      window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      expect(appRouterBubbleCalls).toHaveLength(0);
      expect(historyGoSpy).toHaveBeenLastCalledWith(1);
    } finally {
      uninstallSlot();
      window.removeEventListener("popstate", simulatedAppRouterPopState, false);
      historyGoSpy.mockRestore();
      if (origNav === undefined) {
        delete (window as unknown as Record<string, unknown>).navigation;
      } else {
        Object.defineProperty(window, "navigation", {
          configurable: true,
          value: origNav,
        });
      }
    }
  });

  it("cleans up all StrictMode listeners without duplicate popstate, Navigation API, or history entries and caps burst loop protection", async () => {
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
    });
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: SAMPLE_CATEGORIES,
      meta: null,
      errorCode: null,
      errorMessage: null,
    });

    type NavListener = (evt: {
      navigationType: string;
      cancelable: boolean;
      destination: { index: number };
      preventDefault: () => void;
    }) => void;
    const navListeners = new Set<NavListener>();
    let navIndex = 2;
    const origNav = (window as unknown as Record<string, unknown>).navigation;
    Object.defineProperty(window, "navigation", {
      configurable: true,
      value: {
        get currentEntry() {
          return { index: navIndex };
        },
        addEventListener: (_type: string, cb: NavListener) => {
          navListeners.add(cb);
        },
        removeEventListener: (_type: string, cb: NavListener) => {
          navListeners.delete(cb);
        },
      },
    });

    const activeWindowPopstate = new Set<EventListenerOrEventListenerObject>();
    const activeWindowBeforeUnload = new Set<EventListenerOrEventListenerObject>();
    const activeDocClick = new Set<EventListenerOrEventListenerObject>();

    const origWinAdd = window.addEventListener.bind(window);
    const origWinRemove = window.removeEventListener.bind(window);
    const origDocAdd = document.addEventListener.bind(document);
    const origDocRemove = document.removeEventListener.bind(document);

    const winAddSpy = vi
      .spyOn(window, "addEventListener")
      .mockImplementation((type, listener, options) => {
        if (type === "popstate" && listener) activeWindowPopstate.add(listener);
        if (type === "beforeunload" && listener) activeWindowBeforeUnload.add(listener);
        return origWinAdd(type, listener, options);
      });
    const winRemoveSpy = vi
      .spyOn(window, "removeEventListener")
      .mockImplementation((type, listener, options) => {
        if (type === "popstate" && listener) activeWindowPopstate.delete(listener);
        if (type === "beforeunload" && listener) activeWindowBeforeUnload.delete(listener);
        return origWinRemove(type, listener, options);
      });
    const docAddSpy = vi
      .spyOn(document, "addEventListener")
      .mockImplementation((type, listener, options) => {
        if (type === "click" && listener) activeDocClick.add(listener);
        return origDocAdd(type, listener, options);
      });
    const docRemoveSpy = vi
      .spyOn(document, "removeEventListener")
      .mockImplementation((type, listener, options) => {
        if (type === "click" && listener) activeDocClick.delete(listener);
        return origDocRemove(type, listener, options);
      });
    const pushStateSpy = vi.spyOn(window.history, "pushState");
    const historyGoSpy = vi
      .spyOn(window.history, "go")
      .mockImplementation(() => {});

    function StrictHarness({ children }: { children: ReactNode }) {
      useEffect(() => installEarlyPopStateGuardSlot(), []);
      return <>{children}</>;
    }

    try {
      const historyLengthBefore = window.history.length;
      const { unmount } = renderWithQuery(
        <StrictMode>
          <StrictHarness>
            <ShareRecipeForm />
          </StrictHarness>
        </StrictMode>,
      );

      await screen.findByRole("option", { name: "Món nước" });
      fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
        target: { value: "Bún bò Huế StrictMode" },
      });
      fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
        target: { value: SAMPLE_CATEGORIES[0].id },
      });
      fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
      fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));

      mockCreateRecipeDraft.mockRejectedValueOnce(
        new ApiError({
          status: 504,
          errorCode: "GATEWAY_TIMEOUT",
          message: "Gateway timeout",
        }),
      );
      fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
      expect(
        await screen.findByText("Không thể xác định công thức đã được lưu hay chưa"),
      ).toBeInTheDocument();

      // StrictMode double-invoke must result in exactly 1 listener of each guard type and 0 pushState calls
      expect(pushStateSpy).not.toHaveBeenCalled();
      expect(window.history.length).toBe(historyLengthBefore);
      expect(activeWindowPopstate.size).toBe(1);
      expect(activeWindowBeforeUnload.size).toBe(1);
      expect(activeDocClick.size).toBe(1);
      expect(navListeners.size).toBe(1);

      // Circuit-breaker caps synthetic loop recovery even if external popstates arrive repeatedly
      navIndex = 1;
      for (let i = 0; i < 10; i++) {
        window.dispatchEvent(new PopStateEvent("popstate", { state: { __NA: true } }));
      }
      expect(historyGoSpy.mock.calls.length).toBeLessThanOrEqual(6);

      unmount();

      // Every window/document/Navigation API listener must be cleaned up on unmount
      expect(activeWindowPopstate.size).toBe(0);
      expect(activeWindowBeforeUnload.size).toBe(0);
      expect(activeDocClick.size).toBe(0);
      expect(navListeners.size).toBe(0);
    } finally {
      winAddSpy.mockRestore();
      winRemoveSpy.mockRestore();
      docAddSpy.mockRestore();
      docRemoveSpy.mockRestore();
      pushStateSpy.mockRestore();
      historyGoSpy.mockRestore();
      if (origNav === undefined) {
        delete (window as unknown as Record<string, unknown>).navigation;
      } else {
        Object.defineProperty(window, "navigation", {
          configurable: true,
          value: origNav,
        });
      }
    }
  });
});
