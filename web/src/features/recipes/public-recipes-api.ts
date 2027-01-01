import { apiClient } from "@/lib/api-client";
import { getUserFriendlyErrorMessage, normalizeApiError } from "@/lib/errors";
import { fetchPublicApiJson } from "@/lib/public-fetch";
import type { ApiResponse, PageMeta } from "@/types/api";
import {
  buildRecipeDetailApiPath,
  sanitizePublicMediaUrl,
  validateRecipeSlugOrId,
} from "./recipe-detail-helpers";
import type {
  AliasResolutionItem,
  CookingModeFetchResult,
  CookingModeResponse,
  CookingModeStepResponse,
  CookingStepResponse,
  PublicRecipeDetail,
  PublicRecipeDetailFetchResult,
  PublicRecipesFetchResult,
  PublicRecipesQueryParams,
  RecipeDetailResponse,
  RecipeImageResponse,
  RecipeIngredientResponse,
  RecipeSummaryResponse,
  SmartIngredientSearchRequestPayload,
  SmartIngredientSearchResult,
} from "./types";

const ALLOWED_SORT_FIELDS = new Set([
  "publishedAt",
  "createdAt",
  "updatedAt",
  "title",
  "cookTimeMinutes",
  "prepTimeMinutes",
  "servings",
  "difficulty",
  "id",
]);

function isValidSortParam(sortValue: string): boolean {
  const parts = sortValue.split(",");
  if (parts.length !== 2) {
    return false;
  }
  const [field, dir] = parts;
  return (
    ALLOWED_SORT_FIELDS.has(field) && (dir === "asc" || dir === "desc")
  );
}

/**
 * Builds an allowlisted query string matching `RecipePublicController#listPublishedRecipes`.
 */
export function buildPublicRecipesQueryString(
  params: PublicRecipesQueryParams = {},
): string {
  const search = new URLSearchParams();

  if (typeof params.q === "string" && params.q.trim()) {
    search.set("q", params.q.trim());
  }
  if (typeof params.category === "string" && params.category.trim()) {
    search.set("category", params.category.trim());
  }
  if (
    params.difficulty === "EASY" ||
    params.difficulty === "MEDIUM" ||
    params.difficulty === "HARD"
  ) {
    search.set("difficulty", params.difficulty);
  }
  if (
    typeof params.maxCookTime === "number" &&
    Number.isInteger(params.maxCookTime) &&
    params.maxCookTime >= 0
  ) {
    search.set("maxCookTime", String(params.maxCookTime));
  }
  if (
    typeof params.maxCalories === "number" &&
    Number.isInteger(params.maxCalories) &&
    params.maxCalories >= 0
  ) {
    search.set("maxCalories", String(params.maxCalories));
  }
  if (
    typeof params.minProteinG === "number" &&
    Number.isFinite(params.minProteinG) &&
    params.minProteinG >= 0 &&
    params.minProteinG <= 999_999.99
  ) {
    search.set("minProteinG", String(params.minProteinG));
  }
  if (
    typeof params.maxCarbsG === "number" &&
    Number.isFinite(params.maxCarbsG) &&
    params.maxCarbsG >= 0 &&
    params.maxCarbsG <= 999_999.99
  ) {
    search.set("maxCarbsG", String(params.maxCarbsG));
  }
  if (
    typeof params.maxFatG === "number" &&
    Number.isFinite(params.maxFatG) &&
    params.maxFatG >= 0 &&
    params.maxFatG <= 999_999.99
  ) {
    search.set("maxFatG", String(params.maxFatG));
  }
  if (typeof params.hasNutrition === "boolean") {
    search.set("hasNutrition", String(params.hasNutrition));
  }
  if (typeof params.tag === "string" && params.tag.trim()) {
    search.set("tag", params.tag.trim());
  }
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
  if (typeof params.sort === "string" && isValidSortParam(params.sort)) {
    search.set("sort", params.sort);
  }

  const encoded = search.toString();
  return encoded ? `?${encoded}` : "";
}

function normalizePublishedRecipeItems(
  rawList: unknown,
): RecipeSummaryResponse[] {
  if (!Array.isArray(rawList)) {
    return [];
  }
  return rawList.filter(
    (item): item is RecipeSummaryResponse =>
      typeof item === "object" &&
      item !== null &&
      typeof (item as Partial<RecipeSummaryResponse>).id === "string" &&
      typeof (item as Partial<RecipeSummaryResponse>).title === "string" &&
      (item as Partial<RecipeSummaryResponse>).status === "PUBLISHED",
  );
}

/**
 * Filters published recipes strictly satisfying total duration (prep + cook) <= `maxTotalMinutes`.
 * Backend `maxCookTime` filters `cookTimeMinutes`, so verifying `totalTimeMinutes` prevents longer
 * prep recipes from appearing under an under-30-minute total claim.
 */
export function filterStrictQuickRecipes(
  items: readonly RecipeSummaryResponse[],
  maxTotalMinutes = 30,
): RecipeSummaryResponse[] {
  return items.filter((item) => {
    if (item.status !== "PUBLISHED") {
      return false;
    }
    if (
      !Number.isFinite(item.cookTimeMinutes) ||
      !Number.isFinite(item.prepTimeMinutes) ||
      !Number.isFinite(item.totalTimeMinutes)
    ) {
      return false;
    }
    if (item.cookTimeMinutes < 0 || item.prepTimeMinutes < 0) {
      return false;
    }
    return (
      item.cookTimeMinutes <= maxTotalMinutes &&
      item.totalTimeMinutes > 0 &&
      item.totalTimeMinutes <= maxTotalMinutes
    );
  });
}

/**
 * Keeps strictly `PUBLISHED` recipes tagged with `difficulty === "EASY"`.
 */
export function filterEasyRecipes(
  items: readonly RecipeSummaryResponse[],
): RecipeSummaryResponse[] {
  return items.filter(
    (item) => item.status === "PUBLISHED" && item.difficulty === "EASY",
  );
}

/**
 * Fetches public (`PUBLISHED`) recipes strictly via stateless unauthenticated `fetch`.
 * Never attaches personal cookies, Access Tokens, or CSRF state so it remains safe for RSC boundaries.
 */
export async function fetchPublicRecipes(
  params: PublicRecipesQueryParams = {},
  options?: {
    timeoutMs?: number;
    fetchFn?: typeof fetch;
    apiBaseUrl?: string;
  },
): Promise<PublicRecipesFetchResult> {
  const query = buildPublicRecipesQueryString(params);
  const res = await fetchPublicApiJson<RecipeSummaryResponse[]>(
    `/recipes${query}`,
    {
      ...options,
      httpErrorMessage:
        "Hệ thống tạm thời chưa tải được danh sách công thức từ máy chủ.",
      unavailableMessage:
        "Chưa thể kết nối tới máy chủ công thức lúc này. Vui lòng thử lại sau ít phút.",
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
    items: normalizePublishedRecipeItems(res.data),
    meta: res.meta,
    errorCode: null,
    errorMessage: null,
  };
}

function normalizeIngredientItems(
  rawList: unknown,
): RecipeIngredientResponse[] {
  if (!Array.isArray(rawList)) {
    return [];
  }
  return rawList
    .filter(
      (item): item is RecipeIngredientResponse =>
        typeof item === "object" &&
        item !== null &&
        typeof (item as Partial<RecipeIngredientResponse>).id === "string" &&
        typeof (item as Partial<RecipeIngredientResponse>).ingredientName ===
          "string",
    )
    .map((item) => ({
      id: item.id,
      ingredientId:
        typeof item.ingredientId === "string" ? item.ingredientId : null,
      ingredientName: item.ingredientName,
      groupName: typeof item.groupName === "string" ? item.groupName : null,
      quantity:
        typeof item.quantity === "number" || typeof item.quantity === "string"
          ? item.quantity
          : null,
      unit: typeof item.unit === "string" ? item.unit : null,
      preparationNote:
        typeof item.preparationNote === "string" ? item.preparationNote : null,
      optional: Boolean(item.optional),
      sortOrder:
        typeof item.sortOrder === "number" && Number.isFinite(item.sortOrder)
          ? item.sortOrder
          : 0,
    }))
    .sort(
      (a, b) =>
        a.sortOrder - b.sortOrder ||
        a.ingredientName.localeCompare(b.ingredientName, "vi"),
    );
}

function normalizeCookingSteps(rawList: unknown): CookingStepResponse[] {
  if (!Array.isArray(rawList)) {
    return [];
  }
  return rawList
    .filter(
      (step): step is CookingStepResponse =>
        typeof step === "object" &&
        step !== null &&
        typeof (step as Partial<CookingStepResponse>).id === "string" &&
        typeof (step as Partial<CookingStepResponse>).instruction === "string" &&
        typeof (step as Partial<CookingStepResponse>).stepNumber === "number",
    )
    .map((step) => ({
      id: step.id,
      stepNumber: step.stepNumber,
      title: typeof step.title === "string" ? step.title : null,
      instruction: step.instruction,
      durationSeconds:
        typeof step.durationSeconds === "number" &&
        Number.isFinite(step.durationSeconds)
          ? step.durationSeconds
          : null,
      tip: typeof step.tip === "string" ? step.tip : null,
    }))
    .sort((a, b) => a.stepNumber - b.stepNumber);
}

function normalizeRecipeImages(rawList: unknown): RecipeImageResponse[] {
  if (!Array.isArray(rawList)) {
    return [];
  }
  return rawList
    .filter(
      (img): img is RecipeImageResponse =>
        typeof img === "object" &&
        img !== null &&
        typeof (img as Partial<RecipeImageResponse>).id === "string" &&
        ((img as Partial<RecipeImageResponse>).imageType === "COVER" ||
          (img as Partial<RecipeImageResponse>).imageType === "GALLERY" ||
          (img as Partial<RecipeImageResponse>).imageType === "STEP"),
    )
    .map((img) => ({
      id: img.id,
      imageType: img.imageType,
      cookingStepId:
        typeof img.cookingStepId === "string" ? img.cookingStepId : null,
      stepNumber:
        typeof img.stepNumber === "number" && Number.isFinite(img.stepNumber)
          ? img.stepNumber
          : null,
      cloudinaryPublicId:
        typeof img.cloudinaryPublicId === "string" ? img.cloudinaryPublicId : "",
      imageUrl: sanitizePublicMediaUrl(img.imageUrl),
      altText: typeof img.altText === "string" ? img.altText : null,
      primary: Boolean(img.primary),
      sortOrder:
        typeof img.sortOrder === "number" && Number.isFinite(img.sortOrder)
          ? img.sortOrder
          : 0,
    }))
    .sort((a, b) => a.sortOrder - b.sortOrder);
}

function normalizePublicRecipeDetail(
  rawDetail: unknown,
): PublicRecipeDetail | null {
  if (typeof rawDetail !== "object" || rawDetail === null) {
    return null;
  }

  const candidate = rawDetail as Partial<RecipeDetailResponse>;
  if (
    typeof candidate.id !== "string" ||
    typeof candidate.title !== "string" ||
    typeof candidate.slug !== "string" ||
    candidate.status !== "PUBLISHED"
  ) {
    return null;
  }

  const prepTimeMinutes =
    typeof candidate.prepTimeMinutes === "number" &&
    Number.isFinite(candidate.prepTimeMinutes) &&
    candidate.prepTimeMinutes >= 0
      ? candidate.prepTimeMinutes
      : 0;
  const cookTimeMinutes =
    typeof candidate.cookTimeMinutes === "number" &&
    Number.isFinite(candidate.cookTimeMinutes) &&
    candidate.cookTimeMinutes >= 0
      ? candidate.cookTimeMinutes
      : 0;
  const totalTimeMinutes =
    typeof candidate.totalTimeMinutes === "number" &&
    Number.isFinite(candidate.totalTimeMinutes) &&
    candidate.totalTimeMinutes >= 0
      ? candidate.totalTimeMinutes
      : prepTimeMinutes + cookTimeMinutes;

  return {
    id: candidate.id,
    recipeCode:
      typeof candidate.recipeCode === "string" ? candidate.recipeCode : "",
    title: candidate.title,
    slug: candidate.slug,
    summary: typeof candidate.summary === "string" ? candidate.summary : null,
    description:
      typeof candidate.description === "string" ? candidate.description : null,
    category: candidate.category ?? null,
    author: candidate.author ?? null,
    difficulty:
      candidate.difficulty === "EASY" ||
      candidate.difficulty === "MEDIUM" ||
      candidate.difficulty === "HARD"
        ? candidate.difficulty
        : "MEDIUM",
    prepTimeMinutes,
    cookTimeMinutes,
    totalTimeMinutes,
    servings:
      typeof candidate.servings === "number" &&
      Number.isFinite(candidate.servings) &&
      candidate.servings > 0
        ? candidate.servings
        : 1,
    status: "PUBLISHED",
    sourceType:
      candidate.sourceType === "IMPORT" ||
      candidate.sourceType === "USER_SUBMISSION"
        ? candidate.sourceType
        : "MANUAL",
    publishedAt:
      typeof candidate.publishedAt === "string" ? candidate.publishedAt : null,
    createdAt:
      typeof candidate.createdAt === "string" ? candidate.createdAt : "",
    updatedAt:
      typeof candidate.updatedAt === "string" ? candidate.updatedAt : "",
    ingredients: normalizeIngredientItems(candidate.ingredients),
    cookingSteps: normalizeCookingSteps(candidate.cookingSteps),
    images: normalizeRecipeImages(candidate.images),
    nutrition: candidate.nutrition ?? null,
    tags: Array.isArray(candidate.tags) ? candidate.tags : [],
  };
}

/**
 * Fetches a single public (`PUBLISHED`) recipe detail from `GET /api/v1/recipes/{slugOrId}`
 * strictly via stateless unauthenticated `fetch` (`credentials: "omit"`).
 * Distinguishes malformed slug, genuine 404 Not Found, and Backend availability failures.
 */
export async function fetchPublicRecipeDetail(
  rawSlugOrId: string,
  options?: {
    timeoutMs?: number;
    fetchFn?: typeof fetch;
    apiBaseUrl?: string;
  },
): Promise<PublicRecipeDetailFetchResult> {
  const validation = validateRecipeSlugOrId(rawSlugOrId);
  if (!validation.ok) {
    return {
      ok: false,
      fetchStatus: "INVALID_SLUG",
      recipe: null,
      errorCode: "INVALID_RECIPE_SLUG",
      errorMessage: validation.errorMessage,
    };
  }

  const res = await fetchPublicApiJson<RecipeDetailResponse>(
    buildRecipeDetailApiPath(validation.normalized),
    {
      ...options,
      httpErrorMessage:
        "Hệ thống tạm thời chưa tải được chi tiết công thức từ máy chủ.",
      unavailableMessage:
        "Chưa thể kết nối tới máy chủ công thức lúc này. Vui lòng thử lại sau ít phút.",
    },
  );

  if (!res.ok) {
    const isGenuineNotFound =
      res.httpStatus === 404 ||
      res.errorCode === "RESOURCE_NOT_FOUND" ||
      res.errorCode === "HTTP_404";

    if (isGenuineNotFound) {
      return {
        ok: false,
        fetchStatus: "NOT_FOUND",
        recipe: null,
        errorCode: res.errorCode ?? "RESOURCE_NOT_FOUND",
        errorMessage: "Không tìm thấy công thức đã xuất bản bạn yêu cầu.",
      };
    }

    return {
      ok: false,
      fetchStatus: "ERROR",
      recipe: null,
      errorCode: res.errorCode,
      errorMessage: res.errorMessage,
    };
  }

  const normalized = normalizePublicRecipeDetail(res.data);
  if (!normalized) {
    // Fail-closed: suppress missing or non-PUBLISHED payloads on public routes.
    return {
      ok: false,
      fetchStatus: "NOT_FOUND",
      recipe: null,
      errorCode: "RECIPE_NOT_PUBLISHED",
      errorMessage: "Công thức này hiện không khả dụng công khai.",
    };
  }

  return {
    ok: true,
    fetchStatus: "OK",
    recipe: normalized,
    errorCode: null,
    errorMessage: null,
  };
}

export const MAX_SMART_SEARCH_INGREDIENTS = 50;
export const MAX_SMART_SEARCH_PAGE_SIZE = 50;
export const DEFAULT_SMART_SEARCH_PAGE_SIZE = 12;

export interface ExecuteSmartIngredientSearchOptions {
  page?: number;
  size?: number;
  signal?: AbortSignal;
}

export interface ExecuteSmartIngredientSearchOutput {
  items: SmartIngredientSearchResult[];
  meta: PageMeta | null;
}

function normalizeAliasResolutions(raw: unknown): AliasResolutionItem[] {
  if (!Array.isArray(raw)) {
    return [];
  }
  return raw.filter(
    (item): item is AliasResolutionItem =>
      typeof item === "object" &&
      item !== null &&
      typeof (item as Partial<AliasResolutionItem>).input === "string" &&
      typeof (item as Partial<AliasResolutionItem>).canonicalName === "string",
  );
}

function normalizeStringList(raw: unknown): string[] {
  if (!Array.isArray(raw)) {
    return [];
  }
  return raw.filter((item): item is string => typeof item === "string");
}

function normalizeSmartSearchItems(rawList: unknown): SmartIngredientSearchResult[] {
  if (!Array.isArray(rawList)) {
    return [];
  }
  const normalized: SmartIngredientSearchResult[] = [];
  for (const rawItem of rawList) {
    if (typeof rawItem !== "object" || rawItem === null) {
      continue;
    }
    const candidate = rawItem as Partial<SmartIngredientSearchResult>;
    const validRecipes = normalizePublishedRecipeItems([candidate.recipe]);
    if (validRecipes.length === 0) {
      continue;
    }
    normalized.push({
      recipe: validRecipes[0],
      matchedCount:
        typeof candidate.matchedCount === "number" && Number.isFinite(candidate.matchedCount)
          ? candidate.matchedCount
          : 0,
      totalRequiredIngredients:
        typeof candidate.totalRequiredIngredients === "number" &&
        Number.isFinite(candidate.totalRequiredIngredients)
          ? candidate.totalRequiredIngredients
          : 0,
      missingCount:
        typeof candidate.missingCount === "number" && Number.isFinite(candidate.missingCount)
          ? candidate.missingCount
          : 0,
      matchRatio:
        typeof candidate.matchRatio === "number" || typeof candidate.matchRatio === "string"
          ? candidate.matchRatio
          : 0,
      matchedIngredients: normalizeStringList(candidate.matchedIngredients),
      missingIngredients: normalizeStringList(candidate.missingIngredients),
      resolvedByAliases: normalizeAliasResolutions(candidate.resolvedByAliases),
      unrecognizedInputs: normalizeStringList(candidate.unrecognizedInputs),
    });
  }
  return normalized;
}

/**
 * Executes stateless Smart Ingredient Search (`POST /api/v1/recipes/search/smart-ingredients`).
 * Respects `MAX_SMART_SEARCH_PAGE_SIZE = 50` and Backend required-only matching semantics (`OPD-04`).
 */
export async function executeSmartIngredientSearch(
  payload: SmartIngredientSearchRequestPayload,
  options: ExecuteSmartIngredientSearchOptions = {},
): Promise<ExecuteSmartIngredientSearchOutput> {
  const ingredientNames = Array.isArray(payload.ingredientNames)
    ? payload.ingredientNames
        .map((item) => item.trim().replace(/\s+/g, " "))
        .filter((item) => item.length > 0)
        .slice(0, MAX_SMART_SEARCH_INGREDIENTS)
    : [];
  const ingredientIds = Array.isArray(payload.ingredientIds)
    ? payload.ingredientIds.filter((item) => typeof item === "string" && item.trim()).slice(0, MAX_SMART_SEARCH_INGREDIENTS)
    : [];

  if (ingredientIds.length === 0 && ingredientNames.length === 0) {
    return { items: [], meta: null };
  }

  const page =
    typeof options.page === "number" && Number.isInteger(options.page) && options.page >= 0
      ? options.page
      : 0;
  const size =
    typeof options.size === "number" &&
    Number.isInteger(options.size) &&
    options.size >= 1 &&
    options.size <= MAX_SMART_SEARCH_PAGE_SIZE
      ? options.size
      : DEFAULT_SMART_SEARCH_PAGE_SIZE;

  const query = new URLSearchParams({
    page: String(page),
    size: String(size),
  });

  const body: SmartIngredientSearchRequestPayload = {};
  if (ingredientIds.length > 0) {
    body.ingredientIds = ingredientIds;
  }
  if (ingredientNames.length > 0) {
    body.ingredientNames = ingredientNames;
  }

  try {
    const response = await apiClient.post<ApiResponse<SmartIngredientSearchResult[]>>(
      `/recipes/search/smart-ingredients?${query.toString()}`,
      body,
      {
        signal: options.signal,
      },
    );

    return {
      items: normalizeSmartSearchItems(response.data?.data),
      meta: response.data?.meta ?? null,
    };
  } catch (error) {
    const normalized = normalizeApiError(error);
    if (normalized.isAborted) {
      throw normalized;
    }
    throw new Error(getUserFriendlyErrorMessage(normalized), { cause: normalized });
  }
}

function normalizeCookingModeSteps(rawList: unknown): CookingModeStepResponse[] {
  if (!Array.isArray(rawList)) {
    return [];
  }
  return rawList
    .filter(
      (step): step is CookingModeStepResponse =>
        typeof step === "object" &&
        step !== null &&
        typeof (step as Partial<CookingModeStepResponse>).id === "string" &&
        typeof (step as Partial<CookingModeStepResponse>).instruction === "string" &&
        typeof (step as Partial<CookingModeStepResponse>).stepNumber === "number",
    )
    .map((step) => ({
      id: step.id,
      stepNumber: step.stepNumber,
      title: typeof step.title === "string" ? step.title : null,
      instruction: step.instruction,
      durationSeconds:
        typeof step.durationSeconds === "number" &&
        Number.isFinite(step.durationSeconds)
          ? step.durationSeconds
          : null,
      tip: typeof step.tip === "string" ? step.tip : null,
      images: normalizeRecipeImages(step.images),
    }))
    .sort((a, b) => a.stepNumber - b.stepNumber);
}

function normalizeCookingModePayload(raw: unknown): CookingModeResponse | null {
  if (typeof raw !== "object" || raw === null) {
    return null;
  }
  const candidate = raw as Partial<CookingModeResponse>;
  if (
    typeof candidate.recipeId !== "string" ||
    typeof candidate.title !== "string" ||
    typeof candidate.slug !== "string"
  ) {
    return null;
  }
  const prepTimeMinutes =
    typeof candidate.prepTimeMinutes === "number" &&
    Number.isFinite(candidate.prepTimeMinutes) &&
    candidate.prepTimeMinutes >= 0
      ? candidate.prepTimeMinutes
      : 0;
  const cookTimeMinutes =
    typeof candidate.cookTimeMinutes === "number" &&
    Number.isFinite(candidate.cookTimeMinutes) &&
    candidate.cookTimeMinutes >= 0
      ? candidate.cookTimeMinutes
      : 0;
  const totalTimeMinutes =
    typeof candidate.totalTimeMinutes === "number" &&
    Number.isFinite(candidate.totalTimeMinutes) &&
    candidate.totalTimeMinutes >= 0
      ? candidate.totalTimeMinutes
      : prepTimeMinutes + cookTimeMinutes;

  return {
    recipeId: candidate.recipeId,
    recipeCode:
      typeof candidate.recipeCode === "string" ? candidate.recipeCode : "",
    title: candidate.title,
    slug: candidate.slug,
    prepTimeMinutes,
    cookTimeMinutes,
    totalTimeMinutes,
    servings:
      typeof candidate.servings === "number" &&
      Number.isFinite(candidate.servings) &&
      candidate.servings >= 1
        ? candidate.servings
        : 1,
    coverImageUrl: sanitizePublicMediaUrl(candidate.coverImageUrl),
    ingredients: normalizeIngredientItems(candidate.ingredients),
    steps: normalizeCookingModeSteps(candidate.steps),
  };
}

/**
 * Fetches step-by-step Cooking Mode payload from public `GET /api/v1/recipes/{id}/cooking-mode`.
 */
export async function fetchRecipeCookingMode(
  rawRecipeId: string,
  options?: {
    timeoutMs?: number;
    fetchFn?: typeof fetch;
    apiBaseUrl?: string;
  },
): Promise<CookingModeFetchResult> {
  const validation = validateRecipeSlugOrId(rawRecipeId);
  if (!validation.ok || !validation.isUuid) {
    return {
      ok: false,
      fetchStatus: "INVALID_SLUG",
      cookingMode: null,
      errorCode: "INVALID_RECIPE_ID",
      errorMessage: "Mã công thức không hợp lệ cho chế độ nấu.",
    };
  }

  const res = await fetchPublicApiJson<CookingModeResponse>(
    `/recipes/${encodeURIComponent(validation.normalized)}/cooking-mode`,
    {
      ...options,
      httpErrorMessage:
        "Hệ thống tạm thời chưa tải được dữ liệu chế độ nấu từ máy chủ.",
      unavailableMessage:
        "Chưa thể kết nối tới máy chủ để mở chế độ nấu lúc này. Vui lòng thử lại sau ít phút.",
    },
  );

  if (!res.ok) {
    const isGenuineNotFound =
      res.httpStatus === 404 ||
      res.errorCode === "RESOURCE_NOT_FOUND" ||
      res.errorCode === "RECIPE_NOT_FOUND" ||
      res.errorCode === "HTTP_404";

    if (isGenuineNotFound) {
      return {
        ok: false,
        fetchStatus: "NOT_FOUND",
        cookingMode: null,
        errorCode: res.errorCode ?? "RECIPE_NOT_FOUND",
        errorMessage: "Không tìm thấy công thức đã xuất bản cho chế độ nấu.",
      };
    }

    return {
      ok: false,
      fetchStatus: "ERROR",
      cookingMode: null,
      errorCode: res.errorCode,
      errorMessage: res.errorMessage,
    };
  }

  const normalized = normalizeCookingModePayload(res.data);
  if (!normalized) {
    return {
      ok: false,
      fetchStatus: "ERROR",
      cookingMode: null,
      errorCode: "INVALID_COOKING_MODE_PAYLOAD",
      errorMessage: "Dữ liệu chế độ nấu trả về từ máy chủ không hợp lệ.",
    };
  }

  return {
    ok: true,
    fetchStatus: "OK",
    cookingMode: normalized,
    errorCode: null,
    errorMessage: null,
  };
}

/**
 * Resolves a slug or UUID cleanly and retrieves `GET /api/v1/recipes/{id}/cooking-mode`.
 */
export async function fetchCookingModeBySlugOrId(
  rawSlugOrId: string,
  options?: {
    timeoutMs?: number;
    fetchFn?: typeof fetch;
    apiBaseUrl?: string;
  },
): Promise<CookingModeFetchResult> {
  const validation = validateRecipeSlugOrId(rawSlugOrId);
  if (!validation.ok) {
    return {
      ok: false,
      fetchStatus: "INVALID_SLUG",
      cookingMode: null,
      errorCode: "INVALID_RECIPE_SLUG",
      errorMessage: validation.errorMessage,
    };
  }

  if (validation.isUuid) {
    return fetchRecipeCookingMode(validation.normalized, options);
  }

  const detail = await fetchPublicRecipeDetail(validation.normalized, options);
  if (!detail.ok || !detail.recipe) {
    return {
      ok: false,
      fetchStatus: detail.fetchStatus,
      cookingMode: null,
      errorCode: detail.errorCode,
      errorMessage: detail.errorMessage,
    };
  }

  return fetchRecipeCookingMode(detail.recipe.id, options);
}
