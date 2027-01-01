import type { UserSummaryResponse } from "@/features/recipes/types";
import type { PageMeta } from "@/types/api";

export type ReviewModerationStatus = "VISIBLE" | "HIDDEN_BY_MODERATION";

export type CommentLifecycleStatus =
  | "ACTIVE"
  | "DELETED_PLACEHOLDER"
  | "HIDDEN_BY_MODERATION"
  | "DELETED";

export type CommentDeletionMode = "REMOVED" | "PLACEHOLDER";

export interface RecipeReviewSummaryResponse {
  recipeId: string;
  averageRating: number | string;
  reviewCount: number;
  distribution: Record<string, number>;
}

export interface RecipeReviewResponse {
  id: string;
  recipeId: string;
  user: UserSummaryResponse | null;
  rating: number;
  comment: string | null;
  moderationStatus: ReviewModerationStatus;
  version: number;
  createdAt: string;
  updatedAt: string;
  summary: RecipeReviewSummaryResponse | null;
}

export interface RecipeReviewListResponse {
  summary: RecipeReviewSummaryResponse;
  myReview: RecipeReviewResponse | null;
  items: RecipeReviewResponse[];
  meta: PageMeta;
}

export type ReviewSortField = "createdAt" | "rating" | "id";
export type ReviewSortOption =
  | "createdAt,desc"
  | "createdAt,asc"
  | "rating,desc"
  | "rating,asc";

export interface RecipeReviewsListParams {
  page?: number;
  size?: number;
  rating?: number | null;
  sort?: ReviewSortOption;
}

export interface CreateRecipeReviewPayload {
  rating: number;
  comment?: string | null;
}

export interface UpdateRecipeReviewPayload {
  rating: number;
  comment?: string | null;
  version: number;
}

export interface RecipeCommentResponse {
  id: string;
  recipeId: string;
  parentId: string | null;
  author: UserSummaryResponse | null;
  content: string | null;
  lifecycleStatus: CommentLifecycleStatus;
  placeholder: boolean;
  editedAt: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
  replies: RecipeCommentResponse[];
}

export interface CommentListResult<TComment> {
  items: TComment[];
  meta: PageMeta;
}

export type CommentSortOption = "createdAt,desc" | "createdAt,asc";

export interface CommentListParams {
  page?: number;
  size?: number;
  sort?: CommentSortOption;
}

export interface CreateCommentPayload {
  content: string;
  parentId?: string | null;
}

export interface UpdateCommentPayload {
  content: string;
  version: number;
}

export interface CommentDeletionResponse {
  commentId: string;
  recipeId: string;
  lifecycleStatus: CommentLifecycleStatus;
  deletedMode: CommentDeletionMode;
  placeholder: boolean;
}
