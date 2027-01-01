import { AxiosHeaders } from "axios";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  fetchAdminModerationReportDetailWithEtag,
  fetchAdminModerationReports,
  fetchAdminModerationReviewDetailWithEtag,
  mapAdminModerationError,
  moderateAdminReport,
  restoreAdminModeratedReview,
} from "@/features/admin/admin-moderation-api";
import {
  createCommunityPost,
  fetchCommunityPosts,
  updateCommunityPost,
} from "@/features/community/community-api";
import {
  createRecipeComment,
  createRecipeReview,
  deleteRecipeComment,
  fetchRecipeReviews,
  updateMyRecipeReview,
} from "@/features/interaction/interaction-api";
import {
  createContentReport,
  mapReportSubmissionError,
} from "@/features/moderation/report-api";
import { apiClient } from "@/lib/api-client";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";

describe("WP05-5.1C API clients, ETag extraction, and error mapping", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it("extracts opaque HTTP ETag on Admin Report GET and forwards If-Match on PATCH", async () => {
    const getSpy = vi.spyOn(apiClient, "get").mockResolvedValueOnce({
      data: {
        success: true,
        timestamp: "2026-12-30T00:00:00Z",
        message: "ok",
        data: { id: "rep-1", targetType: "REVIEW", status: "OPEN", logs: [] },
      },
      headers: new AxiosHeaders({ etag: '"rpt-0123456789abcdef0123456789abcdef"' }),
    } as never);

    const detail = await fetchAdminModerationReportDetailWithEtag("rep-1");
    expect(getSpy).toHaveBeenCalledWith("/admin/moderation/reports/rep-1", {
      signal: undefined,
    });
    expect(detail.etag).toBe('"rpt-0123456789abcdef0123456789abcdef"');

    const patchSpy = vi.spyOn(apiClient, "patch").mockResolvedValueOnce({
      data: {
        success: true,
        timestamp: "2026-12-30T00:01:00Z",
        message: "ok",
        data: {
          id: "rep-1",
          targetType: "REVIEW",
          status: "IN_REVIEW",
          logs: [],
        },
      },
      headers: new AxiosHeaders({ etag: '"rpt-fedcba9876543210fedcba9876543210"' }),
    } as never);

    const updated = await moderateAdminReport(
      "rep-1",
      detail.etag,
      { action: "START_REVIEW", note: "Đang kiểm tra" },
    );

    expect(patchSpy).toHaveBeenCalledWith(
      "/admin/moderation/reports/rep-1",
      { action: "START_REVIEW", note: "Đang kiểm tra" },
      { headers: { "If-Match": '"rpt-0123456789abcdef0123456789abcdef"' } },
    );
    expect(updated.etag).toBe('"rpt-fedcba9876543210fedcba9876543210"');
  });

  it("extracts strong ETag on Admin Review GET and sends If-Match without body version on R1-OPEN-01 restore", async () => {
    vi.spyOn(apiClient, "get").mockResolvedValueOnce({
      data: {
        success: true,
        timestamp: "2026-12-30T00:00:00Z",
        message: "ok",
        data: {
          id: "rev-1",
          recipeId: "rec-1",
          moderationStatus: "HIDDEN_BY_MODERATION",
          deletedAt: null,
          version: 4,
        },
      },
      headers: new AxiosHeaders({ ETag: '"rev-abcdef0123456789abcdef0123456789"' }),
    } as never);

    const detail = await fetchAdminModerationReviewDetailWithEtag("rev-1");
    expect(detail.etag).toBe('"rev-abcdef0123456789abcdef0123456789"');

    const patchSpy = vi.spyOn(apiClient, "patch").mockResolvedValueOnce({
      data: {
        success: true,
        timestamp: "2026-12-30T00:01:00Z",
        message: "ok",
        data: {
          id: "rev-1",
          recipeId: "rec-1",
          moderationStatus: "VISIBLE",
          deletedAt: null,
          version: 5,
        },
      },
      headers: new AxiosHeaders({ ETag: '"rev-99999999999999999999999999999999"' }),
    } as never);

    const restored = await restoreAdminModeratedReview(
      "rev-1",
      detail.etag,
      { reason: "Hợp lệ sau rà soát" },
    );

    expect(patchSpy).toHaveBeenCalledWith(
      "/admin/moderation/reviews/rev-1/restore",
      { reason: "Hợp lệ sau rà soát" },
      { headers: { "If-Match": '"rev-abcdef0123456789abcdef0123456789"' } },
    );
    expect(restored.etag).toBe('"rev-99999999999999999999999999999999"');
  });

  it("queries admin report queue FIFO by default and filters status/targetType/reasonType", async () => {
    const getSpy = vi.spyOn(apiClient, "get").mockResolvedValueOnce({
      data: {
        success: true,
        timestamp: "2026-12-30T00:00:00Z",
        message: "ok",
        data: [],
        meta: {
          page: 0,
          size: 20,
          totalElements: 0,
          totalPages: 0,
          hasNext: false,
        },
      },
    } as never);

    await fetchAdminModerationReports({
      status: "OPEN",
      targetType: "COMMUNITY_POST",
      reasonType: "SPAM",
    });

    expect(getSpy).toHaveBeenCalledWith("/admin/moderation/reports", {
      params: {
        page: 0,
        size: 20,
        sort: "createdAt,asc",
        status: "OPEN",
        targetType: "COMMUNITY_POST",
        reasonType: "SPAM",
      },
      signal: undefined,
    });
  });

  it("supports reviews, comments, community showcase CRUD payloads matching Backend contracts", async () => {
    const getSpy = vi.spyOn(apiClient, "get").mockResolvedValueOnce({
      data: {
        success: true,
        timestamp: "2026-12-30T00:00:00Z",
        message: "ok",
        data: {
          summary: {
            recipeId: "rec-1",
            averageRating: 4.5,
            reviewCount: 2,
            distribution: { "5": 1, "4": 1, "3": 0, "2": 0, "1": 0 },
          },
          myReview: null,
          items: [],
          meta: { page: 0, size: 10, totalElements: 0, totalPages: 0, hasNext: false },
        },
      },
    } as never);
    await fetchRecipeReviews("rec-1", { rating: 5, page: 0, size: 10 });
    expect(getSpy).toHaveBeenCalledWith("/recipes/rec-1/reviews", {
      params: { page: 0, size: 10, sort: "createdAt,desc", rating: 5 },
      signal: undefined,
    });

    const postSpy = vi.spyOn(apiClient, "post").mockResolvedValue({
      data: { success: true, data: {} },
    } as never);
    await createRecipeReview("rec-1", { rating: 5, comment: "  Rất ngon  " });
    expect(postSpy).toHaveBeenCalledWith("/recipes/rec-1/reviews", {
      rating: 5,
      comment: "Rất ngon",
    });

    await createRecipeComment("rec-1", { content: "Cho mình hỏi", parentId: null });
    expect(postSpy).toHaveBeenCalledWith("/recipes/rec-1/comments", {
      content: "Cho mình hỏi",
    });

    await createCommunityPost({
      recipeId: "rec-1",
      title: "Thành phẩm phở",
      content: "Nước dùng trong",
      images: [
        {
          publicId: "cookly/community/img1",
          imageUrl: "https://res.cloudinary.com/cookly/image/upload/img1.jpg",
          displayOrder: 0,
        },
      ],
    });
    expect(postSpy).toHaveBeenCalledWith("/community/posts", {
      recipeId: "rec-1",
      title: "Thành phẩm phở",
      content: "Nước dùng trong",
      images: [
        {
          publicId: "cookly/community/img1",
          imageUrl: "https://res.cloudinary.com/cookly/image/upload/img1.jpg",
          displayOrder: 0,
        },
      ],
    });

    await createContentReport({
      targetType: "REVIEW",
      targetId: "rev-9",
      reasonType: "INAPPROPRIATE_IMAGE",
      reasonDetail: "Mô tả",
    });
    expect(postSpy).toHaveBeenCalledWith("/reports", {
      targetType: "REVIEW",
      targetId: "rev-9",
      reasonType: "INAPPROPRIATE_IMAGE",
      reasonDetail: "Mô tả",
    });

    const putSpy = vi.spyOn(apiClient, "put").mockResolvedValue({
      data: { success: true, data: {} },
    } as never);
    await updateMyRecipeReview("rec-1", { rating: 4, comment: "", version: 2 });
    expect(putSpy).toHaveBeenCalledWith("/recipes/rec-1/reviews/me", {
      rating: 4,
      comment: null,
      version: 2,
    });

    await updateCommunityPost("post-1", {
      title: "Mới",
      content: "Đã cập nhật",
      images: [],
      version: 3,
    });
    expect(putSpy).toHaveBeenCalledWith("/community/posts/post-1", {
      title: "Mới",
      content: "Đã cập nhật",
      images: [],
      version: 3,
    });

    const delSpy = vi.spyOn(apiClient, "delete").mockResolvedValueOnce({
      data: {
        success: true,
        data: { commentId: "cmt-1", lifecycleStatus: "DELETED_PLACEHOLDER", deletedMode: "PLACEHOLDER", placeholder: true },
      },
    } as never);
    const deleted = await deleteRecipeComment("cmt-1");
    expect(delSpy).toHaveBeenCalledWith("/comments/cmt-1");
    expect(deleted.deletedMode).toBe("PLACEHOLDER");

    vi.spyOn(apiClient, "get").mockResolvedValueOnce({
      data: { success: true, data: [], meta: { page: 0, size: 9, totalElements: 0, totalPages: 0, hasNext: false } },
    } as never);
    await fetchCommunityPosts({ recipeId: "11111111-1111-4111-8111-111111111111" });
  });

  it("maps Report errors accurately without any R1-OPEN-02 cooldown logic and classifies Admin precondition/422 errors", () => {
    expect("REPORT_COOLDOWN_ACTIVE" in BACKEND_ERROR_CODES).toBe(false);

    const dup = mapReportSubmissionError(
      new ApiError({
        status: 409,
        errorCode: BACKEND_ERROR_CODES.REPORT_ALREADY_OPEN,
        message: "dup",
      }),
    );
    expect(dup.message).toMatch(/đã gửi một báo cáo đang chờ xử lý/i);

    const selfErr = mapReportSubmissionError(
      new ApiError({
        status: 422,
        errorCode: BACKEND_ERROR_CODES.SELF_REPORT_NOT_ALLOWED,
        message: "self",
      }),
    );
    expect(selfErr.message).toMatch(/không thể tự báo cáo/i);

    const rateErr = mapReportSubmissionError(
      new ApiError({
        status: 429,
        errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
        message: "slow",
        retryAfter: 45,
      }),
    );
    expect(rateErr.retryAfterSeconds).toBe(45);
    expect(rateErr.message).toContain("45 giây");

    expect(
      mapAdminModerationError(
        new ApiError({
          status: 428,
          errorCode: BACKEND_ERROR_CODES.PRECONDITION_REQUIRED,
          message: "",
        }),
      ).kind,
    ).toBe("PRECONDITION_REQUIRED");

    expect(
      mapAdminModerationError(
        new ApiError({
          status: 412,
          errorCode: BACKEND_ERROR_CODES.PRECONDITION_FAILED,
          message: "",
        }),
      ).kind,
    ).toBe("PRECONDITION_FAILED");

    expect(
      mapAdminModerationError(
        new ApiError({
          status: 422,
          errorCode: BACKEND_ERROR_CODES.REVIEW_DELETED_CANNOT_BE_RESTORED,
          message: "",
        }),
      ).kind,
    ).toBe("REVIEW_DELETED_CANNOT_BE_RESTORED");

    expect(
      validatePlainTextInput("<script>alert(1)</script>", {
        fieldLabel: "Nội dung",
        required: true,
        maxLength: 500,
      }),
    ).toMatch(/không được chứa thẻ HTML/i);
  });
});
