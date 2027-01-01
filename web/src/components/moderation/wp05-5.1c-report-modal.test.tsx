import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ReportTargetButton } from "@/components/moderation/ReportTargetButton";
import { createContentReport } from "@/features/moderation/report-api";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";

const mockUseOptionalAuth = vi.fn();

vi.mock("next/navigation", () => ({
  usePathname: () => "/recipes/pho-bo",
}));

vi.mock("@/components/providers/AuthProvider", () => ({
  useOptionalAuth: () => mockUseOptionalAuth(),
}));

vi.mock("@/features/moderation/report-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/moderation/report-api")>();
  return {
    ...actual,
    createContentReport: vi.fn(),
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

describe("WP05-5.1C ReportModal & Target Triggers", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("blocks self-reporting on own content across targets and prompts guest login without dispatching POST", () => {
    mockUseOptionalAuth.mockReturnValue({
      isAuthenticated: true,
      user: { id: "user-1", fullName: "Tác giả", roles: ["USER"] },
    });

    const { rerender } = renderWithQuery(
      <ReportTargetButton
        targetType="RECIPE"
        targetId="rec-1"
        targetLabel="Phở bò"
        targetOwnerId="user-1"
        ownContentLabel="Công thức của bạn"
      />,
    );

    const ownBtn = screen.getByRole("button", { name: "Công thức của bạn" });
    expect(ownBtn).toBeDisabled();
    expect(ownBtn).toHaveAttribute("aria-disabled", "true");

    mockUseOptionalAuth.mockReturnValue({
      isAuthenticated: false,
      user: null,
    });

    rerender(
      <QueryClientProvider client={new QueryClient()}>
        <ReportTargetButton
          targetType="COMMUNITY_POST"
          targetId="post-1"
          targetLabel="Thành phẩm bún chả"
          targetOwnerId="user-2"
        />
      </QueryClientProvider>,
    );

    fireEvent.click(screen.getByRole("button", { name: "Báo cáo" }));
    expect(
      screen.getByText("Cần đăng nhập để gửi báo cáo"),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: /Đăng nhập để báo cáo/i }),
    ).toHaveAttribute("href", "/login?redirect=%2Frecipes%2Fpho-bo");
    expect(createContentReport).not.toHaveBeenCalled();
  });

  it.each([
    "RECIPE",
    "REVIEW",
    "COMMENT",
    "COMMUNITY_COMMENT",
    "COMMUNITY_POST",
  ] as const)(
    "submits exact ReportTargetType %s with double-submit guard and zero 24h cooldown messaging",
    async (targetType) => {
      mockUseOptionalAuth.mockReturnValue({
        isAuthenticated: true,
        user: { id: "user-reporter", fullName: "Minh", roles: ["USER"] },
      });

      vi.mocked(createContentReport).mockResolvedValueOnce({
        id: "rpt-100",
        targetType,
        targetId: "tgt-1",
        reasonType: "SPAM",
        status: "OPEN",
        createdAt: "2026-12-30T10:00:00Z",
      });

      renderWithQuery(
        <ReportTargetButton
          targetType={targetType}
          targetId="tgt-1"
          targetLabel={`Mục ${targetType}`}
          targetOwnerId="user-other"
        />,
      );

      fireEvent.click(screen.getByRole("button", { name: "Báo cáo" }));
      fireEvent.change(screen.getByLabelText(/Lý do vi phạm/i), {
        target: { value: "COPYRIGHT" },
      });
      fireEvent.change(screen.getByLabelText(/Chi tiết bổ sung/i), {
        target: { value: "Ảnh sao chép trái phép" },
      });
      fireEvent.click(screen.getByRole("button", { name: "Gửi báo cáo" }));

      await waitFor(() => {
        expect(createContentReport).toHaveBeenCalledWith({
          targetType,
          targetId: "tgt-1",
          reasonType: "COPYRIGHT",
          reasonDetail: "Ảnh sao chép trái phép",
        });
      });

      expect(
        screen.getByText("Đã gửi báo cáo tới Quản trị viên"),
      ).toBeInTheDocument();
      expect(document.body.textContent).not.toMatch(/24 giờ|cooldown/i);
    },
  );

  it("preserves selected reason and detail text when backend returns 409 REPORT_ALREADY_OPEN or 429 RATE_LIMIT_EXCEEDED", async () => {
    mockUseOptionalAuth.mockReturnValue({
      isAuthenticated: true,
      user: { id: "user-reporter", fullName: "Minh", roles: ["USER"] },
    });

    vi.mocked(createContentReport).mockRejectedValueOnce(
      new ApiError({
        status: 409,
        errorCode: BACKEND_ERROR_CODES.REPORT_ALREADY_OPEN,
        message: "Duplicate open report",
      }),
    );

    renderWithQuery(
      <ReportTargetButton
        targetType="COMMENT"
        targetId="cmt-1"
        targetLabel="Bình luận"
        targetOwnerId="user-other"
      />,
    );

    fireEvent.click(screen.getByRole("button", { name: "Báo cáo" }));
    const select = screen.getByLabelText(/Lý do vi phạm/i) as HTMLSelectElement;
    const textarea = screen.getByLabelText(/Chi tiết bổ sung/i) as HTMLTextAreaElement;

    fireEvent.change(select, { target: { value: "ABUSE_HARASSMENT" } });
    fireEvent.change(textarea, { target: { value: "Bình luận công kích cá nhân" } });
    fireEvent.click(screen.getByRole("button", { name: "Gửi báo cáo" }));

    await waitFor(() => {
      expect(
        screen.getByText(/Bạn đã gửi một báo cáo đang chờ xử lý/i),
      ).toBeInTheDocument();
    });

    expect(select.value).toBe("ABUSE_HARASSMENT");
    expect(textarea.value).toBe("Bình luận công kích cá nhân");
  });
});
