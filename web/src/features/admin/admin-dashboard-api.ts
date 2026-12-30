import { apiClient } from "@/lib/api-client";
import { ApiError, BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import type { ApiResponse } from "@/types/api";
import {
  ADMIN_QUEUE_LIMIT_OPTIONS,
  DEFAULT_ADMIN_QUEUE_LIMIT,
  type AdminCatalogStats,
  type AdminDashboardSummary,
  type AdminMediaStats,
  type AdminPendingRecipeSummary,
  type AdminQueueLimit,
  type AdminRecipeSourceStats,
  type AdminRecipeStats,
  type AdminUserStats,
} from "./types";

const ADMIN_DASHBOARD_SUMMARY_PATH = "/admin/dashboard/summary";

export function sanitizeAdminQueueLimit(rawLimit: unknown): AdminQueueLimit {
  if (
    typeof rawLimit === "number" &&
    Number.isInteger(rawLimit) &&
    (ADMIN_QUEUE_LIMIT_OPTIONS as readonly number[]).includes(rawLimit)
  ) {
    return rawLimit as AdminQueueLimit;
  }
  return DEFAULT_ADMIN_QUEUE_LIMIT;
}

function readOptionalCount(value: unknown): number | null {
  if (typeof value === "number" && Number.isFinite(value) && value >= 0) {
    return Math.trunc(value);
  }
  return null;
}

function asRecord(value: unknown): Record<string, unknown> | null {
  if (typeof value === "object" && value !== null && !Array.isArray(value)) {
    return value as Record<string, unknown>;
  }
  return null;
}

function normalizeRecipeSourceStats(
  raw: unknown,
): AdminRecipeSourceStats | null {
  const rec = asRecord(raw);
  if (!rec) {
    return null;
  }
  return {
    manual: readOptionalCount(rec.manual),
    imported: readOptionalCount(rec.imported),
    userSubmission: readOptionalCount(rec.userSubmission),
  };
}

function normalizeRecipeStats(raw: unknown): AdminRecipeStats | null {
  const rec = asRecord(raw);
  if (!rec) {
    return null;
  }
  return {
    totalNonDeleted: readOptionalCount(rec.totalNonDeleted),
    draft: readOptionalCount(rec.draft),
    pendingReview: readOptionalCount(rec.pendingReview),
    published: readOptionalCount(rec.published),
    rejected: readOptionalCount(rec.rejected),
    archived: readOptionalCount(rec.archived),
    softDeleted: readOptionalCount(rec.softDeleted),
    bySource: normalizeRecipeSourceStats(rec.bySource),
  };
}

function normalizeUserStats(raw: unknown): AdminUserStats | null {
  const rec = asRecord(raw);
  if (!rec) {
    return null;
  }
  return {
    total: readOptionalCount(rec.total),
    active: readOptionalCount(rec.active),
    locked: readOptionalCount(rec.locked),
    disabled: readOptionalCount(rec.disabled),
    emailVerified: readOptionalCount(rec.emailVerified),
    activeAdmins: readOptionalCount(rec.activeAdmins),
  };
}

function normalizeCatalogStats(raw: unknown): AdminCatalogStats | null {
  const rec = asRecord(raw);
  if (!rec) {
    return null;
  }
  return {
    totalCategories: readOptionalCount(rec.totalCategories),
    activeCategories: readOptionalCount(rec.activeCategories),
    inactiveCategories: readOptionalCount(rec.inactiveCategories),
    totalIngredients: readOptionalCount(rec.totalIngredients),
    activeIngredients: readOptionalCount(rec.activeIngredients),
    inactiveIngredients: readOptionalCount(rec.inactiveIngredients),
  };
}

function normalizeMediaStats(raw: unknown): AdminMediaStats | null {
  const rec = asRecord(raw);
  if (!rec) {
    return null;
  }
  return {
    totalAssets: readOptionalCount(rec.totalAssets),
    uploadPending: readOptionalCount(rec.uploadPending),
    staged: readOptionalCount(rec.staged),
    attached: readOptionalCount(rec.attached),
    deletePending: readOptionalCount(rec.deletePending),
    deleted: readOptionalCount(rec.deleted),
    deleteFailed: readOptionalCount(rec.deleteFailed),
  };
}

function normalizePendingQueue(
  raw: unknown,
): AdminPendingRecipeSummary[] | null {
  if (!Array.isArray(raw)) {
    return null;
  }
  return raw.filter((item): item is AdminPendingRecipeSummary => {
    const rec = asRecord(item);
    return (
      rec !== null &&
      typeof rec.id === "string" &&
      typeof rec.title === "string" &&
      typeof rec.recipeCode === "string"
    );
  });
}

/**
 * Normalizes Backend `AdminDashboardSummaryResponse` without coercing missing
 * fields to `0`, keeping Unavailable metrics visibly distinct from real `0` counts.
 */
export function normalizeAdminDashboardSummary(
  rawData: unknown,
): AdminDashboardSummary {
  const rec = asRecord(rawData);
  if (!rec) {
    return {
      recipes: null,
      users: null,
      catalog: null,
      media: null,
      pendingReviewQueue: null,
    };
  }

  return {
    recipes: normalizeRecipeStats(rec.recipes),
    users: normalizeUserStats(rec.users),
    catalog: normalizeCatalogStats(rec.catalog),
    media: normalizeMediaStats(rec.media),
    pendingReviewQueue: normalizePendingQueue(rec.pendingReviewQueue),
  };
}

/**
 * Fetches `GET /api/v1/admin/dashboard/summary?queueLimit={5|10|20}` via `apiClient`
 * so Bearer JWT injection, single-flight 401 refresh, and error normalization apply automatically.
 */
export async function fetchAdminDashboardSummary(
  queueLimit: AdminQueueLimit = DEFAULT_ADMIN_QUEUE_LIMIT,
  signal?: AbortSignal,
): Promise<AdminDashboardSummary> {
  const safeLimit = sanitizeAdminQueueLimit(queueLimit);
  const response = await apiClient.get<ApiResponse<unknown>>(
    ADMIN_DASHBOARD_SUMMARY_PATH,
    {
      params: { queueLimit: safeLimit },
      signal,
    },
  );
  return normalizeAdminDashboardSummary(response.data?.data);
}

export interface MappedAdminDashboardError {
  kind: "FORBIDDEN" | "UNAUTHORIZED" | "RATE_LIMITED" | "NETWORK" | "SERVER";
  title: string;
  message: string;
  retryAfterSeconds: number | null;
}

export function mapAdminDashboardError(
  error: unknown,
): MappedAdminDashboardError {
  const apiError: ApiError = normalizeApiError(error);

  if (apiError.status === 403 || apiError.errorCode === BACKEND_ERROR_CODES.FORBIDDEN) {
    return {
      kind: "FORBIDDEN",
      title: "Không có quyền truy cập quản trị",
      message:
        "Máy chủ từ chối yêu cầu Dashboard với mã 403 Forbidden. Tài khoản hiện tại không có quyền ROLE_ADMIN.",
      retryAfterSeconds: null,
    };
  }

  if (apiError.status === 401 || apiError.errorCode === BACKEND_ERROR_CODES.UNAUTHORIZED) {
    return {
      kind: "UNAUTHORIZED",
      title: "Phiên đăng nhập đã hết hạn",
      message:
        "Phiên xác thực không còn hợp lệ. Vui lòng đăng nhập lại bằng tài khoản Quản trị viên.",
      retryAfterSeconds: null,
    };
  }

  if (
    apiError.status === 429 ||
    apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED
  ) {
    const retryNote =
      apiError.retryAfter && apiError.retryAfter > 0
        ? ` Vui lòng thử lại sau ${apiError.retryAfter} giây.`
        : " Vui lòng đợi ít phút trước khi làm mới lại.";
    return {
      kind: "RATE_LIMITED",
      title: "Thao tác làm mới quá nhanh",
      message: `Hệ thống đang giới hạn tần suất truy vấn Dashboard.${retryNote}`,
      retryAfterSeconds: apiError.retryAfter,
    };
  }

  if (
    apiError.status === 408 ||
    apiError.status === 504 ||
    apiError.errorCode === "REQUEST_TIMEOUT"
  ) {
    return {
      kind: "NETWORK",
      title: "Yêu cầu quá thời gian chờ",
      message:
        "Máy chủ mất quá nhiều thời gian để phản hồi số liệu Dashboard. Vui lòng thử lại.",
      retryAfterSeconds: null,
    };
  }

  if (apiError.isNetworkError || apiError.status === 0) {
    return {
      kind: "NETWORK",
      title: "Không thể kết nối tới Backend",
      message:
        "Chưa nhận được phản hồi từ máy chủ Cookly Backend (mất kết nối hoặc quá thời gian chờ). Vui lòng thử lại.",
      retryAfterSeconds: null,
    };
  }

  return {
    kind: "SERVER",
    title: "Không thể tải dữ liệu Dashboard",
    message:
      "Máy chủ gặp sự cố khi tổng hợp số liệu quản trị. Vui lòng thử lại sau ít phút.",
    retryAfterSeconds: null,
  };
}
