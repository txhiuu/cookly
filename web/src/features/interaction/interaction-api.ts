import { apiClient } from "@/lib/api-client";
import type { ApiResponse, PageMeta } from "@/types/api";
import type {
  CommentDeletionResponse,
  CommentListParams,
  CommentListResult,
  CreateCommentPayload,
  CreateRecipeReviewPayload,
  RecipeCommentResponse,
  RecipeReviewListResponse,
  RecipeReviewResponse,
  RecipeReviewsListParams,
  RecipeReviewSummaryResponse,
  UpdateCommentPayload,
  UpdateRecipeReviewPayload,
} from "./types";

export const DEFAULT_REVIEWS_PAGE_SIZE = 10;
export const DEFAULT_COMMENTS_PAGE_SIZE = 10;
export const MAX_REVIEW_COMMENT_LENGTH = 2000;
export const MAX_COMMENT_LENGTH = 1000;

function normalizePageMeta(
  meta: PageMeta | undefined,
  page: number,
  size: number,
  itemCount: number,
): PageMeta {
  if (meta) {
    return meta;
  }
  return {
    page,
    size,
    totalElements: itemCount,
    totalPages: itemCount > 0 ? 1 : 0,
    hasNext: false,
  };
}

export async function fetchRecipeReviews(
  recipeId: string,
  params: RecipeReviewsListParams = {},
  signal?: AbortSignal,
): Promise<RecipeReviewListResponse> {
  const page = params.page ?? 0;
  const size = params.size ?? DEFAULT_REVIEWS_PAGE_SIZE;
  const queryParams: Record<string, string | number> = {
    page,
    size,
    sort: params.sort ?? "createdAt,desc",
  };
  if (
    typeof params.rating === "number" &&
    Number.isInteger(params.rating) &&
    params.rating >= 1 &&
    params.rating <= 5
  ) {
    queryParams.rating = params.rating;
  }

  const response = await apiClient.get<ApiResponse<RecipeReviewListResponse>>(
    `/recipes/${encodeURIComponent(recipeId)}/reviews`,
    { params: queryParams, signal },
  );

  const data = response.data.data;
  return {
    ...data,
    items: Array.isArray(data.items) ? data.items : [],
    meta: normalizePageMeta(
      data.meta ?? response.data.meta,
      page,
      size,
      data.items?.length ?? 0,
    ),
  };
}

export async function createRecipeReview(
  recipeId: string,
  payload: CreateRecipeReviewPayload,
): Promise<RecipeReviewResponse> {
  const trimmedComment = payload.comment?.trim();
  const response = await apiClient.post<ApiResponse<RecipeReviewResponse>>(
    `/recipes/${encodeURIComponent(recipeId)}/reviews`,
    {
      rating: payload.rating,
      comment: trimmedComment ? trimmedComment : null,
    },
  );
  return response.data.data;
}

export async function updateMyRecipeReview(
  recipeId: string,
  payload: UpdateRecipeReviewPayload,
): Promise<RecipeReviewResponse> {
  const trimmedComment = payload.comment?.trim();
  const response = await apiClient.put<ApiResponse<RecipeReviewResponse>>(
    `/recipes/${encodeURIComponent(recipeId)}/reviews/me`,
    {
      rating: payload.rating,
      comment: trimmedComment ? trimmedComment : null,
      version: payload.version,
    },
  );
  return response.data.data;
}

export async function deleteMyRecipeReview(
  recipeId: string,
): Promise<RecipeReviewSummaryResponse> {
  const response = await apiClient.delete<
    ApiResponse<RecipeReviewSummaryResponse>
  >(`/recipes/${encodeURIComponent(recipeId)}/reviews/me`);
  return response.data.data;
}

export async function fetchRecipeComments(
  recipeId: string,
  params: CommentListParams = {},
  signal?: AbortSignal,
): Promise<CommentListResult<RecipeCommentResponse>> {
  const page = params.page ?? 0;
  const size = params.size ?? DEFAULT_COMMENTS_PAGE_SIZE;
  const response = await apiClient.get<ApiResponse<RecipeCommentResponse[]>>(
    `/recipes/${encodeURIComponent(recipeId)}/comments`,
    {
      params: {
        page,
        size,
        sort: params.sort ?? "createdAt,desc",
      },
      signal,
    },
  );

  const items = Array.isArray(response.data.data) ? response.data.data : [];
  return {
    items,
    meta: normalizePageMeta(response.data.meta, page, size, items.length),
  };
}

export async function createRecipeComment(
  recipeId: string,
  payload: CreateCommentPayload,
): Promise<RecipeCommentResponse> {
  const body: { content: string; parentId?: string } = {
    content: payload.content.trim(),
  };
  if (payload.parentId) {
    body.parentId = payload.parentId;
  }

  const response = await apiClient.post<ApiResponse<RecipeCommentResponse>>(
    `/recipes/${encodeURIComponent(recipeId)}/comments`,
    body,
  );
  return response.data.data;
}

export async function updateRecipeComment(
  commentId: string,
  payload: UpdateCommentPayload,
): Promise<RecipeCommentResponse> {
  const response = await apiClient.put<ApiResponse<RecipeCommentResponse>>(
    `/comments/${encodeURIComponent(commentId)}`,
    {
      content: payload.content.trim(),
      version: payload.version,
    },
  );
  return response.data.data;
}

export async function deleteRecipeComment(
  commentId: string,
): Promise<CommentDeletionResponse> {
  const response = await apiClient.delete<ApiResponse<CommentDeletionResponse>>(
    `/comments/${encodeURIComponent(commentId)}`,
  );
  return response.data.data;
}
