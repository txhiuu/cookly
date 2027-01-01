import { apiClient } from "@/lib/api-client";
import type { ApiResponse, PageMeta } from "@/types/api";

export interface IngredientSummaryResponse {
  id: string;
  code: string;
  name: string;
  ingredientGroup: string | null;
  defaultUnit: string | null;
  allowedUnits: string[];
  imageUrl: string | null;
  aliases?: string[];
}

export interface SearchIngredientsParams {
  q?: string;
  ingredientGroup?: string;
  page?: number;
  size?: number;
  signal?: AbortSignal;
}

export interface SearchIngredientsResult {
  items: IngredientSummaryResponse[];
  meta: PageMeta | null;
}

export const MIN_INGREDIENT_QUERY_LENGTH = 2;
export const MAX_INGREDIENT_QUERY_LENGTH = 100;
export const MAX_INGREDIENT_PAGE_SIZE = 50;

/**
 * Queries public standardized ingredients (`GET /api/v1/ingredients`).
 * Omits `q` when empty or guards 1-character inputs client-side to satisfy Backend 2..100 char bounds.
 */
export async function searchPublicIngredients(
  params: SearchIngredientsParams = {},
): Promise<SearchIngredientsResult> {
  const searchParams = new URLSearchParams();
  const trimmedQ = typeof params.q === "string" ? params.q.trim() : "";

  if (trimmedQ.length >= MIN_INGREDIENT_QUERY_LENGTH) {
    searchParams.set("q", trimmedQ.slice(0, MAX_INGREDIENT_QUERY_LENGTH));
  } else if (trimmedQ.length === 0) {
    searchParams.set("sort", "name,asc");
  } else {
    return { items: [], meta: null };
  }

  if (params.ingredientGroup?.trim()) {
    searchParams.set("ingredientGroup", params.ingredientGroup.trim());
  }

  const page =
    typeof params.page === "number" &&
    Number.isInteger(params.page) &&
    params.page >= 0
      ? params.page
      : 0;
  const size =
    typeof params.size === "number" &&
    Number.isInteger(params.size) &&
    params.size >= 1 &&
    params.size <= MAX_INGREDIENT_PAGE_SIZE
      ? params.size
      : 20;

  searchParams.set("page", String(page));
  searchParams.set("size", String(size));

  const response = await apiClient.get<ApiResponse<IngredientSummaryResponse[]>>(
    `/ingredients?${searchParams.toString()}`,
    {
      signal: params.signal,
      skipAuthHeader: true,
    },
  );

  const rawItems = Array.isArray(response.data?.data) ? response.data.data : [];
  const items: IngredientSummaryResponse[] = rawItems.map((item) => ({
    ...item,
    allowedUnits: Array.isArray(item.allowedUnits) ? item.allowedUnits : [],
    aliases: Array.isArray(item.aliases) ? item.aliases : [],
  }));
  return {
    items,
    meta: response.data?.meta ?? null,
  };
}
