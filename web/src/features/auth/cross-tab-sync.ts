import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";

export const AUTH_BROADCAST_CHANNEL = "cookly_auth_events";
export const AUTH_REFRESH_LOCK_NAME = "cookly_auth_refresh";

// Default timing hierarchy:
//   heartbeat (2s) <= leaseTTL / 2 (3s) < leaseTTL (6s) < lockHoldTimeout (15s) < acquireTimeout (20s)
// This guarantees a waiting tab can outlast a crashed leader's lease expiry OR a full bounded refresh hold.
export const DEFAULT_LOCK_HOLD_TIMEOUT_MS = 15_000;
export const DEFAULT_BROADCAST_LEASE_TTL_MS = 6_000;
export const DEFAULT_BROADCAST_HEARTBEAT_INTERVAL_MS = 2_000;
export const DEFAULT_BROADCAST_CLAIM_WINDOW_MS = 20;
export const DEFAULT_LOCK_ACQUIRE_TIMEOUT_MS = 20_000;
export const DEFAULT_CANCEL_SETTLE_GRACE_MS = 1_000;

export type SessionChangeReason =
  | "LOGIN"
  | "REGISTER"
  | "GOOGLE_OAUTH"
  | "ACCOUNT_SWITCH";

export type SessionClearReason = "LOGOUT" | "LOGOUT_ALL" | "TERMINAL_ERROR";

export type CrossTabAuthEvent =
  | {
      type: "SESSION_CHANGED";
      sourceTabId: string;
      reason: SessionChangeReason;
      userId: string | null;
      timestamp: number;
    }
  | {
      type: "SESSION_CLEARED";
      sourceTabId: string;
      reason: SessionClearReason;
      timestamp: number;
    }
  | {
      type: "SESSION_REFRESHED";
      sourceTabId: string;
      userId: string | null;
      timestamp: number;
    };

type RefreshLockControlMessage =
  | {
      type: "REFRESH_LOCK_CLAIM";
      sourceTabId: string;
      lockName: string;
      lockId: string;
      ownerTabId: string;
      claimedAt: number;
      expiresAt: number;
    }
  | {
      type: "REFRESH_LOCK_BUSY";
      sourceTabId: string;
      lockName: string;
      lockId: string;
      ownerTabId: string;
      claimedAt: number;
      expiresAt: number;
    }
  | {
      type: "REFRESH_LOCK_RENEW";
      sourceTabId: string;
      lockName: string;
      lockId: string;
      ownerTabId: string;
      claimedAt: number;
      expiresAt: number;
    }
  | {
      type: "REFRESH_LOCK_RELEASED";
      sourceTabId: string;
      lockName: string;
      lockId: string;
      ownerTabId: string;
      outcome: "COMPLETED" | "FAILED" | "ABORTED";
      timestamp: number;
    };

type AnyCrossTabMessage = CrossTabAuthEvent | RefreshLockControlMessage;

interface RemoteLockLease {
  lockId: string;
  ownerTabId: string;
  claimedAt: number;
  expiresAt: number;
}

export interface BroadcastChannelLike {
  postMessage: (message: unknown) => void;
  close: () => void;
  onmessage: ((event: MessageEvent<unknown>) => void) | null;
}

export type BroadcastChannelFactory = (
  channelName: string,
) => BroadcastChannelLike | null;

export interface WebLocksLike {
  request: <T>(
    name: string,
    options: { mode: "exclusive"; signal?: AbortSignal },
    callback: () => Promise<T>,
  ) => Promise<T>;
}

export interface CrossTabTimingConfig {
  acquireTimeoutMs: number;
  lockHoldTimeoutMs: number;
  broadcastLeaseTtlMs: number;
  heartbeatIntervalMs: number;
  broadcastClaimWindowMs: number;
  cancelSettleGraceMs: number;
  enableLeaseHeartbeat: boolean;
  allowShortAcquireTimeout: boolean;
}

export interface CrossTabCoordinatorOptions {
  tabId?: string;
  lockName?: string;
  acquireTimeoutMs?: number;
  lockHoldTimeoutMs?: number;
  broadcastLeaseTtlMs?: number;
  heartbeatIntervalMs?: number;
  broadcastClaimWindowMs?: number;
  cancelSettleGraceMs?: number;
  enableLeaseHeartbeat?: boolean;
  allowShortAcquireTimeout?: boolean;
  getLocks?: () => WebLocksLike | null | undefined;
  createChannel?: BroadcastChannelFactory;
}

export interface CrossTabAuthSubscriptionHandlers {
  onSessionChanged?: (
    event: Extract<CrossTabAuthEvent, { type: "SESSION_CHANGED" }>,
  ) => void;
  onSessionCleared?: (
    event: Extract<CrossTabAuthEvent, { type: "SESSION_CLEARED" }>,
  ) => void;
  onSessionRefreshed?: (
    event: Extract<CrossTabAuthEvent, { type: "SESSION_REFRESHED" }>,
  ) => void;
}

export type ProtectedRefreshWork<T> = (signal: AbortSignal) => Promise<T>;

export function computeMinimumRecoveryMarginMs(leaseTtlMs: number): number {
  return Math.min(500, Math.max(5, Math.ceil(leaseTtlMs * 0.1)));
}

/**
 * Enforces timing invariants across lease TTL, heartbeat interval, lock hold duration,
 * and acquire timeout so waiters neither prematurely break active leases nor fail before stale recovery.
 */
export function validateCrossTabTimingConfig(
  raw: CrossTabTimingConfig,
): CrossTabTimingConfig {
  const positiveFields: Array<[keyof CrossTabTimingConfig, number]> = [
    ["acquireTimeoutMs", raw.acquireTimeoutMs],
    ["lockHoldTimeoutMs", raw.lockHoldTimeoutMs],
    ["broadcastLeaseTtlMs", raw.broadcastLeaseTtlMs],
    ["heartbeatIntervalMs", raw.heartbeatIntervalMs],
    ["broadcastClaimWindowMs", raw.broadcastClaimWindowMs],
    ["cancelSettleGraceMs", raw.cancelSettleGraceMs],
  ];

  for (const [name, value] of positiveFields) {
    if (!Number.isFinite(value) || value <= 0) {
      throw new Error(
        `Invalid cross-tab timing "${name}": must be a finite positive number (received ${String(value)}).`,
      );
    }
  }

  if (raw.enableLeaseHeartbeat) {
    if (raw.heartbeatIntervalMs > raw.broadcastLeaseTtlMs / 2) {
      throw new Error(
        `Invalid cross-tab timing: heartbeatIntervalMs (${raw.heartbeatIntervalMs}) must be <= 50% of broadcastLeaseTtlMs (${raw.broadcastLeaseTtlMs}) to allow timely lease renewal.`,
      );
    }
  } else if (raw.broadcastLeaseTtlMs <= raw.lockHoldTimeoutMs) {
    throw new Error(
      `Invalid cross-tab timing: without lease heartbeats, broadcastLeaseTtlMs (${raw.broadcastLeaseTtlMs}) must exceed lockHoldTimeoutMs (${raw.lockHoldTimeoutMs}).`,
    );
  }

  if (!raw.allowShortAcquireTimeout) {
    const recoveryMarginMs = computeMinimumRecoveryMarginMs(
      raw.broadcastLeaseTtlMs,
    );
    const minimumAcquireMs =
      raw.broadcastLeaseTtlMs + raw.broadcastClaimWindowMs + recoveryMarginMs;
    if (raw.acquireTimeoutMs < minimumAcquireMs) {
      throw new Error(
        `Invalid cross-tab timing: acquireTimeoutMs (${raw.acquireTimeoutMs}) must be >= broadcastLeaseTtlMs + broadcastClaimWindowMs + margin (${minimumAcquireMs}) unless allowShortAcquireTimeout=true is explicitly configured.`,
      );
    }
  }

  return raw;
}

export function generateTabIdentifier(): string {
  if (
    typeof globalThis.crypto !== "undefined" &&
    typeof globalThis.crypto.randomUUID === "function"
  ) {
    return globalThis.crypto.randomUUID();
  }
  return `tab-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

function defaultCreateChannel(channelName: string): BroadcastChannelLike | null {
  if (
    typeof window === "undefined" ||
    typeof globalThis.BroadcastChannel !== "function"
  ) {
    return null;
  }
  try {
    return new globalThis.BroadcastChannel(channelName);
  } catch {
    return null;
  }
}

function defaultGetLocks(): WebLocksLike | null | undefined {
  if (
    typeof globalThis.navigator === "undefined" ||
    !globalThis.navigator.locks ||
    typeof globalThis.navigator.locks.request !== "function"
  ) {
    return null;
  }
  return globalThis.navigator.locks as unknown as WebLocksLike;
}

function createLockTimeoutError(message: string): ApiError {
  return new ApiError({
    status: 503,
    errorCode: BACKEND_ERROR_CODES.RATE_LIMITER_UNAVAILABLE,
    message,
  });
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function isLowerLockPriority(
  candidate: { claimedAt: number; ownerTabId: string },
  challenger: { claimedAt: number; ownerTabId: string },
): boolean {
  if (challenger.claimedAt !== candidate.claimedAt) {
    return challenger.claimedAt < candidate.claimedAt;
  }
  return challenger.ownerTabId < candidate.ownerTabId;
}

function clampRemoteExpiresAt(rawExpiresAt: number, maxLeaseTtlMs: number): number {
  const now = Date.now();
  const safeMax = now + maxLeaseTtlMs;
  if (!Number.isFinite(rawExpiresAt) || rawExpiresAt <= now) {
    return now + 1;
  }
  return Math.min(rawExpiresAt, safeMax);
}

/**
 * Coordinates cross-tab auth events (`SESSION_CHANGED`, `SESSION_CLEARED`, `SESSION_REFRESHED`)
 * and serializes token refresh operations across tabs using Web Locks API when available or a
 * renewable, bounded lease-based BroadcastChannel lock fallback when Web Locks is unsupported.
 *
 * Enforces timing invariants, propagates AbortSignal into protected work, and awaits cooperative
 * cancellation settlement before releasing locks. Never transmits tokens or credentials.
 */
export class CrossTabCoordinator {
  readonly tabId: string;
  readonly timings: Readonly<CrossTabTimingConfig>;
  private readonly lockName: string;
  private readonly getLocks: () => WebLocksLike | null | undefined;
  private readonly createChannel: BroadcastChannelFactory;

  private persistentChannel: BroadcastChannelLike | null = null;
  private subscriptions = new Set<CrossTabAuthSubscriptionHandlers>();
  private currentHeldLock: RemoteLockLease | null = null;
  private currentHoldAbortHandler: ((reason: Error) => void) | null = null;
  private pendingClaim: RemoteLockLease | null = null;
  private activeRemoteLease: RemoteLockLease | null = null;
  private remoteLeaseReleaseWaiters = new Set<(releasedLockId: string) => void>();
  private remoteLeaseRenewWaiters = new Set<(renewedLockId: string) => void>();
  private contentionChallengers: RemoteLockLease[] = [];
  private recentlyReleasedLockIds = new Set<string>();

  constructor(options?: CrossTabCoordinatorOptions) {
    this.tabId = options?.tabId ?? generateTabIdentifier();
    this.lockName = options?.lockName ?? AUTH_REFRESH_LOCK_NAME;

    const broadcastLeaseTtlMs =
      options?.broadcastLeaseTtlMs ?? DEFAULT_BROADCAST_LEASE_TTL_MS;
    const enableLeaseHeartbeat = options?.enableLeaseHeartbeat ?? true;
    const defaultHeartbeat = Math.max(
      1,
      Math.min(
        DEFAULT_BROADCAST_HEARTBEAT_INTERVAL_MS,
        Math.floor(broadcastLeaseTtlMs / 3),
      ),
    );

    this.timings = Object.freeze(
      validateCrossTabTimingConfig({
        acquireTimeoutMs:
          options?.acquireTimeoutMs ?? DEFAULT_LOCK_ACQUIRE_TIMEOUT_MS,
        lockHoldTimeoutMs:
          options?.lockHoldTimeoutMs ?? DEFAULT_LOCK_HOLD_TIMEOUT_MS,
        broadcastLeaseTtlMs,
        heartbeatIntervalMs: options?.heartbeatIntervalMs ?? defaultHeartbeat,
        broadcastClaimWindowMs:
          options?.broadcastClaimWindowMs ?? DEFAULT_BROADCAST_CLAIM_WINDOW_MS,
        cancelSettleGraceMs:
          options?.cancelSettleGraceMs ?? DEFAULT_CANCEL_SETTLE_GRACE_MS,
        enableLeaseHeartbeat,
        allowShortAcquireTimeout: options?.allowShortAcquireTimeout ?? false,
      }),
    );

    this.getLocks = options?.getLocks ?? defaultGetLocks;
    this.createChannel = options?.createChannel ?? defaultCreateChannel;
  }

  private ensureChannel(): BroadcastChannelLike | null {
    if (this.persistentChannel) {
      return this.persistentChannel;
    }

    const ch = this.createChannel(AUTH_BROADCAST_CHANNEL);
    if (!ch) {
      return null;
    }

    ch.onmessage = (event: MessageEvent<unknown>) => {
      this.handleIncomingMessage(event.data);
    };
    this.persistentChannel = ch;
    return ch;
  }

  private postMessageSafe(message: AnyCrossTabMessage): void {
    const channel = this.ensureChannel();
    if (!channel) {
      return;
    }
    try {
      channel.postMessage(message);
    } catch {
      // Non-fatal in restricted browser contexts.
    }
  }

  private markLockReleased(lockId: string): void {
    this.recentlyReleasedLockIds.add(lockId);
    if (this.recentlyReleasedLockIds.size > 32) {
      const oldest = this.recentlyReleasedLockIds.values().next().value;
      if (oldest !== undefined) {
        this.recentlyReleasedLockIds.delete(oldest);
      }
    }
  }

  private revokeOwnStaleHeldLockIfExpired(): boolean {
    if (!this.currentHeldLock) {
      return false;
    }
    if (Date.now() < this.currentHeldLock.expiresAt) {
      return false;
    }
    const abortHold = this.currentHoldAbortHandler;
    this.currentHeldLock = null;
    this.currentHoldAbortHandler = null;
    abortHold?.(
      createLockTimeoutError(
        "Lease làm mới phiên đã hết hạn trước khi hoàn tất; hủy tác vụ cũ để tránh xung đột.",
      ),
    );
    return true;
  }

  private handleIncomingMessage(raw: unknown): void {
    if (!raw || typeof raw !== "object") {
      return;
    }

    const msg = raw as Partial<AnyCrossTabMessage>;
    if (typeof msg.type !== "string" || typeof msg.sourceTabId !== "string") {
      return;
    }
    // Ignore messages originating from this tab instance to prevent loopback cycles.
    if (msg.sourceTabId === this.tabId) {
      return;
    }

    switch (msg.type) {
      case "SESSION_CHANGED": {
        if (
          msg.reason === "LOGIN" ||
          msg.reason === "REGISTER" ||
          msg.reason === "GOOGLE_OAUTH" ||
          msg.reason === "ACCOUNT_SWITCH"
        ) {
          const event: Extract<CrossTabAuthEvent, { type: "SESSION_CHANGED" }> = {
            type: "SESSION_CHANGED",
            sourceTabId: msg.sourceTabId,
            reason: msg.reason,
            userId: typeof msg.userId === "string" ? msg.userId : null,
            timestamp: typeof msg.timestamp === "number" ? msg.timestamp : Date.now(),
          };
          for (const handler of this.subscriptions) {
            handler.onSessionChanged?.(event);
          }
        }
        return;
      }

      case "SESSION_CLEARED": {
        const reason: SessionClearReason =
          msg.reason === "LOGOUT_ALL" || msg.reason === "TERMINAL_ERROR"
            ? msg.reason
            : "LOGOUT";
        const event: Extract<CrossTabAuthEvent, { type: "SESSION_CLEARED" }> = {
          type: "SESSION_CLEARED",
          sourceTabId: msg.sourceTabId,
          reason,
          timestamp: typeof msg.timestamp === "number" ? msg.timestamp : Date.now(),
        };
        for (const handler of this.subscriptions) {
          handler.onSessionCleared?.(event);
        }
        return;
      }

      case "SESSION_REFRESHED": {
        const event: Extract<CrossTabAuthEvent, { type: "SESSION_REFRESHED" }> = {
          type: "SESSION_REFRESHED",
          sourceTabId: msg.sourceTabId,
          userId: typeof msg.userId === "string" ? msg.userId : null,
          timestamp: typeof msg.timestamp === "number" ? msg.timestamp : Date.now(),
        };
        for (const handler of this.subscriptions) {
          handler.onSessionRefreshed?.(event);
        }
        return;
      }

      case "REFRESH_LOCK_CLAIM": {
        if (
          msg.lockName !== this.lockName ||
          !msg.lockId ||
          !msg.ownerTabId ||
          this.recentlyReleasedLockIds.has(msg.lockId)
        ) {
          return;
        }
        const incoming: RemoteLockLease = {
          lockId: msg.lockId,
          ownerTabId: msg.ownerTabId,
          claimedAt: typeof msg.claimedAt === "number" ? msg.claimedAt : Date.now(),
          expiresAt: clampRemoteExpiresAt(
            typeof msg.expiresAt === "number" ? msg.expiresAt : Date.now(),
            this.timings.broadcastLeaseTtlMs,
          ),
        };

        this.revokeOwnStaleHeldLockIfExpired();

        if (this.currentHeldLock) {
          this.postMessageSafe({
            type: "REFRESH_LOCK_BUSY",
            sourceTabId: this.tabId,
            lockName: this.lockName,
            ...this.currentHeldLock,
          });
          return;
        }

        if (this.pendingClaim) {
          if (!isLowerLockPriority(this.pendingClaim, incoming)) {
            this.postMessageSafe({
              type: "REFRESH_LOCK_BUSY",
              sourceTabId: this.tabId,
              lockName: this.lockName,
              ...this.pendingClaim,
            });
            return;
          }
          this.contentionChallengers.push(incoming);
          return;
        }

        if (
          !this.activeRemoteLease ||
          this.activeRemoteLease.expiresAt <= Date.now()
        ) {
          this.activeRemoteLease = incoming;
        }
        return;
      }

      case "REFRESH_LOCK_BUSY": {
        if (
          msg.lockName !== this.lockName ||
          !msg.lockId ||
          !msg.ownerTabId ||
          this.recentlyReleasedLockIds.has(msg.lockId)
        ) {
          return;
        }
        const holder: RemoteLockLease = {
          lockId: msg.lockId,
          ownerTabId: msg.ownerTabId,
          claimedAt: typeof msg.claimedAt === "number" ? msg.claimedAt : Date.now(),
          expiresAt: clampRemoteExpiresAt(
            typeof msg.expiresAt === "number" ? msg.expiresAt : Date.now(),
            this.timings.broadcastLeaseTtlMs,
          ),
        };
        if (this.pendingClaim) {
          this.contentionChallengers.push(holder);
        }
        if (
          !this.activeRemoteLease ||
          this.activeRemoteLease.expiresAt <= Date.now()
        ) {
          this.activeRemoteLease = holder;
        }
        return;
      }

      case "REFRESH_LOCK_RENEW": {
        if (
          msg.lockName !== this.lockName ||
          !msg.lockId ||
          !msg.ownerTabId ||
          this.recentlyReleasedLockIds.has(msg.lockId)
        ) {
          return;
        }
        const extendedExpiresAt = clampRemoteExpiresAt(
          typeof msg.expiresAt === "number" ? msg.expiresAt : Date.now(),
          this.timings.broadcastLeaseTtlMs,
        );
        if (
          this.activeRemoteLease &&
          this.activeRemoteLease.lockId === msg.lockId &&
          this.activeRemoteLease.ownerTabId === msg.ownerTabId
        ) {
          this.activeRemoteLease.expiresAt = Math.max(
            this.activeRemoteLease.expiresAt,
            extendedExpiresAt,
          );
          for (const notifyRenew of this.remoteLeaseRenewWaiters) {
            notifyRenew(msg.lockId);
          }
        }
        return;
      }

      case "REFRESH_LOCK_RELEASED": {
        if (msg.lockName !== this.lockName || !msg.lockId) {
          return;
        }
        this.markLockReleased(msg.lockId);
        this.contentionChallengers = this.contentionChallengers.filter(
          (entry) => entry.lockId !== msg.lockId,
        );
        if (
          this.activeRemoteLease &&
          this.activeRemoteLease.lockId === msg.lockId
        ) {
          this.activeRemoteLease = null;
        }
        for (const notifyRelease of this.remoteLeaseReleaseWaiters) {
          notifyRelease(msg.lockId);
        }
        return;
      }
    }
  }

  emitSessionChanged(input: {
    reason: SessionChangeReason;
    userId: string | null;
  }): void {
    this.postMessageSafe({
      type: "SESSION_CHANGED",
      sourceTabId: this.tabId,
      reason: input.reason,
      userId: input.userId,
      timestamp: Date.now(),
    });
  }

  emitSessionCleared(reason: SessionClearReason = "LOGOUT"): void {
    this.postMessageSafe({
      type: "SESSION_CLEARED",
      sourceTabId: this.tabId,
      reason,
      timestamp: Date.now(),
    });
  }

  emitSessionRefreshed(userId: string | null): void {
    this.postMessageSafe({
      type: "SESSION_REFRESHED",
      sourceTabId: this.tabId,
      userId,
      timestamp: Date.now(),
    });
  }

  subscribe(handlers: CrossTabAuthSubscriptionHandlers): () => void {
    this.ensureChannel();
    this.subscriptions.add(handlers);
    return () => {
      this.subscriptions.delete(handlers);
    };
  }

  /**
   * Executes protected work with an AbortController bound to hold timeout and optional external abort.
   * When timed out or aborted, signals AbortController first and waits for the underlying HTTP
   * operation to settle cleanly before unwinding and allowing the lock to release.
   */
  private async runAbortableProtectedWork<T>(
    work: ProtectedRefreshWork<T>,
    options?: {
      onExternalAbortBind?: (triggerAbort: (reason: Error) => void) => void;
    },
  ): Promise<T> {
    const workController = new AbortController();
    let holdTimer: ReturnType<typeof setTimeout> | undefined;
    let graceTimer: ReturnType<typeof setTimeout> | undefined;
    let timedOutOrExternallyAborted: Error | null = null;
    let workSettled = false;

    const triggerCancellation = (reasonError: Error) => {
      if (!timedOutOrExternallyAborted) {
        timedOutOrExternallyAborted = reasonError;
      }
      if (!workController.signal.aborted) {
        workController.abort(reasonError);
      }
    };

    options?.onExternalAbortBind?.(triggerCancellation);

    const workPromise = Promise.resolve()
      .then(() => work(workController.signal))
      .finally(() => {
        workSettled = true;
      });

    try {
      return await new Promise<T>((resolve, reject) => {
        const settleAfterCancellation = () => {
          const failureError =
            timedOutOrExternallyAborted ??
            createLockTimeoutError(
              "Quá thời gian giữ khóa làm mới phiên đăng nhập.",
            );

          if (workSettled) {
            reject(failureError);
            return;
          }

          let finished = false;
          graceTimer = setTimeout(() => {
            if (finished) {
              return;
            }
            finished = true;
            reject(
              createLockTimeoutError(
                "Quá thời gian giữ khóa làm mới phiên; tác vụ nền không xác nhận dừng kịp hạn.",
              ),
            );
          }, this.timings.cancelSettleGraceMs);

          void workPromise
            .catch(() => undefined)
            .finally(() => {
              if (graceTimer !== undefined) {
                clearTimeout(graceTimer);
                graceTimer = undefined;
              }
              if (!finished) {
                finished = true;
                reject(failureError);
              }
            });
        };

        // Also allow external abort triggers (such as stale lease revocation) to reject cleanly
        // after waiting for workPromise to unwind.
        workController.signal.addEventListener(
          "abort",
          () => {
            if (holdTimer !== undefined) {
              clearTimeout(holdTimer);
              holdTimer = undefined;
            }
            settleAfterCancellation();
          },
          { once: true },
        );

        holdTimer = setTimeout(() => {
          triggerCancellation(
            createLockTimeoutError(
              "Quá thời gian giữ khóa làm mới phiên đăng nhập.",
            ),
          );
        }, this.timings.lockHoldTimeoutMs);

        workPromise.then(
          (value) => {
            if (holdTimer !== undefined) {
              clearTimeout(holdTimer);
              holdTimer = undefined;
            }
            if (timedOutOrExternallyAborted || workController.signal.aborted) {
              // Reject instead of resolving if abort fired on the same tick.
              return;
            }
            resolve(value);
          },
          (err: unknown) => {
            if (holdTimer !== undefined) {
              clearTimeout(holdTimer);
              holdTimer = undefined;
            }
            if (timedOutOrExternallyAborted) {
              // Cancellation settlement listener rejects with the authoritative hold/lease error.
              return;
            }
            reject(err);
          },
        );
      });
    } finally {
      if (holdTimer !== undefined) {
        clearTimeout(holdTimer);
      }
      if (graceTimer !== undefined) {
        clearTimeout(graceTimer);
      }
    }
  }

  private async runWithWebLock<T>(
    locks: WebLocksLike,
    work: ProtectedRefreshWork<T>,
  ): Promise<T> {
    const controller =
      typeof AbortController !== "undefined" ? new AbortController() : null;
    let acquireTimer: ReturnType<typeof setTimeout> | undefined;
    let settled = false;

    return await new Promise<T>((resolve, reject) => {
      acquireTimer = setTimeout(() => {
        if (settled) {
          return;
        }
        settled = true;
        const timeoutErr = createLockTimeoutError(
          "Không thể nhận khóa làm mới phiên trong thời gian cho phép.",
        );
        controller?.abort(timeoutErr);
        reject(timeoutErr);
      }, this.timings.acquireTimeoutMs);

      locks
        .request(
          this.lockName,
          {
            mode: "exclusive",
            signal: controller?.signal,
          },
          async () => {
            if (acquireTimer !== undefined) {
              clearTimeout(acquireTimer);
              acquireTimer = undefined;
            }
            if (settled) {
              throw createLockTimeoutError(
                "Khóa làm mới phiên đã hết thời gian chờ.",
              );
            }
            return this.runAbortableProtectedWork(work);
          },
        )
        .then((result) => {
          if (acquireTimer !== undefined) {
            clearTimeout(acquireTimer);
            acquireTimer = undefined;
          }
          if (!settled) {
            settled = true;
            resolve(result);
          }
        })
        .catch((err: unknown) => {
          if (acquireTimer !== undefined) {
            clearTimeout(acquireTimer);
            acquireTimer = undefined;
          }
          if (!settled) {
            settled = true;
            if (err instanceof Error && err.name === "AbortError") {
              reject(
                createLockTimeoutError(
                  "Không thể nhận khóa làm mới phiên trong thời gian cho phép.",
                ),
              );
              return;
            }
            reject(err);
          }
        });
    });
  }

  private async waitForRemoteLeaseOrExpiry(
    lease: RemoteLockLease,
    deadlineAt: number,
  ): Promise<void> {
    const initialNow = Date.now();
    if (initialNow >= deadlineAt) {
      throw createLockTimeoutError(
        "Hết thời gian chờ tab khác giải phóng khóa làm mới phiên.",
      );
    }
    if (initialNow >= lease.expiresAt) {
      if (this.activeRemoteLease?.lockId === lease.lockId) {
        this.activeRemoteLease = null;
      }
      return;
    }

    await new Promise<void>((resolve, reject) => {
      let timer: ReturnType<typeof setTimeout> | undefined;

      const cleanup = () => {
        if (timer !== undefined) {
          clearTimeout(timer);
          timer = undefined;
        }
        this.remoteLeaseReleaseWaiters.delete(onRelease);
        this.remoteLeaseRenewWaiters.delete(onRenew);
      };

      const scheduleExpiryCheck = () => {
        if (timer !== undefined) {
          clearTimeout(timer);
          timer = undefined;
        }

        const now = Date.now();
        if (now >= deadlineAt) {
          cleanup();
          reject(
            createLockTimeoutError(
              "Hết thời gian chờ tab khác giải phóng khóa làm mới phiên.",
            ),
          );
          return;
        }

        const liveLease =
          this.activeRemoteLease?.lockId === lease.lockId
            ? this.activeRemoteLease
            : null;
        if (!liveLease) {
          cleanup();
          resolve();
          return;
        }

        const waitMs = Math.max(
          1,
          Math.min(liveLease.expiresAt - now, deadlineAt - now),
        );

        timer = setTimeout(() => {
          const afterNow = Date.now();
          if (afterNow >= deadlineAt) {
            cleanup();
            reject(
              createLockTimeoutError(
                "Hết thời gian chờ tab khác giải phóng khóa làm mới phiên.",
              ),
            );
            return;
          }

          const latestLease =
            this.activeRemoteLease?.lockId === lease.lockId
              ? this.activeRemoteLease
              : null;
          if (!latestLease) {
            cleanup();
            resolve();
            return;
          }

          // If leader extended the lease via heartbeat while we were sleeping, re-arm timer cleanly.
          if (afterNow < latestLease.expiresAt) {
            scheduleExpiryCheck();
            return;
          }

          // Lease expired without heartbeat renewal (leader crashed); evict stale lock and re-claim.
          this.activeRemoteLease = null;
          cleanup();
          resolve();
        }, waitMs);
      };

      const onRelease = (releasedId: string) => {
        if (releasedId === lease.lockId) {
          cleanup();
          resolve();
        }
      };

      const onRenew = (renewedId: string) => {
        if (renewedId === lease.lockId) {
          scheduleExpiryCheck();
        }
      };

      this.remoteLeaseReleaseWaiters.add(onRelease);
      this.remoteLeaseRenewWaiters.add(onRenew);
      scheduleExpiryCheck();
    });
  }

  private async runWithBroadcastLockFallback<T>(
    work: ProtectedRefreshWork<T>,
  ): Promise<T> {
    const channel = this.ensureChannel();
    if (!channel) {
      return this.runAbortableProtectedWork(work);
    }

    const deadlineAt = Date.now() + this.timings.acquireTimeoutMs;

    while (true) {
      const now = Date.now();
      if (now >= deadlineAt) {
        throw createLockTimeoutError(
          "Hết thời gian chờ khóa làm mới phiên qua BroadcastChannel.",
        );
      }

      if (this.activeRemoteLease) {
        if (this.activeRemoteLease.expiresAt <= now) {
          this.activeRemoteLease = null;
        } else {
          await this.waitForRemoteLeaseOrExpiry(
            this.activeRemoteLease,
            deadlineAt,
          );
          continue;
        }
      }

      const claimedAt = Date.now();
      const myClaim: RemoteLockLease = {
        lockId: `${this.tabId}-${claimedAt}-${Math.random().toString(36).slice(2, 8)}`,
        ownerTabId: this.tabId,
        claimedAt,
        expiresAt: claimedAt + this.timings.broadcastLeaseTtlMs,
      };

      this.pendingClaim = myClaim;
      this.contentionChallengers = [];

      this.postMessageSafe({
        type: "REFRESH_LOCK_CLAIM",
        sourceTabId: this.tabId,
        lockName: this.lockName,
        ...myClaim,
      });

      const contentionWait = Math.min(
        this.timings.broadcastClaimWindowMs,
        Math.max(1, deadlineAt - Date.now()),
      );
      await sleep(contentionWait);

      const challengers = this.contentionChallengers;
      this.contentionChallengers = [];
      this.pendingClaim = null;

      if (challengers.length > 0) {
        const winner = challengers.sort((a, b) => {
          if (a.claimedAt !== b.claimedAt) {
            return a.claimedAt - b.claimedAt;
          }
          if (a.ownerTabId !== b.ownerTabId) {
            return a.ownerTabId < b.ownerTabId ? -1 : 1;
          }
          return 0;
        })[0];
        if (this.recentlyReleasedLockIds.has(winner.lockId)) {
          this.activeRemoteLease = null;
          continue;
        }
        this.activeRemoteLease = winner;
        await this.waitForRemoteLeaseOrExpiry(winner, deadlineAt);
        continue;
      }

      this.currentHeldLock = myClaim;
      let outcome: "COMPLETED" | "FAILED" | "ABORTED" = "COMPLETED";
      let heartbeatTimer: ReturnType<typeof setInterval> | undefined;
      const maxHoldEnd = claimedAt + this.timings.lockHoldTimeoutMs;
      let heartbeatCount = 0;
      const maxHeartbeats =
        Math.ceil(
          this.timings.lockHoldTimeoutMs / this.timings.heartbeatIntervalMs,
        ) + 1;

      if (this.timings.enableLeaseHeartbeat) {
        heartbeatTimer = setInterval(() => {
          if (!this.currentHeldLock || this.currentHeldLock.lockId !== myClaim.lockId) {
            return;
          }
          const tickNow = Date.now();
          heartbeatCount += 1;
          if (
            heartbeatCount > maxHeartbeats ||
            tickNow >= maxHoldEnd ||
            tickNow >= myClaim.expiresAt
          ) {
            if (tickNow >= myClaim.expiresAt) {
              this.revokeOwnStaleHeldLockIfExpired();
            }
            if (heartbeatTimer !== undefined) {
              clearInterval(heartbeatTimer);
              heartbeatTimer = undefined;
            }
            return;
          }

          myClaim.expiresAt = tickNow + this.timings.broadcastLeaseTtlMs;
          this.postMessageSafe({
            type: "REFRESH_LOCK_RENEW",
            sourceTabId: this.tabId,
            lockName: this.lockName,
            ...myClaim,
          });
        }, this.timings.heartbeatIntervalMs);
      }

      try {
        return await this.runAbortableProtectedWork(work, {
          onExternalAbortBind: (triggerAbort) => {
            this.currentHoldAbortHandler = triggerAbort;
          },
        });
      } catch (err) {
        outcome =
          err instanceof ApiError &&
          (err.isAborted ||
            err.errorCode === BACKEND_ERROR_CODES.RATE_LIMITER_UNAVAILABLE)
            ? "ABORTED"
            : "FAILED";
        throw err;
      } finally {
        if (heartbeatTimer !== undefined) {
          clearInterval(heartbeatTimer);
          heartbeatTimer = undefined;
        }
        this.currentHoldAbortHandler = null;
        this.currentHeldLock = null;
        this.postMessageSafe({
          type: "REFRESH_LOCK_RELEASED",
          sourceTabId: this.tabId,
          lockName: this.lockName,
          lockId: myClaim.lockId,
          ownerTabId: myClaim.ownerTabId,
          outcome,
          timestamp: Date.now(),
        });
      }
    }
  }

  async runWithRefreshLock<T>(work: ProtectedRefreshWork<T>): Promise<T> {
    const locks = this.getLocks();
    if (locks && typeof locks.request === "function") {
      return this.runWithWebLock(locks, work);
    }
    return this.runWithBroadcastLockFallback(work);
  }

  dispose(): void {
    this.subscriptions.clear();
    this.remoteLeaseReleaseWaiters.clear();
    this.remoteLeaseRenewWaiters.clear();
    this.pendingClaim = null;
    this.currentHeldLock = null;
    this.currentHoldAbortHandler = null;
    this.activeRemoteLease = null;
    this.contentionChallengers = [];
    this.recentlyReleasedLockIds.clear();
    if (this.persistentChannel) {
      try {
        this.persistentChannel.onmessage = null;
        this.persistentChannel.close();
      } catch {
        // Ignore close cleanup errors.
      }
      this.persistentChannel = null;
    }
  }
}
