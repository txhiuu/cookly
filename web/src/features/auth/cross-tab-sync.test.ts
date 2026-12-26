import { QueryClient } from "@tanstack/react-query";
import axios from "axios";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  login,
  logout,
  register,
  resetAuthServiceForTesting,
} from "./auth-service";
import {
  AUTH_BROADCAST_CHANNEL,
  AUTH_REFRESH_LOCK_NAME,
  CrossTabCoordinator,
} from "./cross-tab-sync";
import { resetCsrfManagerForTesting } from "./csrf-service";
import {
  createRefreshCoordinator,
  resetRefreshManagerForTesting,
  type RefreshTokenStoreAdapter,
} from "./refresh-manager";
import { resetAuthStoreForTesting } from "./token-store";
import type { CsrfContextType, UserResponse } from "./types";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import {
  MockBroadcastChannelBus,
  MockWebLocksCoordinator,
} from "@/test/mock-broadcast-channel";

const USER_A: UserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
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

function createIsolatedTabStore(initial?: {
  csrfToken?: string | null;
  csrfContext?: CsrfContextType | null;
}): {
  store: RefreshTokenStoreAdapter;
  readAccessToken: () => string | null;
  readCsrfToken: () => string | null;
} {
  let accessToken: string | null = null;
  let csrfToken: string | null = initial?.csrfToken ?? "v1.auth.tab.csrf";
  let csrfHeaderName = "X-CSRF-TOKEN";
  let csrfContext: CsrfContextType | null =
    initial?.csrfContext ?? "AUTH_SESSION";
  let sessionEpoch = 0;

  return {
    store: {
      getCsrfToken: () => csrfToken,
      getCsrfHeaderName: () => csrfHeaderName,
      getCsrfContext: () => csrfContext,
      setCsrfToken: (token, headerName, context) => {
        csrfToken = token;
        if (headerName) csrfHeaderName = headerName;
        if (context !== undefined) csrfContext = context;
      },
      setSession: (input) => {
        accessToken = input.accessToken;
        if (input.csrfToken) csrfToken = input.csrfToken;
        if (input.csrfContext) csrfContext = input.csrfContext;
      },
      clearSession: () => {
        sessionEpoch += 1;
        accessToken = null;
        csrfToken = null;
        csrfContext = null;
      },
      getSessionEpoch: () => sessionEpoch,
    },
    readAccessToken: () => accessToken,
    readCsrfToken: () => csrfToken,
  };
}

function assertNoSensitiveSecretsOnWire(
  messages: ReadonlyArray<{ channel: string; payload: unknown }>,
  forbiddenSubstrings: string[],
): void {
  for (const item of messages) {
    expect(item.channel).toBe(AUTH_BROADCAST_CHANNEL);
    const serialized = JSON.stringify(item.payload);
    expect(serialized).not.toMatch(
      /"(accessToken|csrfToken|refreshToken|password|idToken|cookie|authorization)"/i,
    );
    for (const secret of forbiddenSubstrings) {
      expect(serialized).not.toContain(secret);
    }
  }
}

describe("Cross-Tab Refresh Coordination, Web Locks & BroadcastChannel Fallback", () => {
  let bus: MockBroadcastChannelBus;

  beforeEach(() => {
    bus = new MockBroadcastChannelBus();
  });

  afterEach(() => {
    bus.reset();
    vi.unstubAllGlobals();
  });

  it("serializes simultaneous cross-tab 401 refreshes with Web Locks API using updated refresh cookie", async () => {
    const webLocks = new MockWebLocksCoordinator();
    const channelFactory = bus.createFactory();

    let currentServerCookie = "refresh-cookie-r1";
    let activeRefreshes = 0;
    let maxConcurrentRefreshes = 0;
    const refreshTimeline: Array<{
      tab: string;
      phase: "start" | "end";
      cookieSeen: string;
      ts: number;
    }> = [];

    const createTabTransport = (tabName: string) =>
      axios.create({
        adapter: async (config) => {
          if (config.url === "/auth/refresh") {
            const cookieAtStart = currentServerCookie;
            activeRefreshes += 1;
            maxConcurrentRefreshes = Math.max(
              maxConcurrentRefreshes,
              activeRefreshes,
            );
            refreshTimeline.push({
              tab: tabName,
              phase: "start",
              cookieSeen: cookieAtStart,
              ts: Date.now(),
            });

            await new Promise((r) => setTimeout(r, 25));

            // Simulate backend HttpOnly cookie rotation on the shared browser jar.
            const nextCookie =
              cookieAtStart === "refresh-cookie-r1"
                ? "refresh-cookie-r2"
                : "refresh-cookie-r3";
            currentServerCookie = nextCookie;
            const issuedJwt = `jwt-from-${cookieAtStart}`;

            refreshTimeline.push({
              tab: tabName,
              phase: "end",
              cookieSeen: cookieAtStart,
              ts: Date.now(),
            });
            activeRefreshes -= 1;

            return buildAxiosResponse(config, 200, {
              success: true,
              data: {
                accessToken: issuedJwt,
                tokenType: "Bearer",
                expiresIn: 900,
                refreshToken: null,
                csrfToken: null,
                user: USER_A,
                emailVerificationRequired: false,
              },
            });
          }
          throw new Error(`Unexpected URL: ${config.url}`);
        },
      });

    const tabStateA = createIsolatedTabStore({ csrfToken: "v1.auth.csrf.a" });
    const tabStateB = createIsolatedTabStore({ csrfToken: "v1.auth.csrf.b" });

    const tabA = createRefreshCoordinator({
      transport: createTabTransport("tab-a"),
      store: tabStateA.store,
      coordinatorOptions: {
        tabId: "tab-a",
        getLocks: () => webLocks,
        createChannel: channelFactory,
        broadcastLeaseTtlMs: 800,
        acquireTimeoutMs: 2_000,
        lockHoldTimeoutMs: 2_000,
      },
    });

    const tabB = createRefreshCoordinator({
      transport: createTabTransport("tab-b"),
      store: tabStateB.store,
      coordinatorOptions: {
        tabId: "tab-b",
        getLocks: () => webLocks,
        createChannel: channelFactory,
        broadcastLeaseTtlMs: 800,
        acquireTimeoutMs: 2_000,
        lockHoldTimeoutMs: 2_000,
      },
    });

    const [resA, resB] = await Promise.all([
      tabA.refreshAccessToken(),
      tabB.refreshAccessToken(),
    ]);

    expect(maxConcurrentRefreshes).toBe(1);
    expect(webLocks.maxConcurrentByLock.get(AUTH_REFRESH_LOCK_NAME)).toBe(1);
    expect(webLocks.calls).toEqual([
      { name: AUTH_REFRESH_LOCK_NAME, mode: "exclusive", hadSignal: true },
      { name: AUTH_REFRESH_LOCK_NAME, mode: "exclusive", hadSignal: true },
    ]);

    // Second tab must execute strictly after the first tab finished & released lock, reading R2.
    expect(refreshTimeline.map((e) => `${e.tab}:${e.phase}`)).toEqual([
      "tab-a:start",
      "tab-a:end",
      "tab-b:start",
      "tab-b:end",
    ]);
    expect(refreshTimeline[0].cookieSeen).toBe("refresh-cookie-r1");
    expect(refreshTimeline[2].cookieSeen).toBe("refresh-cookie-r2");

    expect(resA.accessToken).toBe("jwt-from-refresh-cookie-r1");
    expect(resB.accessToken).toBe("jwt-from-refresh-cookie-r2");
    expect(tabStateA.readAccessToken()).toBe("jwt-from-refresh-cookie-r1");
    expect(tabStateB.readAccessToken()).toBe("jwt-from-refresh-cookie-r2");

    assertNoSensitiveSecretsOnWire(bus.recordedMessages, [
      "jwt-from-refresh-cookie-r1",
      "jwt-from-refresh-cookie-r2",
      "v1.auth.csrf.a",
      "v1.auth.csrf.b",
      "refresh-cookie-r1",
      "refresh-cookie-r2",
    ]);

    tabA.resetForTesting();
    tabB.resetForTesting();
  });

  it("aborts Web Locks acquisition on timeout so a stalled lock never hangs waiting tabs", async () => {
    const webLocks = new MockWebLocksCoordinator();
    const channelFactory = bus.createFactory();

    // Hold the lock longer than tabB's acquireTimeoutMs.
    let releaseHolder!: () => void;
    const holderDone = new Promise<void>((resolve) => {
      releaseHolder = resolve;
    });

    const holderPromise = webLocks.request(
      AUTH_REFRESH_LOCK_NAME,
      { mode: "exclusive" },
      () => holderDone,
    );

    const waitingCoordinator = new CrossTabCoordinator({
      tabId: "waiting-tab",
      getLocks: () => webLocks,
      createChannel: channelFactory,
      acquireTimeoutMs: 40,
      lockHoldTimeoutMs: 500,
      allowShortAcquireTimeout: true,
    });

    await expect(
      waitingCoordinator.runWithRefreshLock(async () => "should-not-run"),
    ).rejects.toMatchObject({
      status: 503,
      errorCode: "RATE_LIMITER_UNAVAILABLE",
    });

    releaseHolder();
    await holderPromise;
    waitingCoordinator.dispose();
  });

  it("uses BroadcastChannel lock coordination safely when Web Locks API is unsupported", async () => {
    const channelFactory = bus.createFactory();

    let currentCookie = "cookie-fallback-1";
    let activeCount = 0;
    let maxActive = 0;
    const observedCookies: string[] = [];

    const createNoLockTransport = () =>
      axios.create({
        adapter: async (config) => {
          if (config.url === "/auth/refresh") {
            const seen = currentCookie;
            observedCookies.push(seen);
            activeCount += 1;
            maxActive = Math.max(maxActive, activeCount);
            await new Promise((r) => setTimeout(r, 25));
            currentCookie =
              seen === "cookie-fallback-1"
                ? "cookie-fallback-2"
                : "cookie-fallback-3";
            activeCount -= 1;
            return buildAxiosResponse(config, 200, {
              success: true,
              data: {
                accessToken: `jwt-${seen}`,
                tokenType: "Bearer",
                expiresIn: 900,
                refreshToken: null,
                csrfToken: null,
                user: USER_A,
                emailVerificationRequired: false,
              },
            });
          }
          if (config.url === "/auth/csrf") {
            return buildAxiosResponse(config, 200, {
              success: true,
              data: { token: "v1.auth.fresh", headerName: "X-CSRF-TOKEN" },
            });
          }
          throw new Error(`Unexpected URL: ${config.url}`);
        },
      });

    const state1 = createIsolatedTabStore({ csrfToken: "v1.auth.fb.1" });
    const state2 = createIsolatedTabStore({ csrfToken: "v1.auth.fb.2" });

    const tab1 = createRefreshCoordinator({
      transport: createNoLockTransport(),
      store: state1.store,
      coordinatorOptions: {
        tabId: "tab-alpha",
        getLocks: () => null, // Simulate browser without navigator.locks
        createChannel: channelFactory,
        broadcastClaimWindowMs: 12,
        broadcastLeaseTtlMs: 400,
        acquireTimeoutMs: 1_500,
      },
    });

    const tab2 = createRefreshCoordinator({
      transport: createNoLockTransport(),
      store: state2.store,
      coordinatorOptions: {
        tabId: "tab-beta",
        getLocks: () => undefined,
        createChannel: channelFactory,
        broadcastClaimWindowMs: 12,
        broadcastLeaseTtlMs: 400,
        acquireTimeoutMs: 1_500,
      },
    });

    const [r1, r2] = await Promise.all([
      tab1.refreshAccessToken(),
      tab2.refreshAccessToken(),
    ]);

    expect(maxActive).toBe(1);
    expect(observedCookies).toEqual(["cookie-fallback-1", "cookie-fallback-2"]);
    expect(r1.accessToken).toBe("jwt-cookie-fallback-1");
    expect(r2.accessToken).toBe("jwt-cookie-fallback-2");

    // Verify 409 REFRESH_CONCURRENT_CONFLICT handling inside BroadcastChannel fallback path.
    let conflictAttempts = 0;
    const conflictTransport = axios.create({
      adapter: async (config) => {
        conflictAttempts += 1;
        if (conflictAttempts === 1) {
          throw buildAxiosHttpError(config, 409, {
            status: 409,
            errorCode: "REFRESH_CONCURRENT_CONFLICT",
            message: "Rotated in grace window",
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-after-409-fallback",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: USER_A,
            emailVerificationRequired: false,
          },
        });
      },
    });

    const state3 = createIsolatedTabStore({ csrfToken: "v1.auth.fb.3" });
    const tab3 = createRefreshCoordinator({
      transport: conflictTransport,
      store: state3.store,
      retryDelayMs: 2,
      coordinatorOptions: {
        tabId: "tab-gamma",
        getLocks: () => null,
        createChannel: channelFactory,
        broadcastClaimWindowMs: 5,
      },
    });
    const recovered = await tab3.refreshAccessToken();
    expect(recovered.accessToken).toBe("jwt-after-409-fallback");
    expect(conflictAttempts).toBe(2);

    assertNoSensitiveSecretsOnWire(bus.recordedMessages, [
      "jwt-cookie-fallback-1",
      "jwt-cookie-fallback-2",
      "jwt-after-409-fallback",
      "v1.auth.fb.1",
      "v1.auth.fb.2",
      "cookie-fallback-1",
      "cookie-fallback-2",
    ]);

    tab1.resetForTesting();
    tab2.resetForTesting();
    tab3.resetForTesting();
  });

  it("recovers from stale/crashed fallback leader leases and rejects cleanly on acquire timeout", async () => {
    const channelFactory = bus.createFactory();

    // Case 1: Leader holds lease then "crashes" without sending REFRESH_LOCK_RELEASED -> stale lease expires and peer succeeds.
    const stalePeerChannel = channelFactory(AUTH_BROADCAST_CHANNEL);
    expect(stalePeerChannel).not.toBeNull();
    stalePeerChannel!.onmessage = (ev) => {
      const msg = ev.data as { type?: string };
      if (msg.type === "REFRESH_LOCK_CLAIM") {
        stalePeerChannel!.postMessage({
          type: "REFRESH_LOCK_BUSY",
          sourceTabId: "crashed-tab",
          lockName: AUTH_REFRESH_LOCK_NAME,
          lockId: "crashed-lock-1",
          ownerTabId: "crashed-tab",
          claimedAt: Date.now() - 10,
          expiresAt: Date.now() + 45,
        });
        // Crashed leader never emits REFRESH_LOCK_RELEASED and stops responding afterwards.
        stalePeerChannel!.onmessage = null;
      }
    };

    const recoveringCoordinator = new CrossTabCoordinator({
      tabId: "recovering-tab",
      getLocks: () => null,
      createChannel: channelFactory,
      broadcastClaimWindowMs: 10,
      broadcastLeaseTtlMs: 80,
      acquireTimeoutMs: 600,
    });

    const result = await recoveringCoordinator.runWithRefreshLock(
      async () => "recovered-after-stale-lease",
    );
    expect(result).toBe("recovered-after-stale-lease");
    recoveringCoordinator.dispose();
    stalePeerChannel!.close();

    // Case 2: Coordinator refuses release past acquireTimeoutMs -> rejects cleanly without hanging.
    const stalledLeaderChannel = channelFactory(AUTH_BROADCAST_CHANNEL);
    stalledLeaderChannel!.onmessage = (ev) => {
      const msg = ev.data as { type?: string };
      if (msg.type === "REFRESH_LOCK_CLAIM") {
        stalledLeaderChannel!.postMessage({
          type: "REFRESH_LOCK_BUSY",
          sourceTabId: "stalled-tab",
          lockName: AUTH_REFRESH_LOCK_NAME,
          lockId: "stalled-lock-2",
          ownerTabId: "stalled-tab",
          claimedAt: Date.now(),
          expiresAt: Date.now() + 5_000,
        });
      }
    };

    const timedOutCoordinator = new CrossTabCoordinator({
      tabId: "timed-out-tab",
      getLocks: () => null,
      createChannel: channelFactory,
      broadcastClaimWindowMs: 10,
      broadcastLeaseTtlMs: 5_000,
      acquireTimeoutMs: 45,
      allowShortAcquireTimeout: true,
    });

    await expect(
      timedOutCoordinator.runWithRefreshLock(async () => "never"),
    ).rejects.toMatchObject({
      status: 503,
      errorCode: "RATE_LIMITER_UNAVAILABLE",
    });

    timedOutCoordinator.dispose();
    stalledLeaderChannel!.close();
  });

  it("emits non-sensitive SESSION_CHANGED on login/register/account-switch and SESSION_CLEARED on logout without leaking secrets", async () => {
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();

    const FakeBroadcastChannel = bus.asGlobalConstructor();
    vi.stubGlobal("BroadcastChannel", FakeBroadcastChannel);

    const queryClient = new QueryClient();
    const restore = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.pre.100.200.n.s", headerName: "X-CSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/login") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "secret-jwt-access-token",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: "should-never-broadcast",
            csrfToken: "v1.auth.secret-csrf",
            user: USER_A,
            emailVerificationRequired: false,
          },
        });
      }
      if (config.url === "/auth/register") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "secret-jwt-user-b",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.secret-csrf-b",
            user: {
              ...USER_A,
              id: "22222222-2222-2222-2222-222222222222",
              email: "userb@cookly.vn",
            },
            emailVerificationRequired: true,
          },
        });
      }
      if (config.url === "/auth/logout") {
        return buildAxiosResponse(config, 200, { success: true, message: "OK" });
      }
      throw new Error(`Unexpected URL: ${config.url}`);
    });

    try {
      await login(
        { email: "usera@cookly.vn", password: "SuperSecretPassword!1" },
        queryClient,
      );
      await register(
        {
          email: "userb@cookly.vn",
          password: "AnotherSecretPassword!2",
          fullName: "User B",
        },
        queryClient,
      );
      await logout(queryClient);

      expect(bus.recordedMessages.map((m) => m.payload)).toEqual([
        expect.objectContaining({
          type: "SESSION_CHANGED",
          reason: "LOGIN",
          userId: USER_A.id,
        }),
        expect.objectContaining({
          type: "SESSION_CHANGED",
          reason: "ACCOUNT_SWITCH",
          userId: "22222222-2222-2222-2222-222222222222",
        }),
        expect.objectContaining({
          type: "SESSION_CLEARED",
          reason: "LOGOUT",
        }),
      ]);

      assertNoSensitiveSecretsOnWire(bus.recordedMessages, [
        "secret-jwt-access-token",
        "secret-jwt-user-b",
        "v1.auth.secret-csrf",
        "v1.auth.secret-csrf-b",
        "should-never-broadcast",
        "SuperSecretPassword!1",
        "AnotherSecretPassword!2",
      ]);
    } finally {
      restore();
      resetRefreshManagerForTesting();
      resetAuthStoreForTesting();
      resetAuthServiceForTesting();
    }
  });
});
