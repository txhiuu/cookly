import { apiClient } from "@/lib/api-client";
import { ApiError, BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import type { ApiResponse, PageMeta } from "@/types/api";
import {
  collapseIngredientWhitespace,
  evaluateIngredientSearchInput,
  INGREDIENT_LIMITS,
  isIngredientPgTrgmMode,
} from "./admin-ingredient-schemas";
import {
  ADMIN_INGREDIENT_SORT_WHITELIST,
  type AdminIngredientListParams,
  type AdminIngredientListResult,
  type AdminIngredientResponse,
  type AdminIngredientSortField,
  type AdminIngredientUpsertPayload,
} from "./types";

const ADMIN_INGREDIENTS_BASE_PATH = "/admin/ingredients";
const ALLOWED_SORT_SET = new Set<string>(ADMIN_INGREDIENT_SORT_WHITELIST);

export const DEFAULT_ADMIN_INGREDIENT_SORT = "name,asc";
export const DEFAULT_ADMIN_INGREDIENT_PAGE_SIZE = 10;

export function isValidAdminIngredientSort(sortValue: string): boolean {
  const parts = sortValue.split(",");
  if (parts.length !== 2) {
    return false;
  }
  const [field, direction] = parts;
  return (
    ALLOWED_SORT_SET.has(field as AdminIngredientSortField) &&
    (direction === "asc" || direction === "desc")
  );
}

/**
 * Serializes `IngredientAdminController#listIngredients` query parameters.
 * - Omits `q` when blank or invalid (<2 or >100 collapsed chars).
 * - Omits normal `sort` when Backend switches to `pg_trgm` relevance ordering
 *   (`q` active and `active !== false`), matching `IngredientServiceImpl`.
 */
export function buildAdminIngredientsQueryString(
  params: AdminIngredientListParams = {},
): string {
  const search = new URLSearchParams();

  const evaluatedSearch = evaluateIngredientSearchInput(params.q);
  const validQuery = evaluatedSearch.status === "valid" ? evaluatedSearch.query : "";
  if (validQuery) {
    search.set("q", validQuery);
  }

  const normalizedGroup = collapseIngredientWhitespace(
    params.ingredientGroup ?? "",
  );
  if (normalizedGroup) {
    search.set(
      "ingredientGroup",
      normalizedGroup.slice(0, INGREDIENT_LIMITS.groupMax),
    );
  }

  if (typeof params.active === "boolean") {
    search.set("active", String(params.active));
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
      : DEFAULT_ADMIN_INGREDIENT_PAGE_SIZE;
  search.set("size", String(size));

  const pgTrgmActive = isIngredientPgTrgmMode(validQuery, params.active ?? null);
  if (!pgTrgmActive) {
    const safeSort =
      typeof params.sort === "string" && isValidAdminIngredientSort(params.sort)
        ? params.sort
        : DEFAULT_ADMIN_INGREDIENT_SORT;
    search.append("sort", safeSort);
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

export async function fetchAdminIngredients(
  params: AdminIngredientListParams = {},
  signal?: AbortSignal,
): Promise<AdminIngredientListResult> {
  const queryString = buildAdminIngredientsQueryString(params);
  const response = await apiClient.get<ApiResponse<AdminIngredientResponse[]>>(
    `${ADMIN_INGREDIENTS_BASE_PATH}?${queryString}`,
    { signal },
  );

  const items = Array.isArray(response.data?.data) ? response.data.data : [];
  const meta = normalizePageMeta(
    response.data?.meta,
    params.page ?? 0,
    params.size ?? DEFAULT_ADMIN_INGREDIENT_PAGE_SIZE,
    items.length,
  );

  return { items, meta };
}

export async function fetchAdminIngredientById(
  id: string,
  signal?: AbortSignal,
): Promise<AdminIngredientResponse> {
  const response = await apiClient.get<ApiResponse<AdminIngredientResponse>>(
    `${ADMIN_INGREDIENTS_BASE_PATH}/${encodeURIComponent(id)}`,
    { signal },
  );
  return response.data.data;
}

export async function createAdminIngredient(
  payload: AdminIngredientUpsertPayload,
): Promise<AdminIngredientResponse> {
  const response = await apiClient.post<ApiResponse<AdminIngredientResponse>>(
    ADMIN_INGREDIENTS_BASE_PATH,
    payload,
  );
  return response.data.data;
}

export async function updateAdminIngredient(
  id: string,
  payload: AdminIngredientUpsertPayload,
): Promise<AdminIngredientResponse> {
  const response = await apiClient.put<ApiResponse<AdminIngredientResponse>>(
    `${ADMIN_INGREDIENTS_BASE_PATH}/${encodeURIComponent(id)}`,
    payload,
  );
  return response.data.data;
}

export async function updateAdminIngredientStatus(
  id: string,
  active: boolean,
): Promise<AdminIngredientResponse> {
  const response = await apiClient.patch<ApiResponse<AdminIngredientResponse>>(
    `${ADMIN_INGREDIENTS_BASE_PATH}/${encodeURIComponent(id)}/status`,
    { active },
  );
  return response.data.data;
}

export async function softDeleteAdminIngredient(id: string): Promise<void> {
  await apiClient.delete<ApiResponse<void>>(
    `${ADMIN_INGREDIENTS_BASE_PATH}/${encodeURIComponent(id)}`,
  );
}

export type IngredientFormFieldName =
  | "code"
  | "name"
  | "ingredientGroup"
  | "defaultUnit"
  | "allowedUnits"
  | "aliases"
  | "active"
  | "imageUrl"
  | "imagePublicId";

const KNOWN_INGREDIENT_FORM_FIELDS = new Set<string>([
  "code",
  "name",
  "ingredientGroup",
  "defaultUnit",
  "allowedUnits",
  "aliases",
  "active",
  "imageUrl",
  "imagePublicId",
]);

export interface MappedIngredientError {
  kind:
    | "FORBIDDEN"
    | "UNAUTHORIZED"
    | "NOT_FOUND"
    | "INGREDIENT_IN_USE"
    | "CONFLICT"
    | "VALIDATION"
    | "RATE_LIMITED"
    | "NETWORK"
    | "SERVER";
  title: string;
  message: string;
  fieldErrors: Partial<Record<IngredientFormFieldName, string>>;
  retryAfterSeconds: number | null;
}

function mapServerFieldKey(rawField: string): IngredientFormFieldName | null {
  const trimmed = rawField.trim();
  const normalizedBase = trimmed.replace(/\[\d+\]$/, "");
  if (KNOWN_INGREDIENT_FORM_FIELDS.has(normalizedBase)) {
    return normalizedBase as IngredientFormFieldName;
  }
  const lastSegment = normalizedBase.includes(".")
    ? normalizedBase.slice(normalizedBase.lastIndexOf(".") + 1)
    : normalizedBase;
  if (KNOWN_INGREDIENT_FORM_FIELDS.has(lastSegment)) {
    return lastSegment as IngredientFormFieldName;
  }
  return null;
}

/**
 * Translates Backend `ErrorResponsePayload` (Bean Validation `fieldErrors`,
 * 409 code/normalizedName/in-use conflicts, unit errors, `MEDIA_*`, 401/403/429)
 * into inline field bindings and a clear FeedbackBanner summary.
 */
export function mapAdminIngredientError(error: unknown): MappedIngredientError {
  const apiError: ApiError = normalizeApiError(error);
  const fieldErrors: Partial<Record<IngredientFormFieldName, string>> = {};

  for (const detail of apiError.fieldErrors) {
    const mappedField = mapServerFieldKey(detail.field);
    if (mappedField && !fieldErrors[mappedField]) {
      fieldErrors[mappedField] = detail.message;
    }
  }

  if (
    apiError.status === 403 ||
    apiError.errorCode === BACKEND_ERROR_CODES.FORBIDDEN
  ) {
    return {
      kind: "FORBIDDEN",
      title: "Không có quyền quản trị Nguyên liệu",
      message:
        "Máy chủ từ chối yêu cầu với mã 403 Forbidden. Tài khoản hiện tại không có quyền ROLE_ADMIN.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 401 ||
    apiError.errorCode === BACKEND_ERROR_CODES.UNAUTHORIZED
  ) {
    return {
      kind: "UNAUTHORIZED",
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
      title: "Nguyên liệu không tồn tại hoặc đã bị xóa",
      message:
        "Không tìm thấy nguyên liệu yêu cầu (có thể bản ghi đã bị xóa mềm ở phiên khác). Hãy làm mới danh sách.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INGREDIENT_IN_USE) {
    return {
      kind: "INGREDIENT_IN_USE",
      title: "Không thể xóa mềm nguyên liệu đang được sử dụng",
      message:
        "Nguyên liệu này đang được tham chiếu trong ít nhất một công thức chưa xóa trong hệ thống. Bạn có thể dùng thao tác Tắt hiển thị (PATCH /status) để ẩn khỏi lựa chọn mới.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INGREDIENT_CODE_ALREADY_EXISTS) {
    fieldErrors.code =
      "Mã nguyên liệu đã tồn tại ở một bản ghi chưa bị xóa mềm.";
    return {
      kind: "CONFLICT",
      title: "Trùng mã nguyên liệu",
      message: fieldErrors.code,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INGREDIENT_NAME_ALREADY_EXISTS) {
    fieldErrors.name =
      "Tên chuẩn hóa không dấu đã trùng với một nguyên liệu hoặc tên đồng nghĩa đang tồn tại.";
    return {
      kind: "CONFLICT",
      title: "Trùng tên chuẩn hóa (normalizedName)",
      message: fieldErrors.name,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INGREDIENT_ALIAS_CONFLICT) {
    fieldErrors.aliases =
      "Một hoặc nhiều tên đồng nghĩa (alias) sau chuẩn hóa đã thuộc về nguyên liệu khác đang tồn tại.";
    return {
      kind: "CONFLICT",
      title: "Trùng tên đồng nghĩa (alias)",
      message: fieldErrors.aliases,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_INGREDIENT_ALIAS) {
    fieldErrors.aliases =
      "Tên đồng nghĩa phải dài 2–120 ký tự chữ/số hợp lệ và không được chứa HTML.";
    return {
      kind: "VALIDATION",
      title: "Tên đồng nghĩa không hợp lệ",
      message: fieldErrors.aliases,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INGREDIENT_CODE_INVALID) {
    fieldErrors.code = apiError.message;
    return {
      kind: "VALIDATION",
      title: "Mã nguyên liệu không hợp lệ",
      message: apiError.message,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_INGREDIENT_NAME) {
    fieldErrors.name =
      "Tên nguyên liệu phải chứa chữ hoặc số hợp lệ trong phạm vi 120 ký tự.";
    return {
      kind: "VALIDATION",
      title: "Tên nguyên liệu không hợp lệ",
      message: fieldErrors.name,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_INGREDIENT_GROUP) {
    fieldErrors.ingredientGroup = apiError.message;
    return {
      kind: "VALIDATION",
      title: "Nhóm nguyên liệu không hợp lệ",
      message: apiError.message,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.SEARCH_KEYWORD_TOO_SHORT ||
    apiError.errorCode === BACKEND_ERROR_CODES.SEARCH_KEYWORD_TOO_LONG
  ) {
    return {
      kind: "VALIDATION",
      title: "Từ khóa tìm kiếm không hợp lệ",
      message:
        apiError.errorCode === BACKEND_ERROR_CODES.SEARCH_KEYWORD_TOO_SHORT
          ? "Từ khóa tìm kiếm phải dài từ 2 ký tự chữ hoặc số trở lên."
          : "Từ khóa tìm kiếm tối đa 100 ký tự.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_TEXT_INPUT) {
    const lowerMsg = apiError.message.toLowerCase();
    if (lowerMsg.startsWith("name")) {
      fieldErrors.name = "Tên nguyên liệu không được chứa thẻ HTML hoặc script.";
    } else if (lowerMsg.startsWith("defaultunit")) {
      fieldErrors.defaultUnit =
        "Đơn vị mặc định không được chứa thẻ HTML hoặc script.";
    } else if (lowerMsg.includes("allowedunits")) {
      fieldErrors.allowedUnits =
        "Đơn vị cho phép không được chứa thẻ HTML hoặc script.";
    } else if (lowerMsg.includes("aliases")) {
      fieldErrors.aliases =
        "Tên đồng nghĩa không được chứa thẻ HTML hoặc script.";
    }
    return {
      kind: "VALIDATION",
      title: "Nội dung văn bản không hợp lệ",
      message: apiError.message,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.MEDIA_PUBLIC_ID_REQUIRED ||
    apiError.errorCode === BACKEND_ERROR_CODES.MEDIA_ASSET_NOT_FOUND ||
    apiError.errorCode === BACKEND_ERROR_CODES.MEDIA_SCOPE_MISMATCH ||
    apiError.errorCode === BACKEND_ERROR_CODES.MEDIA_ASSET_NOT_STAGED ||
    apiError.errorCode === BACKEND_ERROR_CODES.MEDIA_ASSET_EXPIRED ||
    apiError.errorCode === BACKEND_ERROR_CODES.MEDIA_ASSET_NOT_ATTACHED ||
    apiError.errorCode === BACKEND_ERROR_CODES.MEDIA_ASSET_INVALID_URL
  ) {
    fieldErrors.imageUrl =
      apiError.errorCode === BACKEND_ERROR_CODES.MEDIA_PUBLIC_ID_REQUIRED
        ? "Môi trường hiện tại yêu cầu tải ảnh qua hệ thống staging thay vì nhập URL thủ công."
        : apiError.message;
    return {
      kind: "VALIDATION",
      title: "Tài sản ảnh nguyên liệu không hợp lệ",
      message: fieldErrors.imageUrl,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 400 ||
    apiError.errorCode === BACKEND_ERROR_CODES.VALIDATION_ERROR ||
    Object.keys(fieldErrors).length > 0
  ) {
    return {
      kind: "VALIDATION",
      title: "Dữ liệu nguyên liệu chưa hợp lệ",
      message:
        Object.keys(fieldErrors).length > 0
          ? "Vui lòng kiểm tra và chỉnh sửa các trường được đánh dấu bên dưới."
          : apiError.message,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.status === 409) {
    return {
      kind: "CONFLICT",
      title: "Xung đột dữ liệu nguyên liệu",
      message: apiError.message,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 429 ||
    apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED
  ) {
    return {
      kind: "RATE_LIMITED",
      title: "Thao tác quá nhanh",
      message:
        apiError.retryAfter && apiError.retryAfter > 0
          ? `Vui lòng thử lại sau ${apiError.retryAfter} giây.`
          : "Hệ thống đang giới hạn tần suất thao tác. Vui lòng thử lại sau ít phút.",
      fieldErrors,
      retryAfterSeconds: apiError.retryAfter,
    };
  }

  if (
    apiError.isNetworkError ||
    apiError.status === 0 ||
    apiError.status === 408 ||
    apiError.status === 504
  ) {
    return {
      kind: "NETWORK",
      title: "Không thể kết nối tới Backend",
      message:
        "Chưa nhận được phản hồi từ máy chủ Cookly Backend. Vui lòng kiểm tra kết nối và thử lại.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  return {
    kind: "SERVER",
    title: "Không thể hoàn tất thao tác nguyên liệu",
    message:
      apiError.message ||
      "Máy chủ gặp sự cố khi xử lý nguyên liệu. Vui lòng thử lại sau.",
    fieldErrors,
    retryAfterSeconds: null,
  };
}
