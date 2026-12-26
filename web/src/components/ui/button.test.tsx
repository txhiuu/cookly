import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { Button } from "./button";
import { IconButton } from "./icon-button";

describe("Button & IconButton", () => {
  it("renders all supported Button variants cleanly", () => {
    const { rerender } = render(<Button variant="primary">Lưu</Button>);
    expect(screen.getByRole("button", { name: "Lưu" }).className).toContain(
      "bg-action-primary",
    );

    rerender(<Button variant="secondary">Bắt đầu</Button>);
    expect(screen.getByRole("button", { name: "Bắt đầu" }).className).toContain(
      "bg-action-secondary",
    );

    rerender(<Button variant="outline">Hủy</Button>);
    expect(screen.getByRole("button", { name: "Hủy" }).className).toContain(
      "bg-surface",
    );

    rerender(<Button variant="ghost">Xem thêm</Button>);
    expect(
      screen.getByRole("button", { name: "Xem thêm" }).className,
    ).toContain("bg-transparent");

    rerender(<Button variant="danger">Xóa</Button>);
    expect(screen.getByRole("button", { name: "Xóa" }).className).toContain(
      "bg-danger",
    );
  });

  it("disables click interaction when disabled or loading", () => {
    const handleClick = vi.fn();
    const { rerender } = render(
      <Button disabled onClick={handleClick}>
        Gửi bài
      </Button>,
    );
    const disabledBtn = screen.getByRole("button", { name: "Gửi bài" });
    expect(disabledBtn).toBeDisabled();
    fireEvent.click(disabledBtn);
    expect(handleClick).not.toHaveBeenCalled();

    rerender(
      <Button isLoading loadingLabel="Đang lưu..." onClick={handleClick}>
        Gửi bài
      </Button>,
    );
    const loadingBtn = screen.getByRole("button", { name: "Đang lưu..." });
    expect(loadingBtn).toBeDisabled();
    expect(loadingBtn).toHaveAttribute("aria-busy", "true");
    fireEvent.click(loadingBtn);
    expect(handleClick).not.toHaveBeenCalled();
  });

  it("renders IconButton with required accessible name and active state", () => {
    const onToggle = vi.fn();
    render(
      <IconButton
        preset="favorite"
        active
        aria-label="Yêu thích món phở"
        onClick={onToggle}
      />,
    );

    const iconBtn = screen.getByRole("button", { name: "Yêu thích món phở" });
    expect(iconBtn).toHaveAttribute("aria-pressed", "true");
    fireEvent.click(iconBtn);
    expect(onToggle).toHaveBeenCalledTimes(1);
  });
});
