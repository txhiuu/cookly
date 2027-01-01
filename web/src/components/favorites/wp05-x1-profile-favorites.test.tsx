import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ProfileEditForm } from "@/components/profile/ProfileEditForm";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { SiteHeader } from "@/components/layout/SiteHeader";
import {
  clearSession,
  setHydrating,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import type { FavoritesListResult } from "@/features/favorites/types";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";
import { FavoritesView } from "./FavoritesView";
import { RecipeFavoriteButton } from "./RecipeFavoriteButton";

const mockRouterPush = vi.fn();
const mockBootstrapSession = vi.fn();
const mockFetchFavorites = vi.fn();
const mockAddFavorite = vi.fn();
const mockRemoveFavorite = vi.fn();
const mockUpdateMyProfile = vi.fn();

vi.mock("next/navigation", () => ({
  usePathname: () => "/favorites",
  useRouter: () => ({ push: mockRouterPush, replace: vi.fn() }),
}));

vi.mock("@/features/auth/auth-service", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/auth/auth-service")>();
  return {
    ...actual,
    bootstrapSession: (...args: unknown[]) => mockBootstrapSession(...args),
  };
});

vi.mock("@/features/profile/profile-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/profile/profile-api")>();
  return {
    ...actual,
    updateMyProfile: (...args: unknown[]) => mockUpdateMyProfile(...args),
  };
});

vi.mock("@/features/favorites/favorites-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/favorites/favorites-api")>();
  return {
    ...actual,
    fetchFavorites: (...args: unknown[]) => mockFetchFavorites(...args),
    addFavorite: (...args: unknown[]) => mockAddFavorite(...args),
    removeFavorite: (...args: unknown[]) => mockRemoveFavorite(...args),
  };
});

const SAMPLE_USER: UserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  email: "minh@cookly.vn",
  username: "minh_chef",
  fullName: "Nguyễn Minh",
  avatarUrl: null,
  bio: "Đam mê ẩm thực Việt.",
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-26T08:30:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T09:00:00Z",
  updatedAt: "2026-12-26T08:30:00Z",
};

function renderWithRealAuth(ui: ReactNode, initialUser: UserResponse | null) {
  mockBootstrapSession.mockImplementation(async () => {
    setHydrating(false);
    return initialUser
      ? { isAuthenticated: true, user: initialUser }
      : { isAuthenticated: false, user: null };
  });

  if (initialUser) {
    setSession({
      accessToken: "test-jwt",
      csrfToken: "test-csrf",
      user: initialUser,
    });
    setHydrating(false);
  } else {
    clearSession();
    setHydrating(false);
  }

  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <AuthProvider>{ui}</AuthProvider>
    </QueryClientProvider>,
  );
}

describe("WP05-X1 Profile Edit, Header Sync & Favorites Flows", () => {
  afterEach(() => {
    vi.clearAllMocks();
    clearSession();
  });

  it("validates ProfileEditForm locally, maps 409 USERNAME_ALREADY_EXISTS, and syncs SiteHeader immediately upon save", async () => {
    const updatedUser: UserResponse = {
      ...SAMPLE_USER,
      fullName: "Trần Bảo Anh",
      username: "bao_anh_chef",
      bio: "Thích món Huế",
      updatedAt: "2026-12-30T12:00:00Z",
    };

    mockUpdateMyProfile
      .mockRejectedValueOnce(
        new ApiError({
          status: 409,
          errorCode: BACKEND_ERROR_CODES.USERNAME_ALREADY_EXISTS,
          message: "Username is already taken",
        }),
      )
      .mockResolvedValueOnce(updatedUser);

    renderWithRealAuth(
      <>
        <SiteHeader />
        <ProfileEditForm user={SAMPLE_USER} />
      </>,
      SAMPLE_USER,
    );

    expect(
      await screen.findByRole("link", { name: "Công thức đã lưu" }),
    ).toHaveAttribute("href", "/favorites");
    expect(screen.getByText("Nguyễn Minh")).toBeInTheDocument();
    expect(screen.getAllByText("NM").length).toBeGreaterThanOrEqual(1);

    // Reject HTML markup locally without hitting Backend
    fireEvent.change(screen.getByLabelText(/Họ và tên/i), {
      target: { value: "<script>alert(1)</script>" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Lưu thay đổi" }));
    expect(
      await screen.findByText(
        "Họ và tên không được chứa thẻ HTML hoặc mã kịch bản.",
      ),
    ).toBeInTheDocument();
    expect(mockUpdateMyProfile).not.toHaveBeenCalled();

    // Backend 409 USERNAME_ALREADY_EXISTS binds cleanly to username field
    fireEvent.change(screen.getByLabelText(/Họ và tên/i), {
      target: { value: "Trần Bảo Anh" },
    });
    fireEvent.change(screen.getByLabelText(/Tên người dùng/i), {
      target: { value: "taken_handle" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Lưu thay đổi" }));

    await waitFor(() => expect(mockUpdateMyProfile).toHaveBeenCalledTimes(1));
    expect(
      await screen.findAllByText(
        "Tên người dùng này đã được sử dụng. Vui lòng chọn tên khác.",
      ),
    ).not.toHaveLength(0);

    // Successful save syncs token-store and updates SiteHeader name + initials immediately
    fireEvent.change(screen.getByLabelText(/Tên người dùng/i), {
      target: { value: "bao_anh_chef" },
    });
    fireEvent.change(screen.getByLabelText(/Giới thiệu bản thân/i), {
      target: { value: "Thích món Huế" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Lưu thay đổi" }));

    await waitFor(() => expect(mockUpdateMyProfile).toHaveBeenCalledTimes(2));
    expect(
      await screen.findByText("Đã lưu thay đổi hồ sơ"),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Hồ sơ cá nhân của Trần Bảo Anh" }),
    ).toBeInTheDocument();
    expect(screen.getAllByText("TA").length).toBeGreaterThanOrEqual(1);
  });

  it("handles RecipeFavoriteButton for guest redirect and authenticated idempotent toggle", async () => {
    const guestRedirectSpy = vi.fn();
    const guestRender = renderWithRealAuth(
      <RecipeFavoriteButton
        recipeId="rec-123"
        recipeTitle="Phở Bò"
        initialFavorited={false}
        initialFavoriteCount={4}
        onGuestRedirect={guestRedirectSpy}
      />,
      null,
    );

    const guestBtn = await screen.findByRole("button", {
      name: /Lưu công thức/i,
    });
    fireEvent.click(guestBtn);
    await waitFor(() =>
      expect(guestRedirectSpy).toHaveBeenCalledWith(
        expect.stringMatching(/^\/login\?redirect=/),
      ),
    );
    expect(mockAddFavorite).not.toHaveBeenCalled();
    guestRender.unmount();

    // Authenticated toggle
    mockAddFavorite.mockResolvedValueOnce({
      recipeId: "rec-123",
      favorited: true,
      favoriteCount: 5,
    });
    mockRemoveFavorite.mockResolvedValueOnce({
      recipeId: "rec-123",
      favorited: false,
      favoriteCount: 4,
    });

    renderWithRealAuth(
      <RecipeFavoriteButton
        recipeId="rec-123"
        recipeTitle="Phở Bò"
        initialFavorited={false}
        initialFavoriteCount={4}
      />,
      SAMPLE_USER,
    );

    const saveBtn = await screen.findByRole("button", {
      name: /Lưu công thức/i,
    });
    fireEvent.click(saveBtn);

    await waitFor(() =>
      expect(mockAddFavorite).toHaveBeenCalledWith("rec-123"),
    );
    expect(await screen.findByText("Đã lưu")).toBeInTheDocument();
    expect(screen.getByLabelText("5 lượt lưu")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: /Đã lưu/i }));
    await waitFor(() =>
      expect(mockRemoveFavorite).toHaveBeenCalledWith("rec-123"),
    );
    expect(await screen.findByLabelText("4 lượt lưu")).toBeInTheDocument();
  });

  it("renders /favorites guest gate, available & unavailable cards, and allows removing unavailable saved recipe", async () => {
    const guestRender = renderWithRealAuth(<FavoritesView />, null);
    expect(
      await screen.findByRole("link", { name: "Đăng nhập" }),
    ).toHaveAttribute("href", "/login?redirect=%2Ffavorites");
    expect(mockFetchFavorites).not.toHaveBeenCalled();
    guestRender.unmount();

    const availableAndArchivedList: FavoritesListResult = {
      items: [
        {
          favoriteId: "fav-1",
          favoritedAt: "2026-12-30T10:00:00Z",
          recipeAvailable: true,
          recipe: {
            id: "rec-avail",
            recipeCode: "PHO-01",
            title: "Phở Bò Hà Nội",
            slug: "pho-bo-ha-noi",
            summary: "Đậm đà truyền thống",
            category: null,
            author: null,
            difficulty: "MEDIUM",
            prepTimeMinutes: 20,
            cookTimeMinutes: 60,
            totalTimeMinutes: 80,
            servings: 4,
            status: "PUBLISHED",
            sourceType: "MANUAL",
            coverImageUrl: null,
            calories: 520,
            tags: [],
            publishedAt: "2026-12-25T10:00:00Z",
            createdAt: "2026-12-24T10:00:00Z",
            updatedAt: "2026-12-25T10:00:00Z",
            favoriteCount: 2,
            viewerFavorited: true,
          },
        },
        {
          favoriteId: "fav-2",
          favoritedAt: "2026-12-29T10:00:00Z",
          recipeAvailable: false,
          recipe: {
            id: "rec-arch",
            recipeCode: "OLD-02",
            title: "Món Đã Tạm Ẩn",
            slug: "mon-da-tam-an",
            summary: "Tạm ẩn",
            category: null,
            author: null,
            difficulty: "EASY",
            prepTimeMinutes: 10,
            cookTimeMinutes: 15,
            totalTimeMinutes: 25,
            servings: 2,
            status: "ARCHIVED",
            sourceType: "MANUAL",
            coverImageUrl: null,
            calories: null,
            tags: [],
            publishedAt: null,
            createdAt: "2026-12-20T10:00:00Z",
            updatedAt: "2026-12-29T10:00:00Z",
            favoriteCount: 1,
            viewerFavorited: true,
          },
        },
      ],
      meta: {
        page: 0,
        size: 12,
        totalElements: 2,
        totalPages: 1,
        hasNext: false,
      },
    };

    mockFetchFavorites.mockResolvedValue(availableAndArchivedList);
    mockRemoveFavorite.mockResolvedValue({
      recipeId: "rec-arch",
      favorited: false,
      favoriteCount: 0,
    });

    renderWithRealAuth(<FavoritesView />, SAMPLE_USER);

    expect(
      await screen.findByRole("link", { name: "Phở Bò Hà Nội" }),
    ).toHaveAttribute("href", "/recipes/pho-bo-ha-noi");
    expect(screen.getByText("Công thức tạm ẩn hoặc đã gỡ")).toBeInTheDocument();
    expect(
      screen.queryByRole("link", { name: "Món Đã Tạm Ẩn" }),
    ).not.toBeInTheDocument();

    fireEvent.click(
      screen.getByRole("button", { name: "Bỏ lưu công thức Món Đã Tạm Ẩn" }),
    );
    await waitFor(() =>
      expect(mockRemoveFavorite).toHaveBeenCalledWith("rec-arch"),
    );
    expect(await screen.findByText("Đã bỏ lưu công thức")).toBeInTheDocument();
  });
});
