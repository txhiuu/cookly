export const REPORT_TARGET_TYPE_OPTIONS = [
  "RECIPE",
  "REVIEW",
  "COMMENT",
  "COMMUNITY_COMMENT",
  "COMMUNITY_POST",
] as const;

export type ReportTargetType = (typeof REPORT_TARGET_TYPE_OPTIONS)[number];

export const REPORT_REASON_TYPE_OPTIONS = [
  "SPAM",
  "ABUSE_HARASSMENT",
  "OFFENSIVE_LANGUAGE",
  "INCORRECT_RECIPE_INFO",
  "COPYRIGHT",
  "INAPPROPRIATE_IMAGE",
  "OTHER",
] as const;

export type ReportReasonType = (typeof REPORT_REASON_TYPE_OPTIONS)[number];

export const REPORT_STATUS_OPTIONS = [
  "OPEN",
  "IN_REVIEW",
  "RESOLVED_HIDDEN",
  "RESOLVED_DISMISSED",
] as const;

export type ReportStatus = (typeof REPORT_STATUS_OPTIONS)[number];

export const REPORT_MODERATION_ACTION_OPTIONS = [
  "START_REVIEW",
  "HIDE_TARGET",
  "ARCHIVE_RECIPE",
  "DISMISS",
] as const;

export type ReportModerationAction =
  (typeof REPORT_MODERATION_ACTION_OPTIONS)[number];

export const REPORT_REASON_LABELS: Record<ReportReasonType, string> = {
  SPAM: "Spam / Quảng cáo lặp lại",
  ABUSE_HARASSMENT: "Quấy rối / Công kích cá nhân",
  OFFENSIVE_LANGUAGE: "Ngôn từ xúc phạm / Thiếu tôn trọng",
  INCORRECT_RECIPE_INFO: "Thông tin công thức sai lệch / Gây hiểu nhầm",
  COPYRIGHT: "Vi phạm bản quyền nội dung / Hình ảnh",
  INAPPROPRIATE_IMAGE: "Hình ảnh không phù hợp",
  OTHER: "Lý do vi phạm khác",
};

export const REPORT_TARGET_TYPE_LABELS: Record<ReportTargetType, string> = {
  RECIPE: "Công thức",
  REVIEW: "Đánh giá món ăn",
  COMMENT: "Bình luận công thức",
  COMMUNITY_COMMENT: "Bình luận cộng đồng",
  COMMUNITY_POST: "Bài chia sẻ cộng đồng",
};

export const REPORT_STATUS_LABELS: Record<ReportStatus, string> = {
  OPEN: "Mới tiếp nhận",
  IN_REVIEW: "Đang xem xét",
  RESOLVED_HIDDEN: "Đã xử lý (Ẩn/Lưu trữ)",
  RESOLVED_DISMISSED: "Đã từ chối báo cáo",
};

export const REPORT_ACTION_LABELS: Record<ReportModerationAction, string> = {
  START_REVIEW: "Tiếp nhận xem xét",
  HIDE_TARGET: "Ẩn nội dung vi phạm",
  ARCHIVE_RECIPE: "Lưu trữ công thức",
  DISMISS: "Từ chối báo cáo",
};

export interface CreateReportPayload {
  targetType: ReportTargetType;
  targetId: string;
  reasonType: ReportReasonType;
  reasonDetail?: string | null;
}

export interface ReportReceiptResponse {
  id: string;
  targetType: ReportTargetType;
  targetId: string;
  reasonType: ReportReasonType;
  status: ReportStatus;
  createdAt: string;
}
