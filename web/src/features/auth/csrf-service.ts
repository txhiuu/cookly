import { ApiError, BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import { authTransport } from "@/lib/http-transport";
import type { ApiResponse } from "@/types/api";
import {
  getCsrfHeaderName,
  getCsrfToken,
  setCsrfToken,
} from "./token-store";
import type { CsrfContextType, CsrfTokenResponse } from "./types";

let csrfInFlight: Promise<CsrfTokenResponse> | null = null;

export function inferCsrfContextFromToken(
  token: string,
): CsrfContextType | null {
  if (token.startsWith("v1.pre.")) {
    return "PRE_AUTH";
  }
  if (token.startsWith("v1.auth.")) {
    return "AUTH_SESSION";
  }
  return null;
}

export async function fetchCsrfToken(): Promise<CsrfTokenResponse> {
  return ensureCsrfToken({ forceRefresh: true });
}

function awaitWithSignal<T>(promise: Promise<T>, signal?: AbortSignal): Promise<T> {
  if (!signal) {
    return promise;
  }
  if (signal.aborted) {
    return Promise.reject(
      new ApiError({
        status: 0,
        errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
        message: "Yêu cầu đã được hủy.",
        isAborted: true,
      }),
    );
  }
  return new Promise<T>((resolve, reject) => {
    const onAbort = () => {
      reject(
        new ApiError({
          status: 0,
          errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
          message: "Yêu cầu đã được hủy.",
          isAborted: true,
        }),
      );
    };
    signal.addEventListener("abort", onAbort, { once: true });
    promise.then(
      (value) => {
        signal.removeEventListener("abort", onAbort);
        resolve(value);
      },
      (err: unknown) => {
        signal.removeEventListener("abort", onAbort);
        reject(err);
      },
    );
  });
}

export async function ensureCsrfToken(options?: {
  forceRefresh?: boolean;
  forceRestart?: boolean;
  signal?: AbortSignal;
}): Promise<CsrfTokenResponse> {
  if (options?.signal?.aborted) {
    throw new ApiError({
      status: 0,
      errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
      message: "Yêu cầu đã được hủy.",
      isAborted: true,
    });
  }

  const existingToken = getCsrfToken();
  if (!options?.forceRefresh && !options?.forceRestart && existingToken) {
    return {
      token: existingToken,
      headerName: getCsrfHeaderName(),
    };
  }

  if (!options?.forceRestart && csrfInFlight) {
    return awaitWithSignal(csrfInFlight, options?.signal);
  }

  let currentFetch: Promise<CsrfTokenResponse> | null = null;
  currentFetch = (async () => {
    try {
      const response = await authTransport.get<ApiResponse<CsrfTokenResponse>>(
        "/auth/csrf",
        {
          withCredentials: true,
          signal: options?.signal,
        },
      );
      const payload = response.data?.data;
      if (!payload || typeof payload.token !== "string" || !payload.token.trim()) {
        throw new ApiError({
          status: response.status || 500,
          errorCode: BACKEND_ERROR_CODES.CSRF_TOKEN_INVALID,
          message: "Máy chủ không trả về CSRF token hợp lệ.",
        });
      }

      const headerName =
        typeof payload.headerName === "string" && payload.headerName.trim()
          ? payload.headerName.trim()
          : "X-CSRF-TOKEN";
      const token = payload.token.trim();
      if (!options?.signal?.aborted) {
        setCsrfToken(token, headerName, inferCsrfContextFromToken(token));
      }

      return { token, headerName };
    } catch (error) {
      throw normalizeApiError(error);
    } finally {
      if (csrfInFlight === currentFetch) {
        csrfInFlight = null;
      }
    }
  })();

  csrfInFlight = currentFetch;
  return awaitWithSignal(currentFetch, options?.signal);
}

export function resetCsrfManagerForTesting(): void {
  csrfInFlight = null;
}
