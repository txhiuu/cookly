import axios from "axios";
import { env } from "./env";

export interface PageMeta {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
}

export interface ApiResponse<T> {
  success: boolean;
  timestamp: string;
  message: string;
  data: T;
  meta?: PageMeta;
}

export interface HealthStatusPayload {
  status: string;
  service: string;
  database: string;
  activeProfile: string;
}

export const apiClient = axios.create({
  baseURL: env.apiBaseUrl,
  timeout: 10_000,
  headers: {
    "Content-Type": "application/json",
    Accept: "application/json",
  },
});

export async function fetchBackendHealth(): Promise<ApiResponse<HealthStatusPayload>> {
  const response = await apiClient.get<ApiResponse<HealthStatusPayload>>("/health");
  return response.data;
}
