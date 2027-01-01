import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { RecipeCommentsSection } from "@/components/interactions/RecipeCommentsSection";
import { RecipeReviewsSection } from "@/components/interactions/RecipeReviewsSection";
import {
  createRecipeComment,
  deleteMyRecipeReview,
  fetchRecipeComments,
  fetchRecipeReviews,
  updateMyRecipeReview,
  updateRecipeComment,
} from "@/features/interaction/interaction-api";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";

const mockUseOptionalAuth = vi.fn();

vi.mock("next/navigation", () => ({
  usePathname: () => "/recipes/pho-bo",
}));

vi.mock("@/components/providers/AuthProvider", () => ({
  useOptionalAuth: () => mockUseOptionalAuth(),
}));

vi.mock("@/features/interaction/interaction-api", async (importOriginal) => {
  const actual =
    await importOriginal<
      typeof import("@/features/interaction/interaction-api")
    >();
  return {
    ...actual,
    fetchRecipeReviews: vi.fn(),
    createRecipeReview: vi.fn(),
    updateMyRecipeReview: vi.fn(),
    deleteMyRecipeReview: vi.fn(),
    fetchRecipeComments: vi.fn(),
    createRecipeComment: vi.fn(),
    updateRecipeComment: vi.fn(),
    deleteRecipeComment: vi.fn(),
  };
});

function renderWithQuery(node: React.ReactNode) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>{node}</QueryClientProvider>,
  );
}

describe("WP05-5.1C RecipeReviewsSection & 2-Level ThreadedComments", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("disables self-review for recipe author with explicit OPD-02 message and renders live distribution", async () => {
    mockUseOptionalAuth.mockReturnValue({
      isAuthenticated: true,
      user: { id: "author-1", fullName: "Bếp trưởng", roles: ["USER"] },
    });

    vi.mocked(fetchRecipeReviews).mockResolvedValueOnce({
      summary: {
        recipeId: "rec-1",
        averageRating: "4.5",
        reviewCount: 2,
        distribution: { "5": 1, "4": 1, "3": 0, "2": 0, "1": 0 },
      },
      myReview: null,
      items: [
        {
          id: "rev-1",
          recipeId: "rec-1",
          user: {
            id: "user-2",
            username: "lan",
            fullName: "Nguyễn Lan",
            avatarUrl: null,
            bio: null,
          },
          rating: 5,
          comment: "Nước dùng rất trong và ngọt xương",
          moderationStatus: "VISIBLE",
          version: 0,
          createdAt: "2026-12-29T08:00:00Z",
          updatedAt: "2026-12-29T08:00:00Z",
          summary: null,
        },
      ],
      meta: {
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1,
        hasNext: false,
      },
    });

    renderWithQuery(
      <RecipeReviewsSection
        recipeId="rec-1"
        recipeTitle="Phở bò"
        recipeAuthorId="author-1"
      />,
    );

    await waitFor(() => {
      expect(screen.getByText("4.5")).toBeInTheDocument();
    });

    expect(
      screen.getByText("Bạn là tác giả công thức này"),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/422 SELF_REVIEW_NOT_ALLOWED/i),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Gửi đánh giá" }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByText("Nước dùng rất trong và ngọt xương"),
    ).toBeInTheDocument();
  });

  it("handles review create/update 409 REVIEW_VERSION_CONFLICT preserving unsaved draft and delete confirmation", async () => {
    mockUseOptionalAuth.mockReturnValue({
      isAuthenticated: true,
      user: { id: "user-9", fullName: "Minh", roles: ["USER"] },
    });

    vi.mocked(fetchRecipeReviews).mockResolvedValue({
      summary: {
        recipeId: "rec-1",
        averageRating: "4.0",
        reviewCount: 1,
        distribution: { "5": 0, "4": 1, "3": 0, "2": 0, "1": 0 },
      },
      myReview: {
        id: "rev-mine",
        recipeId: "rec-1",
        user: {
          id: "user-9",
          username: "minh",
          fullName: "Minh",
          avatarUrl: null,
          bio: null,
        },
        rating: 4,
        comment: "Khá ngon",
        moderationStatus: "VISIBLE",
        version: 2,
        createdAt: "2026-12-29T08:00:00Z",
        updatedAt: "2026-12-29T08:00:00Z",
        summary: null,
      },
      items: [],
      meta: {
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
      },
    });

    vi.mocked(updateMyRecipeReview).mockRejectedValueOnce(
      new ApiError({
        status: 409,
        errorCode: BACKEND_ERROR_CODES.REVIEW_VERSION_CONFLICT,
        message: "Stale version",
      }),
    );
    vi.mocked(deleteMyRecipeReview).mockResolvedValueOnce({
      recipeId: "rec-1",
      averageRating: "0.0",
      reviewCount: 0,
      distribution: {},
    });

    renderWithQuery(
      <RecipeReviewsSection
        recipeId="rec-1"
        recipeTitle="Phở bò"
        recipeAuthorId="author-other"
      />,
    );

    const textarea = (await screen.findByLabelText(
      /Nhận xét của bạn/i,
    )) as HTMLTextAreaElement;
    expect(textarea.value).toBe("Khá ngon");

    fireEvent.click(screen.getByRole("button", { name: "5 sao" }));
    fireEvent.change(textarea, {
      target: { value: "Nấu lần 2 ngon xuất sắc" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Cập nhật đánh giá" }));

    await waitFor(() => {
      expect(
        screen.getByText(/Đánh giá đã thay đổi trên máy chủ/i),
      ).toBeInTheDocument();
    });
    expect(textarea.value).toBe("Nấu lần 2 ngon xuất sắc");
    expect(
      screen.getByRole("button", { name: "Tải lại đánh giá mới nhất" }),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Xóa đánh giá" }));
    fireEvent.click(screen.getByRole("button", { name: "Xác nhận xóa" }));

    await waitFor(() => {
      expect(deleteMyRecipeReview).toHaveBeenCalledWith("rec-1");
    });
  });

  it("renders 2-level comments only, suppresses content on DELETED_PLACEHOLDER and HIDDEN_BY_MODERATION while preserving child replies, and handles 409 comment conflict", async () => {
    mockUseOptionalAuth.mockReturnValue({
      isAuthenticated: true,
      user: { id: "user-1", fullName: "Chi", roles: ["USER"] },
    });

    vi.mocked(fetchRecipeComments).mockResolvedValue({
      items: [
        {
          id: "root-deleted",
          recipeId: "rec-1",
          parentId: null,
          author: null,
          content: null,
          lifecycleStatus: "DELETED_PLACEHOLDER",
          placeholder: true,
          editedAt: null,
          version: 1,
          createdAt: "2026-12-29T08:00:00Z",
          updatedAt: "2026-12-29T08:05:00Z",
          replies: [
            {
              id: "reply-1",
              recipeId: "rec-1",
              parentId: "root-deleted",
              author: {
                id: "user-1",
                username: "chi",
                fullName: "Chi",
                avatarUrl: null,
                bio: null,
              },
              content: "Mình đã thử hầm thêm 30 phút!",
              lifecycleStatus: "ACTIVE",
              placeholder: false,
              editedAt: null,
              version: 0,
              createdAt: "2026-12-29T08:10:00Z",
              updatedAt: "2026-12-29T08:10:00Z",
              replies: [],
            },
          ],
        },
        {
          id: "root-hidden",
          recipeId: "rec-1",
          parentId: null,
          author: null,
          content: null,
          lifecycleStatus: "HIDDEN_BY_MODERATION",
          placeholder: true,
          editedAt: null,
          version: 1,
          createdAt: "2026-12-29T09:00:00Z",
          updatedAt: "2026-12-29T09:05:00Z",
          replies: [],
        },
        {
          id: "root-active",
          recipeId: "rec-1",
          parentId: null,
          author: {
            id: "user-2",
            username: "an",
            fullName: "An",
            avatarUrl: null,
            bio: null,
          },
          content: "Nên dùng xương ống loại nào?",
          lifecycleStatus: "ACTIVE",
          placeholder: false,
          editedAt: null,
          version: 0,
          createdAt: "2026-12-29T10:00:00Z",
          updatedAt: "2026-12-29T10:00:00Z",
          replies: [],
        },
      ],
      meta: {
        page: 0,
        size: 10,
        totalElements: 3,
        totalPages: 1,
        hasNext: false,
      },
    });

    vi.mocked(createRecipeComment).mockResolvedValueOnce({} as never);
    vi.mocked(updateRecipeComment).mockRejectedValueOnce(
      new ApiError({
        status: 409,
        errorCode: BACKEND_ERROR_CODES.COMMENT_VERSION_CONFLICT,
        message: "Stale comment",
      }),
    );

    renderWithQuery(<RecipeCommentsSection recipeId="rec-1" />);

    await waitFor(() => {
      expect(
        screen.getByText(
          "[Bình luận đã được tác giả xóa — giữ ngữ cảnh cho các phản hồi bên dưới]",
        ),
      ).toBeInTheDocument();
    });

    expect(
      screen.getByText(
        "[Bình luận đã bị ẩn do vi phạm tiêu chuẩn cộng đồng]",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Mình đã thử hầm thêm 30 phút!"),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Nên dùng xương ống loại nào?"),
    ).toBeInTheDocument();

    // Reply button ONLY appears on ACTIVE level-0 comment (root-active), NOT on placeholders or level-1 reply!
    const replyButtons = screen.getAllByRole("button", { name: "Trả lời" });
    expect(replyButtons).toHaveLength(1);

    // Owner edits level-1 reply and preserves draft on 409 COMMENT_VERSION_CONFLICT
    fireEvent.click(screen.getByRole("button", { name: "Sửa" }));
    const editArea = screen.getByLabelText(
      "Chỉnh sửa bình luận",
    ) as HTMLTextAreaElement;
    fireEvent.change(editArea, { target: { value: "Nội dung mới chưa lưu" } });
    fireEvent.click(screen.getByRole("button", { name: "Lưu chỉnh sửa" }));

    await waitFor(() => {
      expect(
        screen.getByText(/Bình luận đã được cập nhật trước đó/i),
      ).toBeInTheDocument();
    });
    expect(editArea.value).toBe("Nội dung mới chưa lưu");
  });
});
