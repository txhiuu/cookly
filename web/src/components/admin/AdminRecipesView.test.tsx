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
import type { AdminRecipeSummaryResponse } from "@/features/admin/types";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPush = vi.fn();
const mockPathname = vi.fn(() => "/admin/recipes");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: mockPush }),
  usePathname: () => mockPathname(),
}));

import { AdminAccessGate } from "./AdminAccessGate";
import { AdminRecipesView } from "./AdminRecipesView";
import { AdminShell } from "./AdminShell";

const ADMIN_USER: UserResponse = {
  id: "admin-rec-1",
  email: "admin.recipes@cookly.vn",
  username: "admin_recipes",
  fullName: "Quản trị Công thức",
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

const CAT_SOUP = {
  id: "cat-1111",
  code: "MON_NUOC",
  name: "Món nước",
  slug: "mon-nuoc",
  description: null,
  imageUrl: null,
  sortOrder: 1,
  active: true,
  createdAt: "2026-12-20T08:00:00Z",
  updatedAt: "2026-12-20T08:00:00Z",
};

const REC_PUBLISHED: AdminRecipeSummaryResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  recipeCode: "RCP_PHO_01",
  title: "Phở bò Hà Nội",
  slug: "pho-bo-ha-noi",
  summary: "Nước dùng bò thơm thảo quả.",
  category: CAT_SOUP,
  author: {
    id: "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
    username: "chef_an",
    fullName: "Đầu bếp An",
    avatarUrl: null,
    bio: null,
  },
  difficulty: "MEDIUM",
  prepTimeMinutes: 20,
  cookTimeMinutes: 120,
  totalTimeMinutes: 140,
  servings: 4,
  status: "PUBLISHED",
  sourceType: "MANUAL",
  coverImageUrl: null,
  calories: 480,
  tags: [{ id: "t-1", name: "Hà Nội", slug: "ha-noi" }],
  publishedAt: "2026-12-28T08:00:00Z",
  archivedAt: null,
  createdAt: "2026-12-27T08:00:00Z",
  updatedAt: "2026-12-28T08:00:00Z",
  version: 2,
  deleted: false,
};

const REC_ARCHIVED: AdminRecipeSummaryResponse = {
  ...REC_PUBLISHED,
  id: "22222222-2222-2222-2222-222222222222",
  recipeCode: "RCP_BUN_02",
  title: "Bún thang lưu trữ",
  slug: "bun-thang-luu-tru",
  status: "ARCHIVED",
  sourceType: "IMPORT",
  archivedAt: "2026-12-29T05:00:00Z",
  publishedAt: null,
  version: 4,
  deleted: false,
};

const REC_DELETED: AdminRecipeSummaryResponse = {
  ...REC_PUBLISHED,
  id: "33333333-3333-3333-3333-333333333333",
  recipeCode: "RCP_DEL_03",
  title: "Món đã xóa mềm",
  slug: "mon-da-xoa-mem",
  status: "DRAFT",
  deleted: true,
  version: 1,
};

describe("AdminRecipesView", () => {
  let restoreAdapters: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPush.mockReset();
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

  function renderRecipesPage(initialAuthorId?: string | null) {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });
    return render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <ToastProvider>
            <AdminAccessGate>
              <AdminShell>
                <AdminRecipesView initialAuthorId={initialAuthorId} />
              </AdminShell>
            </AdminAccessGate>
          </ToastProvider>
        </AuthProvider>
      </QueryClientProvider>,
    );
  }

  it("loads admin recipes, executes filter & archive/unarchive/restore lifecycle actions, and excludes Delete/Publish/Reject controls", async () => {
    let recipesDb = [REC_PUBLISHED, REC_ARCHIVED, REC_DELETED];
    const requestedUrls: string[] = [];

    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      const method = (config.method ?? "GET").toUpperCase();
      const url = config.url ?? "";

      if (url.startsWith("/admin/categories")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_SOUP],
          meta: { page: 0, size: 100, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (method === "GET" && url.startsWith("/admin/recipes?")) {
        requestedUrls.push(url);
        const query = new URLSearchParams(url.split("?")[1] ?? "");
        const includeDeleted = query.get("includeDeleted") === "true";
        const status = query.get("status");
        const q = (query.get("q") ?? "").toLowerCase();

        const filtered = recipesDb.filter((rec) => {
          if (!includeDeleted && rec.deleted) return false;
          if (status && rec.status !== status) return false;
          if (
            q &&
            !rec.title.toLowerCase().includes(q) &&
            !rec.recipeCode.toLowerCase().includes(q)
          ) {
            return false;
          }
          return true;
        });
        return buildAxiosResponse(config, 200, {
          success: true,
          data: filtered,
          meta: {
            page: 0,
            size: 10,
            totalElements: filtered.length,
            totalPages: filtered.length > 0 ? 1 : 0,
            hasNext: false,
          },
        });
      }
      if (method === "PATCH" && url.endsWith("/archive")) {
        recipesDb = recipesDb.map((r) =>
          url.includes(r.id) ? { ...r, status: "ARCHIVED" } : r,
        );
        const target = recipesDb.find((r) => url.includes(r.id))!;
        return buildAxiosResponse(config, 200, { success: true, data: target });
      }
      if (method === "PATCH" && url.endsWith("/unarchive")) {
        recipesDb = recipesDb.map((r) =>
          url.includes(r.id) ? { ...r, status: "DRAFT" } : r,
        );
        const target = recipesDb.find((r) => url.includes(r.id))!;
        return buildAxiosResponse(config, 200, { success: true, data: target });
      }
      if (method === "PATCH" && url.endsWith("/restore")) {
        recipesDb = recipesDb.map((r) =>
          url.includes(r.id) ? { ...r, deleted: false, status: "DRAFT" } : r,
        );
        const target = recipesDb.find((r) => url.includes(r.id))!;
        return buildAxiosResponse(config, 200, { success: true, data: target });
      }
      return buildAxiosResponse(config, 200, { success: true, data: null });
    });

    renderRecipesPage();

    const desktopTable = await screen.findByRole("table");
    expect(within(desktopTable).getByText("Phở bò Hà Nội")).toBeInTheDocument();
    expect(within(desktopTable).getByText("Bún thang lưu trữ")).toBeInTheDocument();
    expect(within(desktopTable).queryByText("Món đã xóa mềm")).not.toBeInTheDocument();

    // Strict WP04-E1B1 boundary: NO Delete / Publish / Reject buttons
    expect(screen.queryByRole("button", { name: /^Xóa/i })).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Xuất bản|Publish/i }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Từ chối|Reject/i }),
    ).not.toBeInTheDocument();

    const createLink = screen.getByRole("link", { name: /Tạo công thức/i });
    expect(createLink).toHaveAttribute("href", "/admin/recipes/new");

    // Archive PUBLISHED recipe via ConfirmDialog
    fireEvent.click(
      within(desktopTable).getByRole("button", { name: "Lưu trữ Phở bò Hà Nội" }),
    );
    const archiveDialog = await screen.findByRole("alertdialog", {
      name: /Lưu trữ công thức/i,
    });
    fireEvent.click(
      within(archiveDialog).getByRole("button", { name: "Xác nhận lưu trữ" }),
    );
    await waitFor(() => {
      expect(
        screen.getAllByText(/Đã lưu trữ công thức "Phở bò Hà Nội"/i).length,
      ).toBeGreaterThanOrEqual(1);
    });

    // Unarchive ARCHIVED recipe back to DRAFT
    fireEvent.click(
      within(desktopTable).getByRole("button", {
        name: "Bỏ lưu trữ Bún thang lưu trữ về Bản nháp",
      }),
    );
    const unarchiveDialog = await screen.findByRole("alertdialog", {
      name: /Bỏ lưu trữ về Bản nháp/i,
    });
    fireEvent.click(
      within(unarchiveDialog).getByRole("button", {
        name: "Đưa về Bản nháp",
      }),
    );
    await waitFor(() => {
      expect(
        screen.getAllByText(
          /Đã bỏ lưu trữ công thức "Bún thang lưu trữ"\. Trạng thái hiện tại là Bản nháp \(DRAFT\)/i,
        ).length,
      ).toBeGreaterThanOrEqual(1);
    });

    // Toggle includeDeleted -> Restore soft-deleted recipe back to DRAFT
    fireEvent.click(
      screen.getByRole("checkbox", { name: /Hiện cả công thức đã xóa mềm/i }),
    );
    expect(
      await within(desktopTable).findByText("Món đã xóa mềm"),
    ).toBeInTheDocument();

    fireEvent.click(
      within(desktopTable).getByRole("button", {
        name: "Khôi phục Món đã xóa mềm về Bản nháp",
      }),
    );
    const restoreDialog = await screen.findByRole("alertdialog", {
      name: /Khôi phục công thức về Bản nháp/i,
    });
    fireEvent.click(
      within(restoreDialog).getByRole("button", {
        name: "Khôi phục về Bản nháp",
      }),
    );
    await waitFor(() => {
      expect(
        screen.getAllByText(
          /Đã khôi phục công thức "Món đã xóa mềm" về trạng thái Bản nháp \(DRAFT\)/i,
        ).length,
      ).toBeGreaterThanOrEqual(1);
    });

    expect(requestedUrls.some((u) => u.includes("includeDeleted=true"))).toBe(
      true,
    );
  });

  it("escalates 403 Forbidden from backend recipes API to AdminForbiddenView", async () => {
    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      const url = config.url ?? "";
      if (url.startsWith("/admin/recipes")) {
        throw buildAxiosHttpError(config, 403, {
          errorCode: "FORBIDDEN",
          message: "ROLE_ADMIN required",
        });
      }
      return buildAxiosResponse(config, 200, {
        success: true,
        data: [],
        meta: { page: 0, size: 100, totalElements: 0, totalPages: 0, hasNext: false },
      });
    });

    renderRecipesPage();

    expect(
      await screen.findByRole("heading", {
        name: /Tài khoản không có quyền Quản trị viên/i,
      }),
    ).toBeInTheDocument();
  });

  it("displays backend conflict error inside Restore ConfirmDialog when restore returns 409", async () => {
    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      const method = (config.method ?? "GET").toUpperCase();
      const url = config.url ?? "";

      if (url.startsWith("/admin/categories")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_SOUP],
          meta: { page: 0, size: 100, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (method === "GET" && url.startsWith("/admin/recipes?")) {
        const query = new URLSearchParams(url.split("?")[1] ?? "");
        const includeDeleted = query.get("includeDeleted") === "true";
        const items = includeDeleted ? [REC_DELETED] : [];
        return buildAxiosResponse(config, 200, {
          success: true,
          data: items,
          meta: {
            page: 0,
            size: 10,
            totalElements: items.length,
            totalPages: items.length > 0 ? 1 : 0,
            hasNext: false,
          },
        });
      }
      if (method === "PATCH" && url.endsWith("/restore")) {
        throw buildAxiosHttpError(config, 409, {
          errorCode: "RECIPE_SLUG_ALREADY_EXISTS",
          message:
            "Cannot restore recipe because its slug is already used by another active recipe",
        });
      }
      return buildAxiosResponse(config, 200, { success: true, data: null });
    });

    renderRecipesPage();

    fireEvent.click(
      await screen.findByRole("checkbox", {
        name: /Hiện cả công thức đã xóa mềm/i,
      }),
    );

    const desktopTable = await screen.findByRole("table");
    expect(
      await within(desktopTable).findByText("Món đã xóa mềm"),
    ).toBeInTheDocument();
    expect(within(desktopTable).getByText("Đã xóa mềm")).toBeInTheDocument();

    fireEvent.click(
      within(desktopTable).getByRole("button", {
        name: "Khôi phục Món đã xóa mềm về Bản nháp",
      }),
    );
    const restoreDialog = await screen.findByRole("alertdialog", {
      name: /Khôi phục công thức về Bản nháp/i,
    });
    fireEvent.click(
      within(restoreDialog).getByRole("button", {
        name: "Khôi phục về Bản nháp",
      }),
    );

    expect(
      await within(restoreDialog).findByText(
        /RECIPE_SLUG_ALREADY_EXISTS/i,
      ),
    ).toBeInTheDocument();
    expect(
      within(desktopTable).getByRole("button", {
        name: "Khôi phục Món đã xóa mềm về Bản nháp",
      }),
    ).toBeInTheDocument();
  });
});
