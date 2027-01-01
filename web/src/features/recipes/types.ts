import type { ApiResponse, PageMeta } from "@/types/api";

export type RecipeDifficulty = "EASY" | "MEDIUM" | "HARD";
export type RecipeStatus =
  | "DRAFT"
  | "PENDING_REVIEW"
  | "PUBLISHED"
  | "REJECTED"
  | "ARCHIVED";
export type RecipeSourceType = "MANUAL" | "IMPORT" | "USER_SUBMISSION";

export interface CategorySummaryResponse {
  id: string;
  code: string;
  name: string;
  slug: string;
  description: string | null;
  imageUrl: string | null;
  sortOrder: number;
}

export interface UserSummaryResponse {
  id: string;
  username: string | null;
  fullName: string;
  avatarUrl: string | null;
  bio: string | null;
}

export interface TagResponse {
  id: string;
  name: string;
  slug: string;
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.RecipeSummaryResponse`.
 * Excludes synthetic popularity metrics (rating/views/favorites) not exposed by Batch 02.
 */
export interface RecipeSummaryResponse {
  id: string;
  recipeCode: string;
  title: string;
  slug: string;
  summary: string | null;
  category: CategorySummaryResponse | null;
  author: UserSummaryResponse | null;
  difficulty: RecipeDifficulty;
  prepTimeMinutes: number;
  cookTimeMinutes: number;
  totalTimeMinutes: number;
  servings: number;
  status: RecipeStatus;
  sourceType: RecipeSourceType;
  coverImageUrl: string | null;
  calories: number | null;
  tags: TagResponse[];
  publishedAt: string | null;
  createdAt: string;
  updatedAt: string;
  favoriteCount?: number;
  averageRating?: number;
  reviewCount?: number;
  viewerFavorited?: boolean | null;
}

export type PublicRecipeSortField =
  | "publishedAt"
  | "createdAt"
  | "updatedAt"
  | "title"
  | "cookTimeMinutes"
  | "prepTimeMinutes"
  | "servings"
  | "difficulty"
  | "id";

export type PublicRecipeSortDirection = "asc" | "desc";

export interface PublicRecipesQueryParams {
  q?: string;
  category?: string;
  difficulty?: RecipeDifficulty;
  maxCookTime?: number;
  maxCalories?: number;
  minProteinG?: number;
  maxCarbsG?: number;
  maxFatG?: number;
  hasNutrition?: boolean;
  tag?: string;
  page?: number;
  size?: number;
  sort?: `${PublicRecipeSortField},${PublicRecipeSortDirection}`;
}

export interface SmartIngredientSearchRequestPayload {
  ingredientIds?: string[];
  ingredientNames?: string[];
}

export interface AliasResolutionItem {
  input: string;
  ingredientId: string;
  canonicalName: string;
  matchedTerm: string;
}

export interface SmartIngredientSearchResult {
  recipe: RecipeSummaryResponse;
  matchedCount: number;
  totalRequiredIngredients: number;
  missingCount: number;
  matchRatio: number | string;
  matchedIngredients: string[];
  missingIngredients: string[];
  resolvedByAliases: AliasResolutionItem[];
  unrecognizedInputs: string[];
}

export interface SmartIngredientSearchFetchResult {
  ok: boolean;
  items: SmartIngredientSearchResult[];
  meta: PageMeta | null;
  errorCode: string | null;
  errorMessage: string | null;
  retryAfterSeconds: number | null;
}

export type RecipeImageType = "COVER" | "GALLERY" | "STEP";

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.RecipeIngredientResponse`.
 */
export interface RecipeIngredientResponse {
  id: string;
  ingredientId: string | null;
  ingredientName: string;
  groupName: string | null;
  quantity: number | string | null;
  unit: string | null;
  preparationNote: string | null;
  optional: boolean;
  sortOrder: number;
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.CookingStepResponse`.
 */
export interface CookingStepResponse {
  id: string;
  stepNumber: number;
  title: string | null;
  instruction: string;
  durationSeconds: number | null;
  tip: string | null;
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.RecipeImageResponse`.
 */
export interface RecipeImageResponse {
  id: string;
  imageType: RecipeImageType;
  cookingStepId: string | null;
  stepNumber: number | null;
  cloudinaryPublicId: string;
  imageUrl: string | null;
  altText: string | null;
  primary: boolean;
  sortOrder: number;
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.RecipeNutritionResponse`.
 */
export interface RecipeNutritionResponse {
  calories: number | null;
  proteinG: number | string | null;
  carbsG: number | string | null;
  fatG: number | string | null;
  fiberG: number | string | null;
  sugarG: number | string | null;
  sodiumMg: number | string | null;
  servingUnit: string | null;
}

/**
 * Public `PUBLISHED` projection of Backend `com.cookly.recipe.dto.RecipeDetailResponse`.
 * Backend suppresses moderation metadata (`reviewedBy`, `reviewedAt`, `rejectionReason`) on public reads.
 */
export interface RecipeDetailResponse {
  id: string;
  recipeCode: string;
  title: string;
  slug: string;
  summary: string | null;
  description: string | null;
  category: CategorySummaryResponse | null;
  author: UserSummaryResponse | null;
  difficulty: RecipeDifficulty;
  prepTimeMinutes: number;
  cookTimeMinutes: number;
  totalTimeMinutes: number;
  servings: number;
  status: RecipeStatus;
  sourceType: RecipeSourceType;
  reviewedBy?: UserSummaryResponse | null;
  reviewedAt?: string | null;
  rejectionReason?: string | null;
  publishedAt: string | null;
  createdAt: string;
  updatedAt: string;
  ingredients: RecipeIngredientResponse[];
  cookingSteps: CookingStepResponse[];
  images: RecipeImageResponse[];
  nutrition: RecipeNutritionResponse | null;
  tags: TagResponse[];
  favoriteCount?: number;
  averageRating?: number;
  reviewCount?: number;
  viewerFavorited?: boolean | null;
}

/**
 * Sanitized public recipe detail representation exposed to Server/Client view components.
 * Excludes all moderation metadata fields.
 */
export type PublicRecipeDetail = Omit<
  RecipeDetailResponse,
  "reviewedBy" | "reviewedAt" | "rejectionReason"
>;

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.CookingModeResponse`.
 */
export interface CookingModeStepResponse extends CookingStepResponse {
  images: RecipeImageResponse[];
}

export interface CookingModeResponse {
  recipeId: string;
  recipeCode: string;
  title: string;
  slug: string;
  prepTimeMinutes: number;
  cookTimeMinutes: number;
  totalTimeMinutes: number;
  servings: number;
  coverImageUrl: string | null;
  ingredients: RecipeIngredientResponse[];
  steps: CookingModeStepResponse[];
}

export type PublicRecipesApiResponse = ApiResponse<RecipeSummaryResponse[]>;

export interface PublicRecipesFetchResult {
  ok: boolean;
  items: RecipeSummaryResponse[];
  meta: PageMeta | null;
  errorCode: string | null;
  errorMessage: string | null;
}

export type PublicRecipeDetailFetchStatus =
  | "OK"
  | "INVALID_SLUG"
  | "NOT_FOUND"
  | "ERROR";

export interface PublicRecipeDetailFetchResult {
  ok: boolean;
  fetchStatus: PublicRecipeDetailFetchStatus;
  recipe: PublicRecipeDetail | null;
  errorCode: string | null;
  errorMessage: string | null;
}

export interface CookingModeFetchResult {
  ok: boolean;
  fetchStatus: PublicRecipeDetailFetchStatus;
  cookingMode: CookingModeResponse | null;
  errorCode: string | null;
  errorMessage: string | null;
}
