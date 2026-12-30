import { apiClient } from "@/lib/api-client";
import { ApiError, BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import type { ApiResponse, PageMeta } from "@/types/api";
import {
  CATEGORY_LIMITS,
  collapseCategoryWhitespace,
} from "./admin-category-schemas";
import {
  ADMIN_CATEGORY_SORT_WHITELIST,
  type AdminCategoryListParams,
  type AdminCategoryListResult,
  type AdminCategoryResponse,
  type AdminCategorySortField,
  type AdminCategoryUpsertPayload,
} from "./types";

const ADMIN_CATEGORIES_BASE_PATH = "/admin/categories";
const ALLOWED_SORT_SET = new Set<string>(ADMIN_CATEGORY_SORT_WHITELIST);

export const DEFAULT_ADMIN_CATEGORY_SORT = "sortOrder,asc";
export const DEFAULT_ADMIN_CATEGORY_PAGE_SIZE = 10;

export function sanitizeCategorySearchKeyword(raw: string | undefined): string {
  if (!raw) {
    return "";
  }
  const collapsed = collapseCategoryWhitespace(raw);
  if (collapsed.length <= CATEGORY_LIMITS.searchKeywordMax) {
    return collapsed;
  }
  return collapsed.slice(0, CATEGORY_LIMITS.searchKeywordMax).trim();
}

export function isValidAdminCategorySort(sortValue: string): boolean {
  const parts = sortValue.split(",");
  if (parts.length !== 2) {
    return false;
  }
  const [field, direction] = parts;
  return (
    ALLOWED_SORT_SET.has(field as AdminCategorySortField) &&
    (direction === "asc" || direction === "desc")
  );
}

/**
 * Serializes `CategoryAdminController#listCategories` query parameters cleanly
 * using repeated `sort=property,dir` entries (avoiding Axios `sort[]=` brackets).
 */
export function buildAdminCategoriesQueryString(
  params: AdminCategoryListParams = {},
): string {
  const search = new URLSearchParams();

  const keyword = sanitizeCategorySearchKeyword(params.q);
  if (keyword) {
    search.set("q", keyword);
  }

  if (typeof params.active === "boolean") {
    search.set("active", String(params.active));
  }

  const page =
    typeof params.page === "number" && Number.isInteger(params.page) && params.page >= 0
      ? params.page
      : 0;
  search.set("page", String(page));

  const size =
    typeof params.size === "number" &&
    Number.isInteger(params.size) &&
    params.size >= 1 &&
    params.size <= 100
      ? params.size
      : DEFAULT_ADMIN_CATEGORY_PAGE_SIZE;
  search.set("size", String(size));

  const safeSort =
    typeof params.sort === "string" && isValidAdminCategorySort(params.sort)
      ? params.sort
      : DEFAULT_ADMIN_CATEGORY_SORT;

  if (safeSort === DEFAULT_ADMIN_CATEGORY_SORT) {
    search.append("sort", "sortOrder,asc");
    search.append("sort", "name,asc");
  } else {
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

export async function fetchAdminCategories(
  params: AdminCategoryListParams = {},
  signal?: AbortSignal,
): Promise<AdminCategoryListResult> {
  const queryString = buildAdminCategoriesQueryString(params);
  const response = await apiClient.get<ApiResponse<AdminCategoryResponse[]>>(
    `${ADMIN_CATEGORIES_BASE_PATH}?${queryString}`,
    { signal },
  );

  const items = Array.isArray(response.data?.data) ? response.data.data : [];
  const meta = normalizePageMeta(
    response.data?.meta,
    params.page ?? 0,
    params.size ?? DEFAULT_ADMIN_CATEGORY_PAGE_SIZE,
    items.length,
  );

  return { items, meta };
}

export async function fetchAdminCategoryById(
  id: string,
  signal?: AbortSignal,
): Promise<AdminCategoryResponse> {
  const response = await apiClient.get<ApiResponse<AdminCategoryResponse>>(
    `${ADMIN_CATEGORIES_BASE_PATH}/${encodeURIComponent(id)}`,
    { signal },
  );
  return response.data.data;
}

export async function createAdminCategory(
  payload: AdminCategoryUpsertPayload,
): Promise<AdminCategoryResponse> {
  const response = await apiClient.post<ApiResponse<AdminCategoryResponse>>(
    ADMIN_CATEGORIES_BASE_PATH,
    payload,
  );
  return response.data.data;
}

export async function updateAdminCategory(
  id: string,
  payload: AdminCategoryUpsertPayload,
): Promise<AdminCategoryResponse> {
  const response = await apiClient.put<ApiResponse<AdminCategoryResponse>>(
    `${ADMIN_CATEGORIES_BASE_PATH}/${encodeURIComponent(id)}`,
    payload,
  );
  return response.data.data;
}

export async function updateAdminCategoryStatus(
  id: string,
  active: boolean,
): Promise<AdminCategoryResponse> {
  const response = await apiClient.patch<ApiResponse<AdminCategoryResponse>>(
    `${ADMIN_CATEGORIES_BASE_PATH}/${encodeURIComponent(id)}/status`,
    { active },
  );
  return response.data.data;
}

export async function softDeleteAdminCategory(id: string): Promise<void> {
  await apiClient.delete<ApiResponse<void>>(
    `${ADMIN_CATEGORIES_BASE_PATH}/${encodeURIComponent(id)}`,
  );
}

export type CategoryFormFieldName =
  | "code"
  | "name"
  | "slug"
  | "description"
  | "sortOrder"
  | "active"
  | "imageUrl"
  | "imagePublicId";

const KNOWN_CATEGORY_FORM_FIELDS = new Set<string>([
  "code",
  "name",
  "slug",
  "description",
  "sortOrder",
  "active",
  "imageUrl",
  "imagePublicId",
]);

export interface MappedCategoryError {
  kind:
    | "FORBIDDEN"
    | "UNAUTHORIZED"
    | "NOT_FOUND"
    | "CATEGORY_IN_USE"
    | "CONFLICT"
    | "VALIDATION"
    | "RATE_LIMITED"
    | "NETWORK"
    | "SERVER";
  title: string;
  message: string;
  fieldErrors: Partial<Record<CategoryFormFieldName, string>>;
  retryAfterSeconds: number | null;
}

function mapServerFieldKey(rawField: string): CategoryFormFieldName | null {
  const trimmed = rawField.trim();
  if (KNOWN_CATEGORY_FORM_FIELDS.has(trimmed)) {
    return trimmed as CategoryFormFieldName;
  }
  const lastSegment = trimmed.includes(".")
    ? trimmed.slice(trimmed.lastIndexOf(".") + 1)
    : trimmed;
  if (KNOWN_CATEGORY_FORM_FIELDS.has(lastSegment)) {
    return lastSegment as CategoryFormFieldName;
  }
  return null;
}

/**
 * Translates Backend `ErrorResponsePayload` (Bean Validation `fieldErrors`,
 * 409 uniqueness/in-use conflicts, `INVALID_TEXT_INPUT`, media checks, 401/403/429)
 * into inline field bindings and a clear FeedbackBanner summary.
 */
export function mapAdminCategoryError(error: unknown): MappedCategoryError {
  const apiError: ApiError = normalizeApiError(error);
  const fieldErrors: Partial<Record<CategoryFormFieldName, string>> = {};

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
      title: "Không có quyền quản trị Danh mục",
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
      title: "Danh mục không tồn tại hoặc đã bị xóa",
      message:
        "Không tìm thấy danh mục yêu cầu (có thể bản ghi đã bị xóa mềm ở phiên khác). Hãy làm mới danh sách.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.CATEGORY_IN_USE) {
    return {
      kind: "CATEGORY_IN_USE",
      title: "Không thể xóa mềm danh mục đang được sử dụng",
      message:
        "Danh mục này đang được tham chiếu bởi ít nhất một công thức chưa xóa trong hệ thống. Bạn có thể dùng thao tác Tắt hiển thị (PATCH /status) để ẩn khỏi lựa chọn mới.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.CATEGORY_CODE_ALREADY_EXISTS) {
    fieldErrors.code =
      "Mã danh mục đã tồn tại ở một danh mục chưa bị xóa mềm.";
    return {
      kind: "CONFLICT",
      title: "Trùng mã danh mục",
      message: fieldErrors.code,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.CATEGORY_NAME_ALREADY_EXISTS) {
    fieldErrors.name =
      "Tên danh mục đã tồn tại ở một danh mục chưa bị xóa mềm.";
    return {
      kind: "CONFLICT",
      title: "Trùng tên danh mục",
      message: fieldErrors.name,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.CATEGORY_SLUG_ALREADY_EXISTS) {
    fieldErrors.slug =
      "Slug URL đã tồn tại ở một danh mục chưa bị xóa mềm. Hãy đặt slug khác hoặc đổi tên.";
    return {
      kind: "CONFLICT",
      title: "Trùng đường dẫn Slug",
      message: fieldErrors.slug,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.CATEGORY_CODE_INVALID) {
    fieldErrors.code = apiError.message;
    return {
      kind: "VALIDATION",
      title: "Mã danh mục không hợp lệ",
      message: apiError.message,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.CATEGORY_SLUG_INVALID) {
    fieldErrors.slug = apiError.message;
    return {
      kind: "VALIDATION",
      title: "Slug danh mục không hợp lệ",
      message: apiError.message,
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_TEXT_INPUT) {
    const lowerMsg = apiError.message.toLowerCase();
    if (lowerMsg.startsWith("name")) {
      fieldErrors.name = "Tên danh mục không được chứa thẻ HTML hoặc script.";
    } else if (lowerMsg.startsWith("description")) {
      fieldErrors.description = "Mô tả không được chứa thẻ HTML hoặc script.";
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
      title: "Tài sản ảnh danh mục không hợp lệ",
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
      title: "Dữ liệu danh mục chưa hợp lệ",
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
      title: "Xung đột dữ liệu danh mục",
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
    title: "Không thể hoàn tất thao tác danh mục",
    message:
      apiError.message ||
      "Máy chủ gặp sự cố khi xử lý danh mục. Vui lòng thử lại sau.",
    fieldErrors,
    retryAfterSeconds: null,
  };
}
