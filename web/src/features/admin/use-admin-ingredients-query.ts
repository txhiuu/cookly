"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { ApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import {
  DEFAULT_ADMIN_INGREDIENT_PAGE_SIZE,
  DEFAULT_ADMIN_INGREDIENT_SORT,
  createAdminIngredient,
  fetchAdminIngredientById,
  fetchAdminIngredients,
  softDeleteAdminIngredient,
  updateAdminIngredient,
  updateAdminIngredientStatus,
} from "./admin-ingredients-api";
import { isIngredientPgTrgmMode } from "./admin-ingredient-schemas";
import type {
  AdminIngredientListParams,
  AdminIngredientUpsertPayload,
} from "./types";

function escalateIfForbidden(
  error: unknown,
  onForbidden?: () => void,
): void {
  if (error instanceof ApiError && error.status === 403) {
    onForbidden?.();
  }
}

export interface UseAdminIngredientsQueryOptions {
  userId: string | null;
  params: AdminIngredientListParams;
  enabled: boolean;
  onForbidden?: () => void;
}

export function useAdminIngredientsQuery({
  userId,
  params,
  enabled,
  onForbidden,
}: UseAdminIngredientsQueryOptions) {
  const effectiveUserId = userId ?? "anonymous";
  const effectiveQuery = params.q ?? "";
  const effectiveActive = params.active ?? null;
  const pgTrgmMode = isIngredientPgTrgmMode(effectiveQuery, effectiveActive);
  const sortModeKey = pgTrgmMode
    ? "pg_trgm"
    : (params.sort ?? DEFAULT_ADMIN_INGREDIENT_SORT);

  const query = useQuery({
    queryKey: queryKeys.admin.ingredientList(effectiveUserId, {
      q: effectiveQuery,
      ingredientGroup: params.ingredientGroup ?? "",
      active: effectiveActive,
      page: params.page ?? 0,
      size: params.size ?? DEFAULT_ADMIN_INGREDIENT_PAGE_SIZE,
      sortMode: sortModeKey,
    }),
    queryFn: ({ signal }) => fetchAdminIngredients(params, signal),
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

export function useAdminIngredientDetailQuery({
  userId,
  ingredientId,
  enabled,
  onForbidden,
}: {
  userId: string | null;
  ingredientId: string | null;
  enabled: boolean;
  onForbidden?: () => void;
}) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.ingredientDetail(
      effectiveUserId,
      ingredientId ?? "none",
    ),
    queryFn: ({ signal }) => fetchAdminIngredientById(ingredientId!, signal),
    enabled: Boolean(enabled && userId && ingredientId),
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

function useInvalidateAdminIngredientCaches(userId: string) {
  const queryClient = useQueryClient();
  return (ingredientId?: string) => {
    void queryClient.invalidateQueries({
      queryKey: queryKeys.admin.ingredients(userId),
    });
    if (ingredientId) {
      void queryClient.invalidateQueries({
        queryKey: queryKeys.admin.ingredientDetail(userId, ingredientId),
      });
    }
    void queryClient.invalidateQueries({
      queryKey: queryKeys.admin.dashboard(),
    });
    void queryClient.invalidateQueries({
      queryKey: queryKeys.catalog.all,
    });
  };
}

export function useCreateAdminIngredientMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateIngredients = useInvalidateAdminIngredientCaches(userId);

  return useMutation({
    mutationFn: (payload: AdminIngredientUpsertPayload) =>
      createAdminIngredient(payload),
    onSuccess: () => {
      invalidateIngredients();
    },
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useUpdateAdminIngredientMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateIngredients = useInvalidateAdminIngredientCaches(userId);

  return useMutation({
    mutationFn: ({
      id,
      payload,
    }: {
      id: string;
      payload: AdminIngredientUpsertPayload;
    }) => updateAdminIngredient(id, payload),
    onSuccess: (updated) => {
      invalidateIngredients(updated.id);
    },
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useToggleAdminIngredientStatusMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateIngredients = useInvalidateAdminIngredientCaches(userId);

  return useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) =>
      updateAdminIngredientStatus(id, active),
    onSuccess: (updated) => {
      invalidateIngredients(updated.id);
    },
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useSoftDeleteAdminIngredientMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateIngredients = useInvalidateAdminIngredientCaches(userId);

  return useMutation({
    mutationFn: (id: string) => softDeleteAdminIngredient(id),
    onSuccess: (_, id) => {
      invalidateIngredients(id);
    },
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}
