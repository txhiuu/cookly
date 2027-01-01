import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { queryKeys } from "@/lib/query-keys";
import {
  createRecipeComment,
  createRecipeReview,
  deleteMyRecipeReview,
  deleteRecipeComment,
  fetchRecipeComments,
  fetchRecipeReviews,
  updateMyRecipeReview,
  updateRecipeComment,
} from "./interaction-api";
import type {
  CommentListParams,
  CreateCommentPayload,
  CreateRecipeReviewPayload,
  RecipeReviewsListParams,
  UpdateCommentPayload,
  UpdateRecipeReviewPayload,
} from "./types";

export function useRecipeReviewsQuery(options: {
  recipeId: string;
  params?: RecipeReviewsListParams;
  viewerUserId?: string | null;
  enabled?: boolean;
}) {
  const normalizedParams = {
    page: options.params?.page ?? 0,
    size: options.params?.size ?? 10,
    rating: options.params?.rating ?? null,
    sort: options.params?.sort ?? "createdAt,desc",
  };

  return useQuery({
    queryKey: queryKeys.reviews.list(
      options.recipeId,
      normalizedParams,
      options.viewerUserId,
    ),
    queryFn: ({ signal }) =>
      fetchRecipeReviews(options.recipeId, normalizedParams, signal),
    enabled: Boolean(options.recipeId) && (options.enabled ?? true),
    staleTime: 15_000,
  });
}

export function useCreateRecipeReviewMutation(recipeId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: CreateRecipeReviewPayload) =>
      createRecipeReview(recipeId, payload),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: queryKeys.reviews.byRecipe(recipeId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.recipes.detail(recipeId),
        }),
      ]);
    },
  });
}

export function useUpdateMyRecipeReviewMutation(recipeId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: UpdateRecipeReviewPayload) =>
      updateMyRecipeReview(recipeId, payload),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: queryKeys.reviews.byRecipe(recipeId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.recipes.detail(recipeId),
        }),
      ]);
    },
  });
}

export function useDeleteMyRecipeReviewMutation(recipeId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => deleteMyRecipeReview(recipeId),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: queryKeys.reviews.byRecipe(recipeId),
        }),
        queryClient.invalidateQueries({
          queryKey: queryKeys.recipes.detail(recipeId),
        }),
      ]);
    },
  });
}

export function useRecipeCommentsQuery(options: {
  recipeId: string;
  params?: CommentListParams;
  enabled?: boolean;
}) {
  const normalizedParams = {
    page: options.params?.page ?? 0,
    size: options.params?.size ?? 10,
    sort: options.params?.sort ?? "createdAt,desc",
  };

  return useQuery({
    queryKey: queryKeys.comments.list(options.recipeId, normalizedParams),
    queryFn: ({ signal }) =>
      fetchRecipeComments(options.recipeId, normalizedParams, signal),
    enabled: Boolean(options.recipeId) && (options.enabled ?? true),
    staleTime: 15_000,
  });
}

export function useCreateRecipeCommentMutation(recipeId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: CreateCommentPayload) =>
      createRecipeComment(recipeId, payload),
    onSuccess: async () => {
      await queryClient.invalidateQueries({
        queryKey: queryKeys.comments.byRecipe(recipeId),
      });
    },
  });
}

export function useUpdateRecipeCommentMutation(recipeId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: { commentId: string; payload: UpdateCommentPayload }) =>
      updateRecipeComment(input.commentId, input.payload),
    onSuccess: async () => {
      await queryClient.invalidateQueries({
        queryKey: queryKeys.comments.byRecipe(recipeId),
      });
    },
  });
}

export function useDeleteRecipeCommentMutation(recipeId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (commentId: string) => deleteRecipeComment(commentId),
    onSuccess: async () => {
      await queryClient.invalidateQueries({
        queryKey: queryKeys.comments.byRecipe(recipeId),
      });
    },
  });
}
