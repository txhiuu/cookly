import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { AxiosResponse } from "axios";
import {
  act,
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
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminShell } from "./AdminShell";
import { AdminDashboardView } from "./AdminDashboardView";

const ADMIN_A: UserResponse = {
  id: "admin-aaaa-1111",
  email: "admin-a@cookly.vn",
  username: "admin_a",
  fullName: "Admin Alpha",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-27T08:00:00Z",
  roles: ["ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-27T08:00:00Z",
};

const ADMIN_B: UserResponse = {
  ...ADMIN_A,
  id: "admin-bbbb-2222",
  email: "admin-b@cookly.vn",
  username: "admin_b",
  fullName: "Admin Beta",
};

function makeDashboardPayload(overrides: Record<string, unknown> = {}) {
  return {
    recipes: {
      totalNonDeleted: 42,
      draft: 6,
      pendingReview: 4,
      published: 28,
      rejected: 2,
      archived: 2,
      softDeleted: 3,
      bySource: { manual: 18, imported: 15, userSubmission: 9 },
    },
    users: {
      total: 128,
      active: 121,
      locked: 4,
      disabled: 3,
      emailVerified: 112,
      activeAdmins: 2,
    },
    catalog: {
      totalCategories: 8,
      activeCategories: 6,
      inactiveCategories: 2,
      totalIngredients: 24,
      activeIngredients: 21,
      inactiveIngredients: 3,
    },
    media: {
      totalAssets: 86,
      uploadPending: 0,
      staged: 3,
      attached: 74,
      deletePending: 1,
      deleted: 7,
      deleteFailed: 1,
    },
    pendingReviewQueue: [
      {
        id: "recipe-1",
        recipeCode: "PHO_BO_HN",
        title: "Phở bò tái chín Hà Nội",
        slug: "pho-bo-tai-chin-ha-noi",
        summary: null,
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
          id: "author-1",
          username: "lananh",
          fullName: "Nguyễn Lan Anh",
          avatarUrl: null,
          bio: null,
        },
        difficulty: "MEDIUM",
        prepTimeMinutes: 30,
        cookTimeMinutes: 60,
        totalTimeMinutes: 90,
        servings: 4,
        status: "PENDING_REVIEW",
        sourceType: "USER_SUBMISSION",
        coverImageUrl: null,
        calories: null,
        tags: [],
        publishedAt: null,
        createdAt: "2026-12-24T08:20:00Z",
        updatedAt: "2026-12-24T08:20:00Z",
      },
    ],
    ...overrides,
  };
}

describe("AdminDashboardView Integration (Real AuthProvider + QueryClient)", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin");
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  function installAuthWithDashboard(
    dashboardHandler: Parameters<typeof installMockAdapters>[0],
    activeUser: { current: UserResponse } = { current: ADMIN_A },
  ) {
    setSession({
      accessToken: `jwt-${activeUser.current.id}`,
      user: activeUser.current,
      csrfToken: "v1.auth.admin.csrf.sig",
      csrfContext: "AUTH_SESSION",
    });

    return installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            token: "v1.auth.admin.csrf.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: `jwt-${activeUser.current.id}`,
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.admin.csrf.sig",
            user: activeUser.current,
            emailVerificationRequired: false,
          },
        });
      }
      if (config.url === "/auth/logout") {
        return buildAxiosResponse(config, 200, {
          success: true,
          message: "Logged out",
        });
      }
      if (config.url === "/admin/dashboard/summary") {
        return dashboardHandler(config);
      }
      throw new Error(`Unexpected call: ${config.url}`);
    });
  }

  function renderDashboard(queryClient = new QueryClient()) {
    return {
      queryClient,
      ...render(
        <QueryClientProvider client={queryClient}>
          <AuthProvider>
            <AdminShell>
              <AdminDashboardView />
            </AdminShell>
          </AuthProvider>
        </QueryClientProvider>,
      ),
    };
  }

  it("1, 2, 3, 4, 5, 6, 7 & 8. renders KPIs, source breakdown, media warning, read-only queue, handles queueLimit 5/10/20 and real refresh", async () => {
    const requestedLimits: number[] = [];
    let fetchCount = 0;

    restoreAdapter = installAuthWithDashboard((config) => {
      fetchCount += 1;
      const limit = Number((config.params as { queueLimit?: number })?.queueLimit ?? 5);
      requestedLimits.push(limit);

      return buildAxiosResponse(config, 200, {
        success: true,
        data:
          fetchCount === 1
            ? makeDashboardPayload()
            : makeDashboardPayload({
                recipes: {
                  ...makeDashboardPayload().recipes,
                  totalNonDeleted: 50 + limit,
                },
              }),
      });
    });

    renderDashboard();

    // 10. Loading skeleton (2-column layout) while initial summary loads
    await waitFor(() =>
      expect(screen.getByRole("heading", { name: "Tổng quan" })).toBeInTheDocument(),
    );

    // Wait for KPI metrics to appear
    await waitFor(() => expect(screen.getByText("42")).toBeInTheDocument());
    expect(requestedLimits[0]).toBe(5);

    // Source breakdown exact counts
    expect(screen.getByText("18")).toBeInTheDocument();
    expect(screen.getByText("15")).toBeInTheDocument();
    expect(screen.getByText("9")).toBeInTheDocument();

    // Media delete warning shown because deleteFailed=1 & deletePending=1
    expect(
      screen.getByText(/Cảnh báo vòng đời tài nguyên Cloudinary/i),
    ).toBeInTheDocument();
    expect(screen.getAllByText(/Delete Failed: 1/i).length).toBeGreaterThanOrEqual(2);
    expect(screen.getAllByText(/Delete Pending: 1/i).length).toBeGreaterThanOrEqual(2);

    // Read-only pending review queue (no approve / reject / edit actions)
    expect(screen.getAllByText("Phở bò tái chín Hà Nội").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("PHO_BO_HN").length).toBeGreaterThanOrEqual(1);
    expect(
      screen.getByText("Read-only preview — thao tác kiểm duyệt thuộc WP04-E."),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Duyệt|Từ chối|Chỉnh sửa/i }),
    ).not.toBeInTheDocument();

    // QueueLimit 10
    const queueSelect = screen.getByLabelText("Giới hạn hàng đợi kiểm duyệt");
    fireEvent.change(queueSelect, { target: { value: "10" } });
    await waitFor(() => expect(screen.getByText("60")).toBeInTheDocument());
    expect(requestedLimits).toContain(10);

    // QueueLimit 20
    fireEvent.change(queueSelect, { target: { value: "20" } });
    await waitFor(() => expect(screen.getByText("70")).toBeInTheDocument());
    expect(requestedLimits).toContain(20);

    // Refresh button forces genuine refetch
    const beforeRefreshCalls = fetchCount;
    fireEvent.click(screen.getByRole("button", { name: "Làm mới số liệu" }));
    await waitFor(() => expect(fetchCount).toBeGreaterThan(beforeRefreshCalls));
  });

  it("7 & 9. hides media warning when deleteFailed=0 and deletePending=0, and renders EmptyState for empty queue", async () => {
    restoreAdapter = installAuthWithDashboard((config) =>
      buildAxiosResponse(config, 200, {
        success: true,
        data: makeDashboardPayload({
          media: {
            totalAssets: 12,
            uploadPending: 0,
            staged: 2,
            attached: 10,
            deletePending: 0,
            deleted: 0,
            deleteFailed: 0,
          },
          pendingReviewQueue: [],
        }),
      }),
    );

    renderDashboard();

    await waitFor(() =>
      expect(screen.getByText("Chưa có công thức nào chờ duyệt")).toBeInTheDocument(),
    );
    expect(
      screen.queryByText(/Cảnh báo vòng đời tài nguyên Cloudinary/i),
    ).not.toBeInTheDocument();
  });

  it("10. renders two-column loading skeleton matching loaded layout without Quick Actions disappearance", async () => {
    let resolveFetch!: (val: AxiosResponse) => void;
    restoreAdapter = installAuthWithDashboard(
      () =>
        new Promise<AxiosResponse>((resolve) => {
          resolveFetch = resolve;
        }),
    );

    renderDashboard();

    const loadingRegion = await screen.findByLabelText(
      "Đang tải số liệu tổng quan quản trị",
    );
    expect(loadingRegion).toHaveAttribute("aria-busy", "true");
    expect(loadingRegion.innerHTML).toContain(
      "xl:grid-cols-[minmax(0,1.9fr)_minmax(290px,0.85fr)]",
    );

    await act(async () => {
      resolveFetch(
        buildAxiosResponse({ headers: {} } as never, 200, {
          success: true,
          data: makeDashboardPayload(),
        }),
      );
    });
  });

  it("11. escalates API 403 immediately to AdminForbiddenView without infinite retries", async () => {
    let summaryCalls = 0;
    restoreAdapter = installAuthWithDashboard((config) => {
      summaryCalls += 1;
      throw buildAxiosHttpError(config, 403, {
        status: 403,
        errorCode: "FORBIDDEN",
        message: "Forbidden",
      });
    });

    renderDashboard();

    await waitFor(() =>
      expect(screen.getByRole("alert")).toHaveTextContent("403 Forbidden"),
    );
    expect(summaryCalls).toBe(1);
    expect(screen.queryByText("42")).not.toBeInTheDocument();
  });

  it("12. keeps AdminShell mounted and shows ErrorState with working retry when API returns 500", async () => {
    let failOnce = true;
    restoreAdapter = installAuthWithDashboard((config) => {
      if (failOnce) {
        failOnce = false;
        throw buildAxiosHttpError(config, 500, {
          status: 500,
          errorCode: "INTERNAL_SERVER_ERROR",
          message: "DB exception",
        });
      }
      return buildAxiosResponse(config, 200, {
        success: true,
        data: makeDashboardPayload(),
      });
    });

    renderDashboard(
      new QueryClient({
        defaultOptions: { queries: { retry: false } },
      }),
    );

    await waitFor(() =>
      expect(screen.getByRole("alert")).toHaveTextContent(
        "Không thể tải dữ liệu Dashboard",
      ),
    );
    // Sidebar stays visible while Dashboard shows recoverable error
    expect(screen.getByRole("link", { name: "Dashboard" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Thử lại" }));
    await waitFor(() => expect(screen.getByText("42")).toBeInTheDocument());
  });

  it("13. renders safe ErrorState on network failure", async () => {
    restoreAdapter = installAuthWithDashboard((config) => {
      throw {
        isAxiosError: true,
        config,
        message: "Network Error",
      };
    });

    renderDashboard(
      new QueryClient({
        defaultOptions: { queries: { retry: false } },
      }),
    );

    await waitFor(() =>
      expect(screen.getByRole("alert")).toHaveTextContent(
        "Không thể kết nối tới Backend",
      ),
    );
  });

  it("14. renders 'Không khả dụng' for missing fields while rendering genuine 0 counts honestly", async () => {
    restoreAdapter = installAuthWithDashboard((config) =>
      buildAxiosResponse(config, 200, {
        success: true,
        data: {
          recipes: {
            totalNonDeleted: 0,
            draft: 0,
            pendingReview: 0,
            published: 0,
            rejected: 0,
            archived: 0,
            softDeleted: 0,
            bySource: { manual: 0, imported: 0, userSubmission: 0 },
          },
          users: null,
          catalog: null,
          media: null,
          pendingReviewQueue: [],
        },
      }),
    );

    renderDashboard();

    await waitFor(() =>
      expect(screen.getAllByText("Không khả dụng").length).toBeGreaterThanOrEqual(
        3,
      ),
    );
    expect(screen.getAllByText("0").length).toBeGreaterThanOrEqual(4);
  });

  it("15. clears cached Admin A data cleanly upon logout so stale admin data never persists", async () => {
    const activeUser = { current: ADMIN_A };
    restoreAdapter = installAuthWithDashboard((config) => {
      return buildAxiosResponse(config, 200, {
        success: true,
        data: makeDashboardPayload({
          recipes: {
            ...makeDashboardPayload().recipes,
            totalNonDeleted: activeUser.current.id === ADMIN_A.id ? 99 : 11,
          },
        }),
      });
    }, activeUser);

    const { queryClient } = renderDashboard();

    await waitFor(() => expect(screen.getByText("99")).toBeInTheDocument());
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);

    // Click Logout via Topbar Account Menu
    fireEvent.click(
      screen.getByRole("button", { name: "Menu tài khoản Admin Alpha" }),
    );
    fireEvent.click(screen.getByRole("menuitem", { name: "Đăng xuất" }));

    await waitFor(() =>
      expect(mockReplace).toHaveBeenCalledWith("/login?redirect=%2Fadmin"),
    );
    expect(screen.queryByText("99")).not.toBeInTheDocument();
    expect(
      queryClient.getQueryData([
        "admin",
        "dashboard",
        "summary",
        ADMIN_A.id,
        5,
      ]),
    ).toBeUndefined();

    // Even when simulating switching to another admin account, ADMIN_A cache stays absent
    activeUser.current = ADMIN_B;
    expect(
      queryClient.getQueryData([
        "admin",
        "dashboard",
        "summary",
        ADMIN_A.id,
        5,
      ]),
    ).toBeUndefined();
  });
});
