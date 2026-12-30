"use client";

import { useQuery } from "@tanstack/react-query";
import { useEffect } from "react";
import { ApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import { fetchAdminDashboardSummary } from "./admin-dashboard-api";
import type { AdminQueueLimit } from "./types";

export interface UseAdminDashboardSummaryOptions {
  userId: string | null;
  queueLimit: AdminQueueLimit;
  enabled: boolean;
  onForbidden?: () => void;
}

export function useAdminDashboardSummary({
  userId,
  queueLimit,
  enabled,
  onForbidden,
}: UseAdminDashboardSummaryOptions) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.dashboardSummary(effectiveUserId, queueLimit),
    queryFn: ({ signal }) => fetchAdminDashboardSummary(queueLimit, signal),
    enabled: Boolean(enabled && userId),
    staleTime: 30_000,
    gcTime: 2 * 60 * 1000,
    retry: false,
  });

  useEffect(() => {
    if (
      query.isError &&
      query.error instanceof ApiError &&
      query.error.status === 403
    ) {
      onForbidden?.();
    }
  }, [query.isError, query.error, onForbidden]);

  return query;
}
