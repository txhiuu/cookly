import type { InternalAxiosRequestConfig } from "axios";
import { afterEach, describe, expect, it } from "vitest";
import { BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import {
  archiveAdminRecipe,
  buildAdminRecipesQueryString,
  createAdminRecipe,
  fetchAdminRecipeById,
  fetchAdminRecipes,
  mapAdminRecipeError,
  restoreAdminRecipe,
  unarchiveAdminRecipe,
  updateAdminRecipe,
} from "./admin-recipes-api";

describe("admin-recipes-api", () => {
  let restoreAdapters: (() => void) | null = null;

  afterEach(() => {
    restoreAdapters?.();
    restoreAdapters = null;
  });

  it("serializes query parameters strictly against RecipeAdminController contract", () => {
    const query = buildAdminRecipesQueryString({
      q: "  phở bò  ",
      status: "PUBLISHED",
      sourceType: "IMPORT",
      category: "mon-nuoc",
      difficulty: "MEDIUM",
      maxCookTime: 90,
      maxCalories: 600,
      tag: "gia-truyen",
      authorId: "11111111-1111-1111-1111-111111111111",
      includeDeleted: true,
      page: -5,
      size: 250,
      sort: "bogus,asc",
    });

    const params = new URLSearchParams(query);
    expect(params.get("q")).toBe("phở bò");
    expect(params.get("status")).toBe("PUBLISHED");
    expect(params.get("sourceType")).toBe("IMPORT");
    expect(params.get("category")).toBe("mon-nuoc");
    expect(params.get("difficulty")).toBe("MEDIUM");
    expect(params.get("maxCookTime")).toBe("90");
    expect(params.get("maxCalories")).toBe("600");
    expect(params.get("tag")).toBe("gia-truyen");
    expect(params.get("authorId")).toBe("11111111-1111-1111-1111-111111111111");
    expect(params.get("includeDeleted")).toBe("true");
    expect(params.get("page")).toBe("0");
    expect(params.get("size")).toBe("10");
    expect(params.getAll("sort")).toEqual(["createdAt,desc", "id,asc"]);
  });

  it("keeps allowlisted sort field without duplicating id tiebreaker", () => {
    const params = new URLSearchParams(
      buildAdminRecipesQueryString({ sort: "id,desc", page: 2, size: 50 }),
    );
    expect(params.getAll("sort")).toEqual(["id,desc"]);
    expect(params.get("page")).toBe("2");
    expect(params.get("size")).toBe("50");

    const titleParams = new URLSearchParams(
      buildAdminRecipesQueryString({ sort: "title,asc" }),
    );
    expect(titleParams.getAll("sort")).toEqual(["title,asc", "id,asc"]);
  });

  it("calls exact admin recipe GET, POST, PUT (with version, no If-Match), and PATCH lifecycle endpoints", async () => {
    const captured: {
      method?: string;
      url?: string;
      headers?: Record<string, unknown>;
      data?: unknown;
    }[] = [];

    restoreAdapters = installMockAdapters((config: InternalAxiosRequestConfig) => {
      captured.push({
        method: (config.method ?? "GET").toUpperCase(),
        url: config.url,
        headers: { ...(config.headers as Record<string, unknown>) },
        data: config.data ? JSON.parse(String(config.data)) : undefined,
      });

      if (config.url?.startsWith("/admin/recipes?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          message: "ok",
          data: [],
          meta: {
            page: 0,
            size: 20,
            totalElements: 0,
            totalPages: 0,
            hasNext: false,
          },
        });
      }
      return buildAxiosResponse(config, 200, {
        success: true,
        message: "ok",
        data: { id: "rec-1", recipeCode: "RCP-1", title: "Phở bò", version: 3 },
      });
    });

    await fetchAdminRecipes({ page: 0, size: 20 });
    await fetchAdminRecipeById("rec-1");
    await createAdminRecipe({
      recipeCode: "RCP-1",
      title: "Phở bò",
      slug: null,
      summary: null,
      description: null,
      categoryId: "cat-1",
      difficulty: "MEDIUM",
      prepTimeMinutes: 15,
      cookTimeMinutes: 60,
      servings: 2,
      ingredients: [],
      cookingSteps: [],
      images: [],
      nutrition: null,
      tags: [],
    });
    await updateAdminRecipe("rec-1", {
      title: "Phở bò mới",
      slug: null,
      summary: null,
      description: null,
      categoryId: "cat-1",
      difficulty: "MEDIUM",
      prepTimeMinutes: 15,
      cookTimeMinutes: 60,
      servings: 2,
      ingredients: [],
      cookingSteps: [],
      images: [],
      nutrition: null,
      tags: [],
      version: 2,
    });
    await archiveAdminRecipe("rec-1");
    await unarchiveAdminRecipe("rec-1");
    await restoreAdminRecipe("rec-1");

    expect(captured.map((c) => `${c.method} ${c.url}`)).toEqual([
      "GET /admin/recipes?page=0&size=20&sort=createdAt%2Cdesc&sort=id%2Casc",
      "GET /admin/recipes/rec-1",
      "POST /admin/recipes",
      "PUT /admin/recipes/rec-1",
      "PATCH /admin/recipes/rec-1/archive",
      "PATCH /admin/recipes/rec-1/unarchive",
      "PATCH /admin/recipes/rec-1/restore",
    ]);

    const putCall = captured[3];
    expect((putCall.data as { version: number }).version).toBe(2);
    expect(putCall.headers?.["If-Match"]).toBeUndefined();
    expect(putCall.headers?.["if-match"]).toBeUndefined();
  });

  it("maps 409 RECIPE_VERSION_CONFLICT, 422 incomplete/transition, 429 retry-after, and normalized field paths", () => {
    const dummyConfig = { headers: {} } as InternalAxiosRequestConfig;

    const versionConflict = buildAxiosHttpError(dummyConfig, 409, {
      errorCode: BACKEND_ERROR_CODES.RECIPE_VERSION_CONFLICT,
      message: "Recipe was modified by another admin.",
    });
    const mappedConflict = mapAdminRecipeError(versionConflict);
    expect(mappedConflict.kind).toBe("VERSION_CONFLICT");
    expect(mappedConflict.errorCode).toBe("RECIPE_VERSION_CONFLICT");

    const beanValidationErr = buildAxiosHttpError(dummyConfig, 400, {
      errorCode: BACKEND_ERROR_CODES.VALIDATION_ERROR,
      message: "Invalid request",
      fieldErrors: [
        { field: "ingredients[0].quantity", message: "Quantity invalid" },
        { field: "cookingSteps[1].instruction", message: "Blank step" },
        { field: "images[0].stepNumber", message: "Missing step" },
      ],
    });
    const mappedVal = mapAdminRecipeError(beanValidationErr);
    expect(mappedVal.kind).toBe("VALIDATION");
    expect(mappedVal.fieldErrors).toEqual({
      "ingredients.0.quantity": "Quantity invalid",
      "cookingSteps.1.instruction": "Blank step",
      "images.0.stepClientKey": "Missing step",
    });

    const incompleteErr = buildAxiosHttpError(dummyConfig, 422, {
      errorCode: BACKEND_ERROR_CODES.RECIPE_INCOMPLETE,
      message: "Need at least 1 ingredient",
    });
    expect(mapAdminRecipeError(incompleteErr).kind).toBe("INCOMPLETE");

    const rateLimitErr = buildAxiosHttpError(
      dummyConfig,
      429,
      { errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED, message: "Too fast" },
      { "retry-after": "15" },
    );
    const mappedRate = mapAdminRecipeError(rateLimitErr);
    expect(mappedRate.kind).toBe("RATE_LIMITED");
    expect(mappedRate.retryAfterSeconds).toBe(15);
  });
});
