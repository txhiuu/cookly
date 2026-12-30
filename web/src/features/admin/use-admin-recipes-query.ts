"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { ApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import {
  archiveAdminRecipe,
  createAdminRecipe,
  DEFAULT_ADMIN_MODERATION_LOG_PAGE_SIZE,
  DEFAULT_ADMIN_RECIPE_PAGE_SIZE,
  DEFAULT_ADMIN_RECIPE_SORT,
  fetchAdminRecipeById,
  fetchAdminRecipeByIdWithEtag,
  fetchAdminRecipeModerationLogs,
  fetchAdminRecipes,
  publishAdminRecipe,
  rejectAdminRecipe,
  restoreAdminRecipe,
  unarchiveAdminRecipe,
  updateAdminRecipe,
} from "./admin-recipes-api";
import type {
  AdminCreateRecipePayload,
  AdminModerationLogListParams,
  AdminRecipeDetailResponse,
  AdminRecipeListParams,
  AdminRejectRecipePayload,
  AdminUpdateRecipePayload,
} from "./types";

function escalateIfForbidden(
  error: unknown,
  onForbidden?: () => void,
): void {
  if (error instanceof ApiError && error.status === 403) {
    onForbidden?.();
  }
}

export interface UseAdminRecipesQueryOptions {
  userId: string | null;
  params: AdminRecipeListParams;
  enabled: boolean;
  onForbidden?: () => void;
}

export function useAdminRecipesQuery({
  userId,
  params,
  enabled,
  onForbidden,
}: UseAdminRecipesQueryOptions) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.recipeList(effectiveUserId, {
      q: params.q ?? "",
      status: params.status ?? null,
      sourceType: params.sourceType ?? null,
      category: params.category ?? null,
      difficulty: params.difficulty ?? null,
      maxCookTime: params.maxCookTime ?? null,
      maxCalories: params.maxCalories ?? null,
      tag: params.tag ?? null,
      authorId: params.authorId ?? null,
      includeDeleted: Boolean(params.includeDeleted),
      page: params.page ?? 0,
      size: params.size ?? DEFAULT_ADMIN_RECIPE_PAGE_SIZE,
      sort: params.sort ?? DEFAULT_ADMIN_RECIPE_SORT,
    }),
    queryFn: ({ signal }) => fetchAdminRecipes(params, signal),
    enabled: Boolean(enabled && userId),
    staleTime: 15_000,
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

export function useAdminRecipeDetailQuery({
  userId,
  recipeId,
  enabled,
  onForbidden,
}: {
  userId: string | null;
  recipeId: string | null;
  enabled: boolean;
  onForbidden?: () => void;
}) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.recipeDetail(effectiveUserId, recipeId ?? "none"),
    queryFn: ({ signal }) => fetchAdminRecipeById(recipeId!, signal),
    enabled: Boolean(enabled && userId && recipeId),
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

export function useAdminRecipeDetailWithEtagQuery({
  userId,
  recipeId,
  enabled,
  onForbidden,
}: {
  userId: string | null;
  recipeId: string | null;
  enabled: boolean;
  onForbidden?: () => void;
}) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.recipeDetailWithEtag(
      effectiveUserId,
      recipeId ?? "none",
    ),
    queryFn: ({ signal }) => fetchAdminRecipeByIdWithEtag(recipeId!, signal),
    enabled: Boolean(enabled && userId && recipeId),
    staleTime: 0,
    gcTime: 2 * 60 * 1000,
    retry: false,
  });

  useEffect(() => {
    if (query.isError) {
      escalateIfForbidden(query.error, onForbidden);
    }
  }, [query.isError, query.error, onForbidden]);

  return query;
}

export function useAdminRecipeModerationLogsQuery({
  userId,
  recipeId,
  params = {},
  enabled,
  onForbidden,
}: {
  userId: string | null;
  recipeId: string | null;
  params?: AdminModerationLogListParams;
  enabled: boolean;
  onForbidden?: () => void;
}) {
  const effectiveUserId = userId ?? "anonymous";
  const page = params.page ?? 0;
  const size = params.size ?? DEFAULT_ADMIN_MODERATION_LOG_PAGE_SIZE;

  const query = useQuery({
    queryKey: queryKeys.admin.recipeModerationLogs(
      effectiveUserId,
      recipeId ?? "none",
      { page, size },
    ),
    queryFn: ({ signal }) =>
      fetchAdminRecipeModerationLogs(recipeId!, { page, size }, signal),
    enabled: Boolean(enabled && userId && recipeId),
    staleTime: 10_000,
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

function useInvalidateAdminRecipeCaches(userId: string) {
  const queryClient = useQueryClient();
  return (savedDetail?: AdminRecipeDetailResponse, savedEtag?: string | null) => {
    if (savedDetail?.id) {
      queryClient.setQueryData(
        queryKeys.admin.recipeDetail(userId, savedDetail.id),
        savedDetail,
      );
      if (savedEtag !== undefined) {
        queryClient.setQueryData(
          queryKeys.admin.recipeDetailWithEtag(userId, savedDetail.id),
          { recipe: savedDetail, etag: savedEtag },
        );
      }
    }
    void queryClient.invalidateQueries({
      queryKey: queryKeys.admin.recipes(userId),
    });
    void queryClient.invalidateQueries({
      queryKey: queryKeys.admin.dashboard(),
    });
    void queryClient.invalidateQueries({
      queryKey: queryKeys.recipes.all,
    });
  };
}

export function useCreateAdminRecipeMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateRecipeCaches = useInvalidateAdminRecipeCaches(userId);

  return useMutation({
    mutationFn: (payload: AdminCreateRecipePayload) => createAdminRecipe(payload),
    onSuccess: (saved) => invalidateRecipeCaches(saved),
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useUpdateAdminRecipeMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateRecipeCaches = useInvalidateAdminRecipeCaches(userId);

  return useMutation({
    mutationFn: ({
      id,
      payload,
    }: {
      id: string;
      payload: AdminUpdateRecipePayload;
    }) => updateAdminRecipe(id, payload),
    onSuccess: (saved) => invalidateRecipeCaches(saved),
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useArchiveAdminRecipeMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateRecipeCaches = useInvalidateAdminRecipeCaches(userId);

  return useMutation({
    mutationFn: (id: string) => archiveAdminRecipe(id),
    onSuccess: (updated) => invalidateRecipeCaches(updated),
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useUnarchiveAdminRecipeMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateRecipeCaches = useInvalidateAdminRecipeCaches(userId);

  return useMutation({
    mutationFn: (id: string) => unarchiveAdminRecipe(id),
    onSuccess: (updated) => invalidateRecipeCaches(updated),
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useRestoreAdminRecipeMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateRecipeCaches = useInvalidateAdminRecipeCaches(userId);

  return useMutation({
    mutationFn: (id: string) => restoreAdminRecipe(id),
    onSuccess: (updated) => invalidateRecipeCaches(updated),
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function usePublishAdminRecipeMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateRecipeCaches = useInvalidateAdminRecipeCaches(userId);

  return useMutation({
    mutationFn: ({
      id,
      ifMatch,
    }: {
      id: string;
      ifMatch?: string | null;
    }) => publishAdminRecipe(id, ifMatch),
    onSuccess: (result) => invalidateRecipeCaches(result.recipe, result.etag),
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}

export function useRejectAdminRecipeMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const invalidateRecipeCaches = useInvalidateAdminRecipeCaches(userId);

  return useMutation({
    mutationFn: ({
      id,
      ifMatch,
      payload,
    }: {
      id: string;
      ifMatch?: string | null;
      payload: AdminRejectRecipePayload;
    }) => rejectAdminRecipe(id, ifMatch, payload),
    onSuccess: (result) => invalidateRecipeCaches(result.recipe, result.etag),
    onError: (error) => escalateIfForbidden(error, onForbidden),
  });
}
