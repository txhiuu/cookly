"use client";

import { useQuery } from "@tanstack/react-query";
import { fetchRecipeCookingMode } from "@/features/recipes/public-recipes-api";
import type { CookingModeResponse } from "@/features/recipes/types";
import { queryKeys } from "@/lib/query-keys";

export function useRecipeCookingModeQuery(
  recipeId: string,
  initialData: CookingModeResponse,
) {
  return useQuery({
    queryKey: queryKeys.recipes.cookingMode(recipeId),
    queryFn: async () => {
      const result = await fetchRecipeCookingMode(recipeId);
      if (!result.ok || !result.cookingMode) {
        throw new Error(
          result.errorMessage ?? "Không thể tải dữ liệu chế độ nấu.",
        );
      }
      return result.cookingMode;
    },
    initialData,
    staleTime: 60_000,
    retry: 1,
  });
}
