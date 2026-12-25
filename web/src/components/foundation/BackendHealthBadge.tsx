"use client";

import { useQuery } from "@tanstack/react-query";
import axios from "axios";
import { fetchBackendHealth, type ApiResponse, type HealthStatusPayload } from "@/lib/api-client";
import { env } from "@/lib/env";

export function BackendHealthBadge() {
  const { data, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ["backend-health"],
    queryFn: fetchBackendHealth,
    retry: false,
  });

  let healthPayload: HealthStatusPayload | undefined = data?.data;
  if (!healthPayload && isError && axios.isAxiosError<ApiResponse<HealthStatusPayload>>(error)) {
    healthPayload = error.response?.data?.data;
  }

  const isFullyHealthy = data?.data?.status === "UP" && data?.data?.database === "UP";
  const degradedPayload =
    !isFullyHealthy && healthPayload && healthPayload.database !== "UP"
      ? healthPayload
      : undefined;

  return (
    <div className="rounded-2xl border border-border-subtle bg-surface p-5 shadow-soft">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <p className="text-xs font-semibold uppercase tracking-wider text-text-secondary">
            API &amp; Database Connectivity
          </p>
          <p className="mt-1 text-sm text-text-secondary">
            Endpoint: <code className="text-text-primary">{env.apiBaseUrl}/health</code>
          </p>
        </div>

        <button
          type="button"
          onClick={() => void refetch()}
          disabled={isFetching}
          className="rounded-xl bg-secondary px-4 py-2 text-xs font-semibold text-white transition-colors hover:bg-secondary-hover disabled:opacity-60"
        >
          {isFetching ? "Đang kiểm tra..." : "Kiểm tra lại"}
        </button>
      </div>

      <div className="mt-4 flex flex-wrap gap-3 text-sm">
        {isLoading ? (
          <span className="rounded-full bg-butter-tint px-3 py-1 text-text-primary">
            Đang kết nối tới Backend...
          </span>
        ) : isFullyHealthy ? (
          <>
            <span className="rounded-full bg-sage-tint px-3 py-1 font-medium text-primary">
              Backend: {data.data.status}
            </span>
            <span className="rounded-full bg-sage-tint px-3 py-1 font-medium text-primary">
              PostgreSQL: {data.data.database}
            </span>
            <span className="rounded-full bg-butter-tint px-3 py-1 text-text-primary">
              Profile: {data.data.activeProfile}
            </span>
          </>
        ) : degradedPayload ? (
          <>
            <span className="rounded-full bg-sage-tint px-3 py-1 font-medium text-primary">
              Backend: {degradedPayload.status}
            </span>
            <span className="rounded-full bg-butter-tint px-3 py-1 font-medium text-text-primary">
              PostgreSQL: {degradedPayload.database}
            </span>
          </>
        ) : (
          <span className="rounded-full bg-butter-tint px-3 py-1 text-text-primary">
            Chưa kết nối được Backend REST API (khởi chạy Backend tại cổng 8080 để kiểm chứng trực tiếp)
          </span>
        )}
      </div>
    </div>
  );
}
