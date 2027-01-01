import { apiClient } from "@/lib/api-client";
import { ApiError, BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";
import type { ApiResponse } from "@/types/api";
import type { CreateReportPayload, ReportReceiptResponse } from "./types";

export const MAX_REPORT_DETAIL_LENGTH = 1000;

export function validateReportReasonDetail(rawValue: string): string | null {
  return validatePlainTextInput(rawValue, {
    fieldLabel: "Chi tiết báo cáo",
    required: false,
    maxLength: MAX_REPORT_DETAIL_LENGTH,
  });
}

export async function createContentReport(
  payload: CreateReportPayload,
): Promise<ReportReceiptResponse> {
  const detailTrimmed = payload.reasonDetail?.trim();
  const response = await apiClient.post<ApiResponse<ReportReceiptResponse>>(
    "/reports",
    {
      targetType: payload.targetType,
      targetId: payload.targetId,
      reasonType: payload.reasonType,
      reasonDetail: detailTrimmed ? detailTrimmed : null,
    },
  );
  return response.data.data;
}

export interface MappedReportError {
  code: string;
  message: string;
  requiresLogin: boolean;
  retryAfterSeconds: number | null;
}

export function mapReportSubmissionError(error: unknown): MappedReportError {
  const apiError: ApiError = normalizeApiError(error);

  if (apiError.status === 401) {
    return {
      code: apiError.errorCode,
      message: "Bạn cần đăng nhập để gửi báo cáo vi phạm.",
      requiresLogin: true,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 404 ||
    apiError.errorCode === BACKEND_ERROR_CODES.RECIPE_NOT_FOUND ||
    apiError.errorCode === BACKEND_ERROR_CODES.REVIEW_NOT_FOUND ||
    apiError.errorCode === BACKEND_ERROR_CODES.COMMENT_NOT_FOUND ||
    apiError.errorCode === BACKEND_ERROR_CODES.COMMUNITY_POST_NOT_FOUND
  ) {
    return {
      code: apiError.errorCode,
      message:
        "Nội dung được báo cáo không còn tồn tại hoặc đã bị ẩn khỏi hệ thống.",
      requiresLogin: false,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.SELF_REPORT_NOT_ALLOWED) {
    return {
      code: apiError.errorCode,
      message: "Bạn không thể tự báo cáo nội dung của chính mình.",
      requiresLogin: false,
      retryAfterSeconds: null,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.REPORT_ALREADY_OPEN) {
    return {
      code: apiError.errorCode,
      message:
        "Bạn đã gửi một báo cáo đang chờ xử lý cho nội dung này. Vui lòng chờ Quản trị viên kiểm duyệt.",
      requiresLogin: false,
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 429 ||
    apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED
  ) {
    return {
      code: apiError.errorCode,
      message: apiError.retryAfter
        ? `Bạn đã gửi báo cáo quá nhanh. Vui lòng thử lại sau ${apiError.retryAfter} giây.`
        : "Bạn đã gửi báo cáo quá nhanh. Vui lòng thử lại sau ít phút.",
      requiresLogin: false,
      retryAfterSeconds: apiError.retryAfter,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_TEXT_INPUT) {
    return {
      code: apiError.errorCode,
      message: "Chi tiết báo cáo không được chứa thẻ HTML hoặc script.",
      requiresLogin: false,
      retryAfterSeconds: null,
    };
  }

  return {
    code: apiError.errorCode,
    message: apiError.message || "Không thể gửi báo cáo lúc này. Vui lòng thử lại.",
    requiresLogin: false,
    retryAfterSeconds: null,
  };
}
