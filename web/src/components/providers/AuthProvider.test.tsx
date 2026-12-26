import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import {
  clearSession,
  getAccessToken,
  getCsrfToken,
  resetAuthStoreForTesting,
} from "@/features/auth/token-store";
import { AUTH_BROADCAST_CHANNEL } from "@/features/auth/cross-tab-sync";
import {
  MockBroadcastChannelBus,
  type RecordedBroadcastMessage,
} from "@/test/mock-broadcast-channel";
import type { UserResponse } from "@/features/auth/types";
import { queryKeys } from "@/lib/query-keys";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import { AuthProvider, useAuth } from "./AuthProvider";

const USER_A: UserResponse = {
  id: "aaaa1111-1111-1111-1111-111111111111",
  email: "usera@cookly.vn",
  username: "user_a",
  fullName: "Người Dùng A",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-25T12:00:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T10:00:00Z",
  updatedAt: "2026-12-25T12:00:00Z",
};

const USER_B: UserResponse = {
  ...USER_A,
  id: "bbbb2222-2222-2222-2222-222222222222",
  email: "userb@cookly.vn",
  username: "user_b",
  fullName: "Người Dùng B",
};

function AuthProbe() {
  const auth = useAuth();
  return (
    <div>
      <p data-testid="hydrating">{String(auth.isHydrating)}</p>
      <p data-testid="authenticated">{String(auth.isAuthenticated)}</p>
      <p data-testid="email">{auth.user?.email ?? "GUEST"}</p>
      <p data-testid="error">{auth.authError?.errorCode ?? "NONE"}</p>
      <button
        type="button"
        onClick={() =>
          void auth.login({ email: "userb@cookly.vn", password: "Secret!1" })
        }
      >
        SwitchUserB
      </button>
      <button type="button" onClick={() => void auth.logout()}>
        Logout
      </button>
    </div>
  );
}

describe("AuthProvider & Session Bootstrap", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  function renderWithProviders(queryClient = new QueryClient()) {
    return {
      queryClient,
      ...render(
        <QueryClientProvider client={queryClient}>
          <AuthProvider>
            <AuthProbe />
          </AuthProvider>
        </QueryClientProvider>,
      ),
    };
  }

  it("resolves cleanly to GUEST state when reload has no active refresh session (v1.pre CSRF)", async () => {
    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            token: "v1.pre.bootstrap.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }
      throw new Error(`Unexpected call for guest bootstrap: ${config.url}`);
    });

    renderWithProviders();

    await waitFor(() =>
      expect(screen.getByTestId("hydrating")).toHaveTextContent("false"),
    );
    expect(screen.getByTestId("authenticated")).toHaveTextContent("false");
    expect(screen.getByTestId("email")).toHaveTextContent("GUEST");
    expect(screen.getByTestId("error")).toHaveTextContent("NONE");
  });

  it("restores authenticated session via refresh cookie, switches account clearing cache, and logs out", async () => {
    const queryClient = new QueryClient();
    queryClient.setQueryData(queryKeys.recipes.detail("stale-user-a-draft"), {
      title: "Draft A",
    });

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            token: "v1.auth.initial.csrf.nonce.sig",
            headerName: "X-CSRF-TOKEN",
          },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-user-a",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: USER_A,
            emailVerificationRequired: false,
          },
        });
      }
      if (config.url === "/auth/login") {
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
      if (config.url === "/auth/logout") {
        return buildAxiosResponse(config, 200, {
          success: true,
          message: "Logged out",
        });
      }
      throw new Error(`Unexpected call: ${config.url}`);
    });

    renderWithProviders(queryClient);

    await waitFor(() =>
      expect(screen.getByTestId("authenticated")).toHaveTextContent("true"),
    );
    expect(screen.getByTestId("email")).toHaveTextContent("usera@cookly.vn");
    expect(getAccessToken()).toBe("jwt-user-a");

    // Switching account clears previous user's personal cached queries.
    fireEvent.click(screen.getByRole("button", { name: "SwitchUserB" }));
    await waitFor(() =>
      expect(screen.getByTestId("email")).toHaveTextContent("userb@cookly.vn"),
    );
    expect(
      queryClient.getQueryData(queryKeys.recipes.detail("stale-user-a-draft")),
    ).toBeUndefined();
    expect(getAccessToken()).toBe("jwt-user-b");

    // Logout resets provider state and clears cache.
    fireEvent.click(screen.getByRole("button", { name: "Logout" }));
    await waitFor(() =>
      expect(screen.getByTestId("authenticated")).toHaveTextContent("false"),
    );
    expect(screen.getByTestId("email")).toHaveTextContent("GUEST");
    expect(getAccessToken()).toBeNull();
  });

  it("handles bootstrap failure safely without crashing and exposes normalized authError", async () => {
    restoreAdapter = installMockAdapters((config) => {
      throw buildAxiosHttpError(config, 503, {
        status: 503,
        errorCode: "RATE_LIMITER_UNAVAILABLE",
        message: "Service unavailable",
      });
    });

    renderWithProviders();

    await waitFor(() =>
      expect(screen.getByTestId("hydrating")).toHaveTextContent("false"),
    );
    expect(screen.getByTestId("authenticated")).toHaveTextContent("false");
    expect(screen.getByTestId("error")).toHaveTextContent(
      "RATE_LIMITER_UNAVAILABLE",
    );
  });

  it("synchronizes cross-tab account switch (SESSION_CHANGED) and logout (SESSION_CLEARED) without leaking User A cache or tokens", async () => {
    const bus = new MockBroadcastChannelBus();
    const FakeBroadcastChannel = bus.asGlobalConstructor();
    vi.stubGlobal("BroadcastChannel", FakeBroadcastChannel);

    const consoleSpy = vi.spyOn(console, "log").mockImplementation(() => {});

    let serverActiveUser: "A" | "B" | "GUEST" = "A";
    let csrfCounter = 0;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        csrfCounter += 1;
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            token:
              serverActiveUser === "GUEST"
                ? `v1.pre.csrf${csrfCounter}.nonce.sig`
                : `v1.auth.csrf${csrfCounter}.nonce.sig`,
            headerName: "X-CSRF-TOKEN",
          },
        });
      }
      if (config.url === "/auth/refresh") {
        const isUserB = serverActiveUser === "B";
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: isUserB ? "jwt-tab-a-for-user-b" : "jwt-tab-a-for-user-a",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: isUserB ? USER_B : USER_A,
            emailVerificationRequired: false,
          },
        });
      }
      throw new Error(`Unexpected HTTP call in Tab A: ${config.url}`);
    });

    const queryClientA = new QueryClient();
    renderWithProviders(queryClientA);

    await waitFor(() =>
      expect(screen.getByTestId("email")).toHaveTextContent("usera@cookly.vn"),
    );
    queryClientA.setQueryData(queryKeys.recipes.detail("user-a-private-draft"), {
      title: "Bí quyết cá nhân của User A",
    });
    expect(getAccessToken()).toBe("jwt-tab-a-for-user-a");

    // Tab B authenticates as User B (updating browser cookie jar) and emits SESSION_CHANGED without secrets.
    serverActiveUser = "B";
    const tabBChannel = new FakeBroadcastChannel(AUTH_BROADCAST_CHANNEL);
    tabBChannel.postMessage({
      type: "SESSION_CHANGED",
      sourceTabId: "tab-b-window",
      reason: "ACCOUNT_SWITCH",
      userId: USER_B.id,
      timestamp: Date.now(),
    });

    await waitFor(() =>
      expect(screen.getByTestId("email")).toHaveTextContent("userb@cookly.vn"),
    );
    expect(screen.getByTestId("authenticated")).toHaveTextContent("true");
    expect(getAccessToken()).toBe("jwt-tab-a-for-user-b");
    expect(queryClientA.getQueryData(queryKeys.auth.currentUser())).toEqual(USER_B);
    expect(
      queryClientA.getQueryData(queryKeys.recipes.detail("user-a-private-draft")),
    ).toBeUndefined();

    // Ensure Tab A did NOT bounce back another SESSION_CHANGED (zero broadcast loop).
    const sessionChangedCount = bus.recordedMessages.filter(
      (m: RecordedBroadcastMessage) =>
        (m.payload as { type?: string }).type === "SESSION_CHANGED",
    ).length;
    expect(sessionChangedCount).toBe(1);

    // Tab B logs out and broadcasts SESSION_CLEARED; Tab A clears tokens, user, and query cache cleanly.
    serverActiveUser = "GUEST";
    tabBChannel.postMessage({
      type: "SESSION_CLEARED",
      sourceTabId: "tab-b-window",
      reason: "LOGOUT",
      timestamp: Date.now(),
    });

    await waitFor(() =>
      expect(screen.getByTestId("authenticated")).toHaveTextContent("false"),
    );
    expect(screen.getByTestId("email")).toHaveTextContent("GUEST");
    expect(getAccessToken()).toBeNull();
    expect(getCsrfToken()).toBeNull();
    expect(queryClientA.getQueryData(queryKeys.auth.currentUser())).toBeUndefined();

    const sessionClearedCount = bus.recordedMessages.filter(
      (m: RecordedBroadcastMessage) =>
        (m.payload as { type?: string }).type === "SESSION_CLEARED",
    ).length;
    expect(sessionClearedCount).toBe(1);

    // Security checks: wire messages carry zero tokens/credentials; storage & console remain clean.
    const wireText = JSON.stringify(bus.recordedMessages);
    expect(wireText).not.toContain("jwt-tab-a-for-user-a");
    expect(wireText).not.toContain("jwt-tab-a-for-user-b");
    expect(wireText).not.toContain("v1.auth.");
    expect(wireText).not.toMatch(
      /"(accessToken|csrfToken|refreshToken|password|idToken|cookie)"/i,
    );
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
    expect(document.cookie).toBe("");
    expect(consoleSpy).not.toHaveBeenCalled();

    tabBChannel.close();
    consoleSpy.mockRestore();
    clearSession();
    bus.reset();
    vi.unstubAllGlobals();
  });
});
