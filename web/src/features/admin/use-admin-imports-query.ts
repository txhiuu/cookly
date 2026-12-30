"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { ApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import {
  cancelRecipeImport,
  confirmRecipeImport,
  DEFAULT_ADMIN_IMPORT_PAGE_SIZE,
  DEFAULT_ADMIN_IMPORT_SORT,
  downloadImportTemplate,
  fetchImportBatchDetail,
  fetchImportBatches,
  previewRecipeImport,
} from "./admin-imports-api";
import type { AdminImportBatchListParams } from "./types";

function escalateIfForbidden(
  error: unknown,
  onForbidden?: () => void,
): void {
  if (error instanceof ApiError && error.status === 403) {
    onForbidden?.();
  }
}

export function useAdminImportBatchesQuery({
  userId,
  params,
  enabled,
  onForbidden,
}: {
  userId: string | null;
  params: AdminImportBatchListParams;
  enabled: boolean;
  onForbidden?: () => void;
}) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.importList(effectiveUserId, {
      status: params.status ?? null,
      page: params.page ?? 0,
      size: params.size ?? DEFAULT_ADMIN_IMPORT_PAGE_SIZE,
      sort: params.sort ?? DEFAULT_ADMIN_IMPORT_SORT,
    }),
    queryFn: ({ signal }) => fetchImportBatches(params, signal),
    enabled: Boolean(enabled && userId),
    staleTime: 10_000,
    gcTime: 2 * 60 * 1000,
    retry: false,
    placeholderData: (previousData) => previousData,
  });

  useEffect(() => {
    if (query.isError) {
      escalateIfForbidden(query.error, onForbidden);
    }
  }, [query.isError, query.error, onForbidden]);

  return query;
}

export function useAdminImportBatchDetailQuery({
  userId,
  batchId,
  enabled,
  onForbidden,
}: {
  userId: string | null;
  batchId: string | null;
  enabled: boolean;
  onForbidden?: () => void;
}) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.importDetail(
      effectiveUserId,
      batchId ?? "none",
    ),
    queryFn: ({ signal }) => fetchImportBatchDetail(batchId!, signal),
    enabled: Boolean(enabled && userId && batchId),
    staleTime: 0,
    gcTime: 2 * 60 * 1000,
    retry: false,
    refetchInterval: (q) =>
      q.state.data?.status === "CONFIRMING" ? 3_000 : false,
  });

  useEffect(() => {
    if (query.isError) {
      escalateIfForbidden(query.error, onForbidden);
    }
  }, [query.isError, query.error, onForbidden]);

  return query;
}

export function useDownloadImportTemplateMutation({
  onForbidden,
}: {
  onForbidden?: () => void;
} = {}) {
  return useMutation({
    mutationFn: () => downloadImportTemplate(),
    retry: false,
    onError: (error) => {
      escalateIfForbidden(error, onForbidden);
    },
  });
}

export function usePreviewRecipeImportMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({
      file,
      onUploadProgress,
    }: {
      file: File;
      onUploadProgress?: (percent: number) => void;
    }) => previewRecipeImport(file, { onUploadProgress }),
    retry: false,
    onSuccess: (detail) => {
      queryClient.setQueryData(
        queryKeys.admin.importDetail(userId, detail.batchId),
        detail,
      );
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.imports(userId),
      });
    },
    onError: (error) => {
      escalateIfForbidden(error, onForbidden);
    },
  });
}

export function useConfirmRecipeImportMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (batchId: string) => confirmRecipeImport(batchId),
    retry: false,
    onSuccess: (result) => {
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.importDetail(userId, result.batchId),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.imports(userId),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.recipes(userId),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.dashboard(),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.recipes.all,
      });
    },
    onError: (error, batchId) => {
      escalateIfForbidden(error, onForbidden);
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.importDetail(userId, batchId),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.imports(userId),
      });
    },
  });
}

export function useCancelRecipeImportMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (batchId: string) => cancelRecipeImport(batchId),
    retry: false,
    onSuccess: (detail) => {
      queryClient.setQueryData(
        queryKeys.admin.importDetail(userId, detail.batchId),
        detail,
      );
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.imports(userId),
      });
    },
    onError: (error, batchId) => {
      escalateIfForbidden(error, onForbidden);
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.importDetail(userId, batchId),
      });
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.imports(userId),
      });
    },
  });
}
