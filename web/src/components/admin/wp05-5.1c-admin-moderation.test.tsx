import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AdminAccessGate } from "@/components/admin/AdminAccessGate";
import { AdminModerationReportsView } from "@/components/admin/AdminModerationReportsView";
import { AdminReviewModerationView } from "@/components/admin/AdminReviewModerationView";
import {
  fetchAdminModerationReportDetailWithEtag,
  fetchAdminModerationReports,
  fetchAdminModerationReviewDetailWithEtag,
  fetchAdminReviewModerationLogs,
  moderateAdminReport,
  restoreAdminModeratedReview,
} from "@/features/admin/admin-moderation-api";
import type { UserResponse } from "@/features/auth/types";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";

const mockUseAuth = vi.fn();
const mockReportForbidden = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/admin/moderation/reports",
}));

vi.mock("@/components/providers/AuthProvider", () => ({
  useAuth: () => mockUseAuth(),
}));

vi.mock("@/features/admin/admin-moderation-api", async (importOriginal) => {
  const actual =
    await importOriginal<
      typeof import("@/features/admin/admin-moderation-api")
    >();
  return {
    ...actual,
    fetchAdminModerationReports: vi.fn(),
    fetchAdminModerationReportDetailWithEtag: vi.fn(),
    moderateAdminReport: vi.fn(),
    fetchAdminModerationReviewDetailWithEtag: vi.fn(),
    fetchAdminReviewModerationLogs: vi.fn(),
    restoreAdminModeratedReview: vi.fn(),
  };
});

const ADMIN_USER: UserResponse = {
  id: "admin-1",
  email: "admin@cookly.vn",
  username: "admin",
  fullName: "Admin Cookly",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T00:00:00Z",
  lastLoginAt: "2026-12-30T00:00:00Z",
  roles: ["ADMIN"],
  createdAt: "2026-12-01T00:00:00Z",
  updatedAt: "2026-12-30T00:00:00Z",
};

const REGULAR_USER: UserResponse = {
  ...ADMIN_USER,
  id: "user-1",
  roles: ["USER"],
};

function renderAdminWithGate(node: React.ReactNode) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AdminAccessGate>{node}</AdminAccessGate>
    </QueryClientProvider>,
  );
}

describe("WP05-5.1C Admin Moderation Reports, If-Match Concurrency, RBAC Isolation & R1-OPEN-01 Review Restore", () => {
  let localStorageSetSpy: ReturnType<typeof vi.spyOn>;
  let sessionStorageSetSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    vi.clearAllMocks();
    localStorageSetSpy = vi.spyOn(Storage.prototype, "setItem");
    sessionStorageSetSpy = vi.spyOn(window.sessionStorage, "setItem");
  });

  afterEach(() => {
    localStorageSetSpy.mockRestore();
    sessionStorageSetSpy.mockRestore();
  });

  it("enforces RBAC fail-closed 403 block for non-ADMIN users and never fetches moderation evidence", () => {
    mockUseAuth.mockReturnValue({
      user: REGULAR_USER,
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    renderAdminWithGate(<AdminModerationReportsView />);

    expect(
      screen.getByText("Tài khoản không có quyền Quản trị viên"),
    ).toBeInTheDocument();
    expect(fetchAdminModerationReports).not.toHaveBeenCalled();
    expect(fetchAdminModerationReportDetailWithEtag).not.toHaveBeenCalled();
  });

  it("handles Report Detail evidence, If-Match ETag transmission, 412 conflict without auto-retry preserving resolution note, and never writes to Web Storage", async () => {
    mockUseAuth.mockReturnValue({
      user: ADMIN_USER,
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    vi.mocked(fetchAdminModerationReports).mockResolvedValue({
      items: [
        {
          id: "rep-1",
          targetType: "REVIEW",
          targetId: "rev-1",
          reporter: {
            id: "u-rep",
            username: "rep",
            fullName: "Người báo cáo",
            avatarUrl: null,
            bio: null,
          },
          targetAuthor: {
            id: "u-auth",
            username: "auth",
            fullName: "Tác giả bị tố",
            avatarUrl: null,
            bio: null,
          },
          targetContentSnapshot: "Nội dung snapshot gốc đã bị tác giả sửa",
          reasonType: "OFFENSIVE_LANGUAGE",
          reasonDetail: "Ngôn từ xúc phạm",
          status: "OPEN",
          resolutionAction: null,
          resolutionNote: null,
          resolvedBy: null,
          resolvedAt: null,
          version: 0,
          createdAt: "2026-12-30T08:00:00Z",
          updatedAt: "2026-12-30T08:00:00Z",
        },
      ],
      meta: {
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
        hasNext: false,
      },
    });

    vi.mocked(fetchAdminModerationReportDetailWithEtag)
      .mockResolvedValueOnce({
        etag: '"rpt-0123456789abcdef0123456789abcdef"',
        report: {
          id: "rep-1",
          targetType: "REVIEW",
          targetId: "rev-1",
          reporter: {
            id: "u-rep",
            username: "rep",
            fullName: "Người báo cáo",
            avatarUrl: null,
            bio: null,
          },
          targetAuthor: {
            id: "u-auth",
            username: "auth",
            fullName: "Tác giả bị tố",
            avatarUrl: null,
            bio: null,
          },
          targetContentSnapshot: "Nội dung snapshot gốc đã bị tác giả sửa",
          currentTargetState: "VISIBLE",
          currentTargetContent: "Nội dung sau khi sửa nhẹ",
          targetReviewEtag: '"rev-11111111111111111111111111111111"',
          reasonType: "OFFENSIVE_LANGUAGE",
          reasonDetail: "Ngôn từ xúc phạm",
          status: "OPEN",
          resolutionAction: null,
          resolutionNote: null,
          resolvedBy: null,
          resolvedAt: null,
          version: 0,
          createdAt: "2026-12-30T08:00:00Z",
          updatedAt: "2026-12-30T08:00:00Z",
          logs: [],
        },
      })
      .mockResolvedValueOnce({
        etag: '"rpt-ffffffffffffffffffffffffffffffff"',
        report: {
          id: "rep-1",
          targetType: "REVIEW",
          targetId: "rev-1",
          reporter: {
            id: "u-rep",
            username: "rep",
            fullName: "Người báo cáo",
            avatarUrl: null,
            bio: null,
          },
          targetAuthor: {
            id: "u-auth",
            username: "auth",
            fullName: "Tác giả bị tố",
            avatarUrl: null,
            bio: null,
          },
          targetContentSnapshot: "Nội dung snapshot gốc đã bị tác giả sửa",
          currentTargetState: "VISIBLE",
          currentTargetContent: "Nội dung sau khi sửa nhẹ",
          targetReviewEtag: '"rev-11111111111111111111111111111111"',
          reasonType: "OFFENSIVE_LANGUAGE",
          reasonDetail: "Ngôn từ xúc phạm",
          status: "IN_REVIEW",
          resolutionAction: null,
          resolutionNote: null,
          resolvedBy: null,
          resolvedAt: null,
          version: 1,
          createdAt: "2026-12-30T08:00:00Z",
          updatedAt: "2026-12-30T08:05:00Z",
          logs: [],
        },
      });

    vi.mocked(moderateAdminReport).mockRejectedValueOnce(
      new ApiError({
        status: 412,
        errorCode: BACKEND_ERROR_CODES.PRECONDITION_FAILED,
        message: "Stale report ETag",
      }),
    );

    renderAdminWithGate(<AdminModerationReportsView />);

    await waitFor(() => {
      expect(
        screen.getAllByText("Nội dung snapshot gốc đã bị tác giả sửa").length,
      ).toBeGreaterThanOrEqual(1);
    });

    fireEvent.click(screen.getAllByRole("button", { name: "Xem & Xử lý" })[0]);

    await waitFor(() => {
      expect(
        screen.getByText('"rpt-0123456789abcdef0123456789abcdef"'),
      ).toBeInTheDocument();
    });

    // Link to Review Restore screen for REVIEW target
    expect(
      screen.getByRole("link", { name: /Mở trang Review & Khôi phục/i }),
    ).toHaveAttribute("href", "/admin/moderation/reviews/rev-1");

    const noteTextarea = screen.getByLabelText(
      /Ghi chú xử lý kiểm duyệt/i,
    ) as HTMLTextAreaElement;
    fireEvent.change(noteTextarea, {
      target: { value: "Vi phạm ngôn từ rõ ràng ở snapshot" },
    });

    fireEvent.click(
      screen.getByRole("button", { name: /Ẩn nội dung vi phạm \(HIDE_TARGET\)/i }),
    );
    fireEvent.click(
      screen.getByRole("button", { name: "Ẩn nội dung vi phạm" }),
    );

    await waitFor(() => {
      expect(
        screen.getByText("Dữ liệu kiểm duyệt đã thay đổi trên máy chủ (412)"),
      ).toBeInTheDocument();
    });

    // Must not auto-retry (called exactly once) and preserves admin note draft
    expect(moderateAdminReport).toHaveBeenCalledTimes(1);
    expect(moderateAdminReport).toHaveBeenCalledWith(
      "rep-1",
      '"rpt-0123456789abcdef0123456789abcdef"',
      { action: "HIDE_TARGET", note: "Vi phạm ngôn từ rõ ràng ở snapshot" },
    );
    expect(noteTextarea.value).toBe("Vi phạm ngôn từ rõ ràng ở snapshot");

    // Clicking reload fetches updated status & ETag
    fireEvent.click(
      screen.getByRole("button", { name: /Tải lại trạng thái & ETag mới nhất/i }),
    );
    await waitFor(() => {
      expect(
        screen.getByText('"rpt-ffffffffffffffffffffffffffffffff"'),
      ).toBeInTheDocument();
    });

    expect(localStorageSetSpy).not.toHaveBeenCalled();
    expect(sessionStorageSetSpy).not.toHaveBeenCalled();
  });

  it("enforces R1-OPEN-01 Admin Review Restore rules: blocks user soft-deleted review and restores eligible hidden review with real ETag", async () => {
    mockUseAuth.mockReturnValue({
      user: ADMIN_USER,
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    // Case 1: User soft-deleted review -> NEVER shows restore button
    vi.mocked(fetchAdminModerationReviewDetailWithEtag).mockResolvedValueOnce({
      etag: '"rev-deleted000000000000000000000000"',
      review: {
        id: "rev-soft-deleted",
        recipeId: "rec-1",
        recipeTitle: "Phở bò",
        recipeStatus: "PUBLISHED",
        user: {
          id: "u-1",
          username: "u1",
          fullName: "Minh",
          avatarUrl: null,
          bio: null,
        },
        rating: 2,
        comment: "Không hợp khẩu vị",
        moderationStatus: "HIDDEN_BY_MODERATION",
        moderationReason: "Ẩn nhầm",
        moderatedBy: null,
        moderatedAt: "2026-12-29T10:00:00Z",
        version: 2,
        deletedAt: "2026-12-30T05:00:00Z",
        createdAt: "2026-12-28T10:00:00Z",
        updatedAt: "2026-12-30T05:00:00Z",
        recipeSummary: {
          recipeId: "rec-1",
          averageRating: "4.5",
          reviewCount: 2,
          distribution: {},
        },
      },
    });
    vi.mocked(fetchAdminReviewModerationLogs).mockResolvedValue({
      items: [],
      meta: { page: 0, size: 20, totalElements: 0, totalPages: 0, hasNext: false },
    });

    const { unmount } = renderAdminWithGate(
      <AdminReviewModerationView reviewId="rev-soft-deleted" />,
    );

    await waitFor(() => {
      expect(
        screen.getByText(
          "Đánh giá đã bị tác giả tự xóa mềm (Không thể khôi phục)",
        ),
      ).toBeInTheDocument();
    });
    expect(
      screen.queryByRole("button", { name: /Khôi phục đánh giá/i }),
    ).not.toBeInTheDocument();
    unmount();

    // Case 2: Eligible HIDDEN_BY_MODERATION + deletedAt === null -> restores with strong ETag
    vi.mocked(fetchAdminModerationReviewDetailWithEtag).mockResolvedValueOnce({
      etag: '"rev-abcdef0123456789abcdef0123456789"',
      review: {
        id: "rev-eligible",
        recipeId: "rec-1",
        recipeTitle: "Phở bò",
        recipeStatus: "PUBLISHED",
        user: {
          id: "u-2",
          username: "u2",
          fullName: "Lan",
          avatarUrl: null,
          bio: null,
        },
        rating: 4,
        comment: "Rất ổn",
        moderationStatus: "HIDDEN_BY_MODERATION",
        moderationReason: "Kiểm tra",
        moderatedBy: null,
        moderatedAt: "2026-12-29T10:00:00Z",
        version: 1,
        deletedAt: null,
        createdAt: "2026-12-28T10:00:00Z",
        updatedAt: "2026-12-29T10:00:00Z",
        recipeSummary: {
          recipeId: "rec-1",
          averageRating: "4.0",
          reviewCount: 1,
          distribution: {},
        },
      },
    });
    vi.mocked(restoreAdminModeratedReview).mockResolvedValueOnce({
      etag: '"rev-99999999999999999999999999999999"',
      review: {
        id: "rev-eligible",
        recipeId: "rec-1",
        recipeTitle: "Phở bò",
        recipeStatus: "PUBLISHED",
        user: {
          id: "u-2",
          username: "u2",
          fullName: "Lan",
          avatarUrl: null,
          bio: null,
        },
        rating: 4,
        comment: "Rất ổn",
        moderationStatus: "VISIBLE",
        moderationReason: "Đạt tiêu chuẩn",
        moderatedBy: null,
        moderatedAt: "2026-12-30T10:00:00Z",
        version: 2,
        deletedAt: null,
        createdAt: "2026-12-28T10:00:00Z",
        updatedAt: "2026-12-30T10:00:00Z",
        recipeSummary: {
          recipeId: "rec-1",
          averageRating: "4.0",
          reviewCount: 2,
          distribution: {},
        },
      },
    });
    vi.mocked(fetchAdminReviewModerationLogs).mockResolvedValueOnce({
      items: [
        {
          id: "log-1",
          reviewId: "rev-eligible",
          recipeId: "rec-1",
          actor: {
            id: "admin-1",
            username: "admin",
            fullName: "Admin Cookly",
            avatarUrl: null,
            bio: null,
          },
          action: "RESTORE_REVIEW",
          fromStatus: "HIDDEN_BY_MODERATION",
          toStatus: "VISIBLE",
          reason: "Đạt tiêu chuẩn",
          createdAt: "2026-12-30T10:00:00Z",
        },
      ],
      meta: { page: 0, size: 20, totalElements: 1, totalPages: 1, hasNext: false },
    });

    renderAdminWithGate(
      <AdminReviewModerationView reviewId="rev-eligible" />,
    );

    const reasonBox = await screen.findByLabelText(/Lý do khôi phục/i);
    fireEvent.change(reasonBox, { target: { value: "Đạt tiêu chuẩn" } });
    fireEvent.click(
      screen.getByRole("button", { name: /Khôi phục đánh giá \(VISIBLE\)/i }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Khôi phục đánh giá" }));

    await waitFor(() => {
      expect(restoreAdminModeratedReview).toHaveBeenCalledWith(
        "rev-eligible",
        '"rev-abcdef0123456789abcdef0123456789"',
        { reason: "Đạt tiêu chuẩn" },
      );
      expect(
        screen.getByText("Khôi phục đánh giá thành công"),
      ).toBeInTheDocument();
    });
    expect(mockReportForbidden).not.toHaveBeenCalled();
  });
});
