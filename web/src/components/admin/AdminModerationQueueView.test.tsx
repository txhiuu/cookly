import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import {
  resetAuthStoreForTesting,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import type { AdminRecipeSummaryResponse } from "@/features/admin/types";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin/recipes/review");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminAccessGate } from "./AdminAccessGate";
import { AdminModerationQueueView } from "./AdminModerationQueueView";
import { AdminShell } from "./AdminShell";

const ADMIN_USER: UserResponse = {
  id: "admin-queue-1",
  email: "mod@cookly.vn",
  username: "moderator_cookly",
  fullName: "Nguyễn Kiểm Duyệt",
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

const PENDING_RECIPE: AdminRecipeSummaryResponse = {
  id: "22222222-2222-2222-2222-222222222222",
  recipeCode: "RCP_PEND_01",
  title: "Bánh xèo miền Tây giòn rụm",
  slug: "banh-xeo-mien-tay-gion-rum",
  summary: "Vỏ bánh giòn tan với nhân tôm thịt giá đỗ.",
  category: {
    id: "cat-2",
    code: "AN_VAT",
    name: "Ăn vặt",
    slug: "an-vat",
    description: null,
    imageUrl: null,
    sortOrder: 2,
  },
  author: {
    id: "user-9",
    username: "huong_tay_do",
    fullName: "Lê Thu Hương",
    avatarUrl: null,
    bio: null,
  },
  difficulty: "MEDIUM",
  prepTimeMinutes: 25,
  cookTimeMinutes: 20,
  totalTimeMinutes: 45,
  servings: 4,
  status: "PENDING_REVIEW",
  sourceType: "USER_SUBMISSION",
  coverImageUrl: null,
  calories: 410,
  tags: [],
  publishedAt: null,
  archivedAt: null,
  createdAt: "2026-12-26T06:30:00Z",
  updatedAt: "2026-12-26T07:00:00Z",
  version: 2,
  deleted: false,
};

describe("AdminModerationQueueView Integration", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin/recipes/review");
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  function renderQueue(
    onAdminRecipes: Parameters<typeof installMockAdapters>[0],
  ) {
    setSession({
      accessToken: "jwt-admin-queue",
      user: ADMIN_USER,
      csrfToken: "csrf-queue",
      csrfContext: "AUTH_SESSION",
    });

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "csrf-queue", headerName: "X-CSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-admin-queue",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "csrf-queue",
            user: ADMIN_USER,
            emailVerificationRequired: false,
          },
        });
      }
      if (config.url?.startsWith("/admin/categories")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [
            {
              id: "cat-2",
              code: "AN_VAT",
              name: "Ăn vặt",
              slug: "an-vat",
              description: null,
              imageUrl: null,
              sortOrder: 2,
              active: true,
              createdAt: "2026-12-01T00:00:00Z",
              updatedAt: "2026-12-01T00:00:00Z",
            },
          ],
          meta: { page: 0, size: 100, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (config.url?.startsWith("/admin/recipes")) {
        return onAdminRecipes(config);
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    return render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <AdminAccessGate>
            <AdminShell>
              <AdminModerationQueueView />
            </AdminShell>
          </AdminAccessGate>
        </AuthProvider>
      </QueryClientProvider>,
    );
  }

  it("requests status=PENDING_REVIEW & sort=createdAt,asc, labels Ngày tạo honestly, and shows only Xem and Kiểm duyệt actions", async () => {
    const requestedUrls: string[] = [];
    renderQueue((config) => {
      requestedUrls.push(config.url ?? "");
      return buildAxiosResponse(config, 200, {
        success: true,
        data: [PENDING_RECIPE],
        meta: {
          page: 0,
          size: 10,
          totalElements: 1,
          totalPages: 1,
          hasNext: false,
        },
      });
    });

    await waitFor(() =>
      expect(screen.getAllByText("Bánh xèo miền Tây giòn rụm").length).toBeGreaterThanOrEqual(1),
    );

    expect(requestedUrls[0]).toContain("status=PENDING_REVIEW");
    expect(requestedUrls[0]).toContain("sort=createdAt%2Casc");
    expect(requestedUrls[0]).not.toContain("submittedAt");

    expect(screen.getByRole("columnheader", { name: "Ngày tạo" })).toBeInTheDocument();
    expect(screen.queryByRole("columnheader", { name: /submittedAt/i })).not.toBeInTheDocument();

    // Only Xem & Kiểm duyệt per row — NO Delete / Sửa buttons
    const viewLinks = screen.getAllByRole("link", {
      name: `Xem ${PENDING_RECIPE.title}`,
    });
    expect(viewLinks[0]).toHaveAttribute(
      "href",
      `/admin/recipes/${PENDING_RECIPE.id}`,
    );

    const reviewLinks = screen.getAllByRole("link", {
      name: `Kiểm duyệt ${PENDING_RECIPE.title}`,
    });
    expect(reviewLinks[0]).toHaveAttribute(
      "href",
      `/admin/recipes/review/${PENDING_RECIPE.id}`,
    );

    expect(
      screen.queryByRole("button", { name: /Xóa mềm|Delete/i }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("link", { name: `Sửa ${PENDING_RECIPE.title}` }),
    ).not.toBeInTheDocument();

    // Nav highlights ONLY Hàng đợi duyệt, not Công thức
    const queueNav = screen.getByRole("link", { name: "Hàng đợi duyệt" });
    expect(queueNav).toHaveAttribute("aria-current", "page");
    const recipesNav = screen.getByRole("link", { name: "Công thức" });
    expect(recipesNav).not.toHaveAttribute("aria-current", "page");
  });

  it("renders empty queue state when no PENDING_REVIEW items exist", async () => {
    renderQueue((config) =>
      buildAxiosResponse(config, 200, {
        success: true,
        data: [],
        meta: {
          page: 0,
          size: 10,
          totalElements: 0,
          totalPages: 0,
          hasNext: false,
        },
      }),
    );

    await waitFor(() =>
      expect(screen.getByText("Không có công thức chờ duyệt")).toBeInTheDocument(),
    );
  });

  it("filters server-side and displays filtered empty state with Xóa bộ lọc action", async () => {
    const requestedUrls: string[] = [];
    renderQueue((config) => {
      const url = config.url ?? "";
      requestedUrls.push(url);
      const hasSearch = url.includes("q=khongtontai");
      return buildAxiosResponse(config, 200, {
        success: true,
        data: hasSearch ? [] : [PENDING_RECIPE],
        meta: {
          page: 0,
          size: 10,
          totalElements: hasSearch ? 0 : 1,
          totalPages: hasSearch ? 0 : 1,
          hasNext: false,
        },
      });
    });

    await waitFor(() =>
      expect(screen.getAllByText("Bánh xèo miền Tây giòn rụm").length).toBeGreaterThanOrEqual(1),
    );

    const searchInput = screen.getByLabelText("Tìm kiếm công thức chờ duyệt");
    fireEvent.change(searchInput, { target: { value: "khongtontai" } });
    fireEvent.submit(screen.getByRole("search", { name: "Lọc hàng đợi duyệt công thức" }));

    await waitFor(() =>
      expect(
        screen.getByText("Không tìm thấy công thức chờ duyệt phù hợp"),
      ).toBeInTheDocument(),
    );

    fireEvent.click(screen.getByRole("button", { name: "Xóa bộ lọc" }));
    await waitFor(() =>
      expect(screen.getAllByText("Bánh xèo miền Tây giòn rụm").length).toBeGreaterThanOrEqual(1),
    );
  });

  it("escalates 403 Forbidden cleanly via AdminAccessGate", async () => {
    renderQueue((config) => {
      throw buildAxiosHttpError(config, 403, {
        status: 403,
        errorCode: "FORBIDDEN",
        message: "Access denied",
      });
    });

    await waitFor(() =>
      expect(
        screen.getByText(/Từ chối truy cập khu vực Admin/i),
      ).toBeInTheDocument(),
    );
  });

  it("handles 500 error safely and recovers on Retry", async () => {
    let failOnce = true;
    renderQueue((config) => {
      if (failOnce) {
        failOnce = false;
        throw buildAxiosHttpError(config, 500, {
          status: 500,
          errorCode: "INTERNAL_SERVER_ERROR",
          message: "Database error",
        });
      }
      return buildAxiosResponse(config, 200, {
        success: true,
        data: [PENDING_RECIPE],
        meta: {
          page: 0,
          size: 10,
          totalElements: 1,
          totalPages: 1,
          hasNext: false,
        },
      });
    });

    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Thử lại" })).toBeInTheDocument(),
    );

    fireEvent.click(screen.getByRole("button", { name: "Thử lại" }));
    await waitFor(() =>
      expect(
        screen.getAllByText("Bánh xèo miền Tây giòn rụm").length,
      ).toBeGreaterThanOrEqual(1),
    );
  });
});
