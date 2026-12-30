import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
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
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin/recipes/rec-h1/history");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminAccessGate } from "./AdminAccessGate";
import { AdminRecipeHistoryView } from "./AdminRecipeHistoryView";
import { AdminShell } from "./AdminShell";

const ADMIN_USER: UserResponse = {
  id: "admin-hist-1",
  email: "admin.hist@cookly.vn",
  username: "admin_hist",
  fullName: "Lê Lịch Sử",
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

describe("AdminRecipeHistoryView Integration", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin/recipes/rec-h1/history");
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  function renderHistory(
    recipeId: string,
    handler: Parameters<typeof installMockAdapters>[0],
  ) {
    setSession({
      accessToken: "jwt-admin-hist",
      user: ADMIN_USER,
      csrfToken: "csrf-hist",
      csrfContext: "AUTH_SESSION",
    });
    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "csrf-hist", headerName: "X-CSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-admin-hist",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "csrf-hist",
            user: ADMIN_USER,
            emailVerificationRequired: false,
          },
        });
      }
      return handler(config);
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    return render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <AdminAccessGate>
            <AdminShell>
              <AdminRecipeHistoryView recipeId={recipeId} />
            </AdminShell>
          </AdminAccessGate>
        </AuthProvider>
      </QueryClientProvider>,
    );
  }

  it("renders read-only immutable moderation logs timeline and supports pagination", async () => {
    const requestedLogUrls: string[] = [];

    renderHistory("rec-h1", (config) => {
      if (config.url === "/admin/recipes/rec-h1") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            id: "rec-h1",
            recipeCode: "RCP_HIST",
            title: "Cơm tấm sườn bì",
            slug: "com-tam-suon-bi",
            summary: null,
            description: null,
            category: null,
            author: null,
            reviewedBy: null,
            reviewedAt: null,
            rejectionReason: null,
            difficulty: "MEDIUM",
            prepTimeMinutes: 20,
            cookTimeMinutes: 30,
            totalTimeMinutes: 50,
            servings: 2,
            status: "REJECTED",
            sourceType: "MANUAL",
            ingredients: [],
            cookingSteps: [],
            images: [],
            nutrition: null,
            tags: [],
            publishedAt: null,
            archivedAt: null,
            createdAt: "2026-12-27T08:00:00Z",
            updatedAt: "2026-12-29T08:00:00Z",
            version: 2,
          },
        });
      }
      if (config.url?.startsWith("/admin/recipes/rec-h1/moderation-logs")) {
        requestedLogUrls.push(config.url);
        const pageTwo = config.url.includes("page=1");
        return buildAxiosResponse(config, 200, {
          success: true,
          data: pageTwo
            ? [
                {
                  id: "log-old",
                  recipeId: "rec-h1",
                  actor: {
                    id: "u-1",
                    username: "chef_a",
                    fullName: "Đầu bếp A",
                    avatarUrl: null,
                    bio: null,
                  },
                  action: "SUBMIT_REVIEW",
                  fromStatus: "DRAFT",
                  toStatus: "PENDING_REVIEW",
                  reason: null,
                  createdAt: "2026-12-27T09:00:00Z",
                },
              ]
            : [
                {
                  id: "log-new",
                  recipeId: "rec-h1",
                  actor: {
                    id: "admin-hist-1",
                    username: "admin_hist",
                    fullName: "Lê Lịch Sử",
                    avatarUrl: null,
                    bio: null,
                  },
                  action: "REJECT",
                  fromStatus: "PENDING_REVIEW",
                  toStatus: "REJECTED",
                  reason: "Thiếu thời gian ướp sườn.",
                  createdAt: "2026-12-29T08:00:00Z",
                },
              ],
          meta: {
            page: pageTwo ? 1 : 0,
            size: 20,
            totalElements: 2,
            totalPages: 2,
            hasNext: !pageTwo,
          },
        });
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(screen.getByText("Thiếu thời gian ướp sườn.")).toBeInTheDocument(),
    );
    expect(screen.getByText("Chỉ đọc · Bất biến")).toBeInTheDocument();
    expect(screen.getByText("2 bản ghi")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Sau" }));
    await waitFor(() =>
      expect(screen.getByText(/Bản nháp → Chờ duyệt/)).toBeInTheDocument(),
    );
    expect(requestedLogUrls[1]).toContain("page=1");
  });

  it("still renders immutable moderation logs when recipe detail returns 404 (soft-deleted recipe)", async () => {
    renderHistory("rec-deleted", (config) => {
      if (config.url === "/admin/recipes/rec-deleted") {
        throw buildAxiosHttpError(config, 404, {
          status: 404,
          errorCode: "RESOURCE_NOT_FOUND",
          message: "Soft deleted",
        });
      }
      if (config.url?.startsWith("/admin/recipes/rec-deleted/moderation-logs")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [
            {
              id: "log-del",
              recipeId: "rec-deleted",
              actor: {
                id: "admin-hist-1",
                username: "admin_hist",
                fullName: "Lê Lịch Sử",
                avatarUrl: null,
                bio: null,
              },
              action: "SOFT_DELETE",
              fromStatus: "DRAFT",
              toStatus: "DRAFT",
              reason: null,
              createdAt: "2026-12-29T11:00:00Z",
            },
          ],
          meta: {
            page: 0,
            size: 20,
            totalElements: 1,
            totalPages: 1,
            hasNext: false,
          },
        });
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(screen.getByText("Xóa mềm")).toBeInTheDocument(),
    );
    expect(
      screen.getByText(/Công thức hiện không khả dụng ở trang chi tiết thông thường/i),
    ).toBeInTheDocument();
  });
});
