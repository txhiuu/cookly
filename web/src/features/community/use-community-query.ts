import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import type {
  CreateCommentPayload,
  UpdateCommentPayload,
} from "@/features/interaction/types";
import { queryKeys } from "@/lib/query-keys";
import {
  createCommunityPost,
  createCommunityPostComment,
  DEFAULT_COMMUNITY_COMMENT_PAGE_SIZE,
  DEFAULT_COMMUNITY_PAGE_SIZE,
  deleteCommunityPost,
  deleteCommunityPostComment,
  fetchCommunityPostById,
  fetchCommunityPostComments,
  fetchCommunityPosts,
  fetchPublishedRecipesForCommunitySelector,
  updateCommunityPost,
  updateCommunityPostComment,
} from "./community-api";
import type {
  CommunityCommentListParams,
  CommunityPostListParams,
  CreateCommunityPostPayload,
  UpdateCommunityPostPayload,
} from "./types";

export function useCommunityPostsQuery(
  params: CommunityPostListParams = {},
  options?: { enabled?: boolean },
) {
  const normalizedParams = {
    recipeId: params.recipeId ?? null,
    authorId: params.authorId ?? null,
    page: params.page ?? 0,
    size: params.size ?? DEFAULT_COMMUNITY_PAGE_SIZE,
    sort: params.sort ?? ("createdAt,desc" as const),
  };

  return useQuery({
    queryKey: queryKeys.community.posts(normalizedParams),
    queryFn: ({ signal }) => fetchCommunityPosts(normalizedParams, signal),
    enabled: options?.enabled ?? true,
    staleTime: 15_000,
  });
}

export function useCommunityPostDetailQuery(
  postId: string,
  options?: { enabled?: boolean },
) {
  return useQuery({
    queryKey: queryKeys.community.postDetail(postId),
    queryFn: ({ signal }) => fetchCommunityPostById(postId, signal),
    enabled: Boolean(postId) && (options?.enabled ?? true),
    staleTime: 15_000,
  });
}

export function usePublishedRecipesForCommunityQuery(
  q?: string,
  options?: { enabled?: boolean },
) {
  return useQuery({
    queryKey: queryKeys.community.publishedRecipes(q),
    queryFn: ({ signal }) => fetchPublishedRecipesForCommunitySelector(q, signal),
    enabled: options?.enabled ?? true,
    staleTime: 30_000,
  });
}

export function useCreateCommunityPostMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: CreateCommunityPostPayload) =>
      createCommunityPost(payload),
    onSuccess: async () => {
      await queryClient.invalidateQueries({
        queryKey: queryKeys.community.all,
      });
    },
  });
}

export function useUpdateCommunityPostMutation(postId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: UpdateCommunityPostPayload) =>
      updateCommunityPost(postId, payload),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.postDetail(postId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.posts({}),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.all,
        }),
      ]);
    },
  });
}

export function useDeleteCommunityPostMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (postId: string) => deleteCommunityPost(postId),
    onSuccess: async (_data, postId) => {
      queryClient.removeQueries({
        queryKey: queryKeys.community.postDetail(postId),
      });
      await queryClient.invalidateQueries({
        queryKey: queryKeys.community.all,
      });
    },
  });
}

export function useCommunityPostCommentsQuery(
  postId: string,
  params: CommunityCommentListParams = {},
  options?: { enabled?: boolean },
) {
  const normalizedParams = {
    page: params.page ?? 0,
    size: params.size ?? DEFAULT_COMMUNITY_COMMENT_PAGE_SIZE,
    sort: params.sort ?? ("createdAt,desc" as const),
  };

  return useQuery({
    queryKey: queryKeys.community.postComments(postId, normalizedParams),
    queryFn: ({ signal }) =>
      fetchCommunityPostComments(postId, normalizedParams, signal),
    enabled: Boolean(postId) && (options?.enabled ?? true),
    staleTime: 15_000,
  });
}

export function useCreateCommunityCommentMutation(postId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: CreateCommentPayload) =>
      createCommunityPostComment(postId, payload),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.postComments(postId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.postDetail(postId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.all,
        }),
      ]);
    },
  });
}

export function useUpdateCommunityCommentMutation(postId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { commentId: string; payload: UpdateCommentPayload }) =>
      updateCommunityPostComment(input.commentId, input.payload),
    onSuccess: async () => {
      await queryClient.invalidateQueries({
        queryKey: queryKeys.community.postComments(postId),
      });
    },
  });
}

export function useDeleteCommunityCommentMutation(postId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (commentId: string) => deleteCommunityPostComment(commentId),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.postComments(postId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.postDetail(postId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.community.all,
        }),
      ]);
    },
  });
}
