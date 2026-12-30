"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { ApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import {
  createAdminCategory,
  fetchAdminCategories,
  fetchAdminCategoryById,
  softDeleteAdminCategory,
  updateAdminCategory,
  updateAdminCategoryStatus,
} from "./admin-categories-api";
import type {
  AdminCategoryListParams,
  AdminCategoryUpsertPayload,
} from "./types";

function escalateIfForbidden(
  error: unknown,
  onForbidden?: () => void,
): void {
  if (error instanceof ApiError && error.status === 403) {
    onForbidden?.();
  }
}

export interface UseAdminCategoriesQueryOptions {
  userId: string | null;
  params: AdminCategoryListParams;
  enabled: boolean;
  onForbidden?: () => void;
}

export function useAdminCategoriesQuery({
  userId,
  params,
  enabled,
  onForbidden,
}: UseAdminCategoriesQueryOptions) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.categoryList(effectiveUserId, {
      q: params.q ?? "",
      active: params.active ?? null,
      page: params.page ?? 0,
      size: params.size ?? 10,
      sort: params.sort ?? "sortOrder,asc",
    }),
    queryFn: ({ signal }) => fetchAdminCategories(params, signal),
    enabled: Boolean(enabled && userId),
    staleTime: 20_000,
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

export function useAdminCategoryDetailQuery({
  userId,
  categoryId,
  enabled,
  onForbidden,
}: {
  userId: string | null;
  categoryId: string | null;
  enabled: boolean;
  onForbidden?: () => void;
}) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.categoryDetail(
      effectiveUserId,
      categoryId ?? "none",
    ),
    queryFn: ({ signal }) => fetchAdminCategoryById(categoryId!, signal),
    enabled: Boolean(enabled && userId && categoryId),
    staleTime: 10_000,
    retry: false,
  });

  useEffect(() => {
    if (query.isError) {
      escalateIfForbidden(query.error, onForbidden);
    }
  }, [query.isError, query.error, onForbidden]);

  return query;
}

function useInvalidateAdminCatalogCaches(userId: string) {
  const queryClient = useQueryClient();
  return () => {
    void queryClient.invalidateQueries({
      queryKey: queryKeys.admin.categories(userId),
    });
    void queryClient.invalidateQueries({
      queryKey: queryKeys.admin.dashboard(),
    });
    void queryClient.invalidateQueries({
      queryKey: queryKeys.catalog.all,
    });
  };
}

export function useCreateAdminCategoryMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateCatalog = useInvalidateAdminCatalogCaches(userId);

  return useMutation({
    mutationFn: (payload: AdminCategoryUpsertPayload) =>
      createAdminCategory(payload),
    onSuccess: () => {
      invalidateCatalog();
    },
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useUpdateAdminCategoryMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateCatalog = useInvalidateAdminCatalogCaches(userId);

  return useMutation({
    mutationFn: ({
      id,
      payload,
    }: {
      id: string;
      payload: AdminCategoryUpsertPayload;
    }) => updateAdminCategory(id, payload),
    onSuccess: () => {
      invalidateCatalog();
    },
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useToggleAdminCategoryStatusMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateCatalog = useInvalidateAdminCatalogCaches(userId);

  return useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) =>
      updateAdminCategoryStatus(id, active),
    onSuccess: () => {
      invalidateCatalog();
    },
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useSoftDeleteAdminCategoryMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateCatalog = useInvalidateAdminCatalogCaches(userId);

  return useMutation({
    mutationFn: (id: string) => softDeleteAdminCategory(id),
    onSuccess: () => {
      invalidateCatalog();
    },
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}
