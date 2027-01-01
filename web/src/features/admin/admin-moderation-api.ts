import { apiClient } from "@/lib/api-client";
import { BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";
import type { ApiResponse, PageMeta } from "@/types/api";
import { extractOpaqueEtagHeader } from "./admin-recipes-api";
import type {
  AdminModerateReportPayload,
  AdminModerationReportDetailResponse,
  AdminModerationReportDetailWithEtag,
  AdminModerationReportListParams,
  AdminModerationReportListResult,
  AdminModerationReportSummaryResponse,
  AdminRestoreReviewPayload,
  AdminReviewDetailResponse,
  AdminReviewDetailWithEtag,
  AdminReviewModerationLogListResult,
  ReviewModerationLogResponse,
} from "./types";

const ADMIN_REPORTS_BASE_PATH = "/admin/moderation/reports";
const ADMIN_REVIEWS_BASE_PATH = "/admin/moderation/reviews";

export const DEFAULT_ADMIN_REPORT_PAGE_SIZE = 20;
export const DEFAULT_ADMIN_REPORT_SORT = "createdAt,asc";
export const MAX_MODERATION_NOTE_LENGTH = 1000;

function normalizeMeta(
  meta: PageMeta | undefined,
  page: number,
  size: number,
  count: number,
): PageMeta {
  if (meta) {
    return meta;
  }
  return {
    page,
    size,
    totalElements: count,
    totalPages: count > 0 ? 1 : 0,
    hasNext: false,
  };
}

export function validateModerationNoteInput(
  rawValue: string,
  required = false,
): string | null {
  return validatePlainTextInput(rawValue, {
    fieldLabel: "Ghi chú kiểm duyệt",
    required,
    maxLength: MAX_MODERATION_NOTE_LENGTH,
  });
}

export async function fetchAdminModerationReports(
  params: AdminModerationReportListParams = {},
  signal?: AbortSignal,
): Promise<AdminModerationReportListResult> {
  const page = params.page ?? 0;
  const size = params.size ?? DEFAULT_ADMIN_REPORT_PAGE_SIZE;
  const queryParams: Record<string, string | number> = {
    page,
    size,
    sort: params.sort ?? DEFAULT_ADMIN_REPORT_SORT,
  };
  if (params.status) {
    queryParams.status = params.status;
  }
  if (params.targetType) {
    queryParams.targetType = params.targetType;
  }
  if (params.reasonType) {
    queryParams.reasonType = params.reasonType;
  }

  const response = await apiClient.get<
    ApiResponse<AdminModerationReportSummaryResponse[]>
  >(ADMIN_REPORTS_BASE_PATH, { params: queryParams, signal });

  const items = Array.isArray(response.data.data) ? response.data.data : [];
  return {
    items,
    meta: normalizeMeta(response.data.meta, page, size, items.length),
  };
}

export async function fetchAdminModerationReportDetailWithEtag(
  reportId: string,
  signal?: AbortSignal,
): Promise<AdminModerationReportDetailWithEtag> {
  const response = await apiClient.get<
    ApiResponse<AdminModerationReportDetailResponse>
  >(`${ADMIN_REPORTS_BASE_PATH}/${encodeURIComponent(reportId)}`, { signal });

  return {
    report: response.data.data,
    etag: extractOpaqueEtagHeader(
      response.headers as Record<string, unknown> | undefined,
    ),
  };
}

export async function moderateAdminReport(
  reportId: string,
  ifMatch: string | null | undefined,
  payload: AdminModerateReportPayload,
): Promise<AdminModerationReportDetailWithEtag> {
  const trimmedIfMatch =
    typeof ifMatch === "string" && ifMatch.trim().length > 0
      ? ifMatch.trim()
      : null;
  const trimmedNote = payload.note?.trim();

  const response = await apiClient.patch<
    ApiResponse<AdminModerationReportDetailResponse>
  >(
    `${ADMIN_REPORTS_BASE_PATH}/${encodeURIComponent(reportId)}`,
    {
      action: payload.action,
      note: trimmedNote ? trimmedNote : null,
    },
    trimmedIfMatch ? { headers: { "If-Match": trimmedIfMatch } } : undefined,
  );

  return {
    report: response.data.data,
    etag: extractOpaqueEtagHeader(
      response.headers as Record<string, unknown> | undefined,
    ),
  };
}

export async function fetchAdminModerationReviewDetailWithEtag(
  reviewId: string,
  signal?: AbortSignal,
): Promise<AdminReviewDetailWithEtag> {
  const response = await apiClient.get<
    ApiResponse<AdminReviewDetailResponse>
  >(`${ADMIN_REVIEWS_BASE_PATH}/${encodeURIComponent(reviewId)}`, { signal });

  return {
    review: response.data.data,
    etag: extractOpaqueEtagHeader(
      response.headers as Record<string, unknown> | undefined,
    ),
  };
}

export async function restoreAdminModeratedReview(
  reviewId: string,
  ifMatch: string | null | undefined,
  payload?: AdminRestoreReviewPayload,
): Promise<AdminReviewDetailWithEtag> {
  const trimmedIfMatch =
    typeof ifMatch === "string" && ifMatch.trim().length > 0
      ? ifMatch.trim()
      : null;
  const trimmedReason = payload?.reason?.trim();

  const response = await apiClient.patch<
    ApiResponse<AdminReviewDetailResponse>
  >(
    `${ADMIN_REVIEWS_BASE_PATH}/${encodeURIComponent(reviewId)}/restore`,
    trimmedReason ? { reason: trimmedReason } : {},
    trimmedIfMatch ? { headers: { "If-Match": trimmedIfMatch } } : undefined,
  );

  return {
    review: response.data.data,
    etag: extractOpaqueEtagHeader(
      response.headers as Record<string, unknown> | undefined,
    ),
  };
}

export async function fetchAdminReviewModerationLogs(
  reviewId: string,
  params: { page?: number; size?: number } = {},
  signal?: AbortSignal,
): Promise<AdminReviewModerationLogListResult> {
  const page = params.page ?? 0;
  const size = params.size ?? 20;
  const response = await apiClient.get<
    ApiResponse<ReviewModerationLogResponse[]>
  >(`${ADMIN_REVIEWS_BASE_PATH}/${encodeURIComponent(reviewId)}/moderation-logs`, {
    params: { page, size },
    signal,
  });

  const items = Array.isArray(response.data.data) ? response.data.data : [];
  return {
    items,
    meta: normalizeMeta(response.data.meta, page, size, items.length),
  };
}

export type MappedAdminModerationErrorKind =
  | "FORBIDDEN"
  | "NOT_FOUND"
  | "PRECONDITION_REQUIRED"
  | "PRECONDITION_FAILED"
  | "INVALID_IF_MATCH"
  | "REVIEW_DELETED_CANNOT_BE_RESTORED"
  | "REVIEW_NOT_HIDDEN"
  | "INVALID_STATE_TRANSITION"
  | "TARGET_ALREADY_MODERATED"
  | "VALIDATION"
  | "RATE_LIMITED"
  | "SERVER";

export interface MappedAdminModerationError {
  kind: MappedAdminModerationErrorKind;
  status: number;
  errorCode: string;
  title: string;
  message: string;
}

export function mapAdminModerationError(
  error: unknown,
): MappedAdminModerationError {
  const apiError = normalizeApiError(error);

  if (apiError.status === 403 || apiError.errorCode === BACKEND_ERROR_CODES.FORBIDDEN) {
    return {
      kind: "FORBIDDEN",
      status: 403,
      errorCode: apiError.errorCode,
      title: "Không có quyền Quản trị",
      message: "Bạn cần quyền ROLE_ADMIN để truy cập dữ liệu kiểm duyệt này.",
    };
  }

  if (
    apiError.status === 404 ||
    apiError.errorCode === BACKEND_ERROR_CODES.REPORT_NOT_FOUND ||
    apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_NOT_FOUND
  ) {
    return {
      kind: "NOT_FOUND",
      status: 404,
      errorCode: apiError.errorCode,
      title: "Không tìm thấy bản ghi kiểm duyệt",
      message: apiError.message || "Báo cáo hoặc đánh giá được yêu cầu không tồn tại.",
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
      title: "Thiếu header If-Match từ ETag máy chủ (428)",
      message:
        apiError.message ||
        "Máy chủ yêu cầu header If-Match chứa strong ETag hiện hành. Không tự động gửi lại; vui lòng tải lại ETag mới nhất trước khi xác nhận lại.",
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_IF_MATCH) {
    return {
      kind: "INVALID_IF_MATCH",
      status: apiError.status || 400,
      errorCode: apiError.errorCode,
      title: "Header If-Match không hợp lệ (400)",
      message:
        apiError.message ||
        "Giá trị If-Match không đúng định dạng strong ETag hợp lệ của máy chủ.",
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
      title: "Dữ liệu kiểm duyệt đã thay đổi trên máy chủ (412)",
      message:
        apiError.message ||
        "Một Quản trị viên khác hoặc trạng thái mục tiêu vừa thay đổi trước khi thao tác của bạn được ghi. Ghi chú đã nhập được giữ nguyên; vui lòng tải lại trạng thái & ETag mới nhất.",
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_DELETED_CANNOT_BE_RESTORED
  ) {
    return {
      kind: "REVIEW_DELETED_CANNOT_BE_RESTORED",
      status: 422,
      errorCode: apiError.errorCode,
      title: "Không thể khôi phục đánh giá đã tự xóa (422)",
      message:
        "Đánh giá này đã được chính tác giả xóa mềm (deletedAt != null). Hệ thống tuyệt đối không khôi phục đánh giá do người dùng tự xóa.",
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_NOT_HIDDEN) {
    return {
      kind: "REVIEW_NOT_HIDDEN",
      status: 422,
      errorCode: apiError.errorCode,
      title: "Đánh giá không ở trạng thái bị ẩn (422)",
      message:
        "Chỉ những đánh giá đang ở trạng thái HIDDEN_BY_MODERATION mới đủ điều kiện khôi phục.",
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.TARGET_ALREADY_MODERATED ||
    apiError.errorCode === BACKEND_ERROR_CODES.TARGET_UNAVAILABLE_FOR_MODERATION
  ) {
    return {
      kind: "TARGET_ALREADY_MODERATED",
      status: 422,
      errorCode: apiError.errorCode,
      title: "Mục tiêu đã được xử lý hoặc không còn khả dụng",
      message:
        apiError.message ||
        "Nội dung mục tiêu đã được xử lý kiểm duyệt hoặc không còn ở trạng thái cho phép thao tác này.",
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_REPORT_ACTION ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_REPORT_STATE_TRANSITION
  ) {
    return {
      kind: "INVALID_STATE_TRANSITION",
      status: 422,
      errorCode: apiError.errorCode,
      title: "Chuyển trạng thái không hợp lệ",
      message:
        apiError.message ||
        "Hành động kiểm duyệt không phù hợp với trạng thái hiện tại của báo cáo.",
    };
  }

  if (
    apiError.status === 400 ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_TEXT_INPUT
  ) {
    return {
      kind: "VALIDATION",
      status: apiError.status || 400,
      errorCode: apiError.errorCode,
      title: "Dữ liệu kiểm duyệt không hợp lệ",
      message:
        apiError.message ||
        "Vui lòng kiểm tra nội dung ghi chú (không chứa thẻ HTML hoặc quá độ dài cho phép).",
    };
  }

  if (apiError.status === 429) {
    return {
      kind: "RATE_LIMITED",
      status: 429,
      errorCode: apiError.errorCode,
      title: "Vượt giới hạn tần suất",
      message: "Vui lòng chờ giây lát trước khi thao tác lại.",
    };
  }

  return {
    kind: "SERVER",
    status: apiError.status || 500,
    errorCode: apiError.errorCode,
    title: "Không thể hoàn tất thao tác kiểm duyệt",
    message: apiError.message || "Máy chủ tạm thời gián đoạn. Vui lòng thử lại.",
  };
}
