import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { SiteHeader } from "@/components/layout/SiteHeader";
import { AppProviders } from "@/components/providers/AppProviders";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { AUTH_BROADCAST_CHANNEL } from "@/features/auth/cross-tab-sync";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import {
  getAccessToken,
  resetAuthStoreForTesting,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import { MockBroadcastChannelBus } from "@/test/mock-broadcast-channel";

const mockRouterReplace = vi.fn();
const mockRouterPush = vi.fn();
const mockSearchParamsGet = vi.fn();
const mockPathname = vi.fn(() => "/login");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockRouterReplace, push: mockRouterPush }),
  useSearchParams: () => ({ get: mockSearchParamsGet }),
  usePathname: () => mockPathname(),
}));

import { LoginForm } from "./LoginForm";
import { ProfileView } from "./ProfileView";
import { RegisterForm } from "./RegisterForm";

const USER_A: UserResponse = {
  id: "aaaa1111-1111-1111-1111-111111111111",
  email: "minh@cookly.vn",
  username: "minh_chef",
  fullName: "Nguyễn Minh",
  avatarUrl: null,
  bio: "Đầu bếp gia đình.",
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-26T09:00:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T09:00:00Z",
  updatedAt: "2026-12-26T09:00:00Z",
};

const USER_B: UserResponse = {
  ...USER_A,
  id: "bbbb2222-2222-2222-2222-222222222222",
  email: "lan@cookly.vn",
  username: "lan_bep",
  fullName: "Trần Lan",
};

describe("WP03-F End-to-End Integration with Real AuthProvider, CsrfService, RefreshManager & BroadcastChannel", () => {
  let restoreAdapter: (() => void) | null = null;
  let originalBroadcastChannel: typeof BroadcastChannel | undefined;

  beforeEach(() => {
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
    mockRouterReplace.mockReset();
    mockRouterPush.mockReset();
    mockSearchParamsGet.mockReturnValue(null);
    mockPathname.mockReturnValue("/login");
    window.localStorage.clear();
    window.sessionStorage.clear();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
    if (originalBroadcastChannel !== undefined) {
      globalThis.BroadcastChannel = originalBroadcastChannel;
      originalBroadcastChannel = undefined;
    }
  });

  it("completes full Login -> /auth/me -> Profile render -> Logout flow with CSRF headers and zero web storage leaks", async () => {
    let csrfContext: "pre" | "auth" = "pre";
    const recordedCalls: Array<{
      url?: string;
      csrfHeader?: unknown;
      authHeader?: unknown;
    }> = [];

    restoreAdapter = installMockAdapters((config) => {
      recordedCalls.push({
        url: config.url,
        csrfHeader: config.headers?.["X-CSRF-TOKEN"],
        authHeader: config.headers?.Authorization,
      });

      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            token:
              csrfContext === "pre"
                ? "v1.pre.guestcsrf.nonce.sig"
                : "v1.auth.useracrf.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }

      if (config.url === "/auth/login") {
        csrfContext = "auth";
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-access-user-a",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.useracrf.nonce.sig",
            user: USER_A,
            emailVerificationRequired: false,
          },
        });
      }

      if (config.url === "/profile" || config.url === "/auth/me") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { ...USER_A, bio: "Hồ sơ thực tế từ GET /profile" },
        });
      }

      if (config.url === "/auth/logout") {
        csrfContext = "pre";
        return buildAxiosResponse(config, 200, {
          success: true,
          data: null,
        });
      }

      throw new Error(`Unexpected HTTP call: ${config.url}`);
    });

    const view = render(
      <AppProviders>
        <SiteHeader />
        <LoginForm />
      </AppProviders>,
    );

    // Wait for guest bootstrap CSRF
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Đăng nhập" })).toBeEnabled(),
    );

    fireEvent.change(screen.getByLabelText(/Email/i), {
      target: { value: "minh@cookly.vn" },
    });
    fireEvent.change(screen.getByLabelText(/Mật khẩu/i, { selector: "input" }), {
      target: { value: "Cookly123" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Đăng nhập" }));

    await waitFor(() => expect(mockRouterReplace).toHaveBeenCalledWith("/profile"));
    expect(getAccessToken()).toBe("jwt-access-user-a");

    // Verify CSRF attached to POST /auth/login
    const loginCall = recordedCalls.find((c) => c.url === "/auth/login");
    expect(loginCall?.csrfHeader).toBe("v1.pre.guestcsrf.nonce.sig");

    // Simulate navigating to /profile with same live AppProviders state
    mockPathname.mockReturnValue("/profile");
    view.rerender(
      <AppProviders>
        <SiteHeader />
        <ProfileView />
      </AppProviders>,
    );

    // Renders immediately from login response without redundant /auth/me fetch
    expect(await screen.findByText("Đầu bếp gia đình.")).toBeInTheDocument();

    // Clicking manual sync triggers GET /profile with Bearer token
    fireEvent.click(
      screen.getByRole("button", { name: "Làm mới từ máy chủ" }),
    );
    expect(
      await screen.findByText("Hồ sơ thực tế từ GET /profile"),
    ).toBeInTheDocument();

    const profileCall = recordedCalls.find((c) => c.url === "/profile");
    expect(profileCall?.authHeader).toBe("Bearer jwt-access-user-a");

    // Verify zero storage leaks
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);

    // Logout cleanly via ProfileView
    const logoutButtons = screen.getAllByRole("button", { name: "Đăng xuất" });
    fireEvent.click(logoutButtons[logoutButtons.length - 1]);

    expect(await screen.findByText("Đã đăng xuất")).toBeInTheDocument();
    expect(getAccessToken()).toBeNull();
    const logoutCall = recordedCalls.find((c) => c.url === "/auth/logout");
    expect(logoutCall?.csrfHeader).toBe("v1.auth.useracrf.nonce.sig");
  });

  it("handles Register CSRF failure gracefully, submits valid registration, and syncs cross-tab account switch cleanly", async () => {
    originalBroadcastChannel = globalThis.BroadcastChannel;
    const bus = new MockBroadcastChannelBus();
    globalThis.BroadcastChannel = bus.asGlobalConstructor();

    let failFirstCsrf = true;
    let activeUser: UserResponse = USER_A;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        if (failFirstCsrf) {
          failFirstCsrf = false;
          throw buildAxiosHttpError(config, 503, {
            errorCode: "CSRF_TOKEN_INVALID",
            message: "CSRF bootstrap unavailable",
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            token:
              activeUser.id === USER_A.id
                ? "v1.pre.regcsrf.nonce.sig"
                : "v1.auth.userb.csrf.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }

      if (config.url === "/auth/register") {
        const body =
          typeof config.data === "string"
            ? JSON.parse(config.data)
            : config.data;
        expect(body).not.toHaveProperty("confirmPassword");
        expect(body.devicePlatform).toBe("WEB");
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            accessToken: "jwt-reg-user-a",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.usera.csrf.nonce.sig",
            user: USER_A,
            emailVerificationRequired: true,
          },
        });
      }

      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-user-b",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.userb.csrf.nonce.sig",
            user: USER_B,
            emailVerificationRequired: false,
          },
        });
      }

      if (config.url === "/profile" || config.url === "/auth/me") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: activeUser,
        });
      }

      throw new Error(`Unexpected HTTP call: ${config.url}`);
    });

    const view = render(
      <AppProviders>
        <RegisterForm />
      </AppProviders>,
    );

    // Bootstrap CSRF failed once (failFirstCsrf) -> Register form stays accessible for retry
    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: "Tạo tài khoản Cookly" }),
      ).toBeEnabled(),
    );

    fireEvent.change(screen.getByLabelText(/Họ và tên/i), {
      target: { value: "Nguyễn Minh" },
    });
    fireEvent.change(screen.getByLabelText(/Email/i), {
      target: { value: "minh@cookly.vn" },
    });
    fireEvent.change(screen.getByLabelText(/^Mật khẩu/i), {
      target: { value: "Cookly123" },
    });
    fireEvent.change(screen.getByLabelText(/Xác nhận mật khẩu/i), {
      target: { value: "Cookly123" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: "Tạo tài khoản Cookly" }),
    );

    await waitFor(() => expect(mockRouterReplace).toHaveBeenCalledWith("/profile"));

    // Navigate to /profile then simulate remote tab switching User A -> User B
    view.rerender(
      <AppProviders>
        <ProfileView />
      </AppProviders>,
    );

    expect(
      await screen.findByRole("heading", { level: 1, name: "Nguyễn Minh" }),
    ).toBeInTheDocument();

    activeUser = USER_B;
    const remoteTab = new window.BroadcastChannel(AUTH_BROADCAST_CHANNEL);
    remoteTab.postMessage({
      type: "SESSION_CHANGED",
      reason: "ACCOUNT_SWITCH",
      userId: USER_B.id,
      sourceTabId: "other-tab-id",
      timestamp: Date.now(),
    });
    remoteTab.close();

    expect(
      await screen.findByRole("heading", { level: 1, name: "Trần Lan" }),
    ).toBeInTheDocument();
    expect(screen.queryByText("minh@cookly.vn")).not.toBeInTheDocument();

    // Remote logout clears ProfileView into Guest protected gate
    const remoteLogout = new window.BroadcastChannel(AUTH_BROADCAST_CHANNEL);
    remoteLogout.postMessage({
      type: "SESSION_CLEARED",
      reason: "LOGOUT",
      sourceTabId: "other-tab-id",
      timestamp: Date.now(),
    });
    remoteLogout.close();

    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Hồ sơ cá nhân Cookly",
      }),
    ).toBeInTheDocument();
    expect(screen.getByText(/Bạn chưa đăng nhập/i)).toBeInTheDocument();
  });

  it("recovers cleanly into Guest /profile gate when /auth/me hits 401 and refresh cookie is expired", async () => {
    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            token: "v1.auth.stale.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }

      if (config.url === "/auth/refresh") {
        throw buildAxiosHttpError(config, 401, {
          errorCode: "REFRESH_TOKEN_EXPIRED",
          message: "Refresh token expired",
        });
      }

      throw new Error(`Unexpected HTTP call: ${config.url}`);
    });

    render(
      <AppProviders>
        <ProfileView />
      </AppProviders>,
    );

    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Hồ sơ cá nhân Cookly",
      }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Phiên đăng nhập đã hết hạn/i),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Đăng nhập" })).toHaveAttribute(
      "href",
      "/login?redirect=%2Fprofile",
    );
  });
});
