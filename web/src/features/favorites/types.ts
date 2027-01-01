import type { RecipeSummaryResponse } from "@/features/recipes/types";
import type { PageMeta } from "@/types/api";

export type FavoriteSortOption = "createdAt,desc" | "createdAt,asc";

export interface FavoriteRecipeItemResponse {
  favoriteId: string;
  favoritedAt: string;
  recipeAvailable: boolean;
  recipe: RecipeSummaryResponse;
}

export interface FavoriteToggleResponse {
  recipeId: string;
  favorited: boolean;
  favoriteCount: number;
}

export interface FavoritesListQueryParams {
  page?: number;
  size?: number;
  includeUnavailable?: boolean;
  sort?: FavoriteSortOption;
}

export interface FavoritesListResult {
  items: FavoriteRecipeItemResponse[];
  meta: PageMeta;
}
