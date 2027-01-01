import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { CommunityFeedView } from "@/components/community/CommunityFeedView";
import { CommunityPostDetailView } from "@/components/community/CommunityPostDetailView";
import { CommunityPostFormModal } from "@/components/community/CommunityPostFormModal";
import {
  fetchCommunityPostById,
  fetchCommunityPostComments,
  fetchCommunityPosts,
  fetchPublishedRecipesForCommunitySelector,
  updateCommunityPost,
} from "@/features/community/community-api";
import type { CommunityPostResponse } from "@/features/community/types";
import {
  discardStagedMediaImage,
  uploadCommunityPostImageToStaging,
} from "@/features/media/media-api";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";

const mockUseOptionalAuth = vi.fn();
const mockRouterReplace = vi.fn();
const mockRouterPush = vi.fn();

vi.mock("next/navigation", () => ({
  usePathname: () => "/community",
  useRouter: () => ({ replace: mockRouterReplace, push: mockRouterPush }),
}));

vi.mock("@/components/providers/AuthProvider", () => ({
  useOptionalAuth: () => mockUseOptionalAuth(),
}));

vi.mock("@/features/community/community-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/community/community-api")>();
  return {
    ...actual,
    fetchCommunityPosts: vi.fn(),
    fetchCommunityPostById: vi.fn(),
    fetchCommunityPostComments: vi.fn(),
    fetchPublishedRecipesForCommunitySelector: vi.fn(),
    createCommunityPost: vi.fn(),
    updateCommunityPost: vi.fn(),
    deleteCommunityPost: vi.fn(),
  };
});

vi.mock("@/features/media/media-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/media/media-api")>();
  return {
    ...actual,
    uploadCommunityPostImageToStaging: vi.fn(),
    discardStagedMediaImage: vi.fn(),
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

const SAMPLE_POST: CommunityPostResponse = {
  id: "post-1",
  recipeId: "rec-1",
  recipeSlug: "pho-bo",
  recipeTitle: "Phở bò Hà Nội",
  recipeAvailable: false,
  author: {
    id: "user-author",
    username: "minh",
    fullName: "Nguyễn Minh",
    avatarUrl: null,
    bio: "Yêu thích nấu ăn",
  },
  title: "Thành phẩm nồi phở sáng nay",
  content: "Ninh xương 4 tiếng nước trong veo.",
  status: "ACTIVE",
  images: [
    {
      id: "img-1",
      imageUrl: "https://res.cloudinary.com/cookly/image/upload/p1.jpg",
      cloudinaryPublicId: "cookly/community/p1",
      displayOrder: 0,
    },
  ],
  commentCount: 2,
  editedAt: null,
  version: 3,
  createdAt: "2026-12-29T08:00:00Z",
  updatedAt: "2026-12-29T08:00:00Z",
};

describe("WP05-5.1C Community Showcase Feed, Detail & Staged Media Form", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("renders guest CommunityFeedView with recipeAvailable=false warning and prompts guest login on compose", async () => {
    mockUseOptionalAuth.mockReturnValue({ isAuthenticated: false, user: null });
    vi.mocked(fetchPublishedRecipesForCommunitySelector).mockResolvedValue([]);
    vi.mocked(fetchCommunityPosts).mockResolvedValue({
      items: [SAMPLE_POST],
      meta: {
        page: 0,
        size: 9,
        totalElements: 1,
        totalPages: 1,
        hasNext: false,
      },
    });

    renderWithQuery(<CommunityFeedView />);

    await waitFor(() => {
      expect(
        screen.getByText("Thành phẩm nồi phở sáng nay"),
      ).toBeInTheDocument();
    });

    expect(
      screen.getByText("Công thức không còn công khai"),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Chia sẻ thành phẩm" }));
    expect(
      screen.getByText("Đăng nhập để chia sẻ thành phẩm"),
    ).toBeInTheDocument();
  });

  it("handles staged COMMUNITY_POST_IMAGE upload/discard and preserves form values on 409 COMMUNITY_POST_VERSION_CONFLICT", async () => {
    vi.mocked(fetchPublishedRecipesForCommunitySelector).mockResolvedValue([]);
    vi.mocked(uploadCommunityPostImageToStaging).mockResolvedValueOnce({
      assetId: "11111111-1111-4111-8111-111111111111",
      publicId: "cookly/community/new-1",
      imageUrl: "https://res.cloudinary.com/cookly/image/upload/new-1.jpg",
      format: "jpg",
      width: 800,
      height: 600,
      bytes: 120000,
      scope: "COMMUNITY_POST_IMAGE",
      status: "STAGED",
      stagedExpiresAt: "2026-12-31T00:00:00Z",
    });
    vi.mocked(discardStagedMediaImage).mockResolvedValue();
    vi.mocked(updateCommunityPost).mockRejectedValueOnce(
      new ApiError({
        status: 409,
        errorCode: BACKEND_ERROR_CODES.COMMUNITY_POST_VERSION_CONFLICT,
        message: "Stale post version",
      }),
    );

    renderWithQuery(
      <CommunityPostFormModal
        isOpen={true}
        mode="edit"
        initialPost={SAMPLE_POST}
        onClose={vi.fn()}
        onConflictReload={vi.fn()}
      />,
    );

    const fileInput = screen.getByLabelText(/Thêm ảnh/i) as HTMLInputElement;
    const sampleFile = new File(["dummy"], "pho.jpg", { type: "image/jpeg" });
    fireEvent.change(fileInput, { target: { files: [sampleFile] } });

    await waitFor(() => {
      expect(uploadCommunityPostImageToStaging).toHaveBeenCalledTimes(1);
      expect(screen.getByText("Ảnh thành phẩm (2/4)")).toBeInTheDocument();
    });

    const contentArea = screen.getByLabelText(
      /Chia sẻ trải nghiệm bếp nhà/i,
    ) as HTMLTextAreaElement;
    fireEvent.change(contentArea, {
      target: { value: "Nội dung đã chỉnh sửa chưa kịp lưu" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Lưu thay đổi" }));

    await waitFor(() => {
      expect(
        screen.getByText("Phiên bản bài viết đã thay đổi (409)"),
      ).toBeInTheDocument();
    });
    expect(contentArea.value).toBe("Nội dung đã chỉnh sửa chưa kịp lưu");
    expect(
      screen.getByRole("button", { name: "Tải lại phiên bản mới nhất" }),
    ).toBeInTheDocument();

    // Removing the newly uploaded staged asset discards it cleanly
    fireEvent.click(screen.getByRole("button", { name: "Gỡ ảnh 2" }));
    expect(discardStagedMediaImage).toHaveBeenCalledWith(
      "11111111-1111-4111-8111-111111111111",
    );
  });

  it("renders CommunityPostDetailView with linked recipe unavailable notice and 2-level community comments", async () => {
    mockUseOptionalAuth.mockReturnValue({
      isAuthenticated: true,
      user: { id: "user-viewer", fullName: "Khán giả", roles: ["USER"] },
    });

    vi.mocked(fetchCommunityPostById).mockResolvedValue(SAMPLE_POST);
    vi.mocked(fetchCommunityPostComments).mockResolvedValue({
      items: [],
      meta: {
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
      },
    });

    renderWithQuery(<CommunityPostDetailView postId="post-1" />);

    await waitFor(() => {
      expect(
        screen.getByRole("heading", {
          level: 1,
          name: "Thành phẩm nồi phở sáng nay",
        }),
      ).toBeInTheDocument();
    });

    expect(
      screen.getByText(/Công thức gốc hiện không còn công khai/i),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { level: 2, name: /Bình luận bài chia sẻ/i }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Báo cáo" }),
    ).toBeInTheDocument();
  });
});
