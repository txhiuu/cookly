import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { AxiosResponse, InternalAxiosRequestConfig } from "axios";
import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { ToastProvider } from "@/components/ui/toast";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import {
  resetAuthStoreForTesting,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import type { AdminRecipeDetailResponse } from "@/features/admin/types";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPush = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: mockPush }),
  usePathname: () => "/admin/recipes/11111111-1111-1111-1111-111111111111",
}));

import { AdminAccessGate } from "./AdminAccessGate";
import { AdminRecipeDetailView } from "./AdminRecipeDetailView";

const ADMIN_USER: UserResponse = {
  id: "admin-rec-detail-1",
  email: "admin@cookly.vn",
  username: "admin_main",
  fullName: "Admin Cookly",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-29T08:00:00Z",
  roles: ["USER", "ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-29T08:00:00Z",
};

const DETAIL_FIXTURE: AdminRecipeDetailResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  recipeCode: "RCP_BUN_BO",
  title: "Bún bò Huế chuẩn vị",
  slug: "bun-bo-hue-chuan-vi",
  summary: "Hương sả mắm ruốc đậm đà cố đô.",
  description: "Nước dùng ninh xương bò và giò heo.",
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
    id: "auth-9999",
    username: "chef_hue",
    fullName: "Nghệ nhân Lan",
    avatarUrl: null,
    bio: null,
  },
  difficulty: "HARD",
  prepTimeMinutes: 40,
  cookTimeMinutes: 180,
  totalTimeMinutes: 220,
  servings: 6,
  status: "PUBLISHED",
  sourceType: "MANUAL",
  reviewedBy: {
    id: "admin-rec-detail-1",
    username: "admin_main",
    fullName: "Admin Cookly",
    avatarUrl: null,
    bio: null,
  },
  reviewedAt: "2026-12-28T10:00:00Z",
  rejectionReason: null,
  publishedAt: "2026-12-28T10:00:00Z",
  archivedAt: null,
  createdAt: "2026-12-27T08:00:00Z",
  updatedAt: "2026-12-28T10:00:00Z",
  version: 5,
  ingredients: [
    {
      id: "ri-1",
      ingredientId: "ing-1",
      ingredientName: "Mắm ruốc Huế",
      groupName: "Gia vị nước dùng",
      quantity: 30,
      unit: "g",
      preparationNote: "Hòa tan lọc cặn",
      optional: false,
      sortOrder: 0,
    },
    {
      id: "ri-2",
      ingredientId: null,
      ingredientName: "Bắp chuối bào",
      groupName: "Rau ăn kèm",
      quantity: 200,
      unit: "g",
      preparationNote: null,
      optional: true,
      sortOrder: 1,
    },
  ],
  cookingSteps: [
    {
      id: "step-1",
      stepNumber: 1,
      title: "Phi sả ớt",
      instruction: "Phi thơm sả băm với dầu điều rồi cho mắm ruốc lọc vào.",
      durationSeconds: 180,
      tip: "Lửa vừa để không cháy ớt bột.",
    },
  ],
  images: [
    {
      id: "img-1",
      imageType: "COVER",
      cookingStepId: null,
      stepNumber: null,
      cloudinaryPublicId: "cookly/dev/recipes/bbh-cover",
      imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/bbh-cover.jpg",
      altText: "Tô bún bò Huế",
      primary: true,
      sortOrder: 0,
    },
    {
      id: "img-2",
      imageType: "STEP",
      cookingStepId: "step-1",
      stepNumber: 1,
      cloudinaryPublicId: "cookly/dev/recipes/bbh-step1",
      imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/bbh-step1.jpg",
      altText: "Phi sả thơm",
      primary: false,
      sortOrder: 1,
    },
  ],
  nutrition: {
    calories: 640,
    proteinG: 34,
    carbsG: 65,
    fatG: 24,
    fiberG: 4,
    sugarG: 3,
    sodiumMg: 980,
    servingUnit: "1 tô lớn",
  },
  tags: [{ id: "tag-hue", name: "Đặc sản Huế", slug: "dac-san-hue" }],
};

describe("AdminRecipeDetailView", () => {
  let restoreAdapters: (() => void) | null = null;

  beforeEach(() => {
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapters?.();
    restoreAdapters = null;
    resetAuthStoreForTesting();
  });

  function installAuthenticatedAdminMocks(
    handler: (
      config: InternalAxiosRequestConfig,
    ) => AxiosResponse | Promise<AxiosResponse>,
  ) {
    setSession({
      accessToken: `jwt-${ADMIN_USER.id}`,
      user: ADMIN_USER,
      csrfToken: "v1.auth.csrf.sig",
      csrfContext: "AUTH_SESSION",
    });

    return installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.csrf.sig", headerName: "X-CSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: `jwt-${ADMIN_USER.id}`,
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.csrf.sig",
            user: ADMIN_USER,
            emailVerificationRequired: false,
          },
        });
      }
      return handler(config);
    });
  }

  function renderDetail(id = DETAIL_FIXTURE.id) {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });
    return render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <ToastProvider>
            <AdminAccessGate>
              <AdminRecipeDetailView recipeId={id} />
            </AdminAccessGate>
          </ToastProvider>
        </AuthProvider>
      </QueryClientProvider>,
    );
  }

  it("renders full recipe metadata, version (PUT), ingredients, steps, images, nutrition, and supports archive->unarchive without Publish/Reject/Delete", async () => {
    let currentDetail: AdminRecipeDetailResponse = { ...DETAIL_FIXTURE };

    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      const method = (config.method ?? "GET").toUpperCase();
      const url = config.url ?? "";
      if (method === "GET" && url === `/admin/recipes/${DETAIL_FIXTURE.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: currentDetail,
        });
      }
      if (method === "PATCH" && url.endsWith("/archive")) {
        currentDetail = {
          ...currentDetail,
          status: "ARCHIVED",
          archivedAt: "2026-12-29T12:00:00Z",
          version: 6,
        };
        return buildAxiosResponse(config, 200, {
          success: true,
          data: currentDetail,
        });
      }
      if (method === "PATCH" && url.endsWith("/unarchive")) {
        currentDetail = {
          ...currentDetail,
          status: "DRAFT",
          archivedAt: null,
          version: 7,
        };
        return buildAxiosResponse(config, 200, {
          success: true,
          data: currentDetail,
        });
      }
      return buildAxiosResponse(config, 200, { success: true, data: null });
    });

    renderDetail();

    expect(await screen.findByText("Bún bò Huế chuẩn vị")).toBeInTheDocument();
    expect(screen.getByText("v5")).toBeInTheDocument();
    expect(screen.getByText("Mắm ruốc Huế")).toBeInTheDocument();
    expect(screen.getByText("Bắp chuối bào")).toBeInTheDocument();
    expect(screen.getByText("Phi sả ớt")).toBeInTheDocument();
    expect(screen.getByText("640 kcal")).toBeInTheDocument();

    const authorRecipesLink = screen.getByRole("link", {
      name: "Công thức cùng tác giả",
    });
    expect(authorRecipesLink).toHaveAttribute(
      "href",
      "/admin/recipes?authorId=auth-9999",
    );

    const editLink = screen.getByRole("link", { name: /Chỉnh sửa công thức/i });
    expect(editLink).toHaveAttribute(
      "href",
      `/admin/recipes/${DETAIL_FIXTURE.id}/edit`,
    );

    expect(
      screen.queryByRole("button", { name: /Xóa công thức/i }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Xuất bản|Publish/i }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Từ chối|Reject/i }),
    ).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Lưu trữ" }));
    const archiveDialog = await screen.findByRole("alertdialog", {
      name: /Lưu trữ công thức/i,
    });
    fireEvent.click(
      within(archiveDialog).getByRole("button", { name: "Xác nhận lưu trữ" }),
    );
    await waitFor(() => {
      expect(screen.getByText("v6")).toBeInTheDocument();
    });

    fireEvent.click(
      await screen.findByRole("button", { name: /Bỏ lưu trữ về Bản nháp/i }),
    );
    const unarchiveDialog = await screen.findByRole("alertdialog", {
      name: /Bỏ lưu trữ về Bản nháp/i,
    });
    fireEvent.click(
      within(unarchiveDialog).getByRole("button", {
        name: "Chuyển về Bản nháp",
      }),
    );
    await waitFor(() => {
      expect(screen.getByText("v7")).toBeInTheDocument();
    });
  });

  it("shows clear 404 guidance linking back to /admin/recipes when recipe does not exist or is soft-deleted", async () => {
    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      if (config.url?.startsWith("/admin/recipes/")) {
        throw buildAxiosHttpError(config, 404, {
          errorCode: "RESOURCE_NOT_FOUND",
          message: "Recipe not found",
        });
      }
      return buildAxiosResponse(config, 200, { success: true, data: null });
    });

    renderDetail("missing-uuid");

    expect(
      await screen.findByRole("heading", { name: "Không tìm thấy công thức" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Hiện cả công thức đã xóa mềm/i),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: /Quay lại Danh sách công thức/i }),
    ).toHaveAttribute("href", "/admin/recipes");
  });
});
