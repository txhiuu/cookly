import axios, { AxiosError } from "axios";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  AUTH_BROADCAST_CHANNEL,
  AUTH_REFRESH_LOCK_NAME,
  CrossTabCoordinator,
  DEFAULT_BROADCAST_LEASE_TTL_MS,
  DEFAULT_LOCK_ACQUIRE_TIMEOUT_MS,
  DEFAULT_LOCK_HOLD_TIMEOUT_MS,
  type WebLocksLike,
} from "./cross-tab-sync";
import {
  createRefreshCoordinator,
  type RefreshTokenStoreAdapter,
} from "./refresh-manager";
import type { CsrfContextType, UserResponse } from "./types";
import { buildAxiosResponse } from "@/test/mock-axios-transport";
import {
  MockBroadcastChannelBus,
  MockWebLocksCoordinator,
} from "@/test/mock-broadcast-channel";

const SAMPLE_USER: UserResponse = {
  id: "44444444-4444-4444-4444-444444444444",
  email: "chef@cookly.vn",
  username: "chef_pro",
  fullName: "Đầu Bếp Cookly",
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

function createTestTabStore(initial?: {
  accessToken?: string | null;
  csrfToken?: string | null;
  csrfContext?: CsrfContextType | null;
}) {
  let accessToken: string | null =
    initial && "accessToken" in initial ? (initial.accessToken ?? null) : null;
  let csrfToken: string | null =
    initial && "csrfToken" in initial
      ? (initial.csrfToken ?? null)
      : "v1.auth.csrf.init";
  let csrfHeaderName = "X-CSRF-TOKEN";
  let csrfContext: CsrfContextType | null =
    initial && "csrfContext" in initial
      ? (initial.csrfContext ?? null)
      : "AUTH_SESSION";
  let sessionEpoch = 0;

  const store: RefreshTokenStoreAdapter = {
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
  };

  return {
    store,
    getAccessToken: () => accessToken,
    setExternalSessionSwitch: (newToken: string) => {
      sessionEpoch += 1;
      accessToken = newToken;
    },
  };
}

describe("Distributed Refresh Lease Invariants & Work Cancellation Safety", () => {
  let bus: MockBroadcastChannelBus;

  beforeEach(() => {
    bus = new MockBroadcastChannelBus();
  });

  afterEach(() => {
    vi.useRealTimers();
    bus.reset();
    vi.unstubAllGlobals();
  });

  it("enforces lease TTL, heartbeat, lock hold, and acquire timeout invariants at construction", () => {
    const defaultCoord = new CrossTabCoordinator({
      createChannel: bus.createFactory(),
    });
    expect(defaultCoord.timings.acquireTimeoutMs).toBe(
      DEFAULT_LOCK_ACQUIRE_TIMEOUT_MS,
    );
    expect(defaultCoord.timings.lockHoldTimeoutMs).toBe(
      DEFAULT_LOCK_HOLD_TIMEOUT_MS,
    );
    expect(defaultCoord.timings.broadcastLeaseTtlMs).toBe(
      DEFAULT_BROADCAST_LEASE_TTL_MS,
    );
    expect(defaultCoord.timings.acquireTimeoutMs).toBeGreaterThan(
      defaultCoord.timings.lockHoldTimeoutMs,
    );
    expect(defaultCoord.timings.lockHoldTimeoutMs).toBeGreaterThan(
      defaultCoord.timings.broadcastLeaseTtlMs,
    );
    defaultCoord.dispose();

    // Contradictory acquireTimeoutMs < broadcastLeaseTtlMs + margin must fail closed by default.
    expect(
      () =>
        new CrossTabCoordinator({
          acquireTimeoutMs: 10_000,
          broadcastLeaseTtlMs: 12_000,
        }),
    ).toThrow(/acquireTimeoutMs/i);

    // Without heartbeats, static lease TTL <= lockHoldTimeoutMs breaks mutual exclusion and must throw.
    expect(
      () =>
        new CrossTabCoordinator({
          enableLeaseHeartbeat: false,
          broadcastLeaseTtlMs: 12_000,
          lockHoldTimeoutMs: 15_000,
          acquireTimeoutMs: 20_000,
        }),
    ).toThrow(/must exceed lockHoldTimeoutMs/i);

    // Heartbeat interval > 50% of lease TTL cannot reliably renew before expiry.
    expect(
      () =>
        new CrossTabCoordinator({
          enableLeaseHeartbeat: true,
          broadcastLeaseTtlMs: 6_000,
          heartbeatIntervalMs: 3_500,
          acquireTimeoutMs: 10_000,
        }),
    ).toThrow(/50% of broadcastLeaseTtlMs/i);
  });

  it("extends active lease via bounded heartbeats for a 14s leader under 12s TTL without concurrent execution", async () => {
    vi.useFakeTimers();
    const channelFactory = bus.createFactory();

    let activeRefreshes = 0;
    let maxConcurrent = 0;
    const timeline: string[] = [];

    const makeTransport = (tabLabel: string, workMs: number) =>
      axios.create({
        adapter: async (config) => {
          activeRefreshes += 1;
          maxConcurrent = Math.max(maxConcurrent, activeRefreshes);
          timeline.push(`${tabLabel}:start@${Date.now()}`);
          await new Promise<void>((resolve, reject) => {
            const sig = config.signal as AbortSignal | undefined;
            const timer = setTimeout(resolve, workMs);
            sig?.addEventListener(
              "abort",
              () => {
                clearTimeout(timer);
                reject(new AxiosError("aborted", AxiosError.ERR_CANCELED, config));
              },
              { once: true },
            );
          });
          timeline.push(`${tabLabel}:end@${Date.now()}`);
          activeRefreshes -= 1;
          return buildAxiosResponse(config, 200, {
            success: true,
            data: {
              accessToken: `jwt-${tabLabel}`,
              tokenType: "Bearer",
              expiresIn: 900,
              refreshToken: null,
              csrfToken: null,
              user: SAMPLE_USER,
              emailVerificationRequired: false,
            },
          });
        },
      });

    const stateA = createTestTabStore();
    const stateB = createTestTabStore();

    // Leader A runs 14,000ms while initial lease TTL is 12,000ms (holdTimeout=15s, acquire=25s).
    const tabA = createRefreshCoordinator({
      transport: makeTransport("tab-a", 14_000),
      store: stateA.store,
      coordinatorOptions: {
        tabId: "tab-a",
        getLocks: () => null,
        createChannel: channelFactory,
        broadcastLeaseTtlMs: 12_000,
        heartbeatIntervalMs: 4_000,
        lockHoldTimeoutMs: 15_000,
        acquireTimeoutMs: 25_000,
        broadcastClaimWindowMs: 20,
      },
    });

    const tabB = createRefreshCoordinator({
      transport: makeTransport("tab-b", 100),
      store: stateB.store,
      coordinatorOptions: {
        tabId: "tab-b",
        getLocks: () => null,
        createChannel: channelFactory,
        broadcastLeaseTtlMs: 12_000,
        heartbeatIntervalMs: 4_000,
        lockHoldTimeoutMs: 15_000,
        acquireTimeoutMs: 25_000,
        broadcastClaimWindowMs: 20,
      },
    });

    const promiseA = tabA.refreshAccessToken();
    const promiseB = tabB.refreshAccessToken();

    // Advance past contention window (20ms) and through 14s leader execution (4s, 8s, 12s, 14s).
    await vi.advanceTimersByTimeAsync(25);
    await vi.advanceTimersByTimeAsync(4_000);
    await vi.advanceTimersByTimeAsync(4_000);
    await vi.advanceTimersByTimeAsync(4_050);
    // At t=12,075ms (> 12s TTL), tabB must still NOT have entered work!
    expect(maxConcurrent).toBe(1);
    expect(timeline.filter((t) => t.startsWith("tab-b"))).toHaveLength(0);

    await vi.advanceTimersByTimeAsync(2_200);
    const [resA, resB] = await Promise.all([promiseA, promiseB]);

    expect(maxConcurrent).toBe(1);
    expect(resA.accessToken).toBe("jwt-tab-a");
    expect(resB.accessToken).toBe("jwt-tab-b");
    expect(timeline[0]).toMatch(/^tab-a:start/);
    expect(timeline[1]).toMatch(/^tab-a:end/);
    expect(timeline[2]).toMatch(/^tab-b:start/);
    expect(timeline[3]).toMatch(/^tab-b:end/);

    const renewMessages = bus.recordedMessages.filter(
      (m) => (m.payload as { type?: string }).type === "REFRESH_LOCK_RENEW",
    );
    expect(renewMessages.length).toBeGreaterThanOrEqual(2);
    expect(renewMessages.length).toBeLessThanOrEqual(4);

    // Confirm renewals stopped after leader settled (no infinite heartbeat messages).
    const countAfterFinish = renewMessages.length;
    await vi.advanceTimersByTimeAsync(12_000);
    const renewAfterIdle = bus.recordedMessages.filter(
      (m) => (m.payload as { type?: string }).type === "REFRESH_LOCK_RENEW",
    );
    expect(renewAfterIdle.length).toBe(countAfterFinish);

    tabA.resetForTesting();
    tabB.resetForTesting();
  });

  it("allows waiter to recover from a crashed leader within default-like lease/acquire timing", async () => {
    vi.useFakeTimers();
    const channelFactory = bus.createFactory();

    const crashedChannel = channelFactory(AUTH_BROADCAST_CHANNEL)!;
    crashedChannel.onmessage = (ev) => {
      const msg = ev.data as { type?: string };
      if (msg.type === "REFRESH_LOCK_CLAIM") {
        crashedChannel.postMessage({
          type: "REFRESH_LOCK_BUSY",
          sourceTabId: "crashed-tab",
          lockName: AUTH_REFRESH_LOCK_NAME,
          lockId: "dead-lease-1",
          ownerTabId: "crashed-tab",
          claimedAt: Date.now(),
          expiresAt: Date.now() + DEFAULT_BROADCAST_LEASE_TTL_MS,
        });
        crashedChannel.onmessage = null;
      }
    };

    const waiter = new CrossTabCoordinator({
      tabId: "waiter-tab",
      getLocks: () => null,
      createChannel: channelFactory,
    });

    const recoveryPromise = waiter.runWithRefreshLock(async (signal) => {
      expect(signal.aborted).toBe(false);
      return "recovered-after-6s-expiry";
    });

    await vi.advanceTimersByTimeAsync(7_000);
    await expect(recoveryPromise).resolves.toBe("recovered-after-6s-expiry");

    waiter.dispose();
    crashedChannel.close();
  });

  it("propagates AbortSignal to Axios refresh & CSRF requests and holds Web Lock until cancellation settles", async () => {
    const webLocks = new MockWebLocksCoordinator();
    const channelFactory = bus.createFactory();
    const events: string[] = [];

    let capturedRefreshSignalAborted = false;
    let csrfAbortObserved = false;

    const slowAbortAwareTransport = axios.create({
      adapter: async (config) => {
        if (config.url === "/auth/refresh") {
          events.push("tab1:http-start");
          await new Promise<void>((_, reject) => {
            const sig = config.signal as AbortSignal | undefined;
            const onAbort = () => {
              capturedRefreshSignalAborted = Boolean(sig?.aborted);
              events.push("tab1:abort-signal");
              // Simulate non-zero teardown delay before the HTTP adapter actually finishes aborting.
              setTimeout(() => {
                events.push("tab1:http-settled");
                reject(
                  new AxiosError("Canceled", AxiosError.ERR_CANCELED, config),
                );
              }, 25);
            };
            if (sig?.aborted) {
              onAbort();
            } else {
              sig?.addEventListener("abort", onAbort, { once: true });
            }
          });
        }
        throw new Error(`Unexpected URL: ${config.url}`);
      },
    });

    // Spy Web Locks around Tab 1 & Tab 2 so we observe exact lock acquisition/release timestamps.
    const spyLocks: WebLocksLike = {
      request(name, options, callback) {
        return webLocks.request(name, options, async () => {
          const idx = events.some((e) => e === "tab1:lock-acquired")
            ? "tab2"
            : "tab1";
          events.push(`${idx}:lock-acquired`);
          try {
            return await callback();
          } finally {
            events.push(`${idx}:lock-released`);
          }
        });
      },
    };

    const store1 = createTestTabStore({
      accessToken: "initial-jwt",
      csrfToken: "v1.auth.csrf1",
    });
    const tab1 = createRefreshCoordinator({
      transport: slowAbortAwareTransport,
      store: store1.store,
      coordinatorOptions: {
        tabId: "tab1",
        getLocks: () => spyLocks,
        createChannel: channelFactory,
        lockHoldTimeoutMs: 45,
        cancelSettleGraceMs: 400,
        broadcastLeaseTtlMs: 200,
        acquireTimeoutMs: 1_500,
      },
    });

    const tab2 = new CrossTabCoordinator({
      tabId: "tab2",
      getLocks: () => spyLocks,
      createChannel: channelFactory,
      lockHoldTimeoutMs: 400,
      broadcastLeaseTtlMs: 200,
      acquireTimeoutMs: 1_500,
    });

    const p1 = tab1.refreshAccessToken();
    await new Promise((r) => setTimeout(r, 10));
    const p2 = tab2.runWithRefreshLock(async () => "tab2-done");

    await expect(p1).rejects.toMatchObject({
      status: 503,
      errorCode: "RATE_LIMITER_UNAVAILABLE",
    });
    await expect(p2).resolves.toBe("tab2-done");

    expect(capturedRefreshSignalAborted).toBe(true);
    expect(store1.getAccessToken()).toBe("initial-jwt");
    // Lock MUST NOT release until aborted HTTP operation has actually settled.
    expect(events).toEqual([
      "tab1:lock-acquired",
      "tab1:http-start",
      "tab1:abort-signal",
      "tab1:http-settled",
      "tab1:lock-released",
      "tab2:lock-acquired",
      "tab2:lock-released",
    ]);

    // Also confirm GET /auth/csrf cancellation via AbortSignal when CSRF token is absent.
    const csrfCancelTransport = axios.create({
      adapter: async (config) => {
        if (config.url === "/auth/csrf") {
          return await new Promise((_, reject) => {
            const sig = config.signal as AbortSignal | undefined;
            sig?.addEventListener(
              "abort",
              () => {
                csrfAbortObserved = true;
                reject(
                  new AxiosError("Canceled", AxiosError.ERR_CANCELED, config),
                );
              },
              { once: true },
            );
          });
        }
        throw new Error(`Refresh must not execute after CSRF abort: ${config.url}`);
      },
    });

    const csrfStore = createTestTabStore({
      accessToken: "keep-existing",
      csrfToken: null,
      csrfContext: null,
    });
    const csrfCoord = createRefreshCoordinator({
      transport: csrfCancelTransport,
      store: csrfStore.store,
      coordinatorOptions: {
        tabId: "csrf-cancel-tab",
        getLocks: () => null,
        createChannel: channelFactory,
        lockHoldTimeoutMs: 35,
        cancelSettleGraceMs: 300,
        broadcastLeaseTtlMs: 200,
        acquireTimeoutMs: 500,
      },
    });

    await expect(csrfCoord.refreshAccessToken()).rejects.toMatchObject({
      status: 503,
      errorCode: "RATE_LIMITER_UNAVAILABLE",
    });
    expect(csrfAbortObserved).toBe(true);
    expect(csrfStore.getAccessToken()).toBe("keep-existing");

    tab1.resetForTesting();
    tab2.dispose();
    csrfCoord.resetForTesting();
  });

  it("blocks aborted refresh response on same-tick race and blocks stale sessionEpoch from overwriting newer user session", async () => {
    const channelFactory = bus.createFactory();

    // Case 1: Adapter resolves with a token right after signal.aborted flips true (non-aborting edge race).
    const racingStore = createTestTabStore({
      accessToken: "safe-existing-token",
      csrfToken: "v1.auth.csrf",
    });
    const racingTransport = axios.create({
      adapter: async (config) => {
        await new Promise((r) => setTimeout(r, 60));
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "stale-timed-out-jwt",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: SAMPLE_USER,
            emailVerificationRequired: false,
          },
        });
      },
    });

    const racingCoord = createRefreshCoordinator({
      transport: racingTransport,
      store: racingStore.store,
      coordinatorOptions: {
        tabId: "racing-tab",
        getLocks: () => null,
        createChannel: channelFactory,
        lockHoldTimeoutMs: 25,
        cancelSettleGraceMs: 300,
        broadcastLeaseTtlMs: 200,
        acquireTimeoutMs: 500,
      },
    });

    await expect(racingCoord.refreshAccessToken()).rejects.toMatchObject({
      status: 503,
      errorCode: "RATE_LIMITER_UNAVAILABLE",
    });
    expect(racingStore.getAccessToken()).toBe("safe-existing-token");
    racingCoord.resetForTesting();

    // Case 2: sessionEpoch changes while refresh is in-flight -> stale response must NOT overwrite newer session.
    const epochStore = createTestTabStore({
      accessToken: "user-a-old-jwt",
      csrfToken: "v1.auth.csrf.a",
    });
    let releaseOldHttp!: () => void;
    const oldHttpGate = new Promise<void>((resolve) => {
      releaseOldHttp = resolve;
    });

    const epochTransport = axios.create({
      adapter: async (config) => {
        await oldHttpGate;
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "stale-user-a-jwt-after-switch",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: SAMPLE_USER,
            emailVerificationRequired: false,
          },
        });
      },
    });

    const epochCoord = createRefreshCoordinator({
      transport: epochTransport,
      store: epochStore.store,
      coordinatorOptions: {
        tabId: "epoch-tab",
        getLocks: () => null,
        createChannel: channelFactory,
        broadcastLeaseTtlMs: 400,
        acquireTimeoutMs: 1_000,
      },
    });

    const refreshPromise = epochCoord.refreshAccessToken();
    await new Promise((r) => setTimeout(r, 15));

    // Account switch occurs while old User A refresh is in-flight.
    epochStore.setExternalSessionSwitch("fresh-user-b-jwt");
    releaseOldHttp();

    await expect(refreshPromise).rejects.toMatchObject({
      status: 401,
      errorCode: "REFRESH_TOKEN_INVALID",
    });
    expect(epochStore.getAccessToken()).toBe("fresh-user-b-jwt");

    epochCoord.resetForTesting();
  });
});
