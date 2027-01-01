import type {
  CommentDeletionMode,
  CommentLifecycleStatus,
  CommentListParams,
} from "@/features/interaction/types";
import type { UserSummaryResponse } from "@/features/recipes/types";
import type { PageMeta } from "@/types/api";

export type CommunityPostStatus = "ACTIVE" | "HIDDEN_BY_MODERATION" | "DELETED";

export const MAX_COMMUNITY_POST_IMAGES = 4;
export const MAX_COMMUNITY_POST_TITLE_LENGTH = 200;
export const MAX_COMMUNITY_POST_CONTENT_LENGTH = 5000;

export interface CommunityPostImageResponse {
  id: string;
  imageUrl: string;
  cloudinaryPublicId: string;
  displayOrder: number;
}

export interface CommunityPostResponse {
  id: string;
  recipeId: string;
  recipeSlug: string | null;
  recipeTitle: string;
  recipeAvailable: boolean;
  author: UserSummaryResponse | null;
  title: string | null;
  content: string;
  status: CommunityPostStatus;
  images: CommunityPostImageResponse[];
  commentCount: number;
  editedAt: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface CommunityPostListParams {
  recipeId?: string | null;
  authorId?: string | null;
  page?: number;
  size?: number;
  sort?: "createdAt,desc" | "createdAt,asc";
}

export interface CommunityPostListResult {
  items: CommunityPostResponse[];
  meta: PageMeta;
}

export interface CommunityImagePayload {
  publicId: string;
  imageUrl?: string | null;
  displayOrder: number;
}

export interface CreateCommunityPostPayload {
  recipeId: string;
  title?: string | null;
  content: string;
  images?: CommunityImagePayload[];
}

export interface UpdateCommunityPostPayload {
  title?: string | null;
  content: string;
  images?: CommunityImagePayload[];
  version: number;
}

export interface CommunityCommentResponse {
  id: string;
  postId: string;
  parentId: string | null;
  author: UserSummaryResponse | null;
  content: string | null;
  lifecycleStatus: CommentLifecycleStatus;
  placeholder: boolean;
  editedAt: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
  replies: CommunityCommentResponse[];
}

export interface CommunityCommentDeletionResponse {
  id: string;
  postId: string;
  lifecycleStatus: CommentLifecycleStatus;
  deletedMode: CommentDeletionMode;
  placeholder: boolean;
}

export type CommunityCommentListParams = CommentListParams;
