"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useAuth } from "@/components/providers/AuthProvider";
import { queryKeys } from "@/lib/query-keys";
import {
  addManualShoppingListItem,
  createManualShoppingList,
  createMealPlan,
  deleteMealPlanEntry,
  deleteShoppingList,
  deleteShoppingListItem,
  fetchCurrentMealPlan,
  fetchMealPlanEntries,
  fetchMealPlans,
  fetchPublishedRecipesForPlannerPicker,
  fetchShoppingListDetail,
  fetchShoppingLists,
  generateShoppingListFromMealPlan,
  regenerateShoppingList,
  updateMealPlanEntry,
  updateShoppingListItem,
  upsertMealSlot,
} from "./planner-api";
import type {
  CreateManualShoppingListItemPayload,
  CreateMealPlanPayload,
  CreateShoppingListPayload,
  GenerateShoppingListFromMealPlanPayload,
  GenerateShoppingListOutcome,
  MealPlanEntryResponse,
  MealPlanSummaryResponse,
  RegenerateShoppingListPayload,
  ShoppingListDetailResponse,
  ShoppingListItemResponse,
  ShoppingListQueryParams,
  UpdateMealPlanEntryPayload,
  UpdateShoppingListItemPayload,
  UpsertMealSlotPayload,
} from "./types";

export function useMealPlansQuery(enabledOverride = true) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const userId = user?.id ?? null;

  return useQuery({
    queryKey: queryKeys.planner.mealPlans(userId ?? "anonymous"),
    queryFn: ({ signal }) => fetchMealPlans(signal),
    enabled: Boolean(enabledOverride && !isHydrating && isAuthenticated && userId),
    staleTime: 15_000,
  });
}

export function useCurrentMealPlanQuery(
  params?: { fromDate?: string; toDate?: string },
  enabledOverride = true,
) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const userId = user?.id ?? null;

  return useQuery({
    queryKey: queryKeys.planner.currentMealPlan(
      userId ?? "anonymous",
      params?.fromDate,
      params?.toDate,
    ),
    queryFn: ({ signal }) => fetchCurrentMealPlan(params, signal),
    enabled: Boolean(enabledOverride && !isHydrating && isAuthenticated && userId),
    staleTime: 15_000,
  });
}

export function useMealPlanEntriesQuery(
  planId: string | null | undefined,
  fromDate: string,
  toDate: string,
  enabledOverride = true,
) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const userId = user?.id ?? null;

  return useQuery({
    queryKey: queryKeys.planner.mealPlanEntries(
      userId ?? "anonymous",
      planId ?? "none",
      fromDate,
      toDate,
    ),
    queryFn: ({ signal }) =>
      fetchMealPlanEntries(planId!, fromDate, toDate, signal),
    enabled: Boolean(
      enabledOverride &&
        !isHydrating &&
        isAuthenticated &&
        userId &&
        planId &&
        fromDate &&
        toDate,
    ),
    staleTime: 15_000,
  });
}

export function useCreateMealPlanMutation() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<MealPlanSummaryResponse, Error, CreateMealPlanPayload>({
    mutationFn: (payload) => createMealPlan(payload),
    onSuccess: async () => {
      if (user?.id) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.planner.mealPlans(user.id),
        });
      }
    },
  });
}

export function useUpsertMealSlotMutation() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<
    MealPlanEntryResponse,
    Error,
    { planId: string; payload: UpsertMealSlotPayload }
  >({
    mutationFn: ({ planId, payload }) => upsertMealSlot(planId, payload),
    onSuccess: async () => {
      if (user?.id) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.planner.all(user.id),
        });
      }
    },
  });
}

export function useUpdateMealPlanEntryMutation() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<
    MealPlanEntryResponse,
    Error,
    { planId: string; entryId: string; payload: UpdateMealPlanEntryPayload }
  >({
    mutationFn: ({ planId, entryId, payload }) =>
      updateMealPlanEntry(planId, entryId, payload),
    onSuccess: async () => {
      if (user?.id) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.planner.all(user.id),
        });
      }
    },
  });
}

export function useDeleteMealPlanEntryMutation() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<void, Error, { planId: string; entryId: string }>({
    mutationFn: ({ planId, entryId }) => deleteMealPlanEntry(planId, entryId),
    onSuccess: async () => {
      if (user?.id) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.planner.all(user.id),
        });
      }
    },
  });
}

export function usePublishedRecipesForPlannerQuery(
  q?: string,
  enabled = true,
) {
  return useQuery({
    queryKey: queryKeys.planner.publishedRecipes(q),
    queryFn: ({ signal }) => fetchPublishedRecipesForPlannerPicker(q, signal),
    enabled,
    staleTime: 30_000,
  });
}

export function useShoppingListsQuery(
  params: ShoppingListQueryParams = {},
  enabledOverride = true,
) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const userId = user?.id ?? null;

  return useQuery({
    queryKey: queryKeys.planner.shoppingListPage(userId ?? "anonymous", {
      page: params.page ?? 0,
      size: params.size ?? 12,
      sort: params.sort ?? "createdAt,desc",
    }),
    queryFn: ({ signal }) => fetchShoppingLists(params, signal),
    enabled: Boolean(enabledOverride && !isHydrating && isAuthenticated && userId),
    staleTime: 10_000,
  });
}

export function useShoppingListDetailQuery(
  listId: string,
  enabledOverride = true,
) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const userId = user?.id ?? null;

  return useQuery({
    queryKey: queryKeys.planner.shoppingListDetail(
      userId ?? "anonymous",
      listId,
    ),
    queryFn: ({ signal }) => fetchShoppingListDetail(listId, signal),
    enabled: Boolean(
      enabledOverride && !isHydrating && isAuthenticated && userId && listId,
    ),
    staleTime: 10_000,
  });
}

export function useCreateManualShoppingListMutation() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<ShoppingListDetailResponse, Error, CreateShoppingListPayload>({
    mutationFn: (payload) => createManualShoppingList(payload),
    onSuccess: async (created) => {
      if (user?.id) {
        queryClient.setQueryData(
          queryKeys.planner.shoppingListDetail(user.id, created.id),
          created,
        );
        await queryClient.invalidateQueries({
          queryKey: queryKeys.planner.shoppingLists(user.id),
        });
      }
    },
  });
}

export function useGenerateShoppingListMutation() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<
    GenerateShoppingListOutcome,
    Error,
    GenerateShoppingListFromMealPlanPayload
  >({
    mutationFn: (payload) => generateShoppingListFromMealPlan(payload),
    onSuccess: async (outcome) => {
      if (user?.id) {
        queryClient.setQueryData(
          queryKeys.planner.shoppingListDetail(user.id, outcome.shoppingList.id),
          outcome.shoppingList,
        );
        await queryClient.invalidateQueries({
          queryKey: queryKeys.planner.shoppingLists(user.id),
        });
      }
    },
  });
}

export function useRegenerateShoppingListMutation(listId: string) {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<
    ShoppingListDetailResponse,
    Error,
    RegenerateShoppingListPayload | undefined
  >({
    mutationFn: (payload) => regenerateShoppingList(listId, payload),
    onSuccess: async (updated) => {
      if (user?.id) {
        queryClient.setQueryData(
          queryKeys.planner.shoppingListDetail(user.id, listId),
          updated,
        );
        await queryClient.invalidateQueries({
          queryKey: queryKeys.planner.shoppingLists(user.id),
        });
      }
    },
  });
}

export function useAddManualShoppingItemMutation(listId: string) {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<
    ShoppingListItemResponse,
    Error,
    CreateManualShoppingListItemPayload
  >({
    mutationFn: (payload) => addManualShoppingListItem(listId, payload),
    onSuccess: async () => {
      if (user?.id) {
        await Promise.all([
          queryClient.invalidateQueries({
            queryKey: queryKeys.planner.shoppingListDetail(user.id, listId),
          }),
          queryClient.invalidateQueries({
            queryKey: queryKeys.planner.shoppingLists(user.id),
          }),
        ]);
      }
    },
  });
}

export function useUpdateShoppingItemMutation(listId: string) {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<
    ShoppingListItemResponse,
    Error,
    { itemId: string; payload: UpdateShoppingListItemPayload }
  >({
    mutationFn: ({ itemId, payload }) =>
      updateShoppingListItem(listId, itemId, payload),
    onSuccess: async () => {
      if (user?.id) {
        await Promise.all([
          queryClient.invalidateQueries({
            queryKey: queryKeys.planner.shoppingListDetail(user.id, listId),
          }),
          queryClient.invalidateQueries({
            queryKey: queryKeys.planner.shoppingLists(user.id),
          }),
        ]);
      }
    },
  });
}

export function useDeleteShoppingItemMutation(listId: string) {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<void, Error, string>({
    mutationFn: (itemId) => deleteShoppingListItem(listId, itemId),
    onSuccess: async () => {
      if (user?.id) {
        await Promise.all([
          queryClient.invalidateQueries({
            queryKey: queryKeys.planner.shoppingListDetail(user.id, listId),
          }),
          queryClient.invalidateQueries({
            queryKey: queryKeys.planner.shoppingLists(user.id),
          }),
        ]);
      }
    },
  });
}

export function useDeleteShoppingListMutation() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<void, Error, string>({
    mutationFn: (listId) => deleteShoppingList(listId),
    onSuccess: async (_data, listId) => {
      if (user?.id) {
        queryClient.removeQueries({
          queryKey: queryKeys.planner.shoppingListDetail(user.id, listId),
        });
        await queryClient.invalidateQueries({
          queryKey: queryKeys.planner.shoppingLists(user.id),
        });
      }
    },
  });
}
