"use client";

import { useQuery } from "@tanstack/react-query";
import axios from "axios";
import { Button } from "@/components/ui/button";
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
    <div className="rounded-[var(--radius-card)] border border-border bg-surface p-5 shadow-soft">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <p className="typo-section text-text-muted">
            API &amp; Database Connectivity
          </p>
          <p className="mt-1 text-sm text-text-muted">
            Endpoint:{" "}
            <code className="break-all text-text-primary">
              {env.apiBaseUrl}/health
            </code>
          </p>
        </div>

        <Button
          variant="secondary"
          size="sm"
          onClick={() => void refetch()}
          isLoading={isFetching}
          loadingLabel="Đang kiểm tra..."
        >
          Kiểm tra lại
        </Button>
      </div>

      <div className="mt-4 flex flex-wrap gap-3 text-sm">
        {isLoading ? (
          <span className="rounded-full bg-butter-tint px-3 py-1 text-on-butter">
            Đang kết nối tới Backend...
          </span>
        ) : isFullyHealthy ? (
          <>
            <span className="rounded-full bg-sage-tint px-3 py-1 font-medium text-sage-ink">
              Backend: {data.data.status}
            </span>
            <span className="rounded-full bg-sage-tint px-3 py-1 font-medium text-sage-ink">
              PostgreSQL: {data.data.database}
            </span>
            <span className="rounded-full bg-butter-tint px-3 py-1 text-on-butter">
              Profile: {data.data.activeProfile}
            </span>
          </>
        ) : degradedPayload ? (
          <>
            <span className="rounded-full bg-sage-tint px-3 py-1 font-medium text-sage-ink">
              Backend: {degradedPayload.status}
            </span>
            <span className="rounded-full bg-butter-tint px-3 py-1 font-medium text-on-butter">
              PostgreSQL: {degradedPayload.database}
            </span>
          </>
        ) : (
          <span className="rounded-full bg-butter-tint px-3 py-1 text-on-butter">
            Chưa kết nối được Backend REST API (khởi chạy Backend tại cổng 8080 để kiểm chứng trực tiếp)
          </span>
        )}
      </div>
    </div>
  );
}
