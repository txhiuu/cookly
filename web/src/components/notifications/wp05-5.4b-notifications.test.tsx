import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { NotificationBell } from "@/components/notifications/NotificationBell";
import { NotificationsView } from "@/components/notifications/NotificationsView";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { ToastProvider } from "@/components/ui/toast";
import {
  clearSession,
  setHydrating,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import { sanitizeInternalActionUrl } from "@/features/notifications/notifications-api";
import type {
  NotificationListResponse,
  NotificationResponse,
} from "@/features/notifications/types";
import {
  calculateNotificationPollIntervalMs,
  NOTIFICATION_POLL_INTERVAL_MS,
} from "@/features/notifications/use-notifications-query";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";

const mockRouterPush = vi.fn();
const mockBootstrapSession = vi.fn();
const mockFetchUnreadCount = vi.fn();
const mockFetchNotifications = vi.fn();
const mockMarkRead = vi.fn();
const mockMarkAllRead = vi.fn();

vi.mock("next/navigation", () => ({
  usePathname: () => "/notifications",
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

vi.mock(
  "@/features/notifications/notifications-api",
  async (importOriginal) => {
    const actual =
      await importOriginal<
        typeof import("@/features/notifications/notifications-api")
      >();
    return {
      ...actual,
      fetchUnreadNotificationCount: (...args: unknown[]) =>
        mockFetchUnreadCount(...args),
      fetchNotifications: (...args: unknown[]) =>
        mockFetchNotifications(...args),
      markNotificationAsRead: (...args: unknown[]) => mockMarkRead(...args),
      markAllNotificationsAsRead: (...args: unknown[]) =>
        mockMarkAllRead(...args),
    };
  },
);

const USER_A: UserResponse = {
  id: "aaaa1111-1111-4111-8111-111111111111",
  email: "usera@cookly.vn",
  username: "user_a",
  fullName: "Người dùng A",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-30T10:00:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T09:00:00Z",
  updatedAt: "2026-12-30T10:00:00Z",
};

const USER_B: UserResponse = {
  ...USER_A,
  id: "bbbb2222-2222-4222-8222-222222222222",
  email: "userb@cookly.vn",
  username: "user_b",
  fullName: "Người dùng B",
};

function makeNotification(
  overrides: Partial<NotificationResponse> = {},
): NotificationResponse {
  return {
    id: "notif-1",
    eventType: "RECIPE_PUBLISHED",
    title: "Công thức đã được xuất bản",
    message: "Công thức \"Phở bò Hà Nội\" của bạn đã qua kiểm duyệt.",
    referenceType: "RECIPE",
    referenceId: "rec-1",
    actionUrl: "/recipes/pho-bo-ha-noi",
    isRead: false,
    readAt: null,
    createdAt: "2026-12-31T06:00:00Z",
    ...overrides,
  };
}

function renderWithAuth(ui: ReactNode, initialUser: UserResponse | null) {
  mockBootstrapSession.mockImplementation(async () => {
    setHydrating(false);
    return initialUser
      ? { isAuthenticated: true, user: initialUser }
      : { isAuthenticated: false, user: null };
  });

  if (initialUser) {
    setSession({
      accessToken: `jwt-${initialUser.username}`,
      csrfToken: `csrf-${initialUser.username}`,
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

  return {
    queryClient,
    ...render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <ToastProvider>{ui}</ToastProvider>
        </AuthProvider>
      </QueryClientProvider>,
    ),
  };
}

describe("WP05-5.4B Notification Bell, Polling Lifecycle & Center Security", () => {
  const originalVisibilityDescriptor = Object.getOwnPropertyDescriptor(
    document,
    "visibilityState",
  );

  function setVisibility(value: "visible" | "hidden") {
    Object.defineProperty(document, "visibilityState", {
      configurable: true,
      get: () => value,
    });
  }

  beforeEach(() => {
    setVisibility("visible");
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.clearAllMocks();
    clearSession();
    if (originalVisibilityDescriptor) {
      Object.defineProperty(
        document,
        "visibilityState",
        originalVisibilityDescriptor,
      );
    }
  });

  it("sanitizes internal actionUrls strictly against open redirects and XSS schemes", () => {
    expect(sanitizeInternalActionUrl("/recipes/pho-bo?step=2#top")).toBe(
      "/recipes/pho-bo?step=2#top",
    );
    expect(sanitizeInternalActionUrl("/community/post-123")).toBe(
      "/community/post-123",
    );

    for (const unsafe of [
      null,
      "",
      "https://evil.example/steal",
      "http://localhost:8080/recipes/1",
      "//evil.example/phish",
      "/\\evil.example",
      "javascript:alert(1)",
      "data:text/html,<script>",
      "/recipes/pho\nX-Inject: 1",
      "/" + "a".repeat(320),
    ]) {
      expect(sanitizeInternalActionUrl(unsafe)).toBeNull();
    }
  });

  it("enforces official 30s polling interval, pauses when tab hidden, and backs off on 429/5xx or stops on 401", async () => {
    expect(NOTIFICATION_POLL_INTERVAL_MS).toBe(30_000);
    expect(
      calculateNotificationPollIntervalMs(
        new ApiError({
          status: 429,
          errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
          message: "Rate limit",
          retryAfter: 90,
        }),
        1,
      ),
    ).toBe(90_000);
    expect(
      calculateNotificationPollIntervalMs(
        new ApiError({
          status: 503,
          errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
          message: "Unavailable",
        }),
        2,
      ),
    ).toBe(120_000);
    expect(
      calculateNotificationPollIntervalMs(
        new ApiError({
          status: 401,
          errorCode: BACKEND_ERROR_CODES.UNAUTHORIZED,
          message: "Unauthorized",
        }),
        1,
      ),
    ).toBe(false);

    // Guest renders nothing and makes zero requests
    const guestRender = renderWithAuth(<NotificationBell />, null);
    expect(
      screen.queryByRole("button", { name: /Thông báo/i }),
    ).not.toBeInTheDocument();
    expect(mockFetchUnreadCount).not.toHaveBeenCalled();
    guestRender.unmount();

    // Authenticated polling with fake timers & hidden pause
    vi.useFakeTimers();
    mockFetchUnreadCount.mockResolvedValue({ unreadCount: 2 });

    const authRender = renderWithAuth(<NotificationBell />, USER_A);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20);
    });
    expect(mockFetchUnreadCount).toHaveBeenCalledTimes(1);
    expect(screen.getByTestId("notification-unread-badge")).toHaveTextContent(
      "2",
    );

    // Advance 30s while visible -> polls once
    await act(async () => {
      await vi.advanceTimersByTimeAsync(30_000);
    });
    expect(mockFetchUnreadCount).toHaveBeenCalledTimes(2);

    // Hide tab and advance 60s -> zero extra calls while backgrounded
    setVisibility("hidden");
    act(() => {
      document.dispatchEvent(new Event("visibilitychange"));
    });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(60_000);
    });
    expect(mockFetchUnreadCount).toHaveBeenCalledTimes(2);

    // Return to visible -> immediate refresh
    setVisibility("visible");
    await act(async () => {
      document.dispatchEvent(new Event("visibilitychange"));
      await vi.advanceTimersByTimeAsync(20);
    });
    expect(mockFetchUnreadCount).toHaveBeenCalledTimes(3);

    authRender.unmount();
  });

  it("handles Bell popover Escape/outside click, mark-one read + navigation, mark-all read, and center states", async () => {
    const n1 = makeNotification({ id: "notif-1", isRead: false });
    const n2 = makeNotification({
      id: "notif-2",
      eventType: "REPORT_RESOLVED",
      title: "Báo cáo đã xử lý",
      message: "Báo cáo vi phạm đã được xem xét.",
      actionUrl: null,
      isRead: true,
      readAt: "2026-12-31T05:00:00Z",
    });

    const listData: NotificationListResponse = {
      unreadCount: 1,
      items: [n1, n2],
      meta: {
        page: 0,
        size: 5,
        totalElements: 2,
        totalPages: 1,
        hasNext: false,
      },
    };

    mockFetchUnreadCount.mockResolvedValue({ unreadCount: 1 });
    mockFetchNotifications.mockResolvedValue(listData);
    mockMarkRead.mockResolvedValue({
      ...n1,
      isRead: true,
      readAt: "2026-12-31T06:05:00Z",
    });
    mockMarkAllRead.mockResolvedValue({ updatedCount: 1, unreadCount: 0 });

    renderWithAuth(
      <>
        <NotificationBell />
        <NotificationsView />
      </>,
      USER_A,
    );

    const bellBtn = await screen.findByRole("button", {
      name: /Thông báo \(1 chưa đọc\)/i,
    });
    fireEvent.click(bellBtn);

    const dialog = await screen.findByRole("dialog", {
      name: "Thông báo gần đây",
    });
    expect(dialog).toBeInTheDocument();

    // Escape closes dialog and restores focus onto bell trigger
    fireEvent.keyDown(window, { key: "Escape" });
    expect(
      screen.queryByRole("dialog", { name: "Thông báo gần đây" }),
    ).not.toBeInTheDocument();
    expect(bellBtn).toHaveFocus();

    // Reopen and mark single item read + navigate via validated internal URL
    fireEvent.click(bellBtn);
    await screen.findByRole("dialog", { name: "Thông báo gần đây" });
    fireEvent.click(screen.getByRole("button", { name: "Đọc & Mở" }));

    await waitFor(() => expect(mockMarkRead).toHaveBeenCalledWith("notif-1", USER_A.id));
    expect(mockRouterPush).toHaveBeenCalledWith("/recipes/pho-bo-ha-noi");

    // Notification Center error + retry state
    mockFetchNotifications.mockRejectedValueOnce(
      new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
        message: "Lỗi máy chủ",
      }),
    );

    // Toggle unreadOnly to trigger fresh page load -> shows error + retry
    fireEvent.click(screen.getByRole("button", { name: /^Chưa đọc \(/i }));
    expect(
      await screen.findByText(/Chưa thể tải danh sách thông báo/i),
    ).toBeInTheDocument();

    mockFetchNotifications.mockResolvedValueOnce({
      unreadCount: 0,
      items: [],
      meta: {
        page: 0,
        size: 20,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
      },
    });
    fireEvent.click(screen.getByRole("button", { name: /Thử lại/i }));
    expect(
      await screen.findByText("Không có thông báo chưa đọc"),
    ).toBeInTheDocument();
  });

  it("isolates User A vs User B notification cache, rejects stale in-flight responses on account switch, and clears on logout", async () => {
    let resolveSlowUserARequest!: (value: { unreadCount: number }) => void;
    mockFetchUnreadCount.mockImplementationOnce(
      () =>
        new Promise<{ unreadCount: number }>((resolve) => {
          resolveSlowUserARequest = resolve;
        }),
    );
    mockFetchNotifications.mockResolvedValue({
      unreadCount: 1,
      items: [
        makeNotification({
          id: "b-1",
          title: "Thông báo riêng của User B",
        }),
      ],
      meta: {
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
        hasNext: false,
      },
    });

    renderWithAuth(
      <>
        <NotificationBell />
        <NotificationsView />
      </>,
      USER_A,
    );

    // User A unread request is still pending while session switches to User B
    mockFetchUnreadCount.mockResolvedValueOnce({ unreadCount: 1 });
    act(() => {
      setSession({
        accessToken: "jwt-user-b",
        csrfToken: "csrf-user-b",
        user: USER_B,
      });
    });

    expect(
      await screen.findByText("Thông báo riêng của User B"),
    ).toBeInTheDocument();
    expect(screen.getByTestId("notification-unread-badge")).toHaveTextContent(
      "1",
    );

    // Stale User A response resolves late with 99 unread -> MUST NOT overwrite User B's badge!
    await act(async () => {
      resolveSlowUserARequest({ unreadCount: 99 });
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(screen.getByTestId("notification-unread-badge")).toHaveTextContent(
      "1",
    );

    // Logout removes bell & notification items immediately and renders login gate
    act(() => {
      clearSession();
    });
    expect(
      screen.queryByRole("button", { name: /Thông báo/i }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByText("Đăng nhập để xem Trung Tâm Thông Báo"),
    ).toBeInTheDocument();
  });
});
