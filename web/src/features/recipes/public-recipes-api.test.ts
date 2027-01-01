import { describe, expect, it, vi } from "vitest";
import { apiClient } from "@/lib/api-client";
import { ApiError } from "@/lib/errors";
import {
  buildPublicRecipesQueryString,
  executeSmartIngredientSearch,
  fetchPublicRecipeDetail,
  fetchPublicRecipes,
  filterEasyRecipes,
  filterStrictQuickRecipes,
} from "./public-recipes-api";
import type {
  RecipeDetailResponse,
  RecipeSummaryResponse,
} from "./types";

function makeRecipe(
  overrides: Partial<RecipeSummaryResponse> = {},
): RecipeSummaryResponse {
  return {
    id: "rec-1",
    recipeCode: "REC-001",
    title: "Phở bò Hà Nội",
    slug: "pho-bo-ha-noi",
    summary: "Nước dùng ninh xương ngọt thanh chuẩn vị truyền thống.",
    category: {
      id: "cat-1",
      code: "MON_NUOC",
      name: "Món nước",
      slug: "mon-nuoc",
      description: null,
      imageUrl: null,
      sortOrder: 1,
    },
    author: {
      id: "user-1",
      username: "minh_chef",
      fullName: "Đầu bếp Minh",
      avatarUrl: null,
      bio: null,
    },
    difficulty: "MEDIUM",
    prepTimeMinutes: 30,
    cookTimeMinutes: 120,
    totalTimeMinutes: 150,
    servings: 4,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    coverImageUrl: "https://res.cloudinary.com/cookly/image/upload/pho.jpg",
    calories: 520,
    tags: [{ id: "tag-1", name: "Bữa sáng", slug: "bua-sang" }],
    publishedAt: "2026-12-25T08:00:00Z",
    createdAt: "2026-12-24T08:00:00Z",
    updatedAt: "2026-12-25T08:00:00Z",
    ...overrides,
  };
}

describe("Public Recipes API helper (RSC safe)", () => {
  it("builds allowlisted query parameters and drops unsupported sort fields", () => {
    expect(
      buildPublicRecipesQueryString({
        q: "  phở bò ",
        category: "mon-nuoc",
        difficulty: "MEDIUM",
        maxCookTime: 45,
        maxCalories: 600,
        tag: "bua-sang",
        page: 0,
        size: 5,
        sort: "publishedAt,desc",
      }),
    ).toBe(
      "?q=ph%E1%BB%9F+b%C3%B2&category=mon-nuoc&difficulty=MEDIUM&maxCookTime=45&maxCalories=600&tag=bua-sang&page=0&size=5&sort=publishedAt%2Cdesc",
    );

    // Unsupported sort fields or negative limits must not pass through.
    expect(
      buildPublicRecipesQueryString({
        page: -1,
        size: 500,
        sort: "nonExistent,desc" as never,
      }),
    ).toBe("");
  });

  it("fetches published recipes without cookies/tokens and suppresses non-PUBLISHED records", async () => {
    let capturedInit: RequestInit | undefined;
    let capturedUrl = "";

    const mockFetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      capturedUrl = String(input);
      capturedInit = init;
      return new Response(
        JSON.stringify({
          success: true,
          timestamp: "2026-12-25T10:00:00Z",
          message: "Recipes retrieved successfully",
          data: [
            makeRecipe({ id: "pub-1", status: "PUBLISHED" }),
            makeRecipe({ id: "draft-leak", status: "DRAFT" }),
          ],
          meta: {
            page: 0,
            size: 5,
            totalElements: 1,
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

    const result = await fetchPublicRecipes(
      { page: 0, size: 5, sort: "publishedAt,desc" },
      { fetchFn: mockFetch, apiBaseUrl: "http://localhost:8080/api/v1" },
    );

    expect(capturedUrl).toBe(
      "http://localhost:8080/api/v1/recipes?page=0&size=5&sort=publishedAt%2Cdesc",
    );
    expect(capturedInit?.credentials).toBe("omit");
    expect(capturedInit?.headers).toEqual({ Accept: "application/json" });
    expect(result.ok).toBe(true);
    expect(result.items).toHaveLength(1);
    expect(result.items[0].id).toBe("pub-1");
    expect(result.meta?.totalElements).toBe(1);
  });

  it("handles HTTP errors and offline backend cleanly without throwing or leaking traces", async () => {
    const serverErrFetch = vi.fn(async () => {
      return new Response(
        JSON.stringify({
          success: false,
          status: 503,
          errorCode: "SERVICE_UNAVAILABLE",
          message: "Internal SQL state leaked",
        }),
        {
          status: 503,
          headers: { "content-type": "application/json" },
        },
      );
    }) as unknown as typeof fetch;

    const res503 = await fetchPublicRecipes(
      {},
      { fetchFn: serverErrFetch, apiBaseUrl: "http://localhost:8080/api/v1" },
    );
    expect(res503.ok).toBe(false);
    expect(res503.items).toEqual([]);
    expect(res503.errorCode).toBe("SERVICE_UNAVAILABLE");
    expect(res503.errorMessage).not.toContain("SQL");

    const networkErrFetch = vi.fn(async () => {
      throw new TypeError("fetch failed: ECONNREFUSED");
    }) as unknown as typeof fetch;

    const resNet = await fetchPublicRecipes(
      {},
      { fetchFn: networkErrFetch, apiBaseUrl: "http://localhost:8080/api/v1" },
    );
    expect(resNet.ok).toBe(false);
    expect(resNet.errorCode).toBe("BACKEND_UNAVAILABLE");
    expect(resNet.errorMessage).not.toContain("ECONNREFUSED");
  });
});

describe("WP03-C2 client-side editorial filters", () => {
  it("filterStrictQuickRecipes rejects recipes where cookTime <= 30 but prep + cook totalTimeMinutes > 30", () => {
    const validQuick = makeRecipe({
      id: "quick-ok",
      prepTimeMinutes: 10,
      cookTimeMinutes: 20,
      totalTimeMinutes: 30,
      status: "PUBLISHED",
    });
    const overTotal = makeRecipe({
      id: "quick-over-total",
      prepTimeMinutes: 20,
      cookTimeMinutes: 25,
      totalTimeMinutes: 45,
      status: "PUBLISHED",
    });
    const zeroTotal = makeRecipe({
      id: "quick-zero",
      prepTimeMinutes: 0,
      cookTimeMinutes: 0,
      totalTimeMinutes: 0,
      status: "PUBLISHED",
    });
    const draftQuick = makeRecipe({
      id: "quick-draft",
      prepTimeMinutes: 5,
      cookTimeMinutes: 10,
      totalTimeMinutes: 15,
      status: "DRAFT",
    });

    const filtered = filterStrictQuickRecipes(
      [validQuick, overTotal, zeroTotal, draftQuick],
      30,
    );

    expect(filtered.map((item) => item.id)).toEqual(["quick-ok"]);
  });

  it("filterEasyRecipes keeps only PUBLISHED recipes with difficulty EASY", () => {
    const easyPub = makeRecipe({
      id: "easy-pub",
      difficulty: "EASY",
      status: "PUBLISHED",
    });
    const mediumPub = makeRecipe({
      id: "med-pub",
      difficulty: "MEDIUM",
      status: "PUBLISHED",
    });
    const easyDraft = makeRecipe({
      id: "easy-draft",
      difficulty: "EASY",
      status: "DRAFT",
    });

    const filtered = filterEasyRecipes([easyPub, mediumPub, easyDraft]);
    expect(filtered.map((item) => item.id)).toEqual(["easy-pub"]);
  });
});

function makeDetailPayload(
  overrides: Partial<RecipeDetailResponse> = {},
): RecipeDetailResponse {
  return {
    id: "rec-detail-1",
    recipeCode: "REC-001",
    title: "Phở bò Hà Nội",
    slug: "pho-bo-ha-noi",
    summary: "Nước dùng ninh xương đậm vị thảo mộc.",
    description: "Câu chuyện món ăn truyền thống.",
    category: {
      id: "cat-1",
      code: "MON_NUOC",
      name: "Món nước",
      slug: "mon-nuoc",
      description: null,
      imageUrl: null,
      sortOrder: 1,
    },
    author: {
      id: "u-1",
      username: "minh",
      fullName: "Đầu bếp Minh",
      avatarUrl: null,
      bio: null,
    },
    difficulty: "MEDIUM",
    prepTimeMinutes: 25,
    cookTimeMinutes: 120,
    totalTimeMinutes: 145,
    servings: 4,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    reviewedBy: {
      id: "admin-secret",
      username: "mod",
      fullName: "Moderator",
      avatarUrl: null,
      bio: null,
    },
    reviewedAt: "2026-12-25T09:00:00Z",
    rejectionReason: "Should never leak to public view",
    publishedAt: "2026-12-25T10:00:00Z",
    createdAt: "2026-12-24T10:00:00Z",
    updatedAt: "2026-12-25T10:00:00Z",
    ingredients: [
      {
        id: "ing-2",
        ingredientId: null,
        ingredientName: "Bánh phở",
        groupName: null,
        quantity: 400,
        unit: "g",
        preparationNote: null,
        optional: false,
        sortOrder: 1,
      },
      {
        id: "ing-1",
        ingredientId: null,
        ingredientName: "Xương bò",
        groupName: "Nước dùng",
        quantity: 1000,
        unit: "g",
        preparationNote: "chần sơ",
        optional: false,
        sortOrder: 0,
      },
    ],
    cookingSteps: [
      {
        id: "step-2",
        stepNumber: 2,
        title: "Trụng bánh",
        instruction: "Chan nước dùng nóng.",
        durationSeconds: 300,
        tip: "Chan ngập bánh",
      },
      {
        id: "step-1",
        stepNumber: 1,
        title: "Ninh xương",
        instruction: "Ninh nhỏ lửa.",
        durationSeconds: null,
        tip: null,
      },
    ],
    images: [
      {
        id: "img-1",
        imageType: "COVER",
        cookingStepId: null,
        stepNumber: null,
        cloudinaryPublicId: "pho-cover",
        imageUrl: "https://res.cloudinary.com/cookly/image/upload/pho.jpg",
        altText: "Tô phở bò",
        primary: true,
        sortOrder: 0,
      },
    ],
    nutrition: {
      calories: 510,
      proteinG: 28,
      carbsG: 54,
      fatG: 16,
      fiberG: 2,
      sugarG: 3,
      sodiumMg: 820,
      servingUnit: "1 tô",
    },
    tags: [{ id: "tag-1", name: "Bữa sáng", slug: "bua-sang" }],
    ...overrides,
  };
}

describe("WP03-E fetchPublicRecipeDetail (RSC & security boundary)", () => {
  it("fetches GET /recipes/{slug} with credentials=omit, strips moderation metadata, and preserves ascending order", async () => {
    let capturedUrl = "";
    let capturedInit: RequestInit | undefined;

    const mockFetch = vi.fn(
      async (input: RequestInfo | URL, init?: RequestInit) => {
        capturedUrl = String(input);
        capturedInit = init;
        return new Response(
          JSON.stringify({
            success: true,
            status: 200,
            message: "Recipe retrieved successfully",
            data: makeDetailPayload(),
          }),
          {
            status: 200,
            headers: { "content-type": "application/json" },
          },
        );
      },
    ) as unknown as typeof fetch;

    const result = await fetchPublicRecipeDetail("Pho-Bo-Ha-Noi", {
      fetchFn: mockFetch,
      apiBaseUrl: "http://localhost:8080/api/v1",
    });

    expect(capturedUrl).toBe(
      "http://localhost:8080/api/v1/recipes/pho-bo-ha-noi",
    );
    expect(capturedInit?.credentials).toBe("omit");
    expect(capturedInit?.cache).toBe("no-store");
    expect(capturedInit?.headers).toEqual({ Accept: "application/json" });

    expect(result.ok).toBe(true);
    expect(result.fetchStatus).toBe("OK");
    expect(result.recipe?.ingredients.map((i) => i.id)).toEqual([
      "ing-1",
      "ing-2",
    ]);
    expect(result.recipe?.cookingSteps.map((s) => s.stepNumber)).toEqual([
      1, 2,
    ]);
    expect("reviewedBy" in (result.recipe as object)).toBe(false);
    expect("rejectionReason" in (result.recipe as object)).toBe(false);
  });

  it("short-circuits invalid slugs without calling fetch, and separates 404 Not Found, draft leak protection, and offline errors", async () => {
    const neverCalledFetch = vi.fn() as unknown as typeof fetch;
    const invalidRes = await fetchPublicRecipeDetail("../bad$slug", {
      fetchFn: neverCalledFetch,
    });
    expect(invalidRes.ok).toBe(false);
    expect(invalidRes.fetchStatus).toBe("INVALID_SLUG");
    expect(neverCalledFetch).not.toHaveBeenCalled();

    const notFoundFetch = vi.fn(async () => {
      return new Response(
        JSON.stringify({
          success: false,
          status: 404,
          errorCode: "RESOURCE_NOT_FOUND",
          message: "Recipe not found",
        }),
        { status: 404, headers: { "content-type": "application/json" } },
      );
    }) as unknown as typeof fetch;

    const notFoundRes = await fetchPublicRecipeDetail("khong-ton-tai", {
      fetchFn: notFoundFetch,
    });
    expect(notFoundRes.ok).toBe(false);
    expect(notFoundRes.fetchStatus).toBe("NOT_FOUND");

    const draftLeakFetch = vi.fn(async () => {
      return new Response(
        JSON.stringify({
          success: true,
          status: 200,
          data: makeDetailPayload({ status: "DRAFT" }),
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }) as unknown as typeof fetch;

    const draftRes = await fetchPublicRecipeDetail("ban-nhap", {
      fetchFn: draftLeakFetch,
    });
    expect(draftRes.ok).toBe(false);
    expect(draftRes.fetchStatus).toBe("NOT_FOUND");

    const offlineFetch = vi.fn(async () => {
      throw new TypeError("connect ECONNREFUSED 127.0.0.1:8080");
    }) as unknown as typeof fetch;

    const offlineRes = await fetchPublicRecipeDetail("pho-bo-ha-noi", {
      fetchFn: offlineFetch,
    });
    expect(offlineRes.ok).toBe(false);
    expect(offlineRes.fetchStatus).toBe("ERROR");
    expect(offlineRes.errorCode).toBe("BACKEND_UNAVAILABLE");
    expect(offlineRes.errorMessage).not.toContain("ECONNREFUSED");
  });
});

describe("WP05-5.2B Nutrition query serialization & Smart Ingredient Search API", () => {
  it("forwards nutrition filters including explicit 0 values in GET /recipes query string", async () => {
    let capturedUrl = "";
    const mockFetch = vi.fn(async (input: RequestInfo | URL) => {
      capturedUrl = String(input);
      return new Response(
        JSON.stringify({
          success: true,
          status: 200,
          data: [],
          meta: { page: 0, size: 12, totalElements: 0, totalPages: 0, hasNext: false },
        }),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    }) as unknown as typeof fetch;

    await fetchPublicRecipes(
      {
        maxCalories: 0,
        minProteinG: 0,
        maxCarbsG: 35.5,
        maxFatG: 12,
        hasNutrition: false,
      },
      { fetchFn: mockFetch, apiBaseUrl: "http://localhost:8080/api/v1" },
    );

    const parsed = new URL(capturedUrl);
    expect(parsed.searchParams.get("maxCalories")).toBe("0");
    expect(parsed.searchParams.get("minProteinG")).toBe("0");
    expect(parsed.searchParams.get("maxCarbsG")).toBe("35.5");
    expect(parsed.searchParams.get("maxFatG")).toBe("12");
    expect(parsed.searchParams.get("hasNutrition")).toBe("false");
  });

  it("executes POST /recipes/search/smart-ingredients honoring OPD-04 & bounds and normalizes response", async () => {
    const postSpy = vi.spyOn(apiClient, "post").mockResolvedValueOnce({
      data: {
        success: true,
        status: 200,
        data: [
          {
            recipe: makeRecipe({ id: "rec-smart-1", title: "Canh chua Dứa", calories: 0 }),
            matchedCount: 2,
            totalRequiredIngredients: 3,
            missingCount: 1,
            matchRatio: "0.6667",
            matchedIngredients: ["Dứa", "Cà chua"],
            missingIngredients: ["Cá lóc"],
            resolvedByAliases: [
              {
                input: "Thơm",
                ingredientId: "ing-dua",
                canonicalName: "Dứa",
                matchedTerm: "Thơm",
              },
            ],
            unrecognizedInputs: ["Hành tây tím"],
          },
        ],
        meta: { page: 0, size: 12, totalElements: 1, totalPages: 1, hasNext: false },
      },
    });

    try {
      const output = await executeSmartIngredientSearch(
        {
          ingredientIds: ["ing-dua"],
          ingredientNames: ["Cà chua", "Hành tây tím"],
        },
        { page: 1, size: 99 },
      );

      expect(postSpy).toHaveBeenCalledWith(
        "/recipes/search/smart-ingredients?page=1&size=12",
        {
          ingredientIds: ["ing-dua"],
          ingredientNames: ["Cà chua", "Hành tây tím"],
        },
        { signal: undefined },
      );
      expect(output.items).toHaveLength(1);
      expect(output.items[0].recipe.calories).toBe(0);
      expect(output.items[0].resolvedByAliases[0]?.canonicalName).toBe("Dứa");
      expect(output.items[0].unrecognizedInputs).toEqual(["Hành tây tím"]);

      postSpy.mockRejectedValueOnce(
        new ApiError({
          status: 429,
          errorCode: "RATE_LIMIT_EXCEEDED",
          message: "Rate limit exceeded",
          retryAfter: 12,
        }),
      );
      await expect(
        executeSmartIngredientSearch({ ingredientNames: ["Dứa"] }),
      ).rejects.toThrow(/12 giây|quá nhanh/i);
    } finally {
      postSpy.mockRestore();
    }
  });
});
