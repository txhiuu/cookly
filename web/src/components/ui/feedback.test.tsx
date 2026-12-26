import { act, fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StatusBadge } from "./badge";
import { Button } from "./button";
import { CloudinaryImage } from "./cloudinary-image";
import { EmptyState } from "./empty-state";
import { ErrorState } from "./error-state";
import { FeedbackBanner } from "./feedback-banner";
import { ToastProvider, useToast } from "./toast";

function ToastHarness() {
  const { pushToast } = useToast();
  return (
    <Button
      onClick={() =>
        pushToast({
          tone: "success",
          title: "Đã lưu",
          message: "Thao tác thành công",
        })
      }
    >
      Hiện thông báo
    </Button>
  );
}

describe("Feedback, Badge & CloudinaryImage components", () => {
  it("renders EmptyState with title, description, and optional action", () => {
    render(
      <EmptyState
        title="Chưa có món ăn nào"
        description="Hãy thử tìm bằng nguyên liệu khác."
        action={<Button>Khám phá ngay</Button>}
      />,
    );

    expect(
      screen.getByRole("heading", { name: "Chưa có món ăn nào" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Hãy thử tìm bằng nguyên liệu khác."),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Khám phá ngay" }),
    ).toBeInTheDocument();
  });

  it("renders ErrorState with alert role and invokes onRetry callback", () => {
    const onRetry = vi.fn();
    render(
      <ErrorState
        title="Lỗi kết nối"
        message="Không thể tải công thức"
        onRetry={onRetry}
      />,
    );

    expect(screen.getByRole("alert")).toHaveTextContent("Không thể tải công thức");
    fireEvent.click(screen.getByRole("button", { name: "Thử lại" }));
    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it("renders StatusBadge, FeedbackBanner, and ToastProvider notifications", () => {
    render(
      <ToastProvider>
        <StatusBadge status="PUBLISHED" />
        <FeedbackBanner tone="warning" message="Cảnh báo dung lượng" />
        <ToastHarness />
      </ToastProvider>,
    );

    expect(screen.getByText("Đã xuất bản")).toBeInTheDocument();
    expect(screen.getByText("Cảnh báo dung lượng")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Hiện thông báo" }));
    expect(screen.getByText("Thao tác thành công")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Đóng thông báo" }));
    expect(screen.queryByText("Thao tác thành công")).not.toBeInTheDocument();
  });

  it("shows fallback state when image src is empty or from a non-Cloudinary host", () => {
    const { rerender } = render(
      <CloudinaryImage
        src={null}
        alt="Món chưa có ảnh"
        fallbackLabel="Chưa có ảnh bìa"
      />,
    );
    expect(screen.getByRole("img", { name: "Món chưa có ảnh" })).toBeInTheDocument();
    expect(screen.getByText("Chưa có ảnh bìa")).toBeInTheDocument();

    rerender(
      <CloudinaryImage
        src="https://untrusted.example.com/photo.jpg"
        alt="Nguồn ngoài không hợp lệ"
        fallbackLabel="Ảnh dự phòng"
      />,
    );
    expect(screen.getByText("Ảnh dự phòng")).toBeInTheDocument();
  });

  it("supports error/info/warning toast tones, ARIA live region, auto-dismiss timeout, and unmount cleanup", () => {
    vi.useFakeTimers();
    const clearTimeoutSpy = vi.spyOn(globalThis, "clearTimeout");

    function MultiToneHarness() {
      const { pushToast } = useToast();
      return (
        <>
          <Button
            onClick={() =>
              pushToast({
                tone: "error",
                message: "Không thể hoàn tất thao tác",
                durationMs: 2_000,
              })
            }
          >
            Lỗi
          </Button>
          <Button
            onClick={() =>
              pushToast({
                tone: "warning",
                message: "Vui lòng kiểm tra lại",
                durationMs: 5_000,
              })
            }
          >
            Cảnh báo
          </Button>
        </>
      );
    }

    const { unmount } = render(
      <ToastProvider>
        <MultiToneHarness />
      </ToastProvider>,
    );

    fireEvent.click(screen.getByRole("button", { name: "Lỗi" }));
    fireEvent.click(screen.getByRole("button", { name: "Cảnh báo" }));

    expect(screen.getByRole("alert")).toHaveTextContent(
      "Không thể hoàn tất thao tác",
    );
    expect(screen.getByRole("status")).toHaveTextContent(
      "Vui lòng kiểm tra lại",
    );

    act(() => {
      vi.advanceTimersByTime(2_100);
    });
    expect(
      screen.queryByText("Không thể hoàn tất thao tác"),
    ).not.toBeInTheDocument();
    expect(screen.getByText("Vui lòng kiểm tra lại")).toBeInTheDocument();

    const callsBeforeUnmount = clearTimeoutSpy.mock.calls.length;
    unmount();
    expect(clearTimeoutSpy.mock.calls.length).toBeGreaterThan(
      callsBeforeUnmount,
    );

    clearTimeoutSpy.mockRestore();
    vi.useRealTimers();
  });
});
