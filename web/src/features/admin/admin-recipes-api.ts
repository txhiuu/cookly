import { apiClient } from "@/lib/api-client";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  normalizeApiError,
  readHeaderCaseInsensitive,
} from "@/lib/errors";
import type { ApiResponse, PageMeta } from "@/types/api";
import {
  ADMIN_RECIPE_DIFFICULTY_OPTIONS,
  ADMIN_RECIPE_SORT_WHITELIST,
  ADMIN_RECIPE_SOURCE_OPTIONS,
  ADMIN_RECIPE_STATUS_OPTIONS,
  type AdminCreateRecipePayload,
  type AdminModerationLogListParams,
  type AdminModerationLogListResult,
  type AdminModerationLogResponse,
  type AdminRecipeDetailResponse,
  type AdminRecipeDetailWithEtag,
  type AdminRecipeListParams,
  type AdminRecipeListResult,
  type AdminRecipeSortField,
  type AdminRecipeSummaryResponse,
  type AdminRejectRecipePayload,
  type AdminUpdateRecipePayload,
} from "./types";

const ADMIN_RECIPES_BASE_PATH = "/admin/recipes";
const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

const ALLOWED_SORT_SET = new Set<string>(ADMIN_RECIPE_SORT_WHITELIST);
const ALLOWED_STATUS_SET = new Set<string>(ADMIN_RECIPE_STATUS_OPTIONS);
const ALLOWED_SOURCE_SET = new Set<string>(ADMIN_RECIPE_SOURCE_OPTIONS);
const ALLOWED_DIFFICULTY_SET = new Set<string>(ADMIN_RECIPE_DIFFICULTY_OPTIONS);

export const ADMIN_RECIPE_SEARCH_MAX_LENGTH = 120;
export const DEFAULT_ADMIN_RECIPE_SORT = "createdAt,desc";
export const DEFAULT_ADMIN_RECIPE_PAGE_SIZE = 10;
export const DEFAULT_ADMIN_MODERATION_QUEUE_SORT = "createdAt,asc";
export const DEFAULT_ADMIN_MODERATION_LOG_PAGE_SIZE = 20;
export const MAX_REJECTION_REASON_LENGTH = 2000;

const REJECTION_HTML_TAG_PATTERN = /<\s*\/?\s*[a-zA-Z!][^>]*>/;
const REJECTION_JS_URI_PATTERN = /javascript\s*:/i;

/**
 * Extracts the opaque HTTP `ETag` header returned by the Backend.
 * Strictly returns `null` when absent — never parses or fabricates from JSON `version`.
 */
export function extractOpaqueEtagHeader(
  headers: Record<string, unknown> | undefined,
): string | null {
  return readHeaderCaseInsensitive(headers, "etag");
}

export function validateRejectionReasonInput(rawValue: string): string | null {
  const trimmed = rawValue.trim();
  if (!trimmed) {
    return "Vui lòng nhập lý do từ chối công thức.";
  }
  if (trimmed.length > MAX_REJECTION_REASON_LENGTH) {
    return `Lý do từ chối không được vượt quá ${MAX_REJECTION_REASON_LENGTH} ký tự.`;
  }
  if (
    REJECTION_HTML_TAG_PATTERN.test(trimmed) ||
    REJECTION_JS_URI_PATTERN.test(trimmed)
  ) {
    return "Lý do từ chối không được chứa mã HTML hoặc lệnh script.";
  }
  return null;
}

export function sanitizeAdminRecipeKeyword(raw: string | undefined): string {
  if (!raw) {
    return "";
  }
  const collapsed = raw.trim().replace(/\s+/g, " ");
  if (collapsed.length <= ADMIN_RECIPE_SEARCH_MAX_LENGTH) {
    return collapsed;
  }
  return collapsed.slice(0, ADMIN_RECIPE_SEARCH_MAX_LENGTH).trim();
}

export function isValidAdminRecipeSort(sortValue: string): boolean {
  const parts = sortValue.split(",");
  if (parts.length !== 2) {
    return false;
  }
  const [field, direction] = parts;
  return (
    ALLOWED_SORT_SET.has(field as AdminRecipeSortField) &&
    (direction === "asc" || direction === "desc")
  );
}

/**
 * Serializes `RecipeAdminController#listRecipes` query parameters strictly matching
 * Backend parameter names, enums, numeric bounds, and `ADMIN_SORT_FIELDS` whitelist.
 */
export function buildAdminRecipesQueryString(
  params: AdminRecipeListParams = {},
): string {
  const search = new URLSearchParams();

  const keyword = sanitizeAdminRecipeKeyword(params.q);
  if (keyword) {
    search.set("q", keyword);
  }

  if (params.status && ALLOWED_STATUS_SET.has(params.status)) {
    search.set("status", params.status);
  }

  if (params.sourceType && ALLOWED_SOURCE_SET.has(params.sourceType)) {
    search.set("sourceType", params.sourceType);
  }

  const category = sanitizeAdminRecipeKeyword(params.category ?? undefined);
  if (category) {
    search.set("category", category);
  }

  if (params.difficulty && ALLOWED_DIFFICULTY_SET.has(params.difficulty)) {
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

  const tag = sanitizeAdminRecipeKeyword(params.tag ?? undefined);
  if (tag) {
    search.set("tag", tag);
  }

  if (params.authorId && UUID_PATTERN.test(params.authorId.trim())) {
    search.set("authorId", params.authorId.trim());
  }

  if (params.includeDeleted === true) {
    search.set("includeDeleted", "true");
  }

  const page =
    typeof params.page === "number" &&
    Number.isInteger(params.page) &&
    params.page >= 0
      ? params.page
      : 0;
  search.set("page", String(page));

  const size =
    typeof params.size === "number" &&
    Number.isInteger(params.size) &&
    params.size >= 1 &&
    params.size <= 100
      ? params.size
      : DEFAULT_ADMIN_RECIPE_PAGE_SIZE;
  search.set("size", String(size));

  const safeSort =
    typeof params.sort === "string" && isValidAdminRecipeSort(params.sort)
      ? params.sort
      : DEFAULT_ADMIN_RECIPE_SORT;

  if (safeSort === DEFAULT_ADMIN_RECIPE_SORT) {
    search.append("sort", "createdAt,desc");
    search.append("sort", "id,asc");
  } else {
    search.append("sort", safeSort);
    if (!safeSort.startsWith("id,")) {
      search.append("sort", "id,asc");
    }
  }

  return search.toString();
}

function normalizePageMeta(
  rawMeta: PageMeta | undefined,
  fallbackPage: number,
  fallbackSize: number,
  itemCount: number,
): PageMeta {
  if (
    rawMeta &&
    typeof rawMeta.page === "number" &&
    typeof rawMeta.size === "number" &&
    typeof rawMeta.totalElements === "number" &&
    typeof rawMeta.totalPages === "number" &&
    typeof rawMeta.hasNext === "boolean"
  ) {
    return rawMeta;
  }

  return {
    page: fallbackPage,
    size: fallbackSize,
    totalElements: itemCount,
    totalPages: itemCount > 0 ? 1 : 0,
    hasNext: false,
  };
}

export async function fetchAdminRecipes(
  params: AdminRecipeListParams = {},
  signal?: AbortSignal,
): Promise<AdminRecipeListResult> {
  const queryString = buildAdminRecipesQueryString(params);
  const response = await apiClient.get<ApiResponse<AdminRecipeSummaryResponse[]>>(
    `${ADMIN_RECIPES_BASE_PATH}?${queryString}`,
    { signal },
  );

  const items = Array.isArray(response.data?.data) ? response.data.data : [];
  const meta = normalizePageMeta(
    response.data?.meta,
    params.page ?? 0,
    params.size ?? DEFAULT_ADMIN_RECIPE_PAGE_SIZE,
    items.length,
  );

  return { items, meta };
}

export async function fetchAdminRecipeByIdWithEtag(
  id: string,
  signal?: AbortSignal,
): Promise<AdminRecipeDetailWithEtag> {
  const response = await apiClient.get<ApiResponse<AdminRecipeDetailResponse>>(
    `${ADMIN_RECIPES_BASE_PATH}/${encodeURIComponent(id)}`,
    { signal },
  );
  return {
    recipe: response.data.data,
    etag: extractOpaqueEtagHeader(
      response.headers as Record<string, unknown> | undefined,
    ),
  };
}

export async function fetchAdminRecipeById(
  id: string,
  signal?: AbortSignal,
): Promise<AdminRecipeDetailResponse> {
  const result = await fetchAdminRecipeByIdWithEtag(id, signal);
  return result.recipe;
}

export async function publishAdminRecipe(
  id: string,
  ifMatch?: string | null,
): Promise<AdminRecipeDetailWithEtag> {
  const trimmedIfMatch =
    typeof ifMatch === "string" && ifMatch.trim().length > 0
      ? ifMatch.trim()
      : null;

  const response = await apiClient.patch<ApiResponse<AdminRecipeDetailResponse>>(
    `${ADMIN_RECIPES_BASE_PATH}/${encodeURIComponent(id)}/publish`,
    {},
    trimmedIfMatch ? { headers: { "If-Match": trimmedIfMatch } } : undefined,
  );

  return {
    recipe: response.data.data,
    etag: extractOpaqueEtagHeader(
      response.headers as Record<string, unknown> | undefined,
    ),
  };
}

export async function rejectAdminRecipe(
  id: string,
  ifMatch: string | null | undefined,
  payload: AdminRejectRecipePayload,
): Promise<AdminRecipeDetailWithEtag> {
  const trimmedIfMatch =
    typeof ifMatch === "string" && ifMatch.trim().length > 0
      ? ifMatch.trim()
      : null;

  const response = await apiClient.patch<ApiResponse<AdminRecipeDetailResponse>>(
    `${ADMIN_RECIPES_BASE_PATH}/${encodeURIComponent(id)}/reject`,
    { rejectionReason: payload.rejectionReason.trim() },
    trimmedIfMatch ? { headers: { "If-Match": trimmedIfMatch } } : undefined,
  );

  return {
    recipe: response.data.data,
    etag: extractOpaqueEtagHeader(
      response.headers as Record<string, unknown> | undefined,
    ),
  };
}

export async function fetchAdminRecipeModerationLogs(
  id: string,
  params: AdminModerationLogListParams = {},
  signal?: AbortSignal,
): Promise<AdminModerationLogListResult> {
  const page =
    typeof params.page === "number" &&
    Number.isInteger(params.page) &&
    params.page >= 0
      ? params.page
      : 0;
  const size =
    typeof params.size === "number" &&
    Number.isInteger(params.size) &&
    params.size >= 1
      ? Math.min(params.size, 100)
      : DEFAULT_ADMIN_MODERATION_LOG_PAGE_SIZE;

  const search = new URLSearchParams();
  search.set("page", String(page));
  search.set("size", String(size));

  const response = await apiClient.get<ApiResponse<AdminModerationLogResponse[]>>(
    `${ADMIN_RECIPES_BASE_PATH}/${encodeURIComponent(id)}/moderation-logs?${search.toString()}`,
    { signal },
  );

  const items = Array.isArray(response.data?.data) ? response.data.data : [];
  const meta = normalizePageMeta(response.data?.meta, page, size, items.length);

  return { items, meta };
}

export async function createAdminRecipe(
  payload: AdminCreateRecipePayload,
): Promise<AdminRecipeDetailResponse> {
  const response = await apiClient.post<ApiResponse<AdminRecipeDetailResponse>>(
    ADMIN_RECIPES_BASE_PATH,
    payload,
  );
  return response.data.data;
}

export async function updateAdminRecipe(
  id: string,
  payload: AdminUpdateRecipePayload,
): Promise<AdminRecipeDetailResponse> {
  const response = await apiClient.put<ApiResponse<AdminRecipeDetailResponse>>(
    `${ADMIN_RECIPES_BASE_PATH}/${encodeURIComponent(id)}`,
    payload,
  );
  return response.data.data;
}

export async function archiveAdminRecipe(
  id: string,
): Promise<AdminRecipeDetailResponse> {
  const response = await apiClient.patch<ApiResponse<AdminRecipeDetailResponse>>(
    `${ADMIN_RECIPES_BASE_PATH}/${encodeURIComponent(id)}/archive`,
    {},
  );
  return response.data.data;
}

export async function unarchiveAdminRecipe(
  id: string,
): Promise<AdminRecipeDetailResponse> {
  const response = await apiClient.patch<ApiResponse<AdminRecipeDetailResponse>>(
    `${ADMIN_RECIPES_BASE_PATH}/${encodeURIComponent(id)}/unarchive`,
    {},
  );
  return response.data.data;
}

export async function restoreAdminRecipe(
  id: string,
): Promise<AdminRecipeDetailResponse> {
  const response = await apiClient.patch<ApiResponse<AdminRecipeDetailResponse>>(
    `${ADMIN_RECIPES_BASE_PATH}/${encodeURIComponent(id)}/restore`,
    {},
  );
  return response.data.data;
}

export interface MappedAdminRecipeError {
  kind:
    | "PRECONDITION_REQUIRED"
    | "PRECONDITION_FAILED"
    | "INVALID_IF_MATCH"
    | "VERSION_CONFLICT"
    | "FORBIDDEN"
    | "UNAUTHORIZED"
    | "NOT_FOUND"
    | "STATE_TRANSITION"
    | "INCOMPLETE"
    | "CONFLICT"
    | "VALIDATION"
    | "RATE_LIMITED"
    | "NETWORK"
    | "SERVER";
  status: number;
  errorCode: string;
  title: string;
  message: string;
  fieldErrors: Record<string, string>;
  retryAfterSeconds: number | null;
}

/**
 * Normalizes Spring Bean Validation paths such as `ingredients[0].quantity`,
 * `cookingSteps[1].instruction`, `images[0].stepNumber`, or request prefixes into
 * form draft paths used by the Admin Recipe Editor.
 */
function normalizeServerRecipeFieldPath(rawField: string): string {
  const trimmed = rawField.trim().replace(/\[(\d+)\]/g, ".$1");
  if (!trimmed) {
    return "";
  }
  const withoutMethodPrefix = trimmed.replace(
    /^(?:createRecipe|updateRecipe)\.(?:request|arg\d+)\./,
    "",
  );
  if (/^images\.\d+\.stepNumber$/.test(withoutMethodPrefix)) {
    return withoutMethodPrefix.replace(/\.stepNumber$/, ".stepClientKey");
  }
  return withoutMethodPrefix;
}

export function mapAdminRecipeError(error: unknown): MappedAdminRecipeError {
  const apiError: ApiError = normalizeApiError(error);
  const fieldErrors: Record<string, string> = {};

  for (const detail of apiError.fieldErrors) {
    const normalized = normalizeServerRecipeFieldPath(detail.field);
    if (normalized && !fieldErrors[normalized]) {
      fieldErrors[normalized] = detail.message;
    }
  }

  if (
    apiError.status === 403 ||
    apiError.errorCode === BACKEND_ERROR_CODES.FORBIDDEN
  ) {
    return {
      kind: "FORBIDDEN",
      status: apiError.status,
      errorCode: apiError.errorCode,
      title: "Không có quyền quản trị Công thức",
      message:
        apiError.message ||
        "Máy chủ từ chối yêu cầu với mã 403 Forbidden. Tài khoản hiện tại không có quyền ROLE_ADMIN.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 401 ||
    apiError.errorCode === BACKEND_ERROR_CODES.UNAUTHORIZED ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_ACCESS_TOKEN
  ) {
    return {
      kind: "UNAUTHORIZED",
      status: apiError.status,
      errorCode: apiError.errorCode,
      title: "Phiên đăng nhập đã hết hạn",
      message:
        "Phiên xác thực không còn hiệu lực. Vui lòng đăng nhập lại bằng tài khoản Quản trị viên.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 404 ||
    apiError.errorCode === BACKEND_ERROR_CODES.RESOURCE_NOT_FOUND
  ) {
    return {
      kind: "NOT_FOUND",
      status: apiError.status,
      errorCode: apiError.errorCode,
      title: "Công thức không tồn tại hoặc đã bị xóa mềm",
      message:
        apiError.message ||
        "Không tìm thấy công thức yêu cầu (bản ghi có thể đã bị xóa mềm hoặc không tồn tại).",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 428 ||
    apiError.errorCode === BACKEND_ERROR_CODES.PRECONDITION_REQUIRED
  ) {
    return {
      kind: "PRECONDITION_REQUIRED",
      status: 428,
      errorCode: apiError.errorCode,
      title: "Thiếu điều kiện tiên quyết (If-Match)",
      message:
        apiError.message ||
        "Máy chủ yêu cầu header If-Match hợp lệ từ ETag của phản hồi GET mới nhất trước khi thực hiện kiểm duyệt.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 412 ||
    apiError.errorCode === BACKEND_ERROR_CODES.PRECONDITION_FAILED
  ) {
    return {
      kind: "PRECONDITION_FAILED",
      status: 412,
      errorCode: apiError.errorCode,
      title: "Công thức đã thay đổi trên máy chủ (ETag không còn khớp)",
      message:
        apiError.message ||
        "Một quản trị viên hoặc tác giả khác vừa thay đổi công thức này. Quyết định chưa được áp dụng; hãy xem lại bản mới nhất trước khi xác nhận.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_IF_MATCH) {
    return {
      kind: "INVALID_IF_MATCH",
      status: apiError.status || 400,
      errorCode: apiError.errorCode,
      title: "Header If-Match không hợp lệ",
      message:
        apiError.message ||
        "Header If-Match gửi lên không phải strong ETag đơn hợp lệ từ máy chủ.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.RECIPE_VERSION_CONFLICT ||
    (apiError.status === 409 && apiError.errorCode === "OPTIMISTIC_LOCK_CONFLICT")
  ) {
    return {
      kind: "VERSION_CONFLICT",
      status: 409,
      errorCode: apiError.errorCode,
      title: "Xung đột phiên bản cập nhật",
      message:
        apiError.message ||
        "Công thức đã bị chỉnh sửa bởi người khác trên máy chủ. Toàn bộ dữ liệu chưa lưu vẫn được giữ nguyên.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.RECIPE_INCOMPLETE) {
    return {
      kind: "INCOMPLETE",
      status: apiError.status || 422,
      errorCode: apiError.errorCode,
      title: "Nội dung công thức chưa đủ điều kiện",
      message:
        apiError.message ||
        "Công thức ở trạng thái Đã xuất bản hoặc Chờ duyệt bắt buộc có ít nhất 1 nguyên liệu và 1 bước nấu.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 422 ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_RECIPE_STATE_TRANSITION
  ) {
    return {
      kind: "STATE_TRANSITION",
      status: apiError.status || 422,
      errorCode: apiError.errorCode,
      title: "Trạng thái công thức không hợp lệ cho thao tác này",
      message:
        apiError.message ||
        "Trạng thái hiện tại của công thức trên máy chủ không cho phép thực hiện chuyển trạng thái này.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.RECIPE_CODE_ALREADY_EXISTS) {
    fieldErrors.recipeCode =
      fieldErrors.recipeCode ??
      "Mã công thức này đã tồn tại trong hệ thống.";
    return {
      kind: "CONFLICT",
      status: 409,
      errorCode: apiError.errorCode,
      title: "Trùng mã công thức",
      message: apiError.message || fieldErrors.recipeCode,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.RECIPE_SLUG_ALREADY_EXISTS) {
    fieldErrors.slug =
      fieldErrors.slug ??
      "Slug này đang được một công thức khác sử dụng.";
    return {
      kind: "CONFLICT",
      status: 409,
      errorCode: apiError.errorCode,
      title: "Trùng đường dẫn (slug)",
      message: apiError.message || fieldErrors.slug,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.status === 409) {
    return {
      kind: "CONFLICT",
      status: 409,
      errorCode: apiError.errorCode,
      title: "Xung đột ràng buộc dữ liệu",
      message:
        apiError.message ||
        "Không thể hoàn tất thao tác do ràng buộc dữ liệu trên máy chủ (ví dụ: slug hoặc danh mục/nguyên liệu tham chiếu).",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.status === 429) {
    return {
      kind: "RATE_LIMITED",
      status: 429,
      errorCode: apiError.errorCode,
      title: "Thao tác quá nhanh",
      message:
        apiError.message ||
        "Bạn đã gửi quá nhiều yêu cầu liên tiếp. Vui lòng thử lại sau ít giây.",
      fieldErrors,
      retryAfterSeconds: apiError.retryAfter,
    };
  }

  if (
    apiError.status === 400 ||
    Object.keys(fieldErrors).length > 0 ||
    apiError.errorCode === BACKEND_ERROR_CODES.VALIDATION_ERROR ||
    apiError.errorCode === BACKEND_ERROR_CODES.BAD_REQUEST ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_TEXT_INPUT ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_COOKING_STEPS ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_STEP_IMAGE_REFERENCE ||
    apiError.errorCode === BACKEND_ERROR_CODES.MULTIPLE_PRIMARY_IMAGES ||
    apiError.errorCode === BACKEND_ERROR_CODES.DUPLICATE_RECIPE_INGREDIENT
  ) {
    return {
      kind: "VALIDATION",
      status: apiError.status || 400,
      errorCode: apiError.errorCode,
      title: "Dữ liệu công thức chưa hợp lệ",
      message:
        apiError.message ||
        "Vui lòng kiểm tra lại các trường đánh dấu lỗi và thử lưu lại.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.isNetworkError || apiError.status === 0) {
    return {
      kind: "NETWORK",
      status: 0,
      errorCode: apiError.errorCode,
      title: "Không kết nối được máy chủ",
      message:
        "Vui lòng kiểm tra kết nối mạng hoặc tải lại dữ liệu trước khi thử lại.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  return {
    kind: "SERVER",
    status: apiError.status,
    errorCode: apiError.errorCode,
    title: "Máy chủ gặp sự cố",
    message:
      apiError.message ||
      "Không thể hoàn tất yêu cầu lúc này. Vui lòng thử lại sau.",
    fieldErrors,
    retryAfterSeconds: null,
  };
}
