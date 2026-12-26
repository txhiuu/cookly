import type { AxiosRequestConfig, InternalAxiosRequestConfig } from "axios";
import { ensureCsrfToken } from "@/features/auth/csrf-service";
import { refreshAccessToken } from "@/features/auth/refresh-manager";
import {
  clearSession,
  getAccessToken,
  getCsrfHeaderName,
  getCsrfToken,
} from "@/features/auth/token-store";
import type {
  ApiResponse,
  HealthStatusPayload,
  PageMeta,
} from "@/types/api";
import { env } from "./env";
import { BACKEND_ERROR_CODES, normalizeApiError } from "./errors";
import {
  apiClient,
  applyWebTransportDefaults,
  authTransport,
} from "./http-transport";

export type { ApiResponse, HealthStatusPayload, PageMeta };
export { apiClient, authTransport };

declare module "axios" {
  export interface AxiosRequestConfig {
    _retry?: boolean;
    _csrfRetry?: boolean;
    _dispatchTracker?: { dispatched: boolean };
    skipAuthRefresh?: boolean;
    skipAuthHeader?: boolean;
  }
}

const SAFE_HTTP_METHODS = new Set(["GET", "HEAD", "OPTIONS", "TRACE"]);

const AUTH_REFRESH_EXCLUDED_PREFIXES = [
  "/auth/csrf",
  "/auth/login",
  "/auth/register",
  "/auth/oauth/google",
  "/auth/refresh",
  "/auth/logout",
  "/auth/logout-all",
  "/auth/email/",
  "/auth/password/",
];

const PRE_AUTH_NO_BEARER_PREFIXES = [
  "/auth/csrf",
  "/auth/login",
  "/auth/register",
  "/auth/oauth/google",
  "/auth/refresh",
  "/auth/email/",
  "/auth/password/forgot",
  "/auth/password/reset",
];

const CSRF_PROTECTED_AUTH_PATHS = new Set([
  "/auth/login",
  "/auth/register",
  "/auth/oauth/google",
  "/auth/refresh",
  "/auth/logout",
  "/auth/logout-all",
  "/auth/password/change",
]);

function normalizeApiPath(rawUrl?: string): string {
  if (!rawUrl) {
    return "";
  }

  let candidate = rawUrl.trim();
  const baseNormalized = env.apiBaseUrl.replace(/\/+$/, "");

  if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
    try {
      const parsed = new URL(candidate);
      candidate = parsed.pathname;
    } catch {
      return candidate;
    }
  } else if (baseNormalized && candidate.startsWith(baseNormalized)) {
    candidate = candidate.slice(baseNormalized.length);
  }

  const queryIndex = candidate.indexOf("?");
  if (queryIndex >= 0) {
    candidate = candidate.slice(0, queryIndex);
  }

  if (candidate.startsWith("/api/v1/")) {
    candidate = candidate.slice("/api/v1".length);
  } else if (candidate === "/api/v1") {
    candidate = "/";
  }

  if (!candidate.startsWith("/")) {
    candidate = `/${candidate}`;
  }
  return candidate;
}

function isSafeHttpMethod(method?: string): boolean {
  if (!method) {
    return true;
  }
  return SAFE_HTTP_METHODS.has(method.toUpperCase());
}

function matchesAnyPrefix(path: string, prefixes: readonly string[]): boolean {
  return prefixes.some((prefix) => path === prefix || path.startsWith(prefix));
}

function isAuthRefreshExcludedPath(path: string): boolean {
  return matchesAnyPrefix(path, AUTH_REFRESH_EXCLUDED_PREFIXES);
}

function isPreAuthNoBearerPath(path: string): boolean {
  return matchesAnyPrefix(path, PRE_AUTH_NO_BEARER_PREFIXES);
}

function isCsrfProtectedAuthPath(path: string): boolean {
  return CSRF_PROTECTED_AUTH_PATHS.has(path) || path.startsWith("/auth/");
}

function isCsrfRecoverablePath(path: string): boolean {
  return CSRF_PROTECTED_AUTH_PATHS.has(path);
}

let interceptorsRegistered = false;

export function registerApiClientInterceptors(): void {
  if (interceptorsRegistered) {
    return;
  }
  interceptorsRegistered = true;

  apiClient.interceptors.request.use((config: InternalAxiosRequestConfig) => {
    applyWebTransportDefaults(config);

    const path = normalizeApiPath(config.url);

    if (
      !config.skipAuthHeader &&
      !isPreAuthNoBearerPath(path) &&
      !config.headers.has("Authorization")
    ) {
      const accessToken = getAccessToken();
      if (accessToken) {
        config.headers.set("Authorization", `Bearer ${accessToken}`);
      }
    }

    if (!isSafeHttpMethod(config.method) && isCsrfProtectedAuthPath(path)) {
      const csrfHeaderName = getCsrfHeaderName();
      if (!config.headers.has(csrfHeaderName)) {
        const csrfToken = getCsrfToken();
        if (csrfToken) {
          config.headers.set(csrfHeaderName, csrfToken);
        }
      }
    }

    return config;
  });

  apiClient.interceptors.response.use(
    (response) => response,
    async (rawError: unknown) => {
      const apiError = normalizeApiError(rawError);
      if (apiError.isAborted) {
        return Promise.reject(apiError);
      }

      const axiosConfig = (
        rawError as { config?: InternalAxiosRequestConfig } | null
      )?.config;

      if (!axiosConfig) {
        return Promise.reject(apiError);
      }

      const path = normalizeApiPath(axiosConfig.url);

      // Recover once from stale/missing CSRF token ONLY on Backend CSRF-guarded auth mutations.
      if (
        apiError.status === 403 &&
        apiError.errorCode === BACKEND_ERROR_CODES.CSRF_TOKEN_INVALID &&
        !axiosConfig._csrfRetry &&
        isCsrfRecoverablePath(path)
      ) {
        axiosConfig._csrfRetry = true;
        if (axiosConfig._dispatchTracker) {
          axiosConfig._dispatchTracker.dispatched = false;
        }
        try {
          const freshCsrf = await ensureCsrfToken({ forceRefresh: true });
          axiosConfig.headers.set(freshCsrf.headerName, freshCsrf.token);
          return await apiClient.request(axiosConfig);
        } catch (csrfRetryError) {
          return Promise.reject(normalizeApiError(csrfRetryError));
        }
      }

      // Single-flight silent refresh on HTTP 401 for non-auth endpoints (max 1 retry per request).
      if (
        apiError.status === 401 &&
        !axiosConfig._retry &&
        !axiosConfig.skipAuthRefresh &&
        !isAuthRefreshExcludedPath(path)
      ) {
        axiosConfig._retry = true;
        if (axiosConfig._dispatchTracker) {
          axiosConfig._dispatchTracker.dispatched = false;
        }
        try {
          const refreshed = await refreshAccessToken();
          axiosConfig.headers.set(
            "Authorization",
            `Bearer ${refreshed.accessToken}`,
          );
          return await apiClient.request(axiosConfig);
        } catch (refreshError) {
          return Promise.reject(normalizeApiError(refreshError));
        }
      }

      // Clear local session only when backend explicitly marks account LOCKED/DISABLED for the bearer identity.
      if (
        apiError.status === 403 &&
        (apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_LOCKED ||
          apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_DISABLED)
      ) {
        clearSession();
      }

      return Promise.reject(apiError);
    },
  );
}

registerApiClientInterceptors();

export async function fetchBackendHealth(
  config?: AxiosRequestConfig,
): Promise<ApiResponse<HealthStatusPayload>> {
  const response = await apiClient.get<ApiResponse<HealthStatusPayload>>(
    "/health",
    config,
  );
  return response.data;
}
