import axios, { type AxiosHeaders } from "axios";
import type { ErrorResponsePayload, FieldErrorDetail } from "@/types/api";

export const BACKEND_ERROR_CODES = {
  VALIDATION_ERROR: "VALIDATION_ERROR",
  BAD_REQUEST: "BAD_REQUEST",
  INVALID_REQUEST_BODY: "INVALID_REQUEST_BODY",
  WEAK_PASSWORD: "WEAK_PASSWORD",
  PASSWORD_CONFIRMATION_MISMATCH: "PASSWORD_CONFIRMATION_MISMATCH",
  INVALID_CURRENT_PASSWORD: "INVALID_CURRENT_PASSWORD",
  PASSWORD_SAME_AS_OLD: "PASSWORD_SAME_AS_OLD",
  LOCAL_PASSWORD_NOT_SET: "LOCAL_PASSWORD_NOT_SET",
  INVALID_OR_EXPIRED_TOKEN: "INVALID_OR_EXPIRED_TOKEN",
  UNAUTHORIZED: "UNAUTHORIZED",
  INVALID_ACCESS_TOKEN: "INVALID_ACCESS_TOKEN",
  INVALID_CREDENTIALS: "INVALID_CREDENTIALS",
  INVALID_GOOGLE_TOKEN: "INVALID_GOOGLE_TOKEN",
  ACCOUNT_UNAVAILABLE: "ACCOUNT_UNAVAILABLE",
  REFRESH_TOKEN_INVALID: "REFRESH_TOKEN_INVALID",
  REFRESH_TOKEN_EXPIRED: "REFRESH_TOKEN_EXPIRED",
  REFRESH_TOKEN_REUSED: "REFRESH_TOKEN_REUSED",
  REFRESH_CONCURRENT_CONFLICT: "REFRESH_CONCURRENT_CONFLICT",
  CSRF_TOKEN_INVALID: "CSRF_TOKEN_INVALID",
  ORIGIN_NOT_ALLOWED: "ORIGIN_NOT_ALLOWED",
  ACCOUNT_LOCKED: "ACCOUNT_LOCKED",
  ACCOUNT_DISABLED: "ACCOUNT_DISABLED",
  FORBIDDEN: "FORBIDDEN",
  EMAIL_ALREADY_EXISTS: "EMAIL_ALREADY_EXISTS",
  USERNAME_ALREADY_EXISTS: "USERNAME_ALREADY_EXISTS",
  ACCOUNT_LINK_REQUIRES_VERIFICATION: "ACCOUNT_LINK_REQUIRES_VERIFICATION",
  GOOGLE_ACCOUNT_MISMATCH: "GOOGLE_ACCOUNT_MISMATCH",
  RESOURCE_NOT_FOUND: "RESOURCE_NOT_FOUND",
  DUPLICATE_RESOURCE: "DUPLICATE_RESOURCE",
  CATEGORY_CODE_ALREADY_EXISTS: "CATEGORY_CODE_ALREADY_EXISTS",
  CATEGORY_NAME_ALREADY_EXISTS: "CATEGORY_NAME_ALREADY_EXISTS",
  CATEGORY_SLUG_ALREADY_EXISTS: "CATEGORY_SLUG_ALREADY_EXISTS",
  CATEGORY_IN_USE: "CATEGORY_IN_USE",
  CATEGORY_CODE_INVALID: "CATEGORY_CODE_INVALID",
  CATEGORY_SLUG_INVALID: "CATEGORY_SLUG_INVALID",
  INGREDIENT_CODE_ALREADY_EXISTS: "INGREDIENT_CODE_ALREADY_EXISTS",
  INGREDIENT_NAME_ALREADY_EXISTS: "INGREDIENT_NAME_ALREADY_EXISTS",
  INGREDIENT_ALIAS_CONFLICT: "INGREDIENT_ALIAS_CONFLICT",
  INGREDIENT_IN_USE: "INGREDIENT_IN_USE",
  INGREDIENT_CODE_INVALID: "INGREDIENT_CODE_INVALID",
  INVALID_INGREDIENT_NAME: "INVALID_INGREDIENT_NAME",
  INVALID_INGREDIENT_ALIAS: "INVALID_INGREDIENT_ALIAS",
  INVALID_INGREDIENT_GROUP: "INVALID_INGREDIENT_GROUP",
  INVALID_TEXT_INPUT: "INVALID_TEXT_INPUT",
  RECIPE_VERSION_CONFLICT: "RECIPE_VERSION_CONFLICT",
  RECIPE_CODE_ALREADY_EXISTS: "RECIPE_CODE_ALREADY_EXISTS",
  RECIPE_SLUG_ALREADY_EXISTS: "RECIPE_SLUG_ALREADY_EXISTS",
  RECIPE_INCOMPLETE: "RECIPE_INCOMPLETE",
  INVALID_RECIPE_STATE_TRANSITION: "INVALID_RECIPE_STATE_TRANSITION",
  RECIPE_NOT_EDITABLE: "RECIPE_NOT_EDITABLE",
  RECIPE_NOT_PUBLIC: "RECIPE_NOT_PUBLIC",
  RECIPE_NOT_FOUND: "RECIPE_NOT_FOUND",
  MEAL_PLAN_NOT_FOUND: "MEAL_PLAN_NOT_FOUND",
  MEAL_PLAN_ENTRY_NOT_FOUND: "MEAL_PLAN_ENTRY_NOT_FOUND",
  SHOPPING_LIST_NOT_FOUND: "SHOPPING_LIST_NOT_FOUND",
  SHOPPING_LIST_ITEM_NOT_FOUND: "SHOPPING_LIST_ITEM_NOT_FOUND",
  INVALID_DATE_RANGE: "INVALID_DATE_RANGE",
  MEAL_PLAN_TOO_LONG: "MEAL_PLAN_TOO_LONG",
  INVALID_MEAL_SLOT: "INVALID_MEAL_SLOT",
  MEAL_SLOT_ALREADY_OCCUPIED: "MEAL_SLOT_ALREADY_OCCUPIED",
  IDEMPOTENCY_KEY_PAYLOAD_MISMATCH: "IDEMPOTENCY_KEY_PAYLOAD_MISMATCH",
  EMPTY_MEAL_PLAN_RANGE: "EMPTY_MEAL_PLAN_RANGE",
  MEAL_PLAN_LINK_REQUIRED: "MEAL_PLAN_LINK_REQUIRED",
  INVALID_COOKING_STEPS: "INVALID_COOKING_STEPS",
  INVALID_STEP_IMAGE_REFERENCE: "INVALID_STEP_IMAGE_REFERENCE",
  MULTIPLE_PRIMARY_IMAGES: "MULTIPLE_PRIMARY_IMAGES",
  DUPLICATE_RECIPE_INGREDIENT: "DUPLICATE_RECIPE_INGREDIENT",
  CATEGORY_INACTIVE: "CATEGORY_INACTIVE",
  CATEGORY_DELETED: "CATEGORY_DELETED",
  INGREDIENT_INACTIVE: "INGREDIENT_INACTIVE",
  INGREDIENT_DELETED: "INGREDIENT_DELETED",
  UNSUPPORTED_INGREDIENT_UNIT: "UNSUPPORTED_INGREDIENT_UNIT",
  TAG_SLUG_CONFLICT: "TAG_SLUG_CONFLICT",
  PRECONDITION_REQUIRED: "PRECONDITION_REQUIRED",
  PRECONDITION_FAILED: "PRECONDITION_FAILED",
  INVALID_IF_MATCH: "INVALID_IF_MATCH",
  SEARCH_KEYWORD_TOO_SHORT: "SEARCH_KEYWORD_TOO_SHORT",
  SEARCH_KEYWORD_TOO_LONG: "SEARCH_KEYWORD_TOO_LONG",
  MEDIA_STORAGE_DISABLED: "MEDIA_STORAGE_DISABLED",
  MEDIA_FILE_TOO_LARGE: "MEDIA_FILE_TOO_LARGE",
  UNSUPPORTED_MEDIA_TYPE: "UNSUPPORTED_MEDIA_TYPE",
  MEDIA_PUBLIC_ID_REQUIRED: "MEDIA_PUBLIC_ID_REQUIRED",
  MEDIA_ASSET_NOT_FOUND: "MEDIA_ASSET_NOT_FOUND",
  MEDIA_SCOPE_MISMATCH: "MEDIA_SCOPE_MISMATCH",
  MEDIA_ASSET_NOT_STAGED: "MEDIA_ASSET_NOT_STAGED",
  MEDIA_ASSET_EXPIRED: "MEDIA_ASSET_EXPIRED",
  MEDIA_ASSET_NOT_ATTACHED: "MEDIA_ASSET_NOT_ATTACHED",
  MEDIA_ASSET_INVALID_URL: "MEDIA_ASSET_INVALID_URL",
  MEDIA_ASSET_FORBIDDEN: "MEDIA_ASSET_FORBIDDEN",
  DUPLICATE_MEDIA_PUBLIC_ID: "DUPLICATE_MEDIA_PUBLIC_ID",
  TOO_MANY_IMAGES: "TOO_MANY_IMAGES",
  REVIEW_NOT_FOUND: "REVIEW_NOT_FOUND",
  REVIEW_ALREADY_EXISTS: "REVIEW_ALREADY_EXISTS",
  REVIEW_VERSION_CONFLICT: "REVIEW_VERSION_CONFLICT",
  REVIEW_HIDDEN_BY_MODERATION: "REVIEW_HIDDEN_BY_MODERATION",
  REVIEW_DELETED_CANNOT_BE_RESTORED: "REVIEW_DELETED_CANNOT_BE_RESTORED",
  REVIEW_NOT_HIDDEN: "REVIEW_NOT_HIDDEN",
  SELF_REVIEW_NOT_ALLOWED: "SELF_REVIEW_NOT_ALLOWED",
  COMMENT_NOT_FOUND: "COMMENT_NOT_FOUND",
  COMMENT_VERSION_CONFLICT: "COMMENT_VERSION_CONFLICT",
  COMMENT_MAX_DEPTH_EXCEEDED: "COMMENT_MAX_DEPTH_EXCEEDED",
  COMMENT_PARENT_TARGET_MISMATCH: "COMMENT_PARENT_TARGET_MISMATCH",
  COMMENT_PARENT_UNAVAILABLE: "COMMENT_PARENT_UNAVAILABLE",
  COMMENT_NOT_EDITABLE: "COMMENT_NOT_EDITABLE",
  COMMENT_NOT_DELETABLE: "COMMENT_NOT_DELETABLE",
  COMMUNITY_POST_NOT_FOUND: "COMMUNITY_POST_NOT_FOUND",
  COMMUNITY_POST_VERSION_CONFLICT: "COMMUNITY_POST_VERSION_CONFLICT",
  COMMUNITY_POST_NOT_EDITABLE: "COMMUNITY_POST_NOT_EDITABLE",
  COMMUNITY_POST_NOT_DELETABLE: "COMMUNITY_POST_NOT_DELETABLE",
  COMMUNITY_POST_NOT_ACTIVE: "COMMUNITY_POST_NOT_ACTIVE",
  REPORT_NOT_FOUND: "REPORT_NOT_FOUND",
  REPORT_ALREADY_OPEN: "REPORT_ALREADY_OPEN",
  SELF_REPORT_NOT_ALLOWED: "SELF_REPORT_NOT_ALLOWED",
  INVALID_REPORT_ACTION: "INVALID_REPORT_ACTION",
  INVALID_REPORT_STATE_TRANSITION: "INVALID_REPORT_STATE_TRANSITION",
  TARGET_ALREADY_MODERATED: "TARGET_ALREADY_MODERATED",
  TARGET_UNAVAILABLE_FOR_MODERATION: "TARGET_UNAVAILABLE_FOR_MODERATION",
  NOTIFICATION_NOT_FOUND: "NOTIFICATION_NOT_FOUND",
  RATE_LIMIT_EXCEEDED: "RATE_LIMIT_EXCEEDED",
  RATE_LIMITER_UNAVAILABLE: "RATE_LIMITER_UNAVAILABLE",
  USER_NOT_FOUND: "USER_NOT_FOUND",
  USER_VERSION_CONFLICT: "USER_VERSION_CONFLICT",
  LAST_ACTIVE_ADMIN_REQUIRED: "LAST_ACTIVE_ADMIN_REQUIRED",
  SELF_ADMIN_ACTION_NOT_ALLOWED: "SELF_ADMIN_ACTION_NOT_ALLOWED",
  ADMIN_VERSION_INVALID: "ADMIN_VERSION_INVALID",
  ROLES_REQUIRED: "ROLES_REQUIRED",
  ROLES_INVALID: "ROLES_INVALID",
  IMPORT_ARCHIVE_REQUIRED: "IMPORT_ARCHIVE_REQUIRED",
  IMPORT_MULTIPLE_FILES_NOT_ALLOWED: "IMPORT_MULTIPLE_FILES_NOT_ALLOWED",
  IMPORT_INVALID_ARCHIVE_EXTENSION: "IMPORT_INVALID_ARCHIVE_EXTENSION",
  IMPORT_EMPTY_ARCHIVE: "IMPORT_EMPTY_ARCHIVE",
  IMPORT_ARCHIVE_TOO_LARGE: "IMPORT_ARCHIVE_TOO_LARGE",
  IMPORT_INVALID_ARCHIVE: "IMPORT_INVALID_ARCHIVE",
  IMPORT_ARCHIVE_READ_FAILED: "IMPORT_ARCHIVE_READ_FAILED",
  IMPORT_INVALID_ARCHIVE_PATH: "IMPORT_INVALID_ARCHIVE_PATH",
  IMPORT_PATH_TRAVERSAL: "IMPORT_PATH_TRAVERSAL",
  IMPORT_PATH_DEPTH_EXCEEDED: "IMPORT_PATH_DEPTH_EXCEEDED",
  IMPORT_DUPLICATE_ARCHIVE_ENTRY: "IMPORT_DUPLICATE_ARCHIVE_ENTRY",
  IMPORT_UNEXPECTED_ARCHIVE_ENTRY: "IMPORT_UNEXPECTED_ARCHIVE_ENTRY",
  IMPORT_SYMLINK_NOT_ALLOWED: "IMPORT_SYMLINK_NOT_ALLOWED",
  IMPORT_ENCRYPTED_ARCHIVE_NOT_SUPPORTED:
    "IMPORT_ENCRYPTED_ARCHIVE_NOT_SUPPORTED",
  IMPORT_NESTED_ARCHIVE_NOT_ALLOWED: "IMPORT_NESTED_ARCHIVE_NOT_ALLOWED",
  IMPORT_WORKBOOK_MISSING: "IMPORT_WORKBOOK_MISSING",
  IMPORT_WORKBOOK_FILENAME_INVALID: "IMPORT_WORKBOOK_FILENAME_INVALID",
  IMPORT_ENTRY_TOO_LARGE: "IMPORT_ENTRY_TOO_LARGE",
  IMPORT_COMPRESSION_RATIO_EXCEEDED: "IMPORT_COMPRESSION_RATIO_EXCEEDED",
  IMPORT_ARCHIVE_EXPANDED_TOO_LARGE: "IMPORT_ARCHIVE_EXPANDED_TOO_LARGE",
  IMPORT_TOO_MANY_ARCHIVE_ENTRIES: "IMPORT_TOO_MANY_ARCHIVE_ENTRIES",
  IMPORT_WORKBOOK_EMPTY: "IMPORT_WORKBOOK_EMPTY",
  IMPORT_MACROS_NOT_SUPPORTED: "IMPORT_MACROS_NOT_SUPPORTED",
  IMPORT_EXTERNAL_LINKS_NOT_ALLOWED: "IMPORT_EXTERNAL_LINKS_NOT_ALLOWED",
  IMPORT_EMPTY_RECIPES_SHEET: "IMPORT_EMPTY_RECIPES_SHEET",
  IMPORT_MAX_RECIPES_EXCEEDED: "IMPORT_MAX_RECIPES_EXCEEDED",
  IMPORT_INVALID_WORKBOOK: "IMPORT_INVALID_WORKBOOK",
  IMPORT_WORKBOOK_BOMB_DETECTED: "IMPORT_WORKBOOK_BOMB_DETECTED",
  IMPORT_ENCRYPTED_OR_LEGACY_WORKBOOK: "IMPORT_ENCRYPTED_OR_LEGACY_WORKBOOK",
  IMPORT_DUPLICATE_WORKBOOK_ENTRY: "IMPORT_DUPLICATE_WORKBOOK_ENTRY",
  IMPORT_XXE_NOT_ALLOWED: "IMPORT_XXE_NOT_ALLOWED",
  IMPORT_MISSING_REQUIRED_SHEET: "IMPORT_MISSING_REQUIRED_SHEET",
  IMPORT_MISSING_HEADER_ROW: "IMPORT_MISSING_HEADER_ROW",
  IMPORT_MAX_ROWS_EXCEEDED: "IMPORT_MAX_ROWS_EXCEEDED",
  IMPORT_UNSUPPORTED_COLUMN: "IMPORT_UNSUPPORTED_COLUMN",
  IMPORT_DUPLICATE_HEADER: "IMPORT_DUPLICATE_HEADER",
  IMPORT_MISSING_REQUIRED_COLUMNS: "IMPORT_MISSING_REQUIRED_COLUMNS",
  IMPORT_FORMULAS_NOT_ALLOWED: "IMPORT_FORMULAS_NOT_ALLOWED",
  IMPORT_INVALID_CELL_ERROR: "IMPORT_INVALID_CELL_ERROR",
  IMPORT_ARCHIVE_INTEGRITY_FAILED: "IMPORT_ARCHIVE_INTEGRITY_FAILED",
  IMPORT_STAGING_KEY_INVALID: "IMPORT_STAGING_KEY_INVALID",
  IMPORT_STAGING_ARCHIVE_UNAVAILABLE: "IMPORT_STAGING_ARCHIVE_UNAVAILABLE",
  IMPORT_BATCH_HAS_ERRORS: "IMPORT_BATCH_HAS_ERRORS",
  IMPORT_BATCH_ALREADY_COMPLETED: "IMPORT_BATCH_ALREADY_COMPLETED",
  IMPORT_BATCH_CANCELLED: "IMPORT_BATCH_CANCELLED",
  IMPORT_BATCH_EXPIRED: "IMPORT_BATCH_EXPIRED",
  IMPORT_BATCH_FAILED: "IMPORT_BATCH_FAILED",
  IMPORT_BATCH_NOT_CANCELLABLE: "IMPORT_BATCH_NOT_CANCELLABLE",
  IMPORT_CONFIRM_IN_PROGRESS: "IMPORT_CONFIRM_IN_PROGRESS",
  IMPORT_CONFIRM_LEASE_EXPIRED: "IMPORT_CONFIRM_LEASE_EXPIRED",
  IMPORT_CONFIRM_FENCING_CONFLICT: "IMPORT_CONFIRM_FENCING_CONFLICT",
  IMPORT_STATE_CONFLICT: "IMPORT_STATE_CONFLICT",
  IMPORT_PAYLOAD_MISSING: "IMPORT_PAYLOAD_MISSING",
  IMPORT_INVALID_ACTION: "IMPORT_INVALID_ACTION",
  IMPORT_STATUS_FORBIDDEN: "IMPORT_STATUS_FORBIDDEN",
  GOOGLE_OAUTH_NOT_CONFIGURED: "GOOGLE_OAUTH_NOT_CONFIGURED",
  GOOGLE_AUTH_UNAVAILABLE: "GOOGLE_AUTH_UNAVAILABLE",
  NETWORK_ERROR: "NETWORK_ERROR",
  REQUEST_ABORTED: "REQUEST_ABORTED",
  INTERNAL_SERVER_ERROR: "INTERNAL_SERVER_ERROR",
  UNKNOWN_ERROR: "UNKNOWN_ERROR",
} as const;

export interface ApiErrorOptions {
  status: number;
  errorCode: string;
  message: string;
  fieldErrors?: FieldErrorDetail[];
  retryAfter?: number | null;
  requestId?: string | null;
  path?: string | null;
  isNetworkError?: boolean;
  isAborted?: boolean;
  wasDispatched?: boolean;
  hasBackendErrorContract?: boolean;
}

export class ApiError extends Error {
  readonly status: number;
  readonly errorCode: string;
  readonly fieldErrors: readonly FieldErrorDetail[];
  readonly retryAfter: number | null;
  readonly requestId: string | null;
  readonly path: string | null;
  readonly isNetworkError: boolean;
  readonly isAborted: boolean;
  readonly wasDispatched: boolean | undefined;
  readonly hasBackendErrorContract: boolean;

  constructor(options: ApiErrorOptions) {
    super(options.message);
    this.name = "ApiError";
    this.status = options.status;
    this.errorCode = options.errorCode;
    this.fieldErrors = options.fieldErrors ? [...options.fieldErrors] : [];
    this.retryAfter = options.retryAfter ?? null;
    this.requestId = options.requestId ?? null;
    this.path = options.path ?? null;
    this.isNetworkError = Boolean(options.isNetworkError);
    this.isAborted = Boolean(options.isAborted);
    this.wasDispatched = options.wasDispatched;
    this.hasBackendErrorContract =
      options.hasBackendErrorContract ??
      Boolean(
        options.status > 0 &&
          options.errorCode &&
          options.errorCode !== BACKEND_ERROR_CODES.UNKNOWN_ERROR,
      );
  }
}

export function readHeaderCaseInsensitive(
  headers: Record<string, unknown> | AxiosHeaders | undefined,
  headerName: string,
): string | null {
  if (!headers) {
    return null;
  }

  if (typeof (headers as AxiosHeaders).get === "function") {
    const val = (headers as AxiosHeaders).get(headerName);
    if (typeof val === "string" && val.trim()) {
      return val.trim();
    }
    if (typeof val === "number") {
      return String(val);
    }
  }

  const target = headerName.toLowerCase();
  for (const [key, value] of Object.entries(headers as Record<string, unknown>)) {
    if (key.toLowerCase() === target && value !== undefined && value !== null) {
      const str = Array.isArray(value) ? String(value[0] ?? "") : String(value);
      if (str.trim()) {
        return str.trim();
      }
    }
  }
  return null;
}

export function parseRetryAfterSeconds(
  headers: Record<string, unknown> | AxiosHeaders | undefined,
): number | null {
  const raw = readHeaderCaseInsensitive(headers, "retry-after");
  if (!raw) {
    return null;
  }

  if (/^\d+$/.test(raw)) {
    const seconds = Number.parseInt(raw, 10);
    return Number.isFinite(seconds) ? Math.max(1, seconds) : null;
  }

  const parsedDateMs = Date.parse(raw);
  if (!Number.isNaN(parsedDateMs)) {
    const deltaSeconds = Math.ceil((parsedDateMs - Date.now()) / 1000);
    return Math.max(1, deltaSeconds);
  }

  return null;
}

function fallbackErrorCodeByStatus(status: number): string {
  switch (status) {
    case 400:
      return BACKEND_ERROR_CODES.BAD_REQUEST;
    case 401:
      return BACKEND_ERROR_CODES.UNAUTHORIZED;
    case 403:
      return BACKEND_ERROR_CODES.FORBIDDEN;
    case 404:
      return BACKEND_ERROR_CODES.RESOURCE_NOT_FOUND;
    case 409:
      return BACKEND_ERROR_CODES.DUPLICATE_RESOURCE;
    case 412:
      return BACKEND_ERROR_CODES.PRECONDITION_FAILED;
    case 413:
      return BACKEND_ERROR_CODES.MEDIA_FILE_TOO_LARGE;
    case 415:
      return BACKEND_ERROR_CODES.UNSUPPORTED_MEDIA_TYPE;
    case 428:
      return BACKEND_ERROR_CODES.PRECONDITION_REQUIRED;
    case 429:
      return BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED;
    case 503:
      return "SERVICE_UNAVAILABLE";
    default:
      return status >= 500
        ? BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR
        : BACKEND_ERROR_CODES.UNKNOWN_ERROR;
  }
}

function fallbackSafeMessageByStatus(status: number): string {
  switch (status) {
    case 400:
      return "Dữ liệu gửi lên không hợp lệ.";
    case 401:
      return "Phiên đăng nhập không hợp lệ hoặc đã hết hạn.";
    case 403:
      return "Bạn không có quyền thực hiện thao tác này.";
    case 404:
      return "Không tìm thấy tài nguyên được yêu cầu.";
    case 409:
      return "Thao tác xung đột với trạng thái dữ liệu hiện tại.";
    case 412:
      return "Dữ liệu trên máy chủ đã thay đổi trước khi thao tác được áp dụng.";
    case 413:
      return "Tệp tải lên vượt quá dung lượng cho phép.";
    case 428:
      return "Thiếu điều kiện tiên quyết If-Match cho thao tác này.";
    case 429:
      return "Bạn thao tác quá nhanh. Vui lòng thử lại sau.";
    case 503:
      return "Dịch vụ tạm thời gián đoạn. Vui lòng thử lại sau.";
    default:
      return status >= 500
        ? "Hệ thống đang gặp sự cố. Vui lòng thử lại sau."
        : "Không thể hoàn tất yêu cầu.";
  }
}

function isErrorPayload(data: unknown): data is Partial<ErrorResponsePayload> {
  return typeof data === "object" && data !== null;
}

export function normalizeApiError(error: unknown): ApiError {
  if (error instanceof ApiError) {
    return error;
  }

  if (axios.isCancel(error)) {
    return new ApiError({
      status: 0,
      errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
      message: "Yêu cầu đã được hủy.",
      isAborted: true,
    });
  }

  if (axios.isAxiosError(error)) {
    if (error.code === "ERR_CANCELED") {
      return new ApiError({
        status: 0,
        errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
        message: "Yêu cầu đã được hủy.",
        isAborted: true,
      });
    }

    const response = error.response;
    if (!response) {
      return new ApiError({
        status: 0,
        errorCode: BACKEND_ERROR_CODES.NETWORK_ERROR,
        message:
          "Không thể kết nối tới máy chủ. Vui lòng kiểm tra kết nối mạng.",
        isNetworkError: true,
      });
    }

    const status = response.status;
    const payload = isErrorPayload(response.data) ? response.data : undefined;
    const hasBackendErrorCode =
      typeof payload?.errorCode === "string" && payload.errorCode.trim().length > 0;
    const errorCode = hasBackendErrorCode
      ? payload.errorCode!.trim()
      : fallbackErrorCodeByStatus(status);
    const message =
      typeof payload?.message === "string" && payload.message.trim()
        ? payload.message.trim()
        : fallbackSafeMessageByStatus(status);
    const fieldErrors = Array.isArray(payload?.fieldErrors)
      ? payload.fieldErrors.filter(
          (item): item is FieldErrorDetail =>
            typeof item === "object" &&
            item !== null &&
            typeof item.field === "string" &&
            typeof item.message === "string",
        )
      : [];

    return new ApiError({
      status,
      errorCode,
      message,
      fieldErrors,
      retryAfter: parseRetryAfterSeconds(response.headers),
      requestId:
        readHeaderCaseInsensitive(response.headers, "x-request-id") ??
        readHeaderCaseInsensitive(response.headers, "x-correlation-id"),
      path: typeof payload?.path === "string" ? payload.path : null,
      wasDispatched: true,
      hasBackendErrorContract: hasBackendErrorCode,
    });
  }

  return new ApiError({
    status: 0,
    errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
    message: "Đã xảy ra lỗi không xác định.",
  });
}

export function getUserFriendlyErrorMessage(error: unknown): string {
  const apiError = normalizeApiError(error);
  if (apiError.errorCode === BACKEND_ERROR_CODES.USERNAME_ALREADY_EXISTS) {
    return "Tên người dùng này đã được sử dụng. Vui lòng chọn tên khác.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_TEXT_INPUT) {
    return "Nội dung nhập chứa ký tự hoặc thẻ HTML không hợp lệ.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.RECIPE_NOT_PUBLIC) {
    return "Công thức này hiện không ở trạng thái công khai nên chưa thể thực hiện.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.RECIPE_NOT_FOUND) {
    return "Không tìm thấy công thức được yêu cầu.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.MEAL_PLAN_NOT_FOUND) {
    return "Không tìm thấy thực đơn được yêu cầu hoặc thực đơn đã bị xóa.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.MEAL_PLAN_ENTRY_NOT_FOUND) {
    return "Món trong khung giờ này không còn tồn tại trong thực đơn.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.SHOPPING_LIST_NOT_FOUND) {
    return "Không tìm thấy danh sách đi chợ được yêu cầu hoặc danh sách đã bị xóa.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.SHOPPING_LIST_ITEM_NOT_FOUND) {
    return "Mục nguyên liệu này không còn tồn tại trong danh sách đi chợ.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_DATE_RANGE) {
    return "Khoảng ngày không hợp lệ. Ngày bắt đầu không được lớn hơn ngày kết thúc.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.MEAL_PLAN_TOO_LONG) {
    return "Khoảng thời gian lập thực đơn không được vượt quá 31 ngày.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_MEAL_SLOT) {
    return "Khung bữa không hợp lệ. Chỉ hỗ trợ Bữa sáng, Bữa trưa và Bữa tối.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.MEAL_SLOT_ALREADY_OCCUPIED) {
    return "Khung bữa này đã có món được lên lịch. Bạn có thể chọn thay thế món hiện tại nếu muốn ghi đè.";
  }
  if (
    apiError.errorCode ===
    BACKEND_ERROR_CODES.IDEMPOTENCY_KEY_PAYLOAD_MISMATCH
  ) {
    return "Mã tạo danh sách trước đó gắn với bộ tham số khác. Hãy tạo lại với yêu cầu mới để tiếp tục.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.EMPTY_MEAL_PLAN_RANGE) {
    return "Khoảng ngày đã chọn chưa có công thức công khai (PUBLISHED) khả dụng để tổng hợp đi chợ.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.MEAL_PLAN_LINK_REQUIRED) {
    return "Chỉ danh sách được tạo từ thực đơn mới hỗ trợ cập nhật lại từ thực đơn.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.SELF_REVIEW_NOT_ALLOWED) {
    return "Bạn là tác giả công thức nên không thể tự đánh giá công thức của chính mình.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_ALREADY_EXISTS) {
    return "Bạn đã gửi đánh giá cho công thức này trước đó. Hãy chỉnh sửa đánh giá hiện có.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_VERSION_CONFLICT) {
    return "Đánh giá đã thay đổi trên máy chủ. Nội dung của bạn được giữ nguyên để bạn tải lại trước khi lưu.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_HIDDEN_BY_MODERATION) {
    return "Đánh giá này đang bị ẩn do kiểm duyệt nên không thể chỉnh sửa.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_DELETED_CANNOT_BE_RESTORED) {
    return "Đánh giá đã bị chính tác giả xóa mềm nên không thể khôi phục.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_NOT_HIDDEN) {
    return "Đánh giá hiện không ở trạng thái bị ẩn kiểm duyệt.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.COMMENT_VERSION_CONFLICT) {
    return "Bình luận đã được cập nhật trước đó. Nội dung bạn đang soạn vẫn được giữ nguyên.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.COMMENT_MAX_DEPTH_EXCEEDED) {
    return "Hệ thống chỉ hỗ trợ tối đa 2 cấp bình luận (không hỗ trợ trả lời vào phản hồi cấp 1).";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.COMMENT_PARENT_UNAVAILABLE) {
    return "Bình luận gốc đã bị ẩn hoặc xóa nên không thể trả lời tiếp.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.COMMUNITY_POST_VERSION_CONFLICT) {
    return "Bài chia sẻ đã thay đổi trên máy chủ. Toàn bộ nội dung và ảnh bạn đang chỉnh sửa vẫn được giữ nguyên.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.COMMUNITY_POST_NOT_FOUND) {
    return "Bài chia sẻ cộng đồng không tồn tại hoặc không còn hiển thị.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.SELF_REPORT_NOT_ALLOWED) {
    return "Bạn không thể tự báo cáo nội dung của chính mình.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.REPORT_ALREADY_OPEN) {
    return "Bạn đã gửi một báo cáo đang chờ xử lý cho nội dung này.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.NOTIFICATION_NOT_FOUND) {
    return "Thông báo không tồn tại hoặc không thuộc tài khoản hiện tại.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.INGREDIENT_ALIAS_CONFLICT) {
    return "Tên phụ (alias) sau chuẩn hóa đã trùng với một nguyên liệu khác đang tồn tại.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_INGREDIENT_ALIAS) {
    return "Tên phụ (alias) của nguyên liệu không hợp lệ (2–120 ký tự, không chứa thẻ HTML).";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED) {
    return apiError.retryAfter
      ? `Bạn thao tác quá nhanh. Vui lòng thử lại sau ${apiError.retryAfter} giây.`
      : "Bạn thao tác quá nhanh. Vui lòng thử lại sau ít phút.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_LOCKED) {
    return "Tài khoản của bạn đang tạm khóa.";
  }
  if (apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_DISABLED) {
    return "Tài khoản của bạn đã bị vô hiệu hóa.";
  }
  return apiError.message || fallbackSafeMessageByStatus(apiError.status);
}
