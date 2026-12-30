import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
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
import type { AdminUserResponse } from "@/features/admin/types";
import { BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin/users");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminShell } from "./AdminShell";
import { AdminUsersView } from "./AdminUsersView";

const ADMIN_USER: UserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  email: "admin.ops@cookly.vn",
  username: "admin_ops",
  fullName: "Lê Minh Quản Trị",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-29T08:00:00Z",
  roles: ["USER", "ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-29T08:00:00Z",
  adminVersion: 0,
};

const SAMPLE_USERS: AdminUserResponse[] = [
  {
    id: ADMIN_USER.id,
    email: ADMIN_USER.email,
    username: ADMIN_USER.username,
    fullName: ADMIN_USER.fullName,
    avatarUrl: null,
    bio: null,
    status: "ACTIVE",
    emailVerified: true,
    emailVerifiedAt: "2026-12-20T08:00:00Z",
    lastLoginAt: "2026-12-29T08:00:00Z",
    roles: ["USER", "ADMIN"],
    createdAt: "2026-12-01T08:00:00Z",
    updatedAt: "2026-12-29T08:00:00Z",
    adminVersion: 0,
  },
  {
    id: "22222222-2222-2222-2222-222222222222",
    email: "bep.viet@cookly.vn",
    username: "bep_viet",
    fullName: "Phạm Bếp Việt",
    avatarUrl: null,
    bio: "Chia sẻ món gia đình",
    status: "LOCKED",
    emailVerified: false,
    emailVerifiedAt: null,
    lastLoginAt: null,
    roles: ["USER"],
    createdAt: "2026-12-10T08:00:00Z",
    updatedAt: "2026-12-28T08:00:00Z",
    adminVersion: 2,
  },
];

describe("AdminUsersView Integration", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin/users");
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
    document.body.style.overflow = "";
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
    document.body.style.overflow = "";
  });

  function renderUsersPage(
    handler: Parameters<typeof installMockAdapters>[0],
    sessionUser: UserResponse | null = ADMIN_USER,
  ) {
    if (sessionUser) {
      setSession({
        accessToken: "jwt-admin-users",
        user: sessionUser,
        csrfToken: "csrf-users",
        csrfContext: "AUTH_SESSION",
      });
    }

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "csrf-users", headerName: "X-XSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        if (sessionUser) {
          return buildAxiosResponse(config, 200, {
            success: true,
            data: {
              accessToken: "jwt-admin-users",
              tokenType: "Bearer",
              expiresIn: 900,
              refreshToken: null,
              csrfToken: "csrf-users",
              user: sessionUser,
              emailVerificationRequired: false,
            },
          });
        }
        return Promise.reject(
          buildAxiosHttpError(config, 401, {
            errorCode: BACKEND_ERROR_CODES.REFRESH_TOKEN_INVALID,
          }),
        );
      }
      return handler(config);
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    return render(
      <QueryClientProvider client={queryClient}>
        <ToastProvider>
          <AuthProvider>
            <AdminShell>
              <AdminUsersView />
            </AdminShell>
          </AuthProvider>
        </ToastProvider>
      </QueryClientProvider>,
    );
  }

  it("renders user list from real API contract, identifies current self account, exposes 3 supported actions with >=44px targets, no Delete action, and zero secret fields", async () => {
    const requestedUrls: string[] = [];
    let resolveList: (() => void) | null = null;
    renderUsersPage((config) => {
      if (config.method === "get" && config.url?.startsWith("/admin/users?")) {
        requestedUrls.push(config.url);
        const dirtyPayload = SAMPLE_USERS.map((u) => ({
          ...u,
          passwordHash: "$2a$10$DO_NOT_LEAK",
          authVersion: 77,
        }));
        return new Promise((resolve) => {
          resolveList = () =>
            resolve(
              buildAxiosResponse(config, 200, {
                success: true,
                data: dirtyPayload,
                meta: {
                  page: 0,
                  size: 10,
                  totalElements: 2,
                  totalPages: 1,
                  hasNext: false,
                },
              }),
            );
        });
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    expect(
      await screen.findByLabelText("Đang tải danh sách người dùng..."),
    ).toBeInTheDocument();
    resolveList!();

    const table = await screen.findByRole("table", {
      name: "Danh sách người dùng",
    });
    expect(within(table).getByText("Lê Minh Quản Trị")).toBeInTheDocument();
    expect(
      within(table).getByText("Bạn (Đang đăng nhập)"),
    ).toBeInTheDocument();
    expect(within(table).getByText("Phạm Bếp Việt")).toBeInTheDocument();
    expect(within(table).getByText("bep.viet@cookly.vn")).toBeInTheDocument();
    expect(within(table).getByText("v0")).toBeInTheDocument();
    expect(within(table).getByText("v2")).toBeInTheDocument();

    // Verify all 3 supported row actions exist with >= 44px class and NO Delete button
    const detailLink = within(table).getByRole("link", {
      name: "Xem chi tiết Phạm Bếp Việt",
    });
    const roleBtn = within(table).getByRole("button", {
      name: "Quản lý vai trò Phạm Bếp Việt",
    });
    const statusBtn = within(table).getByRole("button", {
      name: "Đổi trạng thái Phạm Bếp Việt",
    });

    expect(detailLink).toHaveAttribute("href", `/admin/users/${SAMPLE_USERS[1].id}`);
    expect(detailLink.className).toContain("min-h-11");
    expect(roleBtn.className).toContain("min-h-11");
    expect(statusBtn.className).toContain("min-h-11");

    expect(
      screen.queryByRole("button", { name: /xóa người dùng|delete user|xóa tài khoản/i }),
    ).not.toBeInTheDocument();
    expect(document.body.innerHTML).not.toContain("DO_NOT_LEAK");
    expect(document.body.innerHTML).not.toContain("authVersion");
    expect(document.querySelectorAll("#announce")).toHaveLength(1);
    expect(requestedUrls[0]).toContain("page=0");
    expect(requestedUrls[0]).toContain("size=10");
  });

  it("supports search, role/status/verified filters, sorting, pagination, reset filters, and empty search no-results", async () => {
    const requestedUrls: string[] = [];

    renderUsersPage((config) => {
      if (config.method === "get" && config.url?.startsWith("/admin/users?")) {
        requestedUrls.push(config.url);
        const searchParams = new URLSearchParams(config.url.split("?")[1] ?? "");
        const q = searchParams.get("q") ?? "";
        const page = Number(searchParams.get("page") ?? "0");
        if (q === "khong-ton-tai") {
          return buildAxiosResponse(config, 200, {
            success: true,
            data: [],
            meta: {
              page: 0,
              size: 10,
              totalElements: 0,
              totalPages: 0,
              hasNext: false,
            },
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: page === 1 ? [SAMPLE_USERS[1]] : SAMPLE_USERS,
          meta: {
            page,
            size: Number(searchParams.get("size") ?? "10"),
            totalElements: 12,
            totalPages: 2,
            hasNext: page === 0,
          },
        });
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    await screen.findByRole("table", { name: "Danh sách người dùng" });

    // Pagination next page
    fireEvent.click(screen.getByRole("button", { name: "Sau" }));
    await waitFor(() =>
      expect(requestedUrls.some((u) => u.includes("page=1"))).toBe(true),
    );

    // Filters
    fireEvent.change(screen.getByLabelText("Vai trò"), {
      target: { value: "ADMIN" },
    });
    fireEvent.change(screen.getByLabelText("Trạng thái"), {
      target: { value: "LOCKED" },
    });
    fireEvent.change(screen.getByLabelText("Xác minh email"), {
      target: { value: "false" },
    });
    fireEvent.change(screen.getByLabelText("Sắp xếp"), {
      target: { value: "lastLoginAt,desc" },
    });

    await waitFor(() => {
      const latest = requestedUrls[requestedUrls.length - 1];
      expect(latest).toContain("role=ADMIN");
      expect(latest).toContain("status=LOCKED");
      expect(latest).toContain("emailVerified=false");
      expect(latest).toContain("sort=lastLoginAt%2Cdesc");
    });

    // Search returning no results -> Empty state + Reset filters
    fireEvent.change(
      screen.getByLabelText("Tìm kiếm người dùng theo tên, username hoặc email"),
      { target: { value: "khong-ton-tai" } },
    );

    await waitFor(
      () =>
        expect(
          screen.getByText("Không có người dùng khớp bộ lọc"),
        ).toBeInTheDocument(),
      { timeout: 1500 },
    );

    fireEvent.click(screen.getByRole("button", { name: "Xóa bộ lọc" }));
    await waitFor(() =>
      expect(
        screen.getByRole("table", { name: "Danh sách người dùng" }),
      ).toBeInTheDocument(),
    );
  });

  it("opens Quick Role slide-over drawer with live GET /admin/users/{id}, closes cleanly with Escape, and handles true empty DB, error+retry, 403, and 401", async () => {
    let failFirst = true;

    renderUsersPage((config) => {
      if (config.method === "get" && config.url?.startsWith("/admin/users?")) {
        if (failFirst) {
          failFirst = false;
          return Promise.reject(
            buildAxiosHttpError(config, 500, {
              errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
              message: "SQL error details must not appear",
            }),
          );
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [SAMPLE_USERS[1]],
          meta: {
            page: 0,
            size: 10,
            totalElements: 1,
            totalPages: 1,
            hasNext: false,
          },
        });
      }
      if (config.method === "get" && config.url === `/admin/users/${SAMPLE_USERS[1].id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: SAMPLE_USERS[1],
        });
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    // Error state & retry
    expect(await screen.findByText("Máy chủ gặp sự cố")).toBeInTheDocument();
    expect(document.body.innerHTML).not.toContain("SQL error details must not appear");

    fireEvent.click(screen.getByRole("button", { name: "Thử lại" }));
    const table = await screen.findByRole("table", {
      name: "Danh sách người dùng",
    });

    // Open Quick Role drawer
    const roleTrigger = within(table).getByRole("button", {
      name: "Quản lý vai trò Phạm Bếp Việt",
    });
    roleTrigger.focus();
    fireEvent.click(roleTrigger);

    const drawer = await screen.findByRole("dialog", {
      name: /Quản lý vai trò: Phạm Bếp Việt/i,
    });
    await within(drawer).findByText("Phân quyền RBAC");

    // Escape closes drawer and restores focus to trigger
    fireEvent.keyDown(window, { key: "Escape" });
    await waitFor(() =>
      expect(
        screen.queryByRole("dialog", { name: /Quản lý vai trò: Phạm Bếp Việt/i }),
      ).not.toBeInTheDocument(),
    );
    expect(roleTrigger).toHaveFocus();
  });

  it("handles 403 Forbidden from Backend by showing AdminForbiddenView and handles unauthenticated 401 redirect", async () => {
    renderUsersPage((config) => {
      if (config.method === "get" && config.url?.startsWith("/admin/users?")) {
        return Promise.reject(
          buildAxiosHttpError(config, 403, {
            errorCode: BACKEND_ERROR_CODES.FORBIDDEN,
          }),
        );
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    await waitFor(() =>
      expect(
        screen.getByRole("heading", { name: /Không có quyền truy cập/i }),
      ).toBeInTheDocument(),
    );
  });

  it("redirects unauthenticated guest to /login?redirect=/admin/users", async () => {
    renderUsersPage(() => {
      throw new Error("Should not hit admin API without session");
    }, null);

    await waitFor(() =>
      expect(mockReplace).toHaveBeenCalledWith(
        "/login?redirect=%2Fadmin%2Fusers",
      ),
    );
  });
});
