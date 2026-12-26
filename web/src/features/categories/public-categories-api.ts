import { fetchPublicApiJson } from "@/lib/public-fetch";
import type {
  CategorySummaryResponse,
  PublicCategoriesFetchResult,
  PublicCategoriesQueryParams,
} from "./types";

const ALLOWED_CATEGORY_SORT_FIELDS = new Set([
  "sortOrder",
  "name",
  "code",
  "slug",
]);

function isValidCategorySort(sortValue: string): boolean {
  const parts = sortValue.split(",");
  if (parts.length !== 2) {
    return false;
  }
  const [field, dir] = parts;
  return (
    ALLOWED_CATEGORY_SORT_FIELDS.has(field) && (dir === "asc" || dir === "desc")
  );
}

/**
 * Builds an allowlisted query string matching `CategoryPublicController#listCategories`.
 */
export function buildPublicCategoriesQueryString(
  params: PublicCategoriesQueryParams = {},
): string {
  const search = new URLSearchParams();

  if (
    typeof params.page === "number" &&
    Number.isInteger(params.page) &&
    params.page >= 0
  ) {
    search.set("page", String(params.page));
  }
  if (
    typeof params.size === "number" &&
    Number.isInteger(params.size) &&
    params.size >= 1 &&
    params.size <= 100
  ) {
    search.set("size", String(params.size));
  }
  if (typeof params.sort === "string" && isValidCategorySort(params.sort)) {
    search.set("sort", params.sort);
  }

  const encoded = search.toString();
  return encoded ? `?${encoded}` : "";
}

function normalizeCategories(rawList: unknown): CategorySummaryResponse[] {
  if (!Array.isArray(rawList)) {
    return [];
  }
  return rawList.filter(
    (item): item is CategorySummaryResponse =>
      typeof item === "object" &&
      item !== null &&
      typeof (item as Partial<CategorySummaryResponse>).id === "string" &&
      typeof (item as Partial<CategorySummaryResponse>).name === "string" &&
      typeof (item as Partial<CategorySummaryResponse>).slug === "string",
  );
}

/**
 * Fetches active, non-deleted categories from `GET /api/v1/categories` statelessly.
 */
export async function fetchPublicCategories(
  params: PublicCategoriesQueryParams = {},
  options?: {
    timeoutMs?: number;
    fetchFn?: typeof fetch;
    apiBaseUrl?: string;
  },
): Promise<PublicCategoriesFetchResult> {
  const query = buildPublicCategoriesQueryString(params);
  const res = await fetchPublicApiJson<CategorySummaryResponse[]>(
    `/categories${query}`,
    {
      ...options,
      httpErrorMessage:
        "Hệ thống tạm thời chưa tải được danh mục món ăn từ máy chủ.",
      unavailableMessage:
        "Chưa thể kết nối tới máy chủ danh mục lúc này. Vui lòng thử lại sau ít phút.",
    },
  );

  if (!res.ok) {
    return {
      ok: false,
      items: [],
      meta: null,
      errorCode: res.errorCode,
      errorMessage: res.errorMessage,
    };
  }

  return {
    ok: true,
    items: normalizeCategories(res.data),
    meta: res.meta,
    errorCode: null,
    errorMessage: null,
  };
}
