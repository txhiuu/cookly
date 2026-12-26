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
  MEDIA_FILE_TOO_LARGE: "MEDIA_FILE_TOO_LARGE",
  UNSUPPORTED_MEDIA_TYPE: "UNSUPPORTED_MEDIA_TYPE",
  RATE_LIMIT_EXCEEDED: "RATE_LIMIT_EXCEEDED",
  RATE_LIMITER_UNAVAILABLE: "RATE_LIMITER_UNAVAILABLE",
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

function readHeaderCaseInsensitive(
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
    case 413:
      return BACKEND_ERROR_CODES.MEDIA_FILE_TOO_LARGE;
    case 415:
      return BACKEND_ERROR_CODES.UNSUPPORTED_MEDIA_TYPE;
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
    case 413:
      return "Tệp tải lên vượt quá dung lượng cho phép.";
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
