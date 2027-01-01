import type {
  CommentListResult,
  CreateCommentPayload,
  UpdateCommentPayload,
} from "@/features/interaction/types";
import type { RecipeSummaryResponse } from "@/features/recipes/types";
import { apiClient } from "@/lib/api-client";
import type { ApiResponse, PageMeta } from "@/types/api";
import type {
  CommunityCommentDeletionResponse,
  CommunityCommentListParams,
  CommunityCommentResponse,
  CommunityPostListParams,
  CommunityPostListResult,
  CommunityPostResponse,
  CreateCommunityPostPayload,
  UpdateCommunityPostPayload,
} from "./types";

export const DEFAULT_COMMUNITY_PAGE_SIZE = 9;
export const DEFAULT_COMMUNITY_COMMENT_PAGE_SIZE = 10;

const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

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

export async function fetchCommunityPosts(
  params: CommunityPostListParams = {},
  signal?: AbortSignal,
): Promise<CommunityPostListResult> {
  const page = params.page ?? 0;
  const size = params.size ?? DEFAULT_COMMUNITY_PAGE_SIZE;
  const queryParams: Record<string, string | number> = {
    page,
    size,
    sort: params.sort ?? "createdAt,desc",
  };
  if (params.recipeId && UUID_PATTERN.test(params.recipeId.trim())) {
    queryParams.recipeId = params.recipeId.trim();
  }
  if (params.authorId && UUID_PATTERN.test(params.authorId.trim())) {
    queryParams.authorId = params.authorId.trim();
  }

  const response = await apiClient.get<ApiResponse<CommunityPostResponse[]>>(
    "/community/posts",
    { params: queryParams, signal },
  );

  const items = Array.isArray(response.data.data) ? response.data.data : [];
  return {
    items,
    meta: normalizePageMeta(response.data.meta, page, size, items.length),
  };
}

export async function fetchCommunityPostById(
  postId: string,
  signal?: AbortSignal,
): Promise<CommunityPostResponse> {
  const response = await apiClient.get<ApiResponse<CommunityPostResponse>>(
    `/community/posts/${encodeURIComponent(postId)}`,
    { signal },
  );
  return response.data.data;
}

export async function createCommunityPost(
  payload: CreateCommunityPostPayload,
): Promise<CommunityPostResponse> {
  const trimmedTitle = payload.title?.trim();
  const response = await apiClient.post<ApiResponse<CommunityPostResponse>>(
    "/community/posts",
    {
      recipeId: payload.recipeId,
      title: trimmedTitle ? trimmedTitle : null,
      content: payload.content.trim(),
      images: payload.images ?? [],
    },
  );
  return response.data.data;
}

export async function updateCommunityPost(
  postId: string,
  payload: UpdateCommunityPostPayload,
): Promise<CommunityPostResponse> {
  const trimmedTitle = payload.title?.trim();
  const response = await apiClient.put<ApiResponse<CommunityPostResponse>>(
    `/community/posts/${encodeURIComponent(postId)}`,
    {
      title: trimmedTitle ? trimmedTitle : null,
      content: payload.content.trim(),
      images: payload.images ?? [],
      version: payload.version,
    },
  );
  return response.data.data;
}

export async function deleteCommunityPost(postId: string): Promise<void> {
  await apiClient.delete<ApiResponse<void>>(
    `/community/posts/${encodeURIComponent(postId)}`,
  );
}

export async function fetchPublishedRecipesForCommunitySelector(
  q?: string,
  signal?: AbortSignal,
): Promise<RecipeSummaryResponse[]> {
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
  return Array.isArray(response.data.data)
    ? response.data.data.filter((recipe) => recipe.status === "PUBLISHED")
    : [];
}

export async function fetchCommunityPostComments(
  postId: string,
  params: CommunityCommentListParams = {},
  signal?: AbortSignal,
): Promise<CommentListResult<CommunityCommentResponse>> {
  const page = params.page ?? 0;
  const size = params.size ?? DEFAULT_COMMUNITY_COMMENT_PAGE_SIZE;
  const response = await apiClient.get<
    ApiResponse<CommunityCommentResponse[]>
  >(`/community/posts/${encodeURIComponent(postId)}/comments`, {
    params: {
      page,
      size,
      sort: params.sort ?? "createdAt,desc",
    },
    signal,
  });

  const items = Array.isArray(response.data.data) ? response.data.data : [];
  return {
    items,
    meta: normalizePageMeta(response.data.meta, page, size, items.length),
  };
}

export async function createCommunityPostComment(
  postId: string,
  payload: CreateCommentPayload,
): Promise<CommunityCommentResponse> {
  const body: { content: string; parentId?: string } = {
    content: payload.content.trim(),
  };
  if (payload.parentId) {
    body.parentId = payload.parentId;
  }

  const response = await apiClient.post<ApiResponse<CommunityCommentResponse>>(
    `/community/posts/${encodeURIComponent(postId)}/comments`,
    body,
  );
  return response.data.data;
}

export async function updateCommunityPostComment(
  commentId: string,
  payload: UpdateCommentPayload,
): Promise<CommunityCommentResponse> {
  const response = await apiClient.put<ApiResponse<CommunityCommentResponse>>(
    `/community/comments/${encodeURIComponent(commentId)}`,
    {
      content: payload.content.trim(),
      version: payload.version,
    },
  );
  return response.data.data;
}

export async function deleteCommunityPostComment(
  commentId: string,
): Promise<CommunityCommentDeletionResponse> {
  const response = await apiClient.delete<
    ApiResponse<CommunityCommentDeletionResponse>
  >(`/community/comments/${encodeURIComponent(commentId)}`);
  return response.data.data;
}
