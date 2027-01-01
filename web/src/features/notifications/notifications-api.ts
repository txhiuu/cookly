import { getSnapshot } from "@/features/auth/token-store";
import { apiClient } from "@/lib/api-client";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";
import type { ApiResponse, PageMeta } from "@/types/api";
import type {
  MarkAllNotificationsReadResponse,
  NotificationListResponse,
  NotificationResponse,
  NotificationsListQueryParams,
  UnreadNotificationCountResponse,
} from "./types";

export const DEFAULT_NOTIFICATIONS_PAGE_SIZE = 20;
export const MAX_NOTIFICATIONS_PAGE_SIZE = 50;
export const MAX_ACTION_URL_LENGTH = 300;
const DUMMY_ORIGIN = "https://cookly.invalid";

function sanitizeDisplayText(raw: unknown, maxLen: number, fallback: string): string {
  if (typeof raw !== "string") {
    return fallback;
  }
  const normalized = raw.replace(/\s+/g, " ").trim();
  if (!normalized) {
    return fallback;
  }
  return normalized.length <= maxLen
    ? normalized
    : `${normalized.slice(0, Math.max(1, maxLen - 1)).trim()}…`;
}

/**
 * Validates Backend notification navigation URL strictly as a safe single-slash internal path.
 * Rejects protocol schemes, protocol-relative (`//`), backslash prefixes (`/\`), and control chars.
 */
export function sanitizeInternalActionUrl(rawUrl: unknown): string | null {
  if (typeof rawUrl !== "string") {
    return null;
  }
  const trimmed = rawUrl.trim();
  if (
    !trimmed ||
    trimmed.length > MAX_ACTION_URL_LENGTH ||
    !trimmed.startsWith("/") ||
    trimmed.startsWith("//") ||
    trimmed.startsWith("/\\") ||
    /[\u0000-\u001F\u007F\\]/.test(trimmed)
  ) {
    return null;
  }

  try {
    const parsed = new URL(trimmed, DUMMY_ORIGIN);
    if (
      parsed.origin !== DUMMY_ORIGIN ||
      !parsed.pathname.startsWith("/") ||
      parsed.pathname.startsWith("//")
    ) {
      return null;
    }
    return `${parsed.pathname}${parsed.search}${parsed.hash}`;
  } catch {
    return null;
  }
}

export function normalizeNotificationItem(
  raw: unknown,
): NotificationResponse | null {
  if (typeof raw !== "object" || raw === null) {
    return null;
  }
  const candidate = raw as Partial<NotificationResponse>;
  if (
    typeof candidate.id !== "string" ||
    !candidate.id.trim() ||
    typeof candidate.eventType !== "string"
  ) {
    return null;
  }

  return {
    id: candidate.id.trim(),
    eventType: candidate.eventType.trim(),
    title: sanitizeDisplayText(candidate.title, 180, "Thông báo mới"),
    message: sanitizeDisplayText(
      candidate.message,
      500,
      "Bạn có cập nhật mới trên Cookly.",
    ),
    referenceType:
      typeof candidate.referenceType === "string"
        ? candidate.referenceType.trim()
        : "RECIPE",
    referenceId:
      typeof candidate.referenceId === "string" ? candidate.referenceId.trim() : "",
    actionUrl: sanitizeInternalActionUrl(candidate.actionUrl),
    isRead: Boolean(candidate.isRead),
    readAt: typeof candidate.readAt === "string" ? candidate.readAt : null,
    createdAt: typeof candidate.createdAt === "string" ? candidate.createdAt : "",
  };
}

function normalizePageMeta(raw: unknown, fallbackCount: number): PageMeta {
  if (typeof raw === "object" && raw !== null) {
    const meta = raw as Partial<PageMeta>;
    return {
      page: typeof meta.page === "number" && meta.page >= 0 ? meta.page : 0,
      size:
        typeof meta.size === "number" && meta.size >= 1
          ? meta.size
          : DEFAULT_NOTIFICATIONS_PAGE_SIZE,
      totalElements:
        typeof meta.totalElements === "number" && meta.totalElements >= 0
          ? meta.totalElements
          : fallbackCount,
      totalPages:
        typeof meta.totalPages === "number" && meta.totalPages >= 0
          ? meta.totalPages
          : 1,
      hasNext: Boolean(meta.hasNext),
    };
  }
  return {
    page: 0,
    size: DEFAULT_NOTIFICATIONS_PAGE_SIZE,
    totalElements: fallbackCount,
    totalPages: fallbackCount > 0 ? 1 : 0,
    hasNext: false,
  };
}

function assertSessionStillMatchesUser(expectedUserId?: string | null): void {
  if (!expectedUserId) {
    return;
  }
  const tokenUser = getSnapshot().user;
  // When token-store holds an active session, enforce exact user parity to discard account-switch races.
  if (tokenUser && tokenUser.id !== expectedUserId) {
    throw new ApiError({
      status: 0,
      errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
      message: "Phiên đăng nhập đã thay đổi tài khoản.",
      isAborted: true,
    });
  }
}

function rethrowFriendlyNotificationError(error: unknown): never {
  const normalized = normalizeApiError(error);
  if (normalized.isAborted) {
    throw normalized;
  }
  throw new ApiError({
    status: normalized.status,
    errorCode: normalized.errorCode,
    message: getUserFriendlyErrorMessage(normalized),
    fieldErrors: [...normalized.fieldErrors],
    retryAfter: normalized.retryAfter,
    requestId: normalized.requestId,
    path: normalized.path,
    isNetworkError: normalized.isNetworkError,
    wasDispatched: normalized.wasDispatched,
    hasBackendErrorContract: normalized.hasBackendErrorContract,
  });
}

/**
 * Lightweight unread count polling call (`GET /api/v1/notifications/unread-count`).
 */
export async function fetchUnreadNotificationCount(
  options: { signal?: AbortSignal; expectedUserId?: string | null } = {},
): Promise<UnreadNotificationCountResponse> {
  try {
    const response = await apiClient.get<
      ApiResponse<UnreadNotificationCountResponse>
    >("/notifications/unread-count", {
      signal: options.signal,
    });
    assertSessionStillMatchesUser(options.expectedUserId);
    const rawCount = response.data?.data?.unreadCount;
    return {
      unreadCount:
        typeof rawCount === "number" && Number.isFinite(rawCount) && rawCount >= 0
          ? Math.floor(rawCount)
          : 0,
    };
  } catch (error) {
    rethrowFriendlyNotificationError(error);
  }
}

/**
 * Fetches newest-first paginated notifications (`GET /api/v1/notifications`).
 */
export async function fetchNotifications(
  params: NotificationsListQueryParams = {},
  options: { signal?: AbortSignal; expectedUserId?: string | null } = {},
): Promise<NotificationListResponse> {
  const page =
    typeof params.page === "number" && Number.isInteger(params.page) && params.page >= 0
      ? params.page
      : 0;
  const size =
    typeof params.size === "number" &&
    Number.isInteger(params.size) &&
    params.size >= 1 &&
    params.size <= MAX_NOTIFICATIONS_PAGE_SIZE
      ? params.size
      : DEFAULT_NOTIFICATIONS_PAGE_SIZE;
  const unreadOnly = Boolean(params.unreadOnly);

  const query = new URLSearchParams({
    unreadOnly: String(unreadOnly),
    page: String(page),
    size: String(size),
  });

  try {
    const response = await apiClient.get<ApiResponse<NotificationListResponse>>(
      `/notifications?${query.toString()}`,
      { signal: options.signal },
    );
    assertSessionStillMatchesUser(options.expectedUserId);

    const rawData = response.data?.data;
    const rawItems = Array.isArray(rawData?.items) ? rawData.items : [];
    const items = rawItems
      .map(normalizeNotificationItem)
      .filter((item): item is NotificationResponse => item !== null);
    const rawUnread = rawData?.unreadCount;

    return {
      unreadCount:
        typeof rawUnread === "number" && Number.isFinite(rawUnread) && rawUnread >= 0
          ? Math.floor(rawUnread)
          : items.filter((item) => !item.isRead).length,
      items,
      meta: normalizePageMeta(rawData?.meta, items.length),
    };
  } catch (error) {
    rethrowFriendlyNotificationError(error);
  }
}

/**
 * Owner-scoped idempotent mark-as-read (`PATCH /api/v1/notifications/{id}/read`).
 */
export async function markNotificationAsRead(
  notificationId: string,
  expectedUserId?: string | null,
): Promise<NotificationResponse> {
  const trimmedId = notificationId.trim();
  if (!trimmedId) {
    throw new Error("Thiếu mã thông báo hợp lệ.");
  }
  try {
    const response = await apiClient.patch<ApiResponse<NotificationResponse>>(
      `/notifications/${encodeURIComponent(trimmedId)}/read`,
    );
    assertSessionStillMatchesUser(expectedUserId);
    const normalized = normalizeNotificationItem(response.data?.data);
    if (!normalized) {
      throw new Error("Dữ liệu thông báo trả về từ máy chủ không hợp lệ.");
    }
    return normalized;
  } catch (error) {
    rethrowFriendlyNotificationError(error);
  }
}

/**
 * Bulk mark all caller's unread notifications as read (`PATCH /api/v1/notifications/read-all`).
 */
export async function markAllNotificationsAsRead(
  expectedUserId?: string | null,
): Promise<MarkAllNotificationsReadResponse> {
  try {
    const response = await apiClient.patch<
      ApiResponse<MarkAllNotificationsReadResponse>
    >("/notifications/read-all");
    assertSessionStillMatchesUser(expectedUserId);
    const payload = response.data?.data;
    return {
      updatedCount:
        typeof payload?.updatedCount === "number" && payload.updatedCount >= 0
          ? payload.updatedCount
          : 0,
      unreadCount:
        typeof payload?.unreadCount === "number" && payload.unreadCount >= 0
          ? payload.unreadCount
          : 0,
    };
  } catch (error) {
    rethrowFriendlyNotificationError(error);
  }
}
