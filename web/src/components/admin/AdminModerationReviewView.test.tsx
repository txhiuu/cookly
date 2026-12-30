import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { ToastProvider } from "@/components/ui/toast";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import {
  resetAuthStoreForTesting,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import type {
  AdminModerationLogResponse,
  AdminRecipeDetailResponse,
} from "@/features/admin/types";
import { BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin/recipes/review/rec-a");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminAccessGate } from "./AdminAccessGate";
import { AdminModerationReviewView } from "./AdminModerationReviewView";
import { AdminShell } from "./AdminShell";

const ADMIN_USER: UserResponse = {
  id: "admin-review-1",
  email: "mod@cookly.vn",
  username: "mod_lead",
  fullName: "Trần Quản Trị",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-29T08:00:00Z",
  roles: ["USER", "ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-29T08:00:00Z",
};

function makeRecipeDetail(
  overrides: Partial<AdminRecipeDetailResponse> = {},
): AdminRecipeDetailResponse {
  return {
    id: "rec-a",
    recipeCode: "RCP_REV_A",
    title: "Bún chả Hà Nội",
    slug: "bun-cha-ha-noi",
    summary: "Chả nướng than hoa đậm vị.",
    description: "Hướng dẫn làm nước chấm và nướng chả.",
    category: {
      id: "cat-1",
      code: "MON_NUONG",
      name: "Món nướng",
      slug: "mon-nuong",
      description: null,
      imageUrl: null,
      sortOrder: 1,
    },
    author: {
      id: "user-1",
      username: "minh_anh",
      fullName: "Nguyễn Minh Anh",
      avatarUrl: null,
      bio: null,
    },
    reviewedBy: null,
    reviewedAt: null,
    rejectionReason: null,
    difficulty: "MEDIUM",
    prepTimeMinutes: 30,
    cookTimeMinutes: 25,
    totalTimeMinutes: 55,
    servings: 2,
    status: "PENDING_REVIEW",
    sourceType: "USER_SUBMISSION",
    ingredients: [
      {
        id: "ing-row-1",
        ingredientId: "ing-1",
        ingredientName: "Thịt ba chỉ",
        groupName: "Chả",
        quantity: 400,
        unit: "g",
        preparationNote: "Thái lát",
        optional: false,
        sortOrder: 0,
      },
    ],
    cookingSteps: [
      {
        id: "step-1",
        stepNumber: 1,
        title: "Ướp thịt",
        instruction: "Ướp thịt với nước mắm, đường, hành tỏi băm 30 phút.",
        durationSeconds: 1800,
        tip: "Thêm chút mật ong giúp chả vàng đều.",
      },
    ],
    images: [],
    nutrition: null,
    tags: [],
    publishedAt: null,
    archivedAt: null,
    createdAt: "2026-12-28T07:00:00Z",
    updatedAt: "2026-12-28T08:00:00Z",
    version: 3,
    ...overrides,
  };
}

const SAMPLE_LOGS: AdminModerationLogResponse[] = [
  {
    id: "log-1",
    recipeId: "rec-a",
    actor: {
      id: "user-1",
      username: "minh_anh",
      fullName: "Nguyễn Minh Anh",
      avatarUrl: null,
      bio: null,
    },
    action: "SUBMIT_REVIEW",
    fromStatus: "DRAFT",
    toStatus: "PENDING_REVIEW",
    reason: null,
    createdAt: "2026-12-28T08:00:00Z",
  },
];

describe("AdminModerationReviewView Integration", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin/recipes/review/rec-a");
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  function renderReview(
    recipeId: string,
    handler: Parameters<typeof installMockAdapters>[0],
  ) {
    setSession({
      accessToken: "jwt-admin-review",
      user: ADMIN_USER,
      csrfToken: "csrf-review",
      csrfContext: "AUTH_SESSION",
    });

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "csrf-review", headerName: "X-CSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-admin-review",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "csrf-review",
            user: ADMIN_USER,
            emailVerificationRequired: false,
          },
        });
      }
      return handler(config);
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    return {
      queryClient,
      ...render(
        <QueryClientProvider client={queryClient}>
          <ToastProvider>
            <AuthProvider>
              <AdminAccessGate>
                <AdminShell>
                  <AdminModerationReviewView recipeId={recipeId} />
                </AdminShell>
              </AdminAccessGate>
            </AuthProvider>
          </ToastProvider>
        </QueryClientProvider>,
      ),
    };
  }

  it("displays single #announce live region, reads real server ETag header, and publishes with If-Match", async () => {
    let publishIfMatch: unknown = null;
    let publishBody: unknown = null;

    renderReview("rec-a", (config) => {
      if (config.url === "/admin/recipes/rec-a") {
        return buildAxiosResponse(
          config,
          200,
          { success: true, data: makeRecipeDetail() },
          { ETag: '"rcp-a1111111"' },
        );
      }
      if (config.url?.startsWith("/admin/recipes/rec-a/moderation-logs")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: SAMPLE_LOGS,
          meta: { page: 0, size: 5, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (config.url === "/admin/recipes/rec-a/publish") {
        const headers = config.headers as { get?: (k: string) => unknown } & Record<string, unknown>;
        publishIfMatch =
          typeof headers.get === "function"
            ? headers.get("If-Match")
            : headers["If-Match"];
        publishBody =
          typeof config.data === "string" ? JSON.parse(config.data) : config.data;
        return buildAxiosResponse(
          config,
          200,
          {
            success: true,
            data: makeRecipeDetail({
              status: "PUBLISHED",
              version: 4,
              publishedAt: "2026-12-29T09:00:00Z",
            }),
          },
          { ETag: '"rcp-pub44444"' },
        );
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(screen.getByRole("heading", { name: "Bún chả Hà Nội" })).toBeInTheDocument(),
    );

    // Single #announce region hosted by AdminShell
    expect(document.querySelectorAll("#announce")).toHaveLength(1);
    expect(screen.getAllByText(/"rcp-a1111111"/).length).toBeGreaterThanOrEqual(1);

    fireEvent.click(screen.getByRole("button", { name: "Xuất bản" }));

    const dialog = screen.getByRole("alertdialog", {
      name: "Xác nhận xuất bản công thức?",
    });
    const dScope = within(dialog);
    expect(dScope.getByText("RCP_REV_A")).toBeInTheDocument();
    expect(dScope.getByText(/v3 • Chờ duyệt/)).toBeInTheDocument();
    expect(dScope.getByText(/1 nguyên liệu • 1 bước/)).toBeInTheDocument();
    expect(dScope.getByText('"rcp-a1111111"')).toBeInTheDocument();

    fireEvent.click(dScope.getByRole("button", { name: "Xác nhận xuất bản" }));

    await waitFor(() =>
      expect(
        screen.getByText("Công thức đã được xuất bản thành công"),
      ).toBeInTheDocument(),
    );
    expect(publishIfMatch).toBe('"rcp-a1111111"');
    expect(publishBody).toEqual({});
    expect(document.querySelector("#announce")?.textContent).toContain(
      "Đã xuất bản công thức",
    );
  });

  it("blocks moderation cleanly and never fabricates ETag from version when GET lacks ETag header", async () => {
    renderReview("rec-no-etag", (config) => {
      if (config.url === "/admin/recipes/rec-no-etag") {
        return buildAxiosResponse(
          config,
          200,
          { success: true, data: makeRecipeDetail({ id: "rec-no-etag", version: 9 }) },
          {},
        );
      }
      if (config.url?.startsWith("/admin/recipes/rec-no-etag/moderation-logs")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [],
          meta: { page: 0, size: 5, totalElements: 0, totalPages: 0, hasNext: false },
        });
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(
        screen.getByText("Không đọc được header ETag thực từ máy chủ"),
      ).toBeInTheDocument(),
    );

    expect(screen.getByRole("button", { name: "Xuất bản" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Từ chối" })).toBeDisabled();
  });

  it("isolates ETag per recipeId when switching from recipe A to recipe B", async () => {
    let sentHeader: unknown = null;
    const { rerender, queryClient } = renderReview("rec-a", (config) => {
      if (config.url === "/admin/recipes/rec-a") {
        return buildAxiosResponse(
          config,
          200,
          { success: true, data: makeRecipeDetail({ id: "rec-a", title: "Recipe A" }) },
          { ETag: '"rcp-only-a"' },
        );
      }
      if (config.url === "/admin/recipes/rec-b") {
        return buildAxiosResponse(
          config,
          200,
          { success: true, data: makeRecipeDetail({ id: "rec-b", title: "Recipe B" }) },
          { ETag: '"rcp-only-b"' },
        );
      }
      if (config.url?.includes("/moderation-logs")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [],
          meta: { page: 0, size: 5, totalElements: 0, totalPages: 0, hasNext: false },
        });
      }
      if (config.url === "/admin/recipes/rec-b/publish") {
        const headers = config.headers as { get?: (k: string) => unknown } & Record<string, unknown>;
        sentHeader =
          typeof headers.get === "function"
            ? headers.get("If-Match")
            : headers["If-Match"];
        return buildAxiosResponse(
          config,
          200,
          {
            success: true,
            data: makeRecipeDetail({ id: "rec-b", title: "Recipe B", status: "PUBLISHED" }),
          },
          { ETag: '"rcp-only-b-next"' },
        );
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(screen.getByRole("heading", { name: "Recipe A" })).toBeInTheDocument(),
    );

    rerender(
      <QueryClientProvider client={queryClient}>
        <ToastProvider>
          <AuthProvider>
            <AdminAccessGate>
              <AdminShell>
                <AdminModerationReviewView recipeId="rec-b" />
              </AdminShell>
            </AdminAccessGate>
          </AuthProvider>
        </ToastProvider>
      </QueryClientProvider>,
    );

    await waitFor(() =>
      expect(screen.getByRole("heading", { name: "Recipe B" })).toBeInTheDocument(),
    );
    expect(screen.queryByText('"rcp-only-a"')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Xuất bản" }));
    fireEvent.click(screen.getByRole("button", { name: "Xác nhận xuất bản" }));

    await waitFor(() => expect(sentHeader).toBe('"rcp-only-b"'));
  });

  it("handles 412 PRECONDITION_FAILED: reloads new server state & ETag, never auto-retries, preserves entered rejectionReason, then sends fresh ETag on explicit confirm", async () => {
    let versionOnServer = 3;
    let etagOnServer = '"rcp-old333"';
    const rejectCalls: Array<{ ifMatch: unknown; reason: string }> = [];

    renderReview("rec-a", (config) => {
      if (config.url === "/admin/recipes/rec-a") {
        return buildAxiosResponse(
          config,
          200,
          {
            success: true,
            data: makeRecipeDetail({
              version: versionOnServer,
              summary:
                versionOnServer === 4
                  ? "Đã được sửa bởi tác giả."
                  : "Chả nướng than hoa đậm vị.",
            }),
          },
          { ETag: etagOnServer },
        );
      }
      if (config.url?.startsWith("/admin/recipes/rec-a/moderation-logs")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: SAMPLE_LOGS,
          meta: { page: 0, size: 5, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (config.url === "/admin/recipes/rec-a/reject") {
        const headers = config.headers as { get?: (k: string) => unknown } & Record<string, unknown>;
        const ifMatch =
          typeof headers.get === "function"
            ? headers.get("If-Match")
            : headers["If-Match"];
        const body =
          typeof config.data === "string" ? JSON.parse(config.data) : config.data;
        rejectCalls.push({ ifMatch, reason: body.rejectionReason });

        if (rejectCalls.length === 1) {
          throw buildAxiosHttpError(config, 412, {
            status: 412,
            errorCode: BACKEND_ERROR_CODES.PRECONDITION_FAILED,
            message: "Recipe changed by another actor",
          });
        }
        return buildAxiosResponse(
          config,
          200,
          {
            success: true,
            data: makeRecipeDetail({
              status: "REJECTED",
              version: 5,
              rejectionReason: body.rejectionReason,
            }),
          },
          { ETag: '"rcp-rej555"' },
        );
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(screen.getByRole("heading", { name: "Bún chả Hà Nội" })).toBeInTheDocument(),
    );

    // Open Reject dialog, test validation error first, then enter valid reason
    fireEvent.click(screen.getByRole("button", { name: "Từ chối" }));
    fireEvent.click(screen.getByRole("button", { name: "Xác nhận từ chối" }));
    expect(
      screen.getByText("Vui lòng nhập lý do từ chối công thức."),
    ).toBeInTheDocument();

    const reasonInput = screen.getByLabelText(/Lý do từ chối/i);
    fireEvent.change(reasonInput, {
      target: { value: "Cần bổ sung nhiệt độ nướng than." },
    });

    // Simulate concurrent server edit before submit
    versionOnServer = 4;
    etagOnServer = '"rcp-fresh444"';

    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Xác nhận từ chối" }));
    });

    // Verify conflict notice appeared with fresh state, WITHOUT auto-retrying
    await waitFor(() =>
      expect(screen.getByRole("alert")).toHaveTextContent(
        "PRECONDITION_FAILED",
      ),
    );
    expect(document.querySelector("#announce")?.textContent).toContain(
      "Xung đột 412 PRECONDITION_FAILED",
    );
    expect(rejectCalls).toHaveLength(1);
    expect(rejectCalls[0].ifMatch).toBe('"rcp-old333"');
    expect(screen.getByText("Đã được sửa bởi tác giả.")).toBeInTheDocument();
    expect(screen.getByRole("alert")).toHaveTextContent(
      "Lý do từ chối bạn đã nhập vẫn được giữ nguyên.",
    );

    // Reopen Reject modal -> reason preserved & new ETag used
    fireEvent.click(screen.getByRole("button", { name: "Từ chối" }));
    const preservedInput = screen.getByLabelText(/Lý do từ chối/i) as HTMLTextAreaElement;
    expect(preservedInput.value).toBe("Cần bổ sung nhiệt độ nướng than.");
    expect(
      within(screen.getByRole("alertdialog")).getByText('"rcp-fresh444"'),
    ).toBeInTheDocument();

    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Xác nhận từ chối" }));
    });

    await waitFor(() => expect(rejectCalls).toHaveLength(2));
    expect(rejectCalls[1]).toEqual({
      ifMatch: '"rcp-fresh444"',
      reason: "Cần bổ sung nhiệt độ nướng than.",
    });
    expect(document.querySelector("#announce")?.textContent).toContain(
      "Đã từ chối công thức",
    );
  });

  it("handles 428 PRECONDITION_REQUIRED: preserves state, refetches GET + real ETag, and does NOT auto-retry", async () => {
    let fetchStep = 1;
    let publishAttempts = 0;

    renderReview("rec-a", (config) => {
      if (config.url === "/admin/recipes/rec-a") {
        const current = fetchStep;
        return buildAxiosResponse(
          config,
          200,
          { success: true, data: makeRecipeDetail({ version: current === 1 ? 3 : 4 }) },
          { ETag: current === 1 ? '"rcp-e1"' : '"rcp-e2"' },
        );
      }
      if (config.url?.startsWith("/admin/recipes/rec-a/moderation-logs")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [],
          meta: { page: 0, size: 5, totalElements: 0, totalPages: 0, hasNext: false },
        });
      }
      if (config.url === "/admin/recipes/rec-a/publish") {
        publishAttempts += 1;
        fetchStep = 2;
        throw buildAxiosHttpError(config, 428, {
          status: 428,
          errorCode: BACKEND_ERROR_CODES.PRECONDITION_REQUIRED,
          message: "If-Match header missing",
        });
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(screen.getByRole("heading", { name: "Bún chả Hà Nội" })).toBeInTheDocument(),
    );

    fireEvent.click(screen.getByRole("button", { name: "Xuất bản" }));
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Xác nhận xuất bản" }));
    });

    await waitFor(() =>
      expect(screen.getByRole("alert")).toHaveTextContent(
        "PRECONDITION_REQUIRED",
      ),
    );
    expect(publishAttempts).toBe(1);
    expect(screen.getAllByText(/"rcp-e2"/).length).toBeGreaterThanOrEqual(1);
  });

  it("disables Publish for incomplete recipe while keeping Reject available on PENDING_REVIEW", async () => {
    renderReview("rec-inc", (config) => {
      if (config.url === "/admin/recipes/rec-inc") {
        return buildAxiosResponse(
          config,
          200,
          {
            success: true,
            data: makeRecipeDetail({
              id: "rec-inc",
              ingredients: [],
              cookingSteps: [],
            }),
          },
          { ETag: '"rcp-inc"' },
        );
      }
      if (config.url?.startsWith("/admin/recipes/rec-inc/moderation-logs")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [],
          meta: { page: 0, size: 5, totalElements: 0, totalPages: 0, hasNext: false },
        });
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(
        screen.getByText(/Chưa đủ điều kiện để xuất bản/i),
      ).toBeInTheDocument(),
    );
    expect(screen.getByRole("button", { name: "Xuất bản" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Từ chối" })).toBeEnabled();
  });

  it("focuses conflict alert cleanly and disables moderation when 412 refetch reveals concurrent PUBLISH", async () => {
    let statusOnServer: AdminRecipeDetailResponse["status"] = "PENDING_REVIEW";
    let etagOnServer = '"rcp-before-conc"';
    let versionOnServer = 3;

    renderReview("rec-a", (config) => {
      if (config.url === "/admin/recipes/rec-a") {
        return buildAxiosResponse(
          config,
          200,
          {
            success: true,
            data: makeRecipeDetail({
              status: statusOnServer,
              version: versionOnServer,
            }),
          },
          { ETag: etagOnServer },
        );
      }
      if (config.url?.startsWith("/admin/recipes/rec-a/moderation-logs")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: SAMPLE_LOGS,
          meta: { page: 0, size: 5, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (config.url === "/admin/recipes/rec-a/publish") {
        throw buildAxiosHttpError(config, 412, {
          status: 412,
          errorCode: BACKEND_ERROR_CODES.PRECONDITION_FAILED,
          message: "Already published by another moderator",
        });
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    await waitFor(() =>
      expect(screen.getByRole("heading", { name: "Bún chả Hà Nội" })).toBeInTheDocument(),
    );

    fireEvent.click(screen.getByRole("button", { name: "Xuất bản" }));

    statusOnServer = "PUBLISHED";
    versionOnServer = 4;
    etagOnServer = '"rcp-after-pub"';

    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Xác nhận xuất bản" }));
    });

    await waitFor(() =>
      expect(
        screen.getByText(/Công thức hiện đã chuyển sang trạng thái/i),
      ).toBeInTheDocument(),
    );
    expect(screen.getByRole("button", { name: "Xuất bản" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Từ chối" })).toBeDisabled();
    expect(screen.getAllByRole("link", { name: "Về Hàng đợi duyệt" }).length).toBeGreaterThanOrEqual(1);
  });
});
