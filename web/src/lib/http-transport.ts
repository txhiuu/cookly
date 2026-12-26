import axios, { type InternalAxiosRequestConfig } from "axios";
import { env } from "./env";

export const HEADER_CLIENT_PLATFORM = "X-Client-Platform";
export const CLIENT_PLATFORM_WEB = "WEB";
export const DEFAULT_HTTP_TIMEOUT_MS = 10_000;

export function applyWebTransportDefaults(
  config: InternalAxiosRequestConfig,
): InternalAxiosRequestConfig {
  config.withCredentials = true;
  config.headers.set(HEADER_CLIENT_PLATFORM, CLIENT_PLATFORM_WEB);

  if (typeof FormData !== "undefined" && config.data instanceof FormData) {
    const existingContentType = config.headers.get("Content-Type");
    if (
      typeof existingContentType !== "string" ||
      !/^multipart\/form-data/i.test(existingContentType)
    ) {
      // Remove manual/non-multipart Content-Type (e.g. application/json) and set boundaryless
      // multipart/form-data so Axios neither JSON-encodes FormData nor falls back to
      // application/x-www-form-urlencoded, letting XHR/Fetch adapters emit the real boundary.
      config.headers.delete("Content-Type");
      config.headers.set("Content-Type", "multipart/form-data");
    }
  }

  return config;
}

/**
 * Isolated Axios transport dedicated to CSRF bootstrap and refresh rotation.
 * Intentionally omits the 401 auto-refresh response interceptor to guarantee zero recursion.
 */
export const authTransport = axios.create({
  baseURL: env.apiBaseUrl,
  timeout: DEFAULT_HTTP_TIMEOUT_MS,
  withCredentials: true,
  headers: {
    Accept: "application/json",
    [HEADER_CLIENT_PLATFORM]: CLIENT_PLATFORM_WEB,
  },
});

authTransport.interceptors.request.use((config) =>
  applyWebTransportDefaults(config),
);

/**
 * Primary Web REST Axios instance configured with credentials, Web platform header,
 * and interceptor hooks registered in `@/lib/api-client`.
 */
export const apiClient = axios.create({
  baseURL: env.apiBaseUrl,
  timeout: DEFAULT_HTTP_TIMEOUT_MS,
  withCredentials: true,
  headers: {
    Accept: "application/json",
    [HEADER_CLIENT_PLATFORM]: CLIENT_PLATFORM_WEB,
  },
});
