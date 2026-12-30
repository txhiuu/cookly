import { z } from "zod";
import type { RoleName, UserStatus } from "@/features/auth/types";
import { apiClient } from "@/lib/api-client";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  normalizeApiError,
} from "@/lib/errors";
import type { ApiResponse, PageMeta } from "@/types/api";
import {
  ADMIN_USER_ROLE_OPTIONS,
  ADMIN_USER_SORT_WHITELIST,
  ADMIN_USER_STATUS_OPTIONS,
  type AdminUpdateUserRolesPayload,
  type AdminUpdateUserStatusPayload,
  type AdminUserListParams,
  type AdminUserListResult,
  type AdminUserResponse,
  type AdminUserSortField,
} from "./types";

const ADMIN_USERS_BASE_PATH = "/admin/users";

const ALLOWED_SORT_SET = new Set<string>(ADMIN_USER_SORT_WHITELIST);
const ALLOWED_STATUS_SET = new Set<string>(ADMIN_USER_STATUS_OPTIONS);
const ALLOWED_ROLE_SET = new Set<string>(ADMIN_USER_ROLE_OPTIONS);

export const ADMIN_USER_SEARCH_MAX_LENGTH = 120;
export const DEFAULT_ADMIN_USER_PAGE_SIZE = 10;
export const DEFAULT_ADMIN_USER_SORT = "createdAt,desc";

export const USER_STATUS_META: Record<
  UserStatus,
  { label: string; description: string }
> = {
  ACTIVE: {
    label: "Hoạt động",
    description:
      "Cho phép đăng nhập bình thường. Kích hoạt lại không thu hồi các phiên đang có.",
  },
  LOCKED: {
    label: "Đã khóa",
    description:
      "Chặn đăng nhập và thu hồi toàn bộ Refresh Token cùng JWT hiện tại (ADMIN_STATUS_CHANGE).",
  },
  DISABLED: {
    label: "Vô hiệu hóa",
    description:
      "Ngưng hoạt động tài khoản, chặn đăng nhập và thu hồi toàn bộ phiên đang mở (ADMIN_STATUS_CHANGE).",
  },
};

export const USER_ROLE_META: Record<
  RoleName,
  { label: string; description: string }
> = {
  USER: {
    label: "USER",
    description:
      "Quyền người dùng tiêu chuẩn: duyệt, gửi và quản lý công thức cá nhân.",
  },
  ADMIN: {
    label: "ADMIN",
    description:
      "Quyền Quản trị viên: truy cập Admin Studio, kiểm duyệt nội dung và quản trị hệ thống.",
  },
};

export function areRoleSetsEqual(
  a: readonly RoleName[],
  b: readonly RoleName[],
): boolean {
  const setA = new Set(a);
  const setB = new Set(b);
  if (setA.size !== setB.size) {
    return false;
  }
  for (const role of setA) {
    if (!setB.has(role)) {
      return false;
    }
  }
  return true;
}

export function sortNormalizedRoles(roles: readonly RoleName[]): RoleName[] {
  const selected = new Set(roles);
  return ADMIN_USER_ROLE_OPTIONS.filter((role) => selected.has(role));
}

export const updateAdminUserStatusSchema = z.object({
  status: z.enum(ADMIN_USER_STATUS_OPTIONS),
  expectedAdminVersion: z
    .number()
    .int("Phiên bản quản trị (expectedAdminVersion) phải là số nguyên.")
    .min(0, "Phiên bản quản trị (expectedAdminVersion) không được âm."),
});

export const updateAdminUserRolesSchema = z.object({
  roles: z
    .array(z.enum(ADMIN_USER_ROLE_OPTIONS))
    .min(1, "Tài khoản bắt buộc phải có ít nhất 1 vai trò."),
  expectedAdminVersion: z
    .number()
    .int("Phiên bản quản trị (expectedAdminVersion) phải là số nguyên.")
    .min(0, "Phiên bản quản trị (expectedAdminVersion) không được âm."),
});

export function sanitizeAdminUserKeyword(raw: string | undefined): string {
  if (!raw) {
    return "";
  }
  const collapsed = raw.trim().replace(/\s+/g, " ");
  if (collapsed.length <= ADMIN_USER_SEARCH_MAX_LENGTH) {
    return collapsed;
  }
  return collapsed.slice(0, ADMIN_USER_SEARCH_MAX_LENGTH).trim();
}

export function isValidAdminUserSort(sortValue: string): boolean {
  const parts = sortValue.split(",");
  if (parts.length !== 2) {
    return false;
  }
  const [field, direction] = parts;
  return (
    ALLOWED_SORT_SET.has(field as AdminUserSortField) &&
    (direction === "asc" || direction === "desc")
  );
}

/**
 * Serializes `AdminUserController#listUsers` query parameters matching
 * Backend parameter names, enums, numeric bounds, and `ADMIN_USER_SORT_FIELDS`.
 */
export function buildAdminUsersQueryString(
  params: AdminUserListParams = {},
): string {
  const search = new URLSearchParams();

  const keyword = sanitizeAdminUserKeyword(params.q);
  if (keyword) {
    search.set("q", keyword);
  }

  if (params.status && ALLOWED_STATUS_SET.has(params.status)) {
    search.set("status", params.status);
  }

  if (params.role && ALLOWED_ROLE_SET.has(params.role)) {
    search.set("role", params.role);
  }

  if (typeof params.emailVerified === "boolean") {
    search.set("emailVerified", String(params.emailVerified));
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
      : DEFAULT_ADMIN_USER_PAGE_SIZE;
  search.set("size", String(size));

  const safeSort =
    typeof params.sort === "string" && isValidAdminUserSort(params.sort)
      ? params.sort
      : DEFAULT_ADMIN_USER_SORT;

  search.append("sort", safeSort);
  if (!safeSort.startsWith("id,")) {
    search.append("sort", "id,asc");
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

/**
 * Strictly maps Backend `UserResponse` to an allowlisted safe object, ensuring
 * `adminVersion` is present and sensitive auth fields (`authVersion`, `passwordHash`, tokens)
 * are never retained even if injected by unexpected intermediaries.
 */
export function normalizeAdminUserResponse(
  raw: AdminUserResponse,
): AdminUserResponse {
  if (
    !raw ||
    typeof raw.id !== "string" ||
    !raw.id.trim() ||
    typeof raw.email !== "string" ||
    !ALLOWED_STATUS_SET.has(raw.status) ||
    typeof raw.adminVersion !== "number" ||
    !Number.isInteger(raw.adminVersion) ||
    raw.adminVersion < 0
  ) {
    throw new ApiError({
      status: 500,
      errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
      message:
        "Phản hồi dữ liệu người dùng từ máy chủ không hợp lệ hoặc thiếu adminVersion.",
      hasBackendErrorContract: false,
    });
  }

  const rawRoles = Array.isArray(raw.roles) ? raw.roles : [];
  const normalizedRoles = sortNormalizedRoles(
    rawRoles.filter((role): role is RoleName => ALLOWED_ROLE_SET.has(role)),
  );

  return {
    id: raw.id,
    email: raw.email,
    username: typeof raw.username === "string" ? raw.username : null,
    fullName: typeof raw.fullName === "string" ? raw.fullName : "",
    avatarUrl: typeof raw.avatarUrl === "string" ? raw.avatarUrl : null,
    bio: typeof raw.bio === "string" ? raw.bio : null,
    status: raw.status,
    emailVerified: Boolean(raw.emailVerified),
    emailVerifiedAt:
      typeof raw.emailVerifiedAt === "string" ? raw.emailVerifiedAt : null,
    lastLoginAt: typeof raw.lastLoginAt === "string" ? raw.lastLoginAt : null,
    roles: normalizedRoles,
    createdAt: typeof raw.createdAt === "string" ? raw.createdAt : "",
    updatedAt: typeof raw.updatedAt === "string" ? raw.updatedAt : "",
    adminVersion: raw.adminVersion,
  };
}

function encodeUserId(id: string): string {
  const trimmed = id.trim();
  if (!trimmed) {
    throw new ApiError({
      status: 400,
      errorCode: BACKEND_ERROR_CODES.BAD_REQUEST,
      message: "Thiếu mã định danh người dùng.",
      hasBackendErrorContract: false,
    });
  }
  return encodeURIComponent(trimmed);
}

export async function fetchAdminUsers(
  params: AdminUserListParams = {},
  signal?: AbortSignal,
): Promise<AdminUserListResult> {
  const qs = buildAdminUsersQueryString(params);
  try {
    const response = await apiClient.get<ApiResponse<AdminUserResponse[]>>(
      `${ADMIN_USERS_BASE_PATH}?${qs}`,
      { signal },
    );
    const body = response.data;
    const rawItems = Array.isArray(body?.data) ? body.data : [];
    const items = rawItems.map(normalizeAdminUserResponse);
    const page =
      typeof params.page === "number" && params.page >= 0 ? params.page : 0;
    const size =
      typeof params.size === "number" && params.size >= 1
        ? params.size
        : DEFAULT_ADMIN_USER_PAGE_SIZE;

    return {
      items,
      meta: normalizePageMeta(body?.meta, page, size, items.length),
    };
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function fetchAdminUserById(
  id: string,
  signal?: AbortSignal,
): Promise<AdminUserResponse> {
  const encodedId = encodeUserId(id);
  try {
    const response = await apiClient.get<ApiResponse<AdminUserResponse>>(
      `${ADMIN_USERS_BASE_PATH}/${encodedId}`,
      { signal },
    );
    if (!response.data?.data) {
      throw new ApiError({
        status: 404,
        errorCode: BACKEND_ERROR_CODES.USER_NOT_FOUND,
        message: "Không tìm thấy người dùng.",
        hasBackendErrorContract: true,
      });
    }
    return normalizeAdminUserResponse(response.data.data);
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function updateAdminUserStatus(
  id: string,
  payload: AdminUpdateUserStatusPayload,
): Promise<AdminUserResponse> {
  const encodedId = encodeUserId(id);
  const parsed = updateAdminUserStatusSchema.safeParse(payload);
  if (!parsed.success) {
    throw new ApiError({
      status: 400,
      errorCode: BACKEND_ERROR_CODES.VALIDATION_ERROR,
      message:
        parsed.error.issues[0]?.message ??
        "Trạng thái hoặc phiên bản expectedAdminVersion không hợp lệ.",
      hasBackendErrorContract: false,
    });
  }

  try {
    const response = await apiClient.patch<ApiResponse<AdminUserResponse>>(
      `${ADMIN_USERS_BASE_PATH}/${encodedId}/status`,
      {
        status: parsed.data.status,
        expectedAdminVersion: parsed.data.expectedAdminVersion,
      },
    );
    if (!response.data?.data) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
        message: "Không nhận được dữ liệu người dùng sau khi cập nhật trạng thái.",
      });
    }
    return normalizeAdminUserResponse(response.data.data);
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function replaceAdminUserRoles(
  id: string,
  payload: AdminUpdateUserRolesPayload,
): Promise<AdminUserResponse> {
  const encodedId = encodeUserId(id);
  const normalizedInput: AdminUpdateUserRolesPayload = {
    roles: sortNormalizedRoles(payload.roles),
    expectedAdminVersion: payload.expectedAdminVersion,
  };
  const parsed = updateAdminUserRolesSchema.safeParse(normalizedInput);
  if (!parsed.success) {
    throw new ApiError({
      status: 400,
      errorCode: BACKEND_ERROR_CODES.VALIDATION_ERROR,
      message:
        parsed.error.issues[0]?.message ??
        "Danh sách vai trò hoặc phiên bản expectedAdminVersion không hợp lệ.",
      hasBackendErrorContract: false,
    });
  }

  try {
    const response = await apiClient.put<ApiResponse<AdminUserResponse>>(
      `${ADMIN_USERS_BASE_PATH}/${encodedId}/roles`,
      {
        roles: parsed.data.roles,
        expectedAdminVersion: parsed.data.expectedAdminVersion,
      },
    );
    if (!response.data?.data) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
        message: "Không nhận được dữ liệu người dùng sau khi cập nhật vai trò.",
      });
    }
    return normalizeAdminUserResponse(response.data.data);
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export type AdminUserErrorKind =
  | "USER_VERSION_CONFLICT"
  | "LAST_ACTIVE_ADMIN_REQUIRED"
  | "SELF_ADMIN_ACTION_NOT_ALLOWED"
  | "VALIDATION"
  | "UNAUTHORIZED"
  | "FORBIDDEN"
  | "NOT_FOUND"
  | "RATE_LIMITED"
  | "NETWORK"
  | "SERVER";

export interface MappedAdminUserError {
  kind: AdminUserErrorKind;
  status: number;
  errorCode: string;
  title: string;
  message: string;
  fieldErrors: Record<string, string>;
  retryAfterSeconds: number | null;
}

function buildFieldErrorMap(apiError: ApiError): Record<string, string> {
  const map: Record<string, string> = {};
  for (const item of apiError.fieldErrors) {
    if (!map[item.field]) {
      map[item.field] = item.message;
    }
  }
  return map;
}

export function mapAdminUserError(error: unknown): MappedAdminUserError {
  const apiError = normalizeApiError(error);
  const fieldErrors = buildFieldErrorMap(apiError);

  if (
    apiError.status === 401 ||
    apiError.errorCode === BACKEND_ERROR_CODES.UNAUTHORIZED ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_ACCESS_TOKEN
  ) {
    return {
      kind: "UNAUTHORIZED",
      status: 401,
      errorCode: apiError.errorCode,
      title: "Phiên đăng nhập đã hết hạn",
      message: "Phiên quản trị không còn hợp lệ. Vui lòng đăng nhập lại.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 403 ||
    apiError.errorCode === BACKEND_ERROR_CODES.FORBIDDEN ||
    apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_LOCKED ||
    apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_DISABLED
  ) {
    return {
      kind: "FORBIDDEN",
      status: 403,
      errorCode: apiError.errorCode,
      title: "Không có quyền truy cập",
      message:
        apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_LOCKED ||
        apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_DISABLED
          ? "Tài khoản quản trị hiện đang bị khóa hoặc vô hiệu hóa."
          : "Tài khoản của bạn không có quyền quản trị người dùng (ROLE_ADMIN).",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.USER_VERSION_CONFLICT &&
    (apiError.status === 409 || apiError.status === 0)
  ) {
    return {
      kind: "USER_VERSION_CONFLICT",
      status: 409,
      errorCode: BACKEND_ERROR_CODES.USER_VERSION_CONFLICT,
      title: "Tài khoản đã bị quản trị viên khác thay đổi (409 USER_VERSION_CONFLICT)",
      message:
        "Một quản trị viên khác vừa cập nhật trạng thái hoặc vai trò của tài khoản này trước bạn. Thao tác cũ đã bị từ chối và KHÔNG tự động gửi lại; toàn bộ lựa chọn bạn vừa chỉnh vẫn được giữ nguyên để bạn đối chiếu.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.LAST_ACTIVE_ADMIN_REQUIRED) {
    return {
      kind: "LAST_ACTIVE_ADMIN_REQUIRED",
      status: 409,
      errorCode: BACKEND_ERROR_CODES.LAST_ACTIVE_ADMIN_REQUIRED,
      title: "Không thể thực hiện với Quản trị viên hoạt động cuối cùng",
      message:
        "Hệ thống bắt buộc phải còn ít nhất một tài khoản ADMIN đang hoạt động. Không thể khóa, vô hiệu hóa hoặc gỡ vai trò ADMIN khỏi quản trị viên hoạt động cuối cùng.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.SELF_ADMIN_ACTION_NOT_ALLOWED ||
    apiError.status === 422
  ) {
    return {
      kind: "SELF_ADMIN_ACTION_NOT_ALLOWED",
      status: 422,
      errorCode:
        apiError.errorCode === BACKEND_ERROR_CODES.UNKNOWN_ERROR
          ? BACKEND_ERROR_CODES.SELF_ADMIN_ACTION_NOT_ALLOWED
          : apiError.errorCode,
      title: "Thao tác bị từ chối để bảo vệ tài khoản đang đăng nhập",
      message:
        "Backend không cho phép quản trị viên tự khóa, tự vô hiệu hóa hoặc tự gỡ vai trò ADMIN khỏi chính tài khoản mình.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 404 ||
    apiError.errorCode === BACKEND_ERROR_CODES.USER_NOT_FOUND ||
    apiError.errorCode === BACKEND_ERROR_CODES.RESOURCE_NOT_FOUND
  ) {
    return {
      kind: "NOT_FOUND",
      status: 404,
      errorCode: apiError.errorCode,
      title: "Không tìm thấy người dùng",
      message:
        "Tài khoản người dùng này không tồn tại hoặc đã bị xóa mềm khỏi hệ thống.",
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
        "Bạn đã gửi quá nhiều yêu cầu liên tiếp. Vui lòng đợi một lát rồi thử lại.",
      fieldErrors,
      retryAfterSeconds: apiError.retryAfter,
    };
  }

  if (
    apiError.status === 400 ||
    Object.keys(fieldErrors).length > 0 ||
    apiError.errorCode === BACKEND_ERROR_CODES.VALIDATION_ERROR ||
    apiError.errorCode === BACKEND_ERROR_CODES.ADMIN_VERSION_INVALID ||
    apiError.errorCode === BACKEND_ERROR_CODES.ROLES_REQUIRED ||
    apiError.errorCode === BACKEND_ERROR_CODES.ROLES_INVALID ||
    apiError.errorCode === BACKEND_ERROR_CODES.BAD_REQUEST ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_REQUEST_BODY
  ) {
    return {
      kind: "VALIDATION",
      status: apiError.status || 400,
      errorCode: apiError.errorCode,
      title: "Dữ liệu yêu cầu chưa hợp lệ",
      message:
        apiError.errorCode === BACKEND_ERROR_CODES.ADMIN_VERSION_INVALID
          ? "Phiên bản kiểm soát đồng thời expectedAdminVersion không hợp lệ. Vui lòng tải lại thông tin mới nhất."
          : apiError.errorCode === BACKEND_ERROR_CODES.ROLES_REQUIRED
            ? "Phải gán ít nhất 1 vai trò hợp lệ (USER hoặc ADMIN)."
            : apiError.message &&
                !/exception|sql|hibernate|java\./i.test(apiError.message)
              ? apiError.message
              : "Vui lòng kiểm tra lại giá trị nhập, bộ lọc hoặc tham số phân trang.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  if (apiError.isNetworkError || apiError.status === 0) {
    return {
      kind: "NETWORK",
      status: 0,
      errorCode: apiError.errorCode,
      title: "Không thể kết nối tới máy chủ",
      message:
        "Mạng tạm thời gián đoạn nên chưa xác nhận được thay đổi. Vui lòng kiểm tra kết nối và tải lại dữ liệu mới nhất trước khi thử lại.",
      fieldErrors,
      retryAfterSeconds: null,
    };
  }

  return {
    kind: "SERVER",
    status: apiError.status || 500,
    errorCode: apiError.errorCode,
    title: "Máy chủ gặp sự cố",
    message:
      "Hệ thống chưa thể hoàn tất yêu cầu quản trị người dùng lúc này. Vui lòng thử lại sau.",
    fieldErrors,
    retryAfterSeconds: null,
  };
}
