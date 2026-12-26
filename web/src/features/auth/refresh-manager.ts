import type { AxiosInstance } from "axios";
import { ApiError, BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import {
  authTransport,
  CLIENT_PLATFORM_WEB,
  HEADER_CLIENT_PLATFORM,
} from "@/lib/http-transport";
import type { ApiResponse } from "@/types/api";
import {
  AUTH_BROADCAST_CHANNEL,
  AUTH_REFRESH_LOCK_NAME,
  type CrossTabAuthEvent,
  type CrossTabAuthSubscriptionHandlers,
  CrossTabCoordinator,
  type CrossTabCoordinatorOptions,
  type SessionChangeReason,
  type SessionClearReason,
} from "./cross-tab-sync";
import { ensureCsrfToken, inferCsrfContextFromToken } from "./csrf-service";
import {
  clearSession,
  getCsrfContext,
  getCsrfHeaderName,
  getCsrfToken,
  getSessionEpoch,
  setCsrfToken,
  setSession,
  type SetSessionInput,
} from "./token-store";
import type { AuthResponse, CsrfContextType, CsrfTokenResponse } from "./types";

export {
  AUTH_BROADCAST_CHANNEL,
  AUTH_REFRESH_LOCK_NAME,
  CrossTabCoordinator,
  type CrossTabAuthEvent,
  type CrossTabAuthSubscriptionHandlers,
  type SessionChangeReason,
  type SessionClearReason,
};

const DEFAULT_CONCURRENT_RETRY_DELAY_MS = 200;
const MAX_CONCURRENT_RETRY_DELAY_MS = 2_000;

export interface RefreshTokenStoreAdapter {
  getCsrfToken: () => string | null;
  getCsrfHeaderName: () => string;
  getCsrfContext: () => CsrfContextType | null;
  setCsrfToken: (
    token: string | null,
    headerName?: string | null,
    context?: CsrfContextType | null,
  ) => void;
  setSession: (input: SetSessionInput) => void;
  clearSession: () => void;
  getSessionEpoch: () => number;
}

export interface RefreshCoordinatorOptions {
  transport?: AxiosInstance;
  coordinator?: CrossTabCoordinator;
  coordinatorOptions?: CrossTabCoordinatorOptions;
  store?: RefreshTokenStoreAdapter;
  fetchFreshCsrf?: (signal?: AbortSignal) => Promise<CsrfTokenResponse>;
  retryDelayMs?: number;
}

export interface RefreshCoordinator {
  readonly coordinator: CrossTabCoordinator;
  refreshAccessToken: (options?: { retryDelayMs?: number }) => Promise<AuthResponse>;
  setRetryDelayForTesting: (ms: number) => void;
  resetForTesting: () => void;
}

const defaultTokenStoreAdapter: RefreshTokenStoreAdapter = {
  getCsrfToken,
  getCsrfHeaderName,
  getCsrfContext,
  setCsrfToken,
  setSession,
  clearSession,
  getSessionEpoch,
};

function delayWithSignal(ms: number, signal?: AbortSignal): Promise<void> {
  if (signal?.aborted) {
    return Promise.reject(
      new ApiError({
        status: 0,
        errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
        message: "Yêu cầu làm mới phiên đã bị hủy.",
        isAborted: true,
      }),
    );
  }
  return new Promise((resolve, reject) => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const onAbort = () => {
      if (timer !== undefined) {
        clearTimeout(timer);
        timer = undefined;
      }
      reject(
        new ApiError({
          status: 0,
          errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
          message: "Yêu cầu làm mới phiên đã bị hủy.",
          isAborted: true,
        }),
      );
    };
    signal?.addEventListener("abort", onAbort, { once: true });
    timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
  });
}

function isTerminalRefreshFailure(error: ApiError): boolean {
  if (error.isAborted) {
    return false;
  }
  if (error.status === 401) {
    return (
      error.errorCode === BACKEND_ERROR_CODES.REFRESH_TOKEN_REUSED ||
      error.errorCode === BACKEND_ERROR_CODES.REFRESH_TOKEN_INVALID ||
      error.errorCode === BACKEND_ERROR_CODES.REFRESH_TOKEN_EXPIRED ||
      error.errorCode === BACKEND_ERROR_CODES.UNAUTHORIZED ||
      error.errorCode === BACKEND_ERROR_CODES.ACCOUNT_UNAVAILABLE
    );
  }
  if (error.status === 403) {
    return (
      error.errorCode === BACKEND_ERROR_CODES.ACCOUNT_LOCKED ||
      error.errorCode === BACKEND_ERROR_CODES.ACCOUNT_DISABLED
    );
  }
  return false;
}

function parseCsrfPayloadOrThrow(
  data: ApiResponse<CsrfTokenResponse> | undefined,
  status: number,
): CsrfTokenResponse {
  const payload = data?.data;
  if (!payload || typeof payload.token !== "string" || !payload.token.trim()) {
    throw new ApiError({
      status: status || 500,
      errorCode: BACKEND_ERROR_CODES.CSRF_TOKEN_INVALID,
      message: "Máy chủ không trả về CSRF token hợp lệ.",
    });
  }
  const headerName =
    typeof payload.headerName === "string" && payload.headerName.trim()
      ? payload.headerName.trim()
      : "X-CSRF-TOKEN";
  return { token: payload.token.trim(), headerName };
}

export function createRefreshCoordinator(
  options?: RefreshCoordinatorOptions,
): RefreshCoordinator {
  const transport = options?.transport ?? authTransport;
  const store = options?.store ?? defaultTokenStoreAdapter;
  const coordinator =
    options?.coordinator ?? new CrossTabCoordinator(options?.coordinatorOptions);
  const fetchFreshCsrf =
    options?.fetchFreshCsrf ??
    (options?.transport || options?.store
      ? async (signal?: AbortSignal) => {
          try {
            const response = await transport.get<ApiResponse<CsrfTokenResponse>>(
              "/auth/csrf",
              {
                withCredentials: true,
                signal,
              },
            );
            const parsed = parseCsrfPayloadOrThrow(
              response.data,
              response.status,
            );
            if (!signal?.aborted) {
              store.setCsrfToken(
                parsed.token,
                parsed.headerName,
                inferCsrfContextFromToken(parsed.token),
              );
            }
            return parsed;
          } catch (error) {
            throw normalizeApiError(error);
          }
        }
      : (signal?: AbortSignal) =>
          ensureCsrfToken({ forceRefresh: true, signal }));

  let refreshInFlight: Promise<AuthResponse> | null = null;
  let configuredRetryDelayMs =
    options?.retryDelayMs ?? DEFAULT_CONCURRENT_RETRY_DELAY_MS;

  async function runSingleRefreshHttpAttempt(
    csrfToken: string,
    csrfHeaderName: string,
    signal?: AbortSignal,
  ): Promise<AuthResponse> {
    if (signal?.aborted) {
      throw new ApiError({
        status: 0,
        errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
        message: "Yêu cầu làm mới phiên đã bị hủy.",
        isAborted: true,
      });
    }
    try {
      const response = await transport.post<ApiResponse<AuthResponse>>(
        "/auth/refresh",
        {},
        {
          withCredentials: true,
          signal,
          headers: {
            [csrfHeaderName]: csrfToken,
            [HEADER_CLIENT_PLATFORM]: CLIENT_PLATFORM_WEB,
          },
        },
      );

      const payload = response.data?.data;
      if (!payload || typeof payload.accessToken !== "string" || !payload.user) {
        throw new ApiError({
          status: response.status || 500,
          errorCode: BACKEND_ERROR_CODES.REFRESH_TOKEN_INVALID,
          message: "Phản hồi làm mới phiên đăng nhập không hợp lệ.",
        });
      }
      return payload;
    } catch (error) {
      throw normalizeApiError(error);
    }
  }

  async function ensureSessionCsrfReady(signal?: AbortSignal): Promise<{
    token: string;
    headerName: string;
  }> {
    const existing = store.getCsrfToken();
    const context = store.getCsrfContext();
    if (existing && context !== "PRE_AUTH") {
      return { token: existing, headerName: store.getCsrfHeaderName() };
    }

    const bootstrapped = await fetchFreshCsrf(signal);
    if (inferCsrfContextFromToken(bootstrapped.token) === "PRE_AUTH") {
      throw new ApiError({
        status: 401,
        errorCode: BACKEND_ERROR_CODES.REFRESH_TOKEN_INVALID,
        message: "Không có phiên đăng nhập đang hoạt động.",
      });
    }
    return bootstrapped;
  }

  async function executeRefreshFlow(
    retryDelayMs: number,
    startEpoch: number,
    signal: AbortSignal,
  ): Promise<AuthResponse> {
    const assertActiveOperation = () => {
      if (signal.aborted) {
        throw new ApiError({
          status: 0,
          errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
          message: "Yêu cầu làm mới phiên đã bị hủy do quá thời hạn giữ khóa.",
          isAborted: true,
        });
      }
      if (store.getSessionEpoch() !== startEpoch) {
        throw new ApiError({
          status: 401,
          errorCode: BACKEND_ERROR_CODES.REFRESH_TOKEN_INVALID,
          message: "Phiên đăng nhập đã thay đổi trong quá trình làm mới.",
        });
      }
    };

    assertActiveOperation();
    let csrf = await ensureSessionCsrfReady(signal);
    assertActiveOperation();

    const handleSuccess = (authPayload: AuthResponse): AuthResponse => {
      assertActiveOperation();
      store.setSession({
        accessToken: authPayload.accessToken,
        user: authPayload.user,
        csrfToken: authPayload.csrfToken ?? undefined,
        csrfContext: "AUTH_SESSION",
      });
      coordinator.emitSessionRefreshed(authPayload.user.id);
      return authPayload;
    };

    try {
      const payload = await runSingleRefreshHttpAttempt(
        csrf.token,
        csrf.headerName,
        signal,
      );
      return handleSuccess(payload);
    } catch (rawError) {
      const firstError = normalizeApiError(rawError);
      if (firstError.isAborted || signal.aborted) {
        throw firstError;
      }

      if (
        firstError.status === 403 &&
        firstError.errorCode === BACKEND_ERROR_CODES.CSRF_TOKEN_INVALID
      ) {
        csrf = await fetchFreshCsrf(signal);
        assertActiveOperation();
        if (inferCsrfContextFromToken(csrf.token) === "PRE_AUTH") {
          store.clearSession();
          throw firstError;
        }
        try {
          const retried = await runSingleRefreshHttpAttempt(
            csrf.token,
            csrf.headerName,
            signal,
          );
          return handleSuccess(retried);
        } catch (csrfRetryErr) {
          const normalized = normalizeApiError(csrfRetryErr);
          if (
            !normalized.isAborted &&
            store.getSessionEpoch() === startEpoch &&
            isTerminalRefreshFailure(normalized)
          ) {
            store.clearSession();
            coordinator.emitSessionCleared("TERMINAL_ERROR");
          }
          throw normalized;
        }
      }

      // Backend returns 409 REFRESH_CONCURRENT_CONFLICT within its 5s grace window when another
      // concurrent tab rotated the cookie first; allow one bounded retry using the new cookie.
      if (
        firstError.status === 409 &&
        firstError.errorCode === BACKEND_ERROR_CODES.REFRESH_CONCURRENT_CONFLICT
      ) {
        const waitMs = Math.min(
          Math.max(0, retryDelayMs),
          MAX_CONCURRENT_RETRY_DELAY_MS,
        );
        if (waitMs > 0) {
          await delayWithSignal(waitMs, signal);
        }
        assertActiveOperation();
        try {
          const afterConflict = await runSingleRefreshHttpAttempt(
            csrf.token,
            csrf.headerName,
            signal,
          );
          return handleSuccess(afterConflict);
        } catch (conflictRetryErr) {
          const normalized = normalizeApiError(conflictRetryErr);
          if (
            !normalized.isAborted &&
            store.getSessionEpoch() === startEpoch &&
            isTerminalRefreshFailure(normalized)
          ) {
            store.clearSession();
            coordinator.emitSessionCleared("TERMINAL_ERROR");
          }
          throw normalized;
        }
      }

      if (store.getSessionEpoch() === startEpoch && isTerminalRefreshFailure(firstError)) {
        store.clearSession();
        coordinator.emitSessionCleared("TERMINAL_ERROR");
      }

      throw firstError;
    }
  }

  async function refreshAccessToken(opts?: {
    retryDelayMs?: number;
  }): Promise<AuthResponse> {
    if (refreshInFlight) {
      return refreshInFlight;
    }

    const startEpoch = store.getSessionEpoch();
    const delayMs = opts?.retryDelayMs ?? configuredRetryDelayMs;

    refreshInFlight = coordinator
      .runWithRefreshLock((signal) =>
        executeRefreshFlow(delayMs, startEpoch, signal),
      )
      .finally(() => {
        refreshInFlight = null;
      });

    return refreshInFlight;
  }

  return {
    coordinator,
    refreshAccessToken,
    setRetryDelayForTesting(ms: number) {
      configuredRetryDelayMs = ms;
    },
    resetForTesting() {
      refreshInFlight = null;
      configuredRetryDelayMs =
        options?.retryDelayMs ?? DEFAULT_CONCURRENT_RETRY_DELAY_MS;
      coordinator.dispose();
    },
  };
}

const defaultRefreshCoordinator = createRefreshCoordinator();

export function getDefaultCrossTabCoordinator(): CrossTabCoordinator {
  return defaultRefreshCoordinator.coordinator;
}

export function emitCrossTabSessionChanged(input: {
  reason: SessionChangeReason;
  userId: string | null;
}): void {
  defaultRefreshCoordinator.coordinator.emitSessionChanged(input);
}

export function emitCrossTabSessionCleared(
  reason: SessionClearReason = "LOGOUT",
): void {
  defaultRefreshCoordinator.coordinator.emitSessionCleared(reason);
}

export function subscribeCrossTabAuthEvents(
  handlers: CrossTabAuthSubscriptionHandlers,
): () => void {
  return defaultRefreshCoordinator.coordinator.subscribe(handlers);
}

export async function refreshAccessToken(options?: {
  retryDelayMs?: number;
}): Promise<AuthResponse> {
  return defaultRefreshCoordinator.refreshAccessToken(options);
}

export function setRefreshConflictRetryDelayForTesting(ms: number): void {
  defaultRefreshCoordinator.setRetryDelayForTesting(ms);
}

export function resetRefreshManagerForTesting(): void {
  defaultRefreshCoordinator.resetForTesting();
}
