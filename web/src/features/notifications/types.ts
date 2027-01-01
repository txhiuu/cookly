import type { PageMeta } from "@/types/api";

export type NotificationEventType =
  | "RECIPE_PUBLISHED"
  | "RECIPE_REJECTED"
  | "RECIPE_ARCHIVED"
  | "REVIEW_CREATED"
  | "COMMENT_CREATED"
  | "COMMENT_REPLIED"
  | "COMMUNITY_POST_COMMENTED"
  | "CONTENT_HIDDEN_BY_MODERATION"
  | "REPORT_RESOLVED"
  | "REPORT_DISMISSED";

export type NotificationReferenceType =
  | "RECIPE"
  | "REVIEW"
  | "COMMENT"
  | "COMMUNITY_POST"
  | "COMMUNITY_COMMENT"
  | "MODERATION_REPORT";

/**
 * Exact frontend projection of Backend `NotificationDtos.NotificationResponse`.
 */
export interface NotificationResponse {
  id: string;
  eventType: NotificationEventType | string;
  title: string;
  message: string;
  referenceType: NotificationReferenceType | string;
  referenceId: string;
  actionUrl: string | null;
  isRead: boolean;
  readAt: string | null;
  createdAt: string;
}

export interface NotificationListResponse {
  unreadCount: number;
  items: NotificationResponse[];
  meta: PageMeta;
}

export interface UnreadNotificationCountResponse {
  unreadCount: number;
}

export interface MarkAllNotificationsReadResponse {
  updatedCount: number;
  unreadCount: number;
}

export interface NotificationsListQueryParams {
  unreadOnly?: boolean;
  page?: number;
  size?: number;
}
