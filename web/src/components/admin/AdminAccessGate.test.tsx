import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, fireEvent } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import { resetAuthStoreForTesting } from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import { queryKeys } from "@/lib/query-keys";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin");
const mockUseAuth = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

vi.mock("@/components/providers/AuthProvider", async () => {
  const actual = await vi.importActual<
    typeof import("@/components/providers/AuthProvider")
  >("@/components/providers/AuthProvider");
  return {
    ...actual,
    useAuth: () => mockUseAuth(),
  };
});

import {
  AdminAccessGate,
  useAdminSession,
} from "./AdminAccessGate";

const ADMIN_USER: UserResponse = {
  id: "admin-1111",
  email: "admin-real@cookly.vn",
  username: "cookly_admin",
  fullName: "Lê Quản Trị",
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

const REGULAR_USER: UserResponse = {
  ...ADMIN_USER,
  id: "user-2222",
  email: "member@cookly.vn",
  username: "member_cookly",
  fullName: "Phạm Thành Viên",
  roles: ["USER"],
};

function ProtectedProbe({ triggerForbidden = false }: { triggerForbidden?: boolean }) {
  const { user, reportBackendForbidden } = useAdminSession();
  return (
    <div>
      <p data-testid="protected-admin-email">{user.email}</p>
      {triggerForbidden && (
        <button type="button" onClick={reportBackendForbidden}>
          Simulate403
        </button>
      )}
    </div>
  );
}

describe("AdminAccessGate", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin");
    mockUseAuth.mockReset();
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  function renderGate(
    queryClient = new QueryClient(),
    child = <ProtectedProbe />,
  ) {
    return {
      queryClient,
      ...render(
        <QueryClientProvider client={queryClient}>
          <AdminAccessGate>{child}</AdminAccessGate>
        </QueryClientProvider>,
      ),
    };
  }

  it("1. renders loading shell during auth hydration without flashing Dashboard or redirecting", () => {
    mockUseAuth.mockReturnValue({
      user: null,
      isAuthenticated: false,
      isHydrating: true,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    renderGate();

    expect(
      screen.getByLabelText("Đang xác thực phiên Quản trị viên"),
    ).toHaveAttribute("aria-busy", "true");
    expect(screen.queryByTestId("protected-admin-email")).not.toBeInTheDocument();
    expect(mockReplace).not.toHaveBeenCalled();
  });

  it("2, 7 & 8. redirects unauthenticated users once to /login?redirect=/admin without redirect loop", async () => {
    mockUseAuth.mockReturnValue({
      user: null,
      isAuthenticated: false,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    const queryClient = new QueryClient();
    const { rerender } = renderGate(queryClient);

    await waitFor(() =>
      expect(mockReplace).toHaveBeenCalledWith("/login?redirect=%2Fadmin"),
    );
    expect(
      screen.getByRole("link", { name: "Đi tới trang đăng nhập" }),
    ).toHaveAttribute("href", "/login?redirect=%2Fadmin");

    // Re-rendering in unauthenticated state does not enter a redirect loop.
    rerender(
      <QueryClientProvider client={queryClient}>
        <AdminAccessGate>
          <ProtectedProbe />
        </AdminAccessGate>
      </QueryClientProvider>,
    );
    expect(mockReplace).toHaveBeenCalledTimes(1);
    expect(screen.queryByTestId("protected-admin-email")).not.toBeInTheDocument();
  });

  it("3. renders protected children cleanly when authenticated with ROLE_ADMIN", () => {
    mockUseAuth.mockReturnValue({
      user: ADMIN_USER,
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    renderGate();

    expect(screen.getByTestId("protected-admin-email")).toHaveTextContent(
      "admin-real@cookly.vn",
    );
    expect(mockReplace).not.toHaveBeenCalled();
  });

  it("4. blocks authenticated USER with 403 Forbidden screen linking cleanly to / and /profile", () => {
    mockUseAuth.mockReturnValue({
      user: REGULAR_USER,
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    renderGate();

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Tài khoản không có quyền Quản trị viên",
    );
    expect(screen.getByRole("alert")).toHaveTextContent("Phạm Thành Viên");
    expect(screen.getByRole("alert")).toHaveTextContent("ROLE_USER");
    expect(screen.getByRole("link", { name: "Quay lại Cookly" })).toHaveAttribute(
      "href",
      "/",
    );
    expect(screen.getByRole("link", { name: "Hồ sơ cá nhân" })).toHaveAttribute(
      "href",
      "/profile",
    );
    expect(screen.queryByTestId("protected-admin-email")).not.toBeInTheDocument();
  });

  it("5. transitions immediately to Forbidden screen and clears admin cache when Backend returns 403", () => {
    mockUseAuth.mockReturnValue({
      user: ADMIN_USER,
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    const queryClient = new QueryClient();
    queryClient.setQueryData(
      queryKeys.admin.dashboardSummary(ADMIN_USER.id, 5),
      { stale: true },
    );

    renderGate(queryClient, <ProtectedProbe triggerForbidden />);
    expect(screen.getByTestId("protected-admin-email")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Simulate403" }));

    expect(screen.getByRole("alert")).toHaveTextContent("403 Forbidden");
    expect(
      queryClient.getQueryData(queryKeys.admin.dashboardSummary(ADMIN_USER.id, 5)),
    ).toBeUndefined();
  });

  it("6. purges admin cache and redirects to login when session expires or fails real bootstrap (never showing 403 for 401)", async () => {
    const queryClient = new QueryClient();
    queryClient.setQueryData(
      queryKeys.admin.dashboardSummary(ADMIN_USER.id, 5),
      { secretAdminSnapshot: 99 },
    );

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            token: "v1.auth.expired.csrf.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }
      if (config.url === "/auth/refresh") {
        throw buildAxiosHttpError(config, 401, {
          status: 401,
          errorCode: "REFRESH_TOKEN_EXPIRED",
          message: "Expired refresh token",
        });
      }
      throw new Error(`Unexpected HTTP call: ${config.url}`);
    });

    // Use real AuthProvider directly to test genuine session expiration transition.
    const actualAuthModule = await vi.importActual<
      typeof import("@/components/providers/AuthProvider")
    >("@/components/providers/AuthProvider");
    mockUseAuth.mockImplementation(actualAuthModule.useAuth);

    const RealAuthProvider = actualAuthModule.AuthProvider;
    render(
      <QueryClientProvider client={queryClient}>
        <RealAuthProvider>
          <AdminAccessGate>
            <ProtectedProbe />
          </AdminAccessGate>
        </RealAuthProvider>
      </QueryClientProvider>,
    );

    await waitFor(() =>
      expect(mockReplace).toHaveBeenCalledWith("/login?redirect=%2Fadmin"),
    );
    expect(screen.getByText("Phiên làm việc đã hết hạn")).toBeInTheDocument();
    expect(screen.queryByText(/HTTP 403/i)).not.toBeInTheDocument();
    expect(
      queryClient.getQueryData(queryKeys.admin.dashboardSummary(ADMIN_USER.id, 5)),
    ).toBeUndefined();
  });
});
