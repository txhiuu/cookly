import { apiClient, type ApiResponse } from "@/lib/api-client";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  normalizeApiError,
} from "@/lib/errors";
import type {
  FavoriteRecipeItemResponse,
  FavoritesListQueryParams,
  FavoritesListResult,
  FavoriteToggleResponse,
} from "./types";

const DEFAULT_META = {
  page: 0,
  size: 20,
  totalElements: 0,
  totalPages: 0,
  hasNext: false,
} as const;

export async function fetchFavorites(
  params: FavoritesListQueryParams = {},
  signal?: AbortSignal,
): Promise<FavoritesListResult> {
  try {
    const response = await apiClient.get<
      ApiResponse<FavoriteRecipeItemResponse[]>
    >("/favorites", {
      params: {
        page: params.page ?? 0,
        size: params.size ?? 12,
        includeUnavailable: params.includeUnavailable ?? true,
        sort: params.sort ?? "createdAt,desc",
      },
      signal,
    });

    if (!response.data?.success || !Array.isArray(response.data.data)) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
        message: response.data?.message || "Không thể tải danh sách món đã lưu.",
      });
    }

    return {
      items: response.data.data,
      meta: response.data.meta ?? { ...DEFAULT_META },
    };
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function addFavorite(
  recipeId: string,
): Promise<FavoriteToggleResponse> {
  try {
    const response = await apiClient.post<ApiResponse<FavoriteToggleResponse>>(
      `/favorites/${encodeURIComponent(recipeId)}`,
    );
    if (!response.data?.success || !response.data.data) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
        message: response.data?.message || "Không thể lưu công thức lúc này.",
      });
    }
    return response.data.data;
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function removeFavorite(
  recipeId: string,
): Promise<FavoriteToggleResponse> {
  try {
    const response = await apiClient.delete<
      ApiResponse<FavoriteToggleResponse>
    >(`/favorites/${encodeURIComponent(recipeId)}`);
    if (!response.data?.success || !response.data.data) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
        message: response.data?.message || "Không thể bỏ lưu công thức lúc này.",
      });
    }
    return response.data.data;
  } catch (error) {
    throw normalizeApiError(error);
  }
}
