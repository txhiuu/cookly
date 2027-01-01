import type { RecipeSummaryResponse } from "@/features/recipes/types";
import { apiClient, type ApiResponse } from "@/lib/api-client";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  normalizeApiError,
} from "@/lib/errors";
import type { PageMeta } from "@/types/api";
import type {
  CreateManualShoppingListItemPayload,
  CreateMealPlanPayload,
  CreateShoppingListPayload,
  GenerateShoppingListFromMealPlanPayload,
  GenerateShoppingListOutcome,
  MealPlanCurrentResponse,
  MealPlanEntriesResponse,
  MealPlanEntryResponse,
  MealPlanSummaryResponse,
  RegenerateShoppingListPayload,
  ShoppingListDetailResponse,
  ShoppingListItemResponse,
  ShoppingListPageResult,
  ShoppingListQueryParams,
  ShoppingListSummaryResponse,
  UpdateMealPlanEntryPayload,
  UpdateShoppingListItemPayload,
  UpsertMealSlotPayload,
} from "./types";

const DEFAULT_META: PageMeta = {
  page: 0,
  size: 20,
  totalElements: 0,
  totalPages: 0,
  hasNext: false,
};

function requireApiData<T>(
  responseData: ApiResponse<T> | undefined,
  fallbackMessage: string,
): T {
  if (!responseData?.success || responseData.data === undefined || responseData.data === null) {
    throw new ApiError({
      status: 500,
      errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
      message: responseData?.message || fallbackMessage,
    });
  }
  return responseData.data;
}

export async function fetchMealPlans(
  signal?: AbortSignal,
): Promise<MealPlanSummaryResponse[]> {
  try {
    const response = await apiClient.get<ApiResponse<MealPlanSummaryResponse[]>>(
      "/meal-plans",
      { signal },
    );
    const data = requireApiData(
      response.data,
      "Không thể tải danh sách thực đơn.",
    );
    return Array.isArray(data) ? data : [];
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function fetchCurrentMealPlan(
  params?: { fromDate?: string; toDate?: string },
  signal?: AbortSignal,
): Promise<MealPlanCurrentResponse> {
  try {
    const queryParams: Record<string, string> = {};
    if (params?.fromDate) {
      queryParams.fromDate = params.fromDate;
    }
    if (params?.toDate) {
      queryParams.toDate = params.toDate;
    }
    const response = await apiClient.get<ApiResponse<MealPlanCurrentResponse>>(
      "/meal-plans/current",
      {
        params: Object.keys(queryParams).length > 0 ? queryParams : undefined,
        signal,
      },
    );
    return requireApiData(
      response.data,
      "Không thể tải thực đơn tuần hiện tại.",
    );
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function createMealPlan(
  payload: CreateMealPlanPayload,
): Promise<MealPlanSummaryResponse> {
  try {
    const response = await apiClient.post<ApiResponse<MealPlanSummaryResponse>>(
      "/meal-plans",
      {
        title: payload.title.trim(),
        startDate: payload.startDate || null,
        endDate: payload.endDate || null,
      },
    );
    return requireApiData(response.data, "Không thể tạo thực đơn mới.");
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function fetchMealPlanEntries(
  planId: string,
  fromDate: string,
  toDate: string,
  signal?: AbortSignal,
): Promise<MealPlanEntriesResponse> {
  try {
    const response = await apiClient.get<ApiResponse<MealPlanEntriesResponse>>(
      `/meal-plans/${encodeURIComponent(planId)}/entries`,
      {
        params: { fromDate, toDate },
        signal,
      },
    );
    return requireApiData(
      response.data,
      "Không thể tải các món trong thực đơn.",
    );
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function upsertMealSlot(
  planId: string,
  payload: UpsertMealSlotPayload,
): Promise<MealPlanEntryResponse> {
  try {
    const trimmedNotes = payload.notes?.trim();
    const response = await apiClient.put<ApiResponse<MealPlanEntryResponse>>(
      `/meal-plans/${encodeURIComponent(planId)}/slots`,
      {
        planDate: payload.planDate,
        mealSlot: payload.mealSlot,
        recipeId: payload.recipeId,
        servings: payload.servings ?? null,
        notes: trimmedNotes ? trimmedNotes : null,
        replaceIfOccupied: Boolean(payload.replaceIfOccupied),
      },
    );
    return requireApiData(response.data, "Không thể lưu món vào thực đơn.");
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function updateMealPlanEntry(
  planId: string,
  entryId: string,
  payload: UpdateMealPlanEntryPayload,
): Promise<MealPlanEntryResponse> {
  try {
    const body: Record<string, unknown> = {};
    if (payload.planDate !== undefined && payload.planDate !== null) {
      body.planDate = payload.planDate;
    }
    if (payload.mealSlot !== undefined && payload.mealSlot !== null) {
      body.mealSlot = payload.mealSlot;
    }
    if (payload.recipeId !== undefined && payload.recipeId !== null) {
      body.recipeId = payload.recipeId;
    }
    if (payload.servings !== undefined && payload.servings !== null) {
      body.servings = payload.servings;
    }
    if (payload.clearNotes) {
      body.clearNotes = true;
    } else if (payload.notes !== undefined) {
      const trimmed = payload.notes?.trim() ?? "";
      if (trimmed) {
        body.notes = trimmed;
      } else {
        body.clearNotes = true;
      }
    }

    const response = await apiClient.patch<ApiResponse<MealPlanEntryResponse>>(
      `/meal-plans/${encodeURIComponent(planId)}/entries/${encodeURIComponent(entryId)}`,
      body,
    );
    return requireApiData(response.data, "Không thể cập nhật món trong thực đơn.");
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function deleteMealPlanEntry(
  planId: string,
  entryId: string,
): Promise<void> {
  try {
    const response = await apiClient.delete<ApiResponse<void>>(
      `/meal-plans/${encodeURIComponent(planId)}/entries/${encodeURIComponent(entryId)}`,
    );
    if (!response.data?.success) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
        message: response.data?.message || "Không thể gỡ món khỏi thực đơn.",
      });
    }
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function fetchShoppingLists(
  params: ShoppingListQueryParams = {},
  signal?: AbortSignal,
): Promise<ShoppingListPageResult> {
  try {
    const page = params.page ?? 0;
    const size = Math.min(Math.max(1, params.size ?? 12), 50);
    const response = await apiClient.get<
      ApiResponse<ShoppingListSummaryResponse[]>
    >("/shopping-lists", {
      params: {
        page,
        size,
        sort: params.sort ?? "createdAt,desc",
      },
      signal,
    });
    const items = requireApiData(
      response.data,
      "Không thể tải danh sách đi chợ.",
    );
    return {
      items: Array.isArray(items) ? items : [],
      meta: response.data.meta ?? { ...DEFAULT_META, page, size },
    };
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function fetchShoppingListDetail(
  listId: string,
  signal?: AbortSignal,
): Promise<ShoppingListDetailResponse> {
  try {
    const response = await apiClient.get<ApiResponse<ShoppingListDetailResponse>>(
      `/shopping-lists/${encodeURIComponent(listId)}`,
      { signal },
    );
    return requireApiData(
      response.data,
      "Không thể tải chi tiết danh sách đi chợ.",
    );
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function createManualShoppingList(
  payload: CreateShoppingListPayload,
): Promise<ShoppingListDetailResponse> {
  try {
    const response = await apiClient.post<ApiResponse<ShoppingListDetailResponse>>(
      "/shopping-lists",
      {
        name: payload.name.trim(),
      },
    );
    return requireApiData(response.data, "Không thể tạo danh sách đi chợ mới.");
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function generateShoppingListFromMealPlan(
  payload: GenerateShoppingListFromMealPlanPayload,
): Promise<GenerateShoppingListOutcome> {
  try {
    const trimmedName = payload.name?.trim();
    const trimmedKey = payload.idempotencyKey?.trim();
    const response = await apiClient.post<ApiResponse<ShoppingListDetailResponse>>(
      "/shopping-lists/generate-from-meal-plan",
      {
        mealPlanId: payload.mealPlanId,
        fromDate: payload.fromDate,
        toDate: payload.toDate,
        name: trimmedName ? trimmedName : null,
        idempotencyKey: trimmedKey ? trimmedKey : null,
      },
    );
    const shoppingList = requireApiData(
      response.data,
      "Không thể tạo danh sách đi chợ từ thực đơn.",
    );
    return {
      shoppingList,
      replayed: response.status === 200,
      httpStatus: response.status,
    };
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function regenerateShoppingList(
  listId: string,
  payload?: RegenerateShoppingListPayload,
): Promise<ShoppingListDetailResponse> {
  try {
    const hasCustomRange = Boolean(payload?.fromDate || payload?.toDate);
    const response = await apiClient.post<ApiResponse<ShoppingListDetailResponse>>(
      `/shopping-lists/${encodeURIComponent(listId)}/regenerate`,
      hasCustomRange
        ? {
            fromDate: payload?.fromDate ?? null,
            toDate: payload?.toDate ?? null,
          }
        : undefined,
    );
    return requireApiData(
      response.data,
      "Không thể cập nhật lại danh sách từ thực đơn.",
    );
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function addManualShoppingListItem(
  listId: string,
  payload: CreateManualShoppingListItemPayload,
): Promise<ShoppingListItemResponse> {
  try {
    const trimmedGroup = payload.ingredientGroup?.trim();
    const trimmedUnit = payload.unit?.trim();
    const response = await apiClient.post<ApiResponse<ShoppingListItemResponse>>(
      `/shopping-lists/${encodeURIComponent(listId)}/items`,
      {
        ingredientId: payload.ingredientId ?? null,
        ingredientName: payload.ingredientName.trim(),
        ingredientGroup: trimmedGroup ? trimmedGroup : null,
        quantity: payload.quantity ?? null,
        unit: trimmedUnit ? trimmedUnit : null,
      },
    );
    return requireApiData(response.data, "Không thể thêm mục vào danh sách.");
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function updateShoppingListItem(
  listId: string,
  itemId: string,
  payload: UpdateShoppingListItemPayload,
): Promise<ShoppingListItemResponse> {
  try {
    const body: Record<string, unknown> = {};
    if (typeof payload.isChecked === "boolean") {
      body.isChecked = payload.isChecked;
    }
    if (payload.ingredientName !== undefined && payload.ingredientName !== null) {
      body.ingredientName = payload.ingredientName.trim();
    }
    if (payload.ingredientGroup !== undefined && payload.ingredientGroup !== null) {
      body.ingredientGroup = payload.ingredientGroup.trim();
    }
    if (payload.clearQuantity) {
      body.clearQuantity = true;
    } else if (payload.quantity !== undefined && payload.quantity !== null) {
      body.quantity = payload.quantity;
    }
    if (payload.clearUnit) {
      body.clearUnit = true;
    } else if (payload.unit !== undefined && payload.unit !== null) {
      const trimmed = payload.unit.trim();
      if (trimmed) {
        body.unit = trimmed;
      } else {
        body.clearUnit = true;
      }
    }

    const response = await apiClient.patch<ApiResponse<ShoppingListItemResponse>>(
      `/shopping-lists/${encodeURIComponent(listId)}/items/${encodeURIComponent(itemId)}`,
      body,
    );
    return requireApiData(
      response.data,
      "Không thể cập nhật mục trong danh sách đi chợ.",
    );
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function deleteShoppingListItem(
  listId: string,
  itemId: string,
): Promise<void> {
  try {
    const response = await apiClient.delete<ApiResponse<void>>(
      `/shopping-lists/${encodeURIComponent(listId)}/items/${encodeURIComponent(itemId)}`,
    );
    if (!response.data?.success) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
        message: response.data?.message || "Không thể xóa mục nguyên liệu.",
      });
    }
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function deleteShoppingList(listId: string): Promise<void> {
  try {
    const response = await apiClient.delete<ApiResponse<void>>(
      `/shopping-lists/${encodeURIComponent(listId)}`,
    );
    if (!response.data?.success) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
        message: response.data?.message || "Không thể xóa danh sách đi chợ.",
      });
    }
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function fetchPublishedRecipesForPlannerPicker(
  q?: string,
  signal?: AbortSignal,
): Promise<RecipeSummaryResponse[]> {
  try {
    const params: Record<string, string | number> = {
      page: 0,
      size: 20,
      sort: "publishedAt,desc",
    };
    if (q && q.trim()) {
      params.q = q.trim();
    }
    const response = await apiClient.get<ApiResponse<RecipeSummaryResponse[]>>(
      "/recipes",
      { params, signal },
    );
    const list = Array.isArray(response.data?.data) ? response.data.data : [];
    return list.filter((recipe) => recipe.status === "PUBLISHED");
  } catch (error) {
    throw normalizeApiError(error);
  }
}
