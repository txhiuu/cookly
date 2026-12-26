import type { CategorySummaryResponse } from "@/features/recipes/types";
import type { ApiResponse, PageMeta } from "@/types/api";

export type { CategorySummaryResponse };

export type PublicCategorySortField = "sortOrder" | "name" | "code" | "slug";
export type PublicCategorySortDirection = "asc" | "desc";

export interface PublicCategoriesQueryParams {
  page?: number;
  size?: number;
  sort?: `${PublicCategorySortField},${PublicCategorySortDirection}`;
}

export type PublicCategoriesApiResponse = ApiResponse<
  CategorySummaryResponse[]
>;

export interface PublicCategoriesFetchResult {
  ok: boolean;
  items: CategorySummaryResponse[];
  meta: PageMeta | null;
  errorCode: string | null;
  errorMessage: string | null;
}
