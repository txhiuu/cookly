import { useQueryClient } from "@tanstack/react-query";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { StrictMode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("next/navigation", () => ({
  usePathname: () => "/",
  useRouter: () => ({ push: vi.fn() }),
}));
import AppError from "@/app/error";
import AppLoading from "@/app/loading";
import NotFoundPage from "@/app/not-found";
import { SiteFooter } from "@/components/layout/SiteFooter";
import { SiteHeader } from "@/components/layout/SiteHeader";
import { AppProviders } from "@/components/providers/AppProviders";
import { useAuth } from "@/components/providers/AuthProvider";
import { useToast } from "@/components/ui/toast";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { AUTH_BROADCAST_CHANNEL } from "@/features/auth/cross-tab-sync";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import {
  getAccessToken,
  resetAuthStoreForTesting,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import {
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import { MockBroadcastChannelBus } from "@/test/mock-broadcast-channel";

const USER_A: UserResponse = {
  id: "11111111-aaaa-1111-1111-111111111111",
  email: "chef.a@cookly.vn",
  username: "chef_a",
  fullName: "Đầu bếp A",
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
  id: "22222222-bbbb-2222-2222-222222222222",
  email: "chef.b@cookly.vn",
  username: "chef_b",
  fullName: "Đầu bếp B",
};

function BrokenAuthConsumer() {
  useAuth();
  return null;
}

function BrokenToastConsumer() {
  useToast();
  return null;
}

function FoundationProbe({
  onQueryClientCapture,
}: {
  onQueryClientCapture?: (client: ReturnType<typeof useQueryClient>) => void;
}) {
  const queryClient = useQueryClient();
  const { user, isAuthenticated, isHydrating } = useAuth();
  const { pushToast } = useToast();

  onQueryClientCapture?.(queryClient);

  return (
    <div>
      <p data-testid="probe-hydrating">{String(isHydrating)}</p>
      <p data-testid="probe-auth">{String(isAuthenticated)}</p>
      <p data-testid="probe-user">{user?.email ?? "GUEST"}</p>
      <button
        type="button"
        onClick={() =>
          pushToast({
            tone: "info",
            title: "Thông báo phiên A",
            message: "Nội dung riêng tư của User A",
            durationMs: 10_000,
          })
        }
      >
        PushPrivateToast
      </button>
    </div>
  );
}

describe("WP03-B3 Application Foundation Integration", () => {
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
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it("mounts Provider hierarchy without blocking public shell and avoids duplicate bootstrap in StrictMode", async () => {
    let csrfCalls = 0;

    restoreAdapter = installMockAdapters(async (config) => {
      if (config.url === "/auth/csrf") {
        csrfCalls += 1;
        await new Promise((r) => setTimeout(r, 15));
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.pre.strict.n.s", headerName: "X-CSRF-TOKEN" },
        });
      }
      throw new Error(`Unexpected HTTP call: ${config.url}`);
    });

    const capturedClients = new Set<unknown>();

    render(
      <StrictMode>
        <AppProviders>
          <SiteHeader />
          <main id="main-content" tabIndex={-1}>
            <FoundationProbe
              onQueryClientCapture={(client) => capturedClients.add(client)}
            />
          </main>
          <SiteFooter />
        </AppProviders>
      </StrictMode>,
    );

    // Public shell renders immediately without waiting for auth hydration.
    expect(screen.getAllByRole("link", { name: "COOKLY" })[0]).toHaveAttribute(
      "href",
      "/",
    );
    expect(
      screen.getAllByText("Mỗi món ngon – Một câu chuyện").length,
    ).toBeGreaterThanOrEqual(2);
    expect(screen.queryByText(/Foundation Preview/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/Batch 03 UI Foundation/i)).not.toBeInTheDocument();
    expect(screen.getByRole("main")).toHaveAttribute("id", "main-content");
    expect(screen.getByRole("main")).toHaveAttribute("tabindex", "-1");

    await waitFor(() =>
      expect(screen.getByTestId("probe-hydrating")).toHaveTextContent("false"),
    );
    expect(screen.getByTestId("probe-auth")).toHaveTextContent("false");
    expect(screen.getByTestId("probe-user")).toHaveTextContent("GUEST");

    // Coalesced single bootstrap request under React 19 StrictMode and a single shared QueryClient.
    expect(csrfCalls).toBe(1);
    expect(capturedClients.size).toBe(1);
  });

  it("throws explicit guard errors when hooks are used outside their Providers", () => {
    const errSpy = vi.spyOn(console, "error").mockImplementation(() => {});
    try {
      expect(() => render(<BrokenAuthConsumer />)).toThrow(
        /useAuth must be used within an AuthProvider/i,
      );
      expect(() => render(<BrokenToastConsumer />)).toThrow(
        /useToast must be used within a ToastProvider/i,
      );
    } finally {
      errSpy.mockRestore();
    }
  });

  it("clears previous user toasts and caches automatically across cross-tab account switch", async () => {
    const bus = new MockBroadcastChannelBus();
    const FakeBroadcastChannel = bus.asGlobalConstructor();
    vi.stubGlobal("BroadcastChannel", FakeBroadcastChannel);

    let activeServerUser: "A" | "B" = "A";
    let seq = 0;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        seq += 1;
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: `v1.auth.s${seq}.n.s`, headerName: "X-CSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        const isB = activeServerUser === "B";
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: isB ? "jwt-b" : "jwt-a",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: isB ? USER_B : USER_A,
            emailVerificationRequired: false,
          },
        });
      }
      throw new Error(`Unexpected call: ${config.url}`);
    });

    render(
      <AppProviders>
        <FoundationProbe />
      </AppProviders>,
    );

    await waitFor(() =>
      expect(screen.getByTestId("probe-user")).toHaveTextContent("chef.a@cookly.vn"),
    );

    fireEvent.click(screen.getByRole("button", { name: "PushPrivateToast" }));
    expect(screen.getByText("Nội dung riêng tư của User A")).toBeInTheDocument();

    activeServerUser = "B";
    const remoteTab = new FakeBroadcastChannel(AUTH_BROADCAST_CHANNEL);
    act(() => {
      remoteTab.postMessage({
        type: "SESSION_CHANGED",
        sourceTabId: "other-tab",
        reason: "ACCOUNT_SWITCH",
        userId: USER_B.id,
        timestamp: Date.now(),
      });
    });

    await waitFor(() =>
      expect(screen.getByTestId("probe-user")).toHaveTextContent("chef.b@cookly.vn"),
    );
    expect(
      screen.queryByText("Nội dung riêng tư của User A"),
    ).not.toBeInTheDocument();

    remoteTab.close();
    bus.reset();
  });

  it("renders Loading, Error (without stack leak or logout), and NotFound App Router boundaries safely", async () => {
    const { rerender } = render(<AppLoading />);
    expect(screen.getByLabelText("Đang tải nội dung")).toHaveAttribute(
      "aria-busy",
      "true",
    );

    // Preserve active auth session even if a UI ErrorBoundary catches a component crash.
    const resetFn = vi.fn();
    const internalSecretErr = Object.assign(
      new Error("DB_PASSWORD=super_secret_leaked postgres://internal:5432"),
      { stack: "Error: sensitive stack at ServerInternal.ts:99" },
    );

    setSession({
      accessToken: "jwt-still-valid-after-ui-error",
      user: USER_A,
      csrfToken: "v1.auth.keep.n.s",
      csrfContext: "AUTH_SESSION",
    });

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.keep.n.s", headerName: "X-CSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-still-valid-after-ui-error",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: USER_A,
            emailVerificationRequired: false,
          },
        });
      }
      throw new Error(`Unexpected: ${config.url}`);
    });

    rerender(
      <AppProviders>
        <AppError error={internalSecretErr} reset={resetFn} />
      </AppProviders>,
    );

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Không thể tải trang lúc này",
    );
    expect(screen.queryByText(/super_secret_leaked/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/ServerInternal\.ts/i)).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Thử lại" }));
    expect(resetFn).toHaveBeenCalledTimes(1);
    expect(screen.getByRole("link", { name: "Về trang chủ" })).toHaveAttribute(
      "href",
      "/",
    );

    await waitFor(() =>
      expect(getAccessToken()).toBe("jwt-still-valid-after-ui-error"),
    );

    rerender(<NotFoundPage />);
    expect(
      screen.getByRole("heading", { name: /Không tìm thấy trang bạn yêu cầu/i }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Quay về trang chủ" }),
    ).toHaveAttribute("href", "/");
    expect(getAccessToken()).toBe("jwt-still-valid-after-ui-error");
  });
});
