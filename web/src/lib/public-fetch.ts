import { env } from "@/lib/env";
import type { ApiResponse, ErrorResponsePayload, PageMeta } from "@/types/api";

export const DEFAULT_PUBLIC_FETCH_TIMEOUT_MS = 5_000;

export interface PublicApiFetchResult<T> {
  ok: boolean;
  data: T | null;
  meta: PageMeta | null;
  httpStatus: number | null;
  errorCode: string | null;
  errorMessage: string | null;
}

/**
 * Stateless unauthenticated JSON fetch helper for public Backend GET endpoints in RSC/SSR.
 * Always sets `credentials: "omit"` and omits Authorization/CSRF headers so user state
 * never leaks into public server renders or Next.js Cache Components.
 */
export async function fetchPublicApiJson<T>(
  pathWithQuery: string,
  options?: {
    timeoutMs?: number;
    fetchFn?: typeof fetch;
    apiBaseUrl?: string;
    unavailableMessage?: string;
    httpErrorMessage?: string;
  },
): Promise<PublicApiFetchResult<T>> {
  const fetchImpl = options?.fetchFn ?? fetch;
  const baseUrl = (options?.apiBaseUrl ?? env.apiBaseUrl).replace(/\/+$/, "");
  const normalizedPath = pathWithQuery.startsWith("/")
    ? pathWithQuery
    : `/${pathWithQuery}`;
  const url = `${baseUrl}${normalizedPath}`;
  const timeoutMs = options?.timeoutMs ?? DEFAULT_PUBLIC_FETCH_TIMEOUT_MS;

  const controller = new AbortController();
  const timer = setTimeout(() => {
    controller.abort();
  }, timeoutMs);

  try {
    const response = await fetchImpl(url, {
      method: "GET",
      headers: {
        Accept: "application/json",
      },
      credentials: "omit",
      cache: "no-store",
      signal: controller.signal,
    });

    const contentType = response.headers.get("content-type") ?? "";
    const isJson = contentType.toLowerCase().includes("application/json");
    const jsonBody = isJson
      ? ((await response.json()) as unknown)
      : undefined;

    if (!response.ok) {
      const errPayload =
        jsonBody && typeof jsonBody === "object"
          ? (jsonBody as Partial<ErrorResponsePayload>)
          : undefined;
      return {
        ok: false,
        data: null,
        meta: null,
        httpStatus: response.status,
        errorCode:
          typeof errPayload?.errorCode === "string"
            ? errPayload.errorCode
            : `HTTP_${response.status}`,
        errorMessage:
          options?.httpErrorMessage ??
          "Hệ thống tạm thời chưa tải được dữ liệu công khai từ máy chủ.",
      };
    }

    const apiPayload =
      jsonBody && typeof jsonBody === "object"
        ? (jsonBody as Partial<ApiResponse<T>>)
        : undefined;

    if (!apiPayload?.success) {
      return {
        ok: false,
        data: null,
        meta: null,
        httpStatus: response.status,
        errorCode: "INVALID_RESPONSE",
        errorMessage:
          "Phản hồi dữ liệu từ máy chủ không đúng định dạng.",
      };
    }

    return {
      ok: true,
      data: (apiPayload.data ?? null) as T | null,
      meta: apiPayload.meta ?? null,
      httpStatus: response.status,
      errorCode: null,
      errorMessage: null,
    };
  } catch (error) {
    const isTimeout = error instanceof Error && error.name === "AbortError";
    return {
      ok: false,
      data: null,
      meta: null,
      httpStatus: null,
      errorCode: isTimeout ? "REQUEST_TIMEOUT" : "BACKEND_UNAVAILABLE",
      errorMessage:
        options?.unavailableMessage ??
        "Chưa thể kết nối tới máy chủ lúc này. Vui lòng thử lại sau ít phút.",
    };
  } finally {
    clearTimeout(timer);
  }
}
