import type { RecipeSummaryResponse } from "@/features/recipes/types";
import type { PageMeta } from "@/types/api";

export type MealSlot = "BREAKFAST" | "LUNCH" | "DINNER";

export const MEAL_SLOTS: readonly MealSlot[] = [
  "BREAKFAST",
  "LUNCH",
  "DINNER",
] as const;

export type ShoppingListItemSource = "GENERATED" | "MANUAL";
export type ShoppingListItemSourceStatus = "ACTIVE" | "STALE_FROM_PLAN";

export interface MealPlanSummaryResponse {
  id: string;
  title: string;
  defaultPlan: boolean;
  startDate: string | null;
  endDate: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface MealPlanEntryResponse {
  id: string;
  mealPlanId: string;
  planDate: string;
  mealSlot: MealSlot;
  recipeId: string;
  recipeTitleSnapshot: string;
  servings: number;
  notes: string | null;
  recipeAvailable: boolean;
  unavailableReason: string | null;
  recipeSummary: RecipeSummaryResponse | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface MealPlanCurrentResponse {
  plan: MealPlanSummaryResponse;
  fromDate: string;
  toDate: string;
  entries: MealPlanEntryResponse[];
}

export interface MealPlanEntriesResponse {
  mealPlanId: string;
  fromDate: string;
  toDate: string;
  entries: MealPlanEntryResponse[];
}

export interface CreateMealPlanPayload {
  title: string;
  startDate?: string | null;
  endDate?: string | null;
}

export interface UpsertMealSlotPayload {
  planDate: string;
  mealSlot: MealSlot;
  recipeId: string;
  servings?: number | null;
  notes?: string | null;
  replaceIfOccupied?: boolean;
}

export interface UpdateMealPlanEntryPayload {
  planDate?: string | null;
  mealSlot?: MealSlot | null;
  recipeId?: string | null;
  servings?: number | null;
  notes?: string | null;
  clearNotes?: boolean;
}

export interface ShoppingListSummaryResponse {
  id: string;
  mealPlanId: string | null;
  name: string;
  planFromDate: string | null;
  planToDate: string | null;
  totalItemsCount: number;
  checkedItemsCount: number;
  staleItemsCount: number;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface ShoppingListItemSourceRecipe {
  mealPlanEntryId: string;
  recipeId: string;
  recipeTitle: string;
  scaledQuantity: number | null;
  unit: string | null;
}

export interface ShoppingListItemResponse {
  id: string;
  ingredientId: string | null;
  ingredientName: string;
  normalizedIngredientKey: string;
  ingredientGroup: string;
  quantity: number | null;
  unit: string | null;
  canonicalUnitKey: string;
  itemSource: ShoppingListItemSource;
  sourceStatus: ShoppingListItemSourceStatus;
  isChecked: boolean;
  sourceRecipes: ShoppingListItemSourceRecipe[] | null;
  sortOrder: number;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface ShoppingListGroupResponse {
  ingredientGroup: string;
  items: ShoppingListItemResponse[];
}

export interface SkippedMealEntryResponse {
  mealPlanEntryId: string;
  planDate: string;
  mealSlot: MealSlot | string;
  recipeId: string;
  recipeTitleSnapshot: string;
  reason: string;
}

export interface ShoppingListDetailResponse {
  id: string;
  mealPlanId: string | null;
  name: string;
  planFromDate: string | null;
  planToDate: string | null;
  totalItemsCount: number;
  checkedItemsCount: number;
  staleItemsCount: number;
  groups: ShoppingListGroupResponse[];
  items: ShoppingListItemResponse[];
  skippedEntries: SkippedMealEntryResponse[];
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface CreateShoppingListPayload {
  name: string;
}

export interface GenerateShoppingListFromMealPlanPayload {
  mealPlanId: string;
  fromDate: string;
  toDate: string;
  name?: string | null;
  idempotencyKey?: string | null;
}

export interface GenerateShoppingListOutcome {
  shoppingList: ShoppingListDetailResponse;
  replayed: boolean;
  httpStatus: number;
}

export interface RegenerateShoppingListPayload {
  fromDate?: string | null;
  toDate?: string | null;
}

export interface CreateManualShoppingListItemPayload {
  ingredientId?: string | null;
  ingredientName: string;
  ingredientGroup?: string | null;
  quantity?: number | null;
  unit?: string | null;
}

export interface UpdateShoppingListItemPayload {
  isChecked?: boolean | null;
  ingredientName?: string | null;
  ingredientGroup?: string | null;
  quantity?: number | null;
  unit?: string | null;
  clearQuantity?: boolean;
  clearUnit?: boolean;
}

export type ShoppingListSortOption =
  | "createdAt,desc"
  | "createdAt,asc"
  | "updatedAt,desc"
  | "name,asc";

export interface ShoppingListQueryParams {
  page?: number;
  size?: number;
  sort?: ShoppingListSortOption;
}

export interface ShoppingListPageResult {
  items: ShoppingListSummaryResponse[];
  meta: PageMeta;
}
