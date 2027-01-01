import type {
  PublicRecipeSortDirection,
  PublicRecipeSortField,
  PublicRecipesQueryParams,
  RecipeDifficulty,
} from "./types";

export const RECIPE_DIRECTORY_DEFAULT_SIZE = 12;
export const RECIPE_DIRECTORY_MAX_SIZE = 100;
export const MAX_RECIPE_SEARCH_QUERY_LENGTH = 120;
export const MAX_RECIPE_FILTER_LENGTH = 120;
export const DEFAULT_RECIPE_SORT: PublicRecipeSort = "publishedAt,desc";

export type PublicRecipeSort =
  `${PublicRecipeSortField},${PublicRecipeSortDirection}`;

export type RawSearchParamsInput = Record<
  string,
  string | string[] | undefined
>;

export type ExploreTabMode = "catalog" | "ingredients";

export interface RecipeDirectoryQueryState {
  tab: ExploreTabMode;
  q: string;
  qValidationError: string | null;
  category: string;
  difficulty: RecipeDifficulty | null;
  maxCookTime: number | null;
  maxCalories: number | null;
  minProteinG: number | null;
  maxCarbsG: number | null;
  maxFatG: number | null;
  hasNutrition: boolean | null;
  tag: string;
  sort: PublicRecipeSort;
  page: number;
  size: number;
}

export const DIFFICULTY_FILTER_OPTIONS = [
  { value: "", label: "Tất cả độ khó" },
  { value: "EASY", label: "Dễ" },
  { value: "MEDIUM", label: "Trung bình" },
  { value: "HARD", label: "Nâng cao" },
] as const;

export const COOK_TIME_FILTER_OPTIONS = [
  { value: "", label: "Mọi thời gian nấu" },
  { value: "15", label: "Nấu ≤ 15 phút" },
  { value: "30", label: "Nấu ≤ 30 phút" },
  { value: "45", label: "Nấu ≤ 45 phút" },
  { value: "60", label: "Nấu ≤ 60 phút" },
] as const;

export const RECIPE_SORT_OPTIONS: readonly {
  value: PublicRecipeSort;
  label: string;
}[] = [
  { value: "publishedAt,desc", label: "Mới xuất bản" },
  { value: "title,asc", label: "Tên món A – Z" },
  { value: "title,desc", label: "Tên món Z – A" },
  { value: "cookTimeMinutes,asc", label: "Thời gian nấu nhanh nhất" },
  { value: "prepTimeMinutes,asc", label: "Chuẩn bị nhanh nhất" },
  { value: "servings,desc", label: "Nhiều khẩu phần nhất" },
] as const;

const ALLOWED_SORT_FIELDS = new Set<PublicRecipeSortField>([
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

function pickFirstParam(
  value: string | string[] | undefined,
): string | undefined {
  if (typeof value === "string") {
    return value;
  }
  if (Array.isArray(value)) {
    for (const item of value) {
      if (typeof item === "string" && item.trim() !== "") {
        return item;
      }
    }
    return typeof value[0] === "string" ? value[0] : undefined;
  }
  return undefined;
}

/**
 * Collapses repeated whitespace and trims edges cleanly matching Backend `NormalizationUtils.collapseWhitespace`.
 */
export function normalizeSearchKeyword(raw: string | undefined | null): string {
  if (typeof raw !== "string") {
    return "";
  }
  return raw.trim().replace(/\s+/g, " ");
}

export interface SearchKeywordValidationResult {
  ok: boolean;
  normalized: string;
  reason: "EMPTY" | "TOO_LONG" | null;
  errorMessage: string | null;
}

export function validateSearchKeyword(
  raw: string | undefined | null,
): SearchKeywordValidationResult {
  const normalized = normalizeSearchKeyword(raw);
  if (!normalized) {
    return {
      ok: false,
      normalized: "",
      reason: "EMPTY",
      errorMessage:
        "Vui lòng nhập tên món ăn, tóm tắt, mã công thức hoặc nguyên liệu để tìm kiếm.",
    };
  }
  if (normalized.length > MAX_RECIPE_SEARCH_QUERY_LENGTH) {
    return {
      ok: false,
      normalized,
      reason: "TOO_LONG",
      errorMessage: `Từ khóa tìm kiếm không được vượt quá ${MAX_RECIPE_SEARCH_QUERY_LENGTH} ký tự.`,
    };
  }
  return {
    ok: true,
    normalized,
    reason: null,
    errorMessage: null,
  };
}

function parseStrictNonNegativeInt(raw: string | undefined): number | null {
  if (!raw) {
    return null;
  }
  const trimmed = raw.trim();
  if (!/^\d+$/.test(trimmed)) {
    return null;
  }
  const parsed = Number.parseInt(trimmed, 10);
  if (!Number.isSafeInteger(parsed) || parsed < 0 || parsed > 100_000) {
    return null;
  }
  return parsed;
}

function parseStrictNonNegativeDecimal(raw: string | undefined): number | null {
  if (!raw) {
    return null;
  }
  const normalized = raw.trim().replace(",", ".");
  if (!/^\d+(\.\d{1,2})?$/.test(normalized)) {
    return null;
  }
  const parsed = Number(normalized);
  if (!Number.isFinite(parsed) || parsed < 0 || parsed > 999_999.99) {
    return null;
  }
  return parsed;
}

function parseNullableBoolean(raw: string | undefined): boolean | null {
  if (!raw) {
    return null;
  }
  const lower = raw.trim().toLowerCase();
  if (lower === "true") {
    return true;
  }
  if (lower === "false") {
    return false;
  }
  return null;
}

export function normalizeExploreTabParam(
  raw: string | undefined,
): ExploreTabMode {
  return raw?.trim().toLowerCase() === "ingredients" ? "ingredients" : "catalog";
}

export interface NutritionNumericFieldValidationResult {
  ok: boolean;
  value: number | null;
  errorMessage: string | null;
}

/**
 * Validates numeric nutrition filter inputs client-side prior to navigation/API execution.
 * Explicit zero (`0` / `0.00`) is valid; negative numbers and malformed strings are rejected.
 */
export function validateNutritionFilterInput(
  raw: string,
  options: { integerOnly: boolean; label: string; max?: number },
): NutritionNumericFieldValidationResult {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { ok: true, value: null, errorMessage: null };
  }
  const max = options.max ?? (options.integerOnly ? 100_000 : 999_999.99);
  const normalized = trimmed.replace(",", ".");
  if (/^-/.test(normalized)) {
    return {
      ok: false,
      value: null,
      errorMessage: `${options.label} không được là số âm (cho phép từ 0).`,
    };
  }
  const regex = options.integerOnly ? /^\d+$/ : /^\d+(\.\d{1,2})?$/;
  if (!regex.test(normalized)) {
    return {
      ok: false,
      value: null,
      errorMessage: options.integerOnly
        ? `${options.label} chỉ chấp nhận số nguyên không âm.`
        : `${options.label} chỉ chấp nhận số không âm (tối đa 2 chữ số thập phân).`,
    };
  }
  const parsed = options.integerOnly ? Number.parseInt(normalized, 10) : Number(normalized);
  if (!Number.isFinite(parsed) || parsed < 0 || parsed > max) {
    return {
      ok: false,
      value: null,
      errorMessage: `${options.label} phải nằm trong khoảng 0 đến ${max}.`,
    };
  }
  return { ok: true, value: parsed, errorMessage: null };
}

export function normalizeDifficultyParam(
  raw: string | undefined,
): RecipeDifficulty | null {
  if (!raw) {
    return null;
  }
  const upper = raw.trim().toUpperCase();
  if (upper === "EASY" || upper === "MEDIUM" || upper === "HARD") {
    return upper;
  }
  return null;
}

export function normalizeSortParam(
  raw: string | undefined,
): PublicRecipeSort {
  if (!raw) {
    return DEFAULT_RECIPE_SORT;
  }
  const trimmed = raw.trim();
  const parts = trimmed.split(",");
  if (parts.length !== 2) {
    return DEFAULT_RECIPE_SORT;
  }
  const field = parts[0].trim() as PublicRecipeSortField;
  const dir = parts[1].trim().toLowerCase() as PublicRecipeSortDirection;
  if (ALLOWED_SORT_FIELDS.has(field) && (dir === "asc" || dir === "desc")) {
    return `${field},${dir}`;
  }
  return DEFAULT_RECIPE_SORT;
}

/**
 * Parses and strictly allowlists URL query parameters for `/explore` and `/search`
 * against verified `RecipePublicController#listPublishedRecipes` parameters.
 */
export function parseRecipeDirectoryQuery(
  rawParams: RawSearchParamsInput,
): RecipeDirectoryQueryState {
  const tab = normalizeExploreTabParam(pickFirstParam(rawParams.tab));
  const rawQ = pickFirstParam(rawParams.q);
  const normalizedQ = normalizeSearchKeyword(rawQ);
  const qValidationError =
    normalizedQ.length > MAX_RECIPE_SEARCH_QUERY_LENGTH
      ? `Từ khóa tìm kiếm không được vượt quá ${MAX_RECIPE_SEARCH_QUERY_LENGTH} ký tự.`
      : null;

  const rawCategory = normalizeSearchKeyword(
    pickFirstParam(rawParams.category),
  );
  const category =
    rawCategory.length <= MAX_RECIPE_FILTER_LENGTH ? rawCategory : "";

  const difficulty = normalizeDifficultyParam(
    pickFirstParam(rawParams.difficulty),
  );

  const maxCookTime = parseStrictNonNegativeInt(
    pickFirstParam(rawParams.maxCookTime),
  );
  const maxCalories = parseStrictNonNegativeInt(
    pickFirstParam(rawParams.maxCalories),
  );
  const minProteinG = parseStrictNonNegativeDecimal(
    pickFirstParam(rawParams.minProteinG),
  );
  const maxCarbsG = parseStrictNonNegativeDecimal(
    pickFirstParam(rawParams.maxCarbsG),
  );
  const maxFatG = parseStrictNonNegativeDecimal(
    pickFirstParam(rawParams.maxFatG),
  );
  const hasNutrition = parseNullableBoolean(
    pickFirstParam(rawParams.hasNutrition),
  );

  const rawTag = normalizeSearchKeyword(pickFirstParam(rawParams.tag));
  const tag = rawTag.length <= MAX_RECIPE_FILTER_LENGTH ? rawTag : "";

  const sort = normalizeSortParam(pickFirstParam(rawParams.sort));

  const parsedPage = parseStrictNonNegativeInt(pickFirstParam(rawParams.page));
  const page = parsedPage ?? 0;

  const parsedSize = parseStrictNonNegativeInt(pickFirstParam(rawParams.size));
  const size =
    parsedSize !== null &&
    parsedSize >= 1 &&
    parsedSize <= RECIPE_DIRECTORY_MAX_SIZE
      ? parsedSize
      : RECIPE_DIRECTORY_DEFAULT_SIZE;

  return {
    tab,
    q: normalizedQ,
    qValidationError,
    category,
    difficulty,
    maxCookTime,
    maxCalories,
    minProteinG,
    maxCarbsG,
    maxFatG,
    hasNutrition,
    tag,
    sort,
    page,
    size,
  };
}

export function toPublicRecipesApiParams(
  state: RecipeDirectoryQueryState,
  options: { includeKeyword?: boolean } = {},
): PublicRecipesQueryParams {
  const includeKeyword = options.includeKeyword ?? true;
  const params: PublicRecipesQueryParams = {
    page: state.page,
    size: state.size,
    sort: state.sort,
  };

  if (
    includeKeyword &&
    state.q &&
    state.q.length <= MAX_RECIPE_SEARCH_QUERY_LENGTH
  ) {
    params.q = state.q;
  }
  if (state.category) {
    params.category = state.category;
  }
  if (state.difficulty) {
    params.difficulty = state.difficulty;
  }
  if (state.maxCookTime !== null) {
    params.maxCookTime = state.maxCookTime;
  }
  if (state.maxCalories !== null) {
    params.maxCalories = state.maxCalories;
  }
  if (state.minProteinG !== null) {
    params.minProteinG = state.minProteinG;
  }
  if (state.maxCarbsG !== null) {
    params.maxCarbsG = state.maxCarbsG;
  }
  if (state.maxFatG !== null) {
    params.maxFatG = state.maxFatG;
  }
  if (state.hasNutrition !== null) {
    params.hasNutrition = state.hasNutrition;
  }
  if (state.tag) {
    params.tag = state.tag;
  }

  return params;
}

export function createDefaultDirectoryState(): RecipeDirectoryQueryState {
  return {
    tab: "catalog",
    q: "",
    qValidationError: null,
    category: "",
    difficulty: null,
    maxCookTime: null,
    maxCalories: null,
    minProteinG: null,
    maxCarbsG: null,
    maxFatG: null,
    hasNutrition: null,
    tag: "",
    sort: DEFAULT_RECIPE_SORT,
    page: 0,
    size: RECIPE_DIRECTORY_DEFAULT_SIZE,
  };
}

function buildDirectorySearchParams(
  state: Partial<RecipeDirectoryQueryState>,
  includeKeyword: boolean,
): string {
  const search = new URLSearchParams();

  if (!includeKeyword && state.tab === "ingredients") {
    search.set("tab", "ingredients");
    const encodedTabOnly = search.toString();
    return encodedTabOnly ? `?${encodedTabOnly}` : "";
  }

  if (includeKeyword) {
    const q = normalizeSearchKeyword(state.q);
    if (q) {
      search.set("q", q);
    }
  }
  if (state.category && state.category.trim()) {
    search.set("category", state.category.trim());
  }
  if (state.difficulty) {
    search.set("difficulty", state.difficulty);
  }
  if (
    typeof state.maxCookTime === "number" &&
    Number.isInteger(state.maxCookTime) &&
    state.maxCookTime >= 0
  ) {
    search.set("maxCookTime", String(state.maxCookTime));
  }
  if (
    typeof state.maxCalories === "number" &&
    Number.isInteger(state.maxCalories) &&
    state.maxCalories >= 0
  ) {
    search.set("maxCalories", String(state.maxCalories));
  }
  if (
    typeof state.minProteinG === "number" &&
    Number.isFinite(state.minProteinG) &&
    state.minProteinG >= 0
  ) {
    search.set("minProteinG", String(state.minProteinG));
  }
  if (
    typeof state.maxCarbsG === "number" &&
    Number.isFinite(state.maxCarbsG) &&
    state.maxCarbsG >= 0
  ) {
    search.set("maxCarbsG", String(state.maxCarbsG));
  }
  if (
    typeof state.maxFatG === "number" &&
    Number.isFinite(state.maxFatG) &&
    state.maxFatG >= 0
  ) {
    search.set("maxFatG", String(state.maxFatG));
  }
  if (typeof state.hasNutrition === "boolean") {
    search.set("hasNutrition", String(state.hasNutrition));
  }
  if (state.tag && state.tag.trim()) {
    search.set("tag", state.tag.trim());
  }
  if (state.sort && state.sort !== DEFAULT_RECIPE_SORT) {
    search.set("sort", state.sort);
  }
  if (typeof state.page === "number" && state.page > 0) {
    search.set("page", String(state.page));
  }
  if (
    typeof state.size === "number" &&
    state.size >= 1 &&
    state.size <= RECIPE_DIRECTORY_MAX_SIZE &&
    state.size !== RECIPE_DIRECTORY_DEFAULT_SIZE
  ) {
    search.set("size", String(state.size));
  }

  const encoded = search.toString();
  return encoded ? `?${encoded}` : "";
}

/**
 * Builds canonical `/explore` URL preserving shareable allowlisted filters cleanly.
 */
export function buildExploreHref(
  state: Partial<RecipeDirectoryQueryState> = {},
): string {
  return `/explore${buildDirectorySearchParams(state, false)}`;
}

/**
 * Builds canonical `/search?q=...` URL encoding Vietnamese keywords and filters safely.
 */
export function buildSearchHref(
  state: Partial<RecipeDirectoryQueryState> = {},
): string {
  return `/search${buildDirectorySearchParams(state, true)}`;
}

export function hasActiveExploreFilters(
  state: RecipeDirectoryQueryState,
): boolean {
  return Boolean(
    state.category ||
      state.difficulty ||
      state.maxCookTime !== null ||
      state.maxCalories !== null ||
      state.minProteinG !== null ||
      state.maxCarbsG !== null ||
      state.maxFatG !== null ||
      state.hasNutrition !== null ||
      state.tag ||
      state.sort !== DEFAULT_RECIPE_SORT,
  );
}

export function hasActiveSearchFilters(
  state: RecipeDirectoryQueryState,
): boolean {
  return hasActiveExploreFilters(state);
}
