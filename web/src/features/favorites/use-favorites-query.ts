"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useAuth } from "@/components/providers/AuthProvider";
import { queryKeys } from "@/lib/query-keys";
import { addFavorite, fetchFavorites, removeFavorite } from "./favorites-api";
import type {
  FavoritesListQueryParams,
  FavoriteToggleResponse,
} from "./types";

export function useFavoritesListQuery(
  params: FavoritesListQueryParams = {},
  enabledOverride = true,
) {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const userId = user?.id ?? null;

  return useQuery({
    queryKey: queryKeys.favorites.list(userId ?? "anonymous", { ...params }),
    queryFn: ({ signal }) => fetchFavorites(params, signal),
    enabled: Boolean(enabledOverride && !isHydrating && isAuthenticated && userId),
  });
}

export interface ToggleFavoriteMutationVariables {
  recipeId: string;
  nextFavorited: boolean;
}

export function useToggleFavoriteMutation() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  return useMutation<
    FavoriteToggleResponse,
    Error,
    ToggleFavoriteMutationVariables
  >({
    mutationFn: ({ recipeId, nextFavorited }) =>
      nextFavorited ? addFavorite(recipeId) : removeFavorite(recipeId),
    onSuccess: async () => {
      if (user?.id) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.favorites.all(user.id),
        });
      }
      await queryClient.invalidateQueries({
        queryKey: queryKeys.recipes.all,
      });
    },
  });
}
