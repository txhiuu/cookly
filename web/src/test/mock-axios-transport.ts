import type {
  AxiosAdapter,
  AxiosResponse,
  InternalAxiosRequestConfig,
} from "axios";
import { apiClient, authTransport } from "@/lib/api-client";

export type MockHandler = (
  config: InternalAxiosRequestConfig,
) => Promise<AxiosResponse> | AxiosResponse;

export function buildAxiosResponse<T>(
  config: InternalAxiosRequestConfig,
  status: number,
  data: T,
  headers: Record<string, string> = {},
): AxiosResponse<T> {
  return {
    data,
    status,
    statusText: status >= 200 && status < 300 ? "OK" : "ERROR",
    headers,
    config,
  };
}

export function buildAxiosHttpError(
  config: InternalAxiosRequestConfig,
  status: number,
  data: unknown,
  headers: Record<string, string> = {},
): Error & {
  isAxiosError: boolean;
  config: InternalAxiosRequestConfig;
  response: AxiosResponse;
} {
  const response = buildAxiosResponse(config, status, data, headers);
  const error = new Error(`Request failed with status code ${status}`) as Error & {
    isAxiosError: boolean;
    config: InternalAxiosRequestConfig;
    response: AxiosResponse;
  };
  error.isAxiosError = true;
  error.config = config;
  error.response = response;
  return error;
}

export function buildAxiosNetworkError(
  config: InternalAxiosRequestConfig,
  message = "Network Error",
): Error & {
  isAxiosError: boolean;
  config: InternalAxiosRequestConfig;
} {
  const error = new Error(message) as Error & {
    isAxiosError: boolean;
    config: InternalAxiosRequestConfig;
  };
  error.isAxiosError = true;
  error.config = config;
  return error;
}

/**
 * Installs a shared deterministic adapter on both apiClient and authTransport, returning a cleanup restore fn.
 */
export function installMockAdapters(handler: MockHandler): () => void {
  const prevApiAdapter = apiClient.defaults.adapter;
  const prevAuthAdapter = authTransport.defaults.adapter;

  const adapter: AxiosAdapter = async (config) => handler(config);
  apiClient.defaults.adapter = adapter;
  authTransport.defaults.adapter = adapter;

  return () => {
    apiClient.defaults.adapter = prevApiAdapter;
    authTransport.defaults.adapter = prevAuthAdapter;
  };
}
