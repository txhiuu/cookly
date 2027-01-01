import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { AuthSessionResult, UserResponse } from "@/features/auth/types";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";

const mockUseAuth = vi.fn();
const mockFetchMyProfile = vi.fn();
const mockUpdateMyProfile = vi.fn();
const mockRouterReplace = vi.fn();
const mockSearchParamsGet = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockRouterReplace, push: vi.fn() }),
  useSearchParams: () => ({ get: mockSearchParamsGet }),
}));

vi.mock("@/components/providers/AuthProvider", () => ({
  useAuth: () => mockUseAuth(),
}));

vi.mock("@/features/profile/profile-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/profile/profile-api")>();
  return {
    ...actual,
    fetchMyProfile: (signal?: AbortSignal) => mockFetchMyProfile(signal),
    updateMyProfile: (...args: unknown[]) => mockUpdateMyProfile(...args),
  };
});

import { LoginForm } from "./LoginForm";
import { ProfileView } from "./ProfileView";
import { RegisterForm } from "./RegisterForm";

const SAMPLE_USER: UserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  email: "minh@cookly.vn",
  username: "minh_cookly",
  fullName: "Nguyễn Minh",
  avatarUrl: null,
  bio: "Yêu ẩm thực gia đình Việt.",
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-26T08:30:00Z",
  roles: ["USER", "ADMIN"],
  createdAt: "2026-12-20T09:00:00Z",
  updatedAt: "2026-12-26T08:30:00Z",
};

function createAuthMock(overrides: Record<string, unknown> = {}) {
  return {
    user: null,
    isAuthenticated: false,
    isHydrating: false,
    authError: null,
    login: vi.fn(),
    register: vi.fn(),
    loginWithGoogle: vi.fn(),
    logout: vi.fn().mockResolvedValue({ serverRevoked: true }),
    logoutAll: vi
      .fn()
      .mockResolvedValue({ serverRevoked: true, revokedSessions: 3 }),
    refreshSession: vi.fn(),
    ...overrides,
  };
}

function renderWithQuery(ui: ReactNode) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>{ui}</QueryClientProvider>,
  );
}

describe("WP03-F Auth & Profile Components", () => {
  afterEach(() => {
    vi.clearAllMocks();
    mockSearchParamsGet.mockReturnValue(null);
    window.localStorage.clear();
    window.sessionStorage.clear();
  });

  it("renders accessible LoginForm, validates fields locally, toggles password visibility, and prevents invalid API call", async () => {
    const loginMock = vi.fn();
    mockUseAuth.mockReturnValue(createAuthMock({ login: loginMock }));

    renderWithQuery(<LoginForm />);

    expect(
      screen.getByRole("heading", { level: 1, name: "Đăng nhập" }),
    ).toBeInTheDocument();

    const passwordInput = screen.getByLabelText(/Mật khẩu/i, {
      selector: "input",
    });
    expect(passwordInput).toHaveAttribute("type", "password");

    const toggleBtn = screen.getByRole("button", { name: "Hiện mật khẩu" });
    expect(toggleBtn).toHaveAttribute("aria-pressed", "false");
    fireEvent.click(toggleBtn);
    expect(passwordInput).toHaveAttribute("type", "text");
    expect(
      screen.getByRole("button", { name: "Ẩn mật khẩu" }),
    ).toHaveAttribute("aria-pressed", "true");

    fireEvent.change(screen.getByLabelText(/Email/i), {
      target: { value: "invalid-email" },
    });
    fireEvent.change(passwordInput, { target: { value: "   " } });
    fireEvent.click(screen.getByRole("button", { name: "Đăng nhập" }));

    expect(
      await screen.findByText("Địa chỉ email không hợp lệ."),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Vui lòng nhập mật khẩu."),
    ).toBeInTheDocument();
    expect(loginMock).not.toHaveBeenCalled();
  });

  it("submits LoginForm cleanly, prevents double-submit while loading, and sanitizes open redirects", async () => {
    let resolveLogin!: (res: AuthSessionResult) => void;
    const pendingPromise = new Promise<AuthSessionResult>((resolve) => {
      resolveLogin = resolve;
    });
    const loginMock = vi.fn().mockReturnValue(pendingPromise);
    mockUseAuth.mockReturnValue(createAuthMock({ login: loginMock }));
    mockSearchParamsGet.mockReturnValue("//evil.example/steal");

    renderWithQuery(<LoginForm />);

    fireEvent.change(screen.getByLabelText(/Email/i), {
      target: { value: "  minh@cookly.vn  " },
    });
    fireEvent.change(screen.getByLabelText(/Mật khẩu/i, { selector: "input" }), {
      target: { value: "Secret123" },
    });

    const submitBtn = screen.getByRole("button", { name: "Đăng nhập" });
    fireEvent.click(submitBtn);
    fireEvent.click(submitBtn);

    await waitFor(() => expect(loginMock).toHaveBeenCalledTimes(1));
    expect(loginMock).toHaveBeenCalledWith({
      email: "minh@cookly.vn",
      password: "Secret123",
    });
    expect(
      screen.getByRole("button", { name: "Đang đăng nhập..." }),
    ).toBeDisabled();

    resolveLogin({
      user: SAMPLE_USER,
      emailVerificationRequired: false,
      expiresIn: 900,
    });

    await waitFor(() =>
      expect(mockRouterReplace).toHaveBeenCalledWith("/profile"),
    );
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
  });

  it("maps login INVALID_CREDENTIALS & RATE_LIMIT_EXCEEDED errors into accessible alerts without leaking account existence", async () => {
    const loginMock = vi
      .fn()
      .mockRejectedValueOnce(
        new ApiError({
          status: 401,
          errorCode: BACKEND_ERROR_CODES.INVALID_CREDENTIALS,
          message: "Invalid credentials",
        }),
      )
      .mockRejectedValueOnce(
        new ApiError({
          status: 429,
          errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
          message: "Too many requests",
          retryAfter: 60,
        }),
      );
    mockUseAuth.mockReturnValue(createAuthMock({ login: loginMock }));

    renderWithQuery(<LoginForm />);

    fireEvent.change(screen.getByLabelText(/Email/i), {
      target: { value: "minh@cookly.vn" },
    });
    fireEvent.change(screen.getByLabelText(/Mật khẩu/i, { selector: "input" }), {
      target: { value: "Wrong123" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Đăng nhập" }));

    expect(
      await screen.findByText(/Email hoặc mật khẩu không chính xác/i),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Đăng nhập" }));
    expect(
      await screen.findByText(/Vui lòng thử lại sau 60 giây/i),
    ).toBeInTheDocument();
  });

  it("redirects already-authenticated user away from /login and shows skeleton while hydrating", () => {
    mockSearchParamsGet.mockReturnValue("/explore?difficulty=EASY");
    mockUseAuth.mockReturnValue(createAuthMock({ isHydrating: true }));

    const { rerender } = renderWithQuery(<LoginForm />);
    expect(
      screen.getByLabelText("Đang tải biểu mẫu xác thực"),
    ).toHaveAttribute("aria-busy", "true");

    mockUseAuth.mockReturnValue(
      createAuthMock({
        user: SAMPLE_USER,
        isAuthenticated: true,
        isHydrating: false,
      }),
    );

    rerender(
      <QueryClientProvider client={new QueryClient()}>
        <LoginForm />
      </QueryClientProvider>,
    );

    expect(screen.getByText("Bạn đã đăng nhập")).toBeInTheDocument();
    expect(mockRouterReplace).toHaveBeenCalledWith("/explore?difficulty=EASY");
  });

  it("validates RegisterForm live password policy, confirmPassword match, optional username, and binds Backend fieldErrors", async () => {
    const registerMock = vi
      .fn()
      .mockRejectedValueOnce(
        new ApiError({
          status: 409,
          errorCode: BACKEND_ERROR_CODES.EMAIL_ALREADY_EXISTS,
          message: "Email already exists",
        }),
      )
      .mockResolvedValueOnce({
        user: SAMPLE_USER,
        emailVerificationRequired: true,
        expiresIn: 900,
      });

    mockUseAuth.mockReturnValue(createAuthMock({ register: registerMock }));
    mockSearchParamsGet.mockReturnValue("/recipes/pho-bo");

    renderWithQuery(<RegisterForm />);

    fireEvent.change(screen.getByLabelText(/Họ và tên/i), {
      target: { value: "Nguyễn Minh" },
    });
    fireEvent.change(screen.getByLabelText(/Email/i), {
      target: { value: "minh@cookly.vn" },
    });
    fireEvent.change(screen.getByLabelText(/^Mật khẩu/i), {
      target: { value: "weakpass" },
    });
    fireEvent.change(screen.getByLabelText(/Xác nhận mật khẩu/i), {
      target: { value: "Weakpass1" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: "Tạo tài khoản Cookly" }),
    );

    expect(
      await screen.findByText(
        "Mật khẩu phải có ít nhất 1 chữ hoa, 1 chữ thường và 1 chữ số.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Mật khẩu xác nhận không khớp."),
    ).toBeInTheDocument();
    expect(registerMock).not.toHaveBeenCalled();

    // Fix password & confirmPassword, leave optional username blank -> server EMAIL_ALREADY_EXISTS error
    fireEvent.change(screen.getByLabelText(/^Mật khẩu/i), {
      target: { value: "Cookly123" },
    });
    fireEvent.change(screen.getByLabelText(/Xác nhận mật khẩu/i), {
      target: { value: "Cookly123" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: "Tạo tài khoản Cookly" }),
    );

    await waitFor(() => expect(registerMock).toHaveBeenCalledTimes(1));
    expect(registerMock).toHaveBeenCalledWith({
      fullName: "Nguyễn Minh",
      email: "minh@cookly.vn",
      password: "Cookly123",
    });
    expect(
      await screen.findByText("Email này đã được đăng ký trước đó."),
    ).toBeInTheDocument();

    // Retry cleanly -> redirects to sanitized recipe target
    fireEvent.change(screen.getByLabelText(/Email/i), {
      target: { value: "new-chef@cookly.vn" },
    });
    fireEvent.click(
      screen.getByRole("button", { name: "Tạo tài khoản Cookly" }),
    );

    await waitFor(() => expect(registerMock).toHaveBeenCalledTimes(2));
    expect(mockRouterReplace).toHaveBeenCalledWith("/recipes/pho-bo");
  });

  it("renders protected guest gate on /profile cleanly without leaking user info", () => {
    mockUseAuth.mockReturnValue(createAuthMock());

    renderWithQuery(<ProfileView />);

    expect(
      screen.getByRole("heading", { level: 1, name: "Hồ sơ cá nhân Cookly" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Đăng nhập" }),
    ).toHaveAttribute("href", "/login?redirect=%2Fprofile");
    expect(
      screen.getByRole("link", { name: "Đăng ký tài khoản" }),
    ).toHaveAttribute("href", "/register?redirect=%2Fprofile");
    expect(screen.queryByText("minh@cookly.vn")).not.toBeInTheDocument();
  });

  it("renders editable authenticated ProfileView connected to GET/PUT /profile, updates profile cleanly without fake file upload, and preserves logout / logout-all", async () => {
    const logoutMock = vi
      .fn()
      .mockResolvedValue({
        serverRevoked: false,
        error: new ApiError({
          status: 503,
          errorCode: "SERVICE_UNAVAILABLE",
          message: "Máy chủ tạm gián đoạn.",
        }),
      });
    const logoutAllMock = vi.fn().mockResolvedValue({
      serverRevoked: true,
      revokedSessions: 4,
    });
    mockFetchMyProfile.mockResolvedValue({
      ...SAMPLE_USER,
      bio: "Đã đồng bộ từ /profile",
    });
    mockUpdateMyProfile.mockResolvedValue({
      ...SAMPLE_USER,
      fullName: "Nguyễn Minh Bếp Việt",
      bio: "Hồ sơ đã cập nhật",
    });

    mockUseAuth.mockReturnValue(
      createAuthMock({
        user: SAMPLE_USER,
        isAuthenticated: true,
        isHydrating: false,
        logout: logoutMock,
        logoutAll: logoutAllMock,
      }),
    );

    const { container } = renderWithQuery(<ProfileView />);

    expect(
      screen.getByRole("heading", { level: 1, name: "Nguyễn Minh" }),
    ).toBeInTheDocument();
    expect(screen.getByText("minh@cookly.vn")).toBeInTheDocument();
    expect(screen.getAllByText("@minh_cookly").length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText("Quản trị viên")).toBeInTheDocument();
    expect(screen.getByText("Thành viên")).toBeInTheDocument();
    expect(screen.getByText("Đã xác minh email")).toBeInTheDocument();
    expect(screen.getByText("Hồ sơ thành viên")).toBeInTheDocument();

    // Syncs with GET /api/v1/profile
    expect(
      await screen.findByText("Đã đồng bộ từ /profile"),
    ).toBeInTheDocument();
    expect(mockFetchMyProfile).toHaveBeenCalled();

    // Strictly forbids fake file upload controls; links to /favorites cleanly
    expect(container.querySelector('input[type="file"]')).toBeNull();
    expect(
      screen.getByRole("link", { name: "Công thức đã lưu" }),
    ).toHaveAttribute("href", "/favorites");
    expect(screen.queryByText(/WP03-/i)).not.toBeInTheDocument();

    // Submits real profile edit to PUT /api/v1/profile
    fireEvent.change(screen.getByLabelText(/Họ và tên/i), {
      target: { value: "Nguyễn Minh Bếp Việt" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Lưu thay đổi" }));
    await waitFor(() => expect(mockUpdateMyProfile).toHaveBeenCalledTimes(1));
    expect(
      await screen.findByText("Đã lưu thay đổi hồ sơ"),
    ).toBeInTheDocument();

    // Confirmation gate for logout-all
    fireEvent.click(
      screen.getByRole("button", { name: "Đăng xuất tất cả thiết bị" }),
    );
    fireEvent.click(
      screen.getByRole("button", { name: "Xác nhận thu hồi tất cả" }),
    );
    await waitFor(() => expect(logoutAllMock).toHaveBeenCalledTimes(1));

    // Normal logout showing warning when server revocation fails
    fireEvent.click(screen.getByRole("button", { name: "Đăng xuất" }));
    await waitFor(() => expect(logoutMock).toHaveBeenCalledTimes(1));
  });
});
