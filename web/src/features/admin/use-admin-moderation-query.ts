import { useEffect } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";

function isForbiddenError(error: unknown): boolean {
  const apiError = normalizeApiError(error);
  return (
    apiError.status === 403 ||
    apiError.errorCode === BACKEND_ERROR_CODES.FORBIDDEN
  );
}
import {
  DEFAULT_ADMIN_REPORT_PAGE_SIZE,
  DEFAULT_ADMIN_REPORT_SORT,
  fetchAdminModerationReportDetailWithEtag,
  fetchAdminModerationReports,
  fetchAdminModerationReviewDetailWithEtag,
  fetchAdminReviewModerationLogs,
  moderateAdminReport,
  restoreAdminModeratedReview,
} from "./admin-moderation-api";
import type {
  AdminModerateReportPayload,
  AdminModerationReportListParams,
  AdminRestoreReviewPayload,
} from "./types";

function useForbiddenHandler(error: unknown, onForbidden?: () => void) {
  useEffect(() => {
    if (error && isForbiddenError(error)) {
      onForbidden?.();
    }
  }, [error, onForbidden]);
}

export function useAdminModerationReportsQuery(options: {
  userId: string;
  params?: AdminModerationReportListParams;
  enabled?: boolean;
  onForbidden?: () => void;
}) {
  const normalizedParams = {
    status: options.params?.status ?? null,
    targetType: options.params?.targetType ?? null,
    reasonType: options.params?.reasonType ?? null,
    page: options.params?.page ?? 0,
    size: options.params?.size ?? DEFAULT_ADMIN_REPORT_PAGE_SIZE,
    sort: options.params?.sort ?? DEFAULT_ADMIN_REPORT_SORT,
  };

  const query = useQuery({
    queryKey: queryKeys.admin.moderationReportList(
      options.userId,
      normalizedParams,
    ),
    queryFn: ({ signal }) => fetchAdminModerationReports(normalizedParams, signal),
    enabled: Boolean(options.userId) && (options.enabled ?? true),
    staleTime: 10_000,
    retry: (failureCount, error) =>
      isForbiddenError(error) ? false : failureCount < 1,
  });

  useForbiddenHandler(query.error, options.onForbidden);
  return query;
}

export function useAdminModerationReportDetailWithEtagQuery(options: {
  userId: string;
  reportId: string;
  enabled?: boolean;
  onForbidden?: () => void;
}) {
  const query = useQuery({
    queryKey: queryKeys.admin.moderationReportDetailWithEtag(
      options.userId,
      options.reportId,
    ),
    queryFn: ({ signal }) =>
      fetchAdminModerationReportDetailWithEtag(options.reportId, signal),
    enabled:
      Boolean(options.userId) &&
      Boolean(options.reportId) &&
      (options.enabled ?? true),
    staleTime: 0,
    retry: (failureCount, error) =>
      isForbiddenError(error) ? false : failureCount < 1,
  });

  useForbiddenHandler(query.error, options.onForbidden);
  return query;
}

export function useModerateAdminReportMutation(options: {
  userId: string;
  onForbidden?: () => void;
}) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: {
      reportId: string;
      ifMatch: string | null | undefined;
      payload: AdminModerateReportPayload;
    }) => moderateAdminReport(input.reportId, input.ifMatch, input.payload),
    onSuccess: async (result) => {
      queryClient.setQueryData(
        queryKeys.admin.moderationReportDetailWithEtag(
          options.userId,
          result.report.id,
        ),
        result,
      );
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: queryKeys.admin.moderationReports(options.userId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.admin.dashboard(),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.recipes.all,
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.reviews.all,
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.comments.all,
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.all,
        }),
      ]);
      if (result.report.targetType === "REVIEW") {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.admin.moderationReviewDetailWithEtag(
            options.userId,
            result.report.targetId,
          ),
        });
      }
    },
    onError: (error) => {
      if (isForbiddenError(error)) {
        options.onForbidden?.();
      }
    },
  });
}

export function useAdminReviewDetailWithEtagQuery(options: {
  userId: string;
  reviewId: string;
  enabled?: boolean;
  onForbidden?: () => void;
}) {
  const query = useQuery({
    queryKey: queryKeys.admin.moderationReviewDetailWithEtag(
      options.userId,
      options.reviewId,
    ),
    queryFn: ({ signal }) =>
      fetchAdminModerationReviewDetailWithEtag(options.reviewId, signal),
    enabled:
      Boolean(options.userId) &&
      Boolean(options.reviewId) &&
      (options.enabled ?? true),
    staleTime: 0,
    retry: (failureCount, error) =>
      isForbiddenError(error) ? false : failureCount < 1,
  });

  useForbiddenHandler(query.error, options.onForbidden);
  return query;
}

export function useAdminReviewModerationLogsQuery(options: {
  userId: string;
  reviewId: string;
  params?: { page?: number; size?: number };
  enabled?: boolean;
  onForbidden?: () => void;
}) {
  const normalizedParams = {
    page: options.params?.page ?? 0,
    size: options.params?.size ?? 20,
  };

  const query = useQuery({
    queryKey: queryKeys.admin.moderationReviewLogs(
      options.userId,
      options.reviewId,
      normalizedParams,
    ),
    queryFn: ({ signal }) =>
      fetchAdminReviewModerationLogs(
        options.reviewId,
        normalizedParams,
        signal,
      ),
    enabled:
      Boolean(options.userId) &&
      Boolean(options.reviewId) &&
      (options.enabled ?? true),
    staleTime: 10_000,
    retry: (failureCount, error) =>
      isForbiddenError(error) ? false : failureCount < 1,
  });

  useForbiddenHandler(query.error, options.onForbidden);
  return query;
}

export function useRestoreAdminReviewMutation(options: {
  userId: string;
  reviewId: string;
  onForbidden?: () => void;
}) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: {
      ifMatch: string | null | undefined;
      payload?: AdminRestoreReviewPayload;
    }) =>
      restoreAdminModeratedReview(
        options.reviewId,
        input.ifMatch,
        input.payload,
      ),
    onSuccess: async (result) => {
      queryClient.setQueryData(
        queryKeys.admin.moderationReviewDetailWithEtag(
          options.userId,
          result.review.id,
        ),
        result,
      );
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: queryKeys.admin.moderationReviewLogs(
            options.userId,
            result.review.id,
            { page: 0, size: 20 },
          ),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.admin.moderationReports(options.userId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.reviews.byRecipe(result.review.recipeId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.recipes.detail(result.review.recipeId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.recipes.all,
        }),
      ]);
    },
    onError: (error) => {
      if (isForbiddenError(error)) {
        options.onForbidden?.();
      }
    },
  });
}
