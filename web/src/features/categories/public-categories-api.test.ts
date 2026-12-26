import { describe, expect, it, vi } from "vitest";
import {
  buildPublicCategoriesQueryString,
  fetchPublicCategories,
} from "./public-categories-api";
import type { CategorySummaryResponse } from "./types";

function makeCategory(
  overrides: Partial<CategorySummaryResponse> = {},
): CategorySummaryResponse {
  return {
    id: "cat-1",
    code: "MON_NUOC",
    name: "Món nước",
    slug: "mon-nuoc",
    description: "Phở, bún và các món nước truyền thống.",
    imageUrl: "https://res.cloudinary.com/cookly/image/upload/mon-nuoc.jpg",
    sortOrder: 1,
    ...overrides,
  };
}

describe("buildPublicCategoriesQueryString", () => {
  it("builds allowlisted query parameters matching CategoryPublicController", () => {
    const query = buildPublicCategoriesQueryString({
      page: 0,
      size: 8,
      sort: "sortOrder,asc",
    });

    expect(query).toBe("?page=0&size=8&sort=sortOrder%2Casc");
  });

  it("drops invalid paging values and unsupported sort fields", () => {
    const query = buildPublicCategoriesQueryString({
      page: -1,
      size: 200,
      // Cast bypasses compile-time type to verify runtime allowlist enforcement.
      sort: "recipeCount,desc" as never,
    });

    expect(query).toBe("");
  });
});

describe("fetchPublicCategories", () => {
  it("calls GET /categories statelessly without credentials or auth headers and parses DTO response", async () => {
    let capturedUrl = "";
    let capturedInit: RequestInit | undefined;

    const mockFetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      capturedUrl = String(input);
      capturedInit = init;
      return new Response(
        JSON.stringify({
          success: true,
          status: 200,
          message: "Categories retrieved",
          data: [
            makeCategory(),
            makeCategory({
              id: "cat-2",
              code: "BANH_NGOT",
              name: "Bánh ngọt",
              slug: "banh-ngot",
              description: null,
              imageUrl: null,
              sortOrder: 2,
            }),
          ],
          meta: {
            page: 0,
            size: 8,
            totalElements: 2,
            totalPages: 1,
            hasNext: false,
          },
        }),
        {
          status: 200,
          headers: { "content-type": "application/json" },
        },
      );
    }) as unknown as typeof fetch;

    const result = await fetchPublicCategories(
      { page: 0, size: 8, sort: "sortOrder,asc" },
      { fetchFn: mockFetch, apiBaseUrl: "http://localhost:8080/api/v1" },
    );

    expect(capturedUrl).toBe(
      "http://localhost:8080/api/v1/categories?page=0&size=8&sort=sortOrder%2Casc",
    );
    expect(capturedInit?.credentials).toBe("omit");
    expect(capturedInit?.cache).toBe("no-store");
    expect(capturedInit?.headers).toEqual({ Accept: "application/json" });
    expect(result.ok).toBe(true);
    expect(result.items).toHaveLength(2);
    expect(result.items[1].description).toBeNull();
    expect(result.items[1].imageUrl).toBeNull();
    expect(result.meta?.totalElements).toBe(2);
  });

  it("normalizes HTTP errors and offline backend failures safely", async () => {
    const httpErrorFetch = vi.fn(async () => {
      return new Response(
        JSON.stringify({
          success: false,
          status: 500,
          errorCode: "INTERNAL_ERROR",
          message: "jdbc connection leak detail",
        }),
        {
          status: 500,
          headers: { "content-type": "application/json" },
        },
      );
    }) as unknown as typeof fetch;

    const res500 = await fetchPublicCategories(
      {},
      { fetchFn: httpErrorFetch, apiBaseUrl: "http://localhost:8080/api/v1" },
    );
    expect(res500.ok).toBe(false);
    expect(res500.items).toEqual([]);
    expect(res500.errorCode).toBe("INTERNAL_ERROR");
    expect(res500.errorMessage).not.toContain("jdbc");

    const networkErrorFetch = vi.fn(async () => {
      throw new TypeError("fetch failed: ECONNREFUSED");
    }) as unknown as typeof fetch;

    const resOffline = await fetchPublicCategories(
      {},
      { fetchFn: networkErrorFetch, apiBaseUrl: "http://localhost:8080/api/v1" },
    );
    expect(resOffline.ok).toBe(false);
    expect(resOffline.items).toEqual([]);
    expect(resOffline.errorCode).toBe("BACKEND_UNAVAILABLE");
    expect(resOffline.errorMessage).not.toContain("ECONNREFUSED");
  });
});
