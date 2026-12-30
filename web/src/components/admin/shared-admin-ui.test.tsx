import { fireEvent, render, screen, within } from "@testing-library/react";
import { useRef, useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AdminDataTable } from "./AdminDataTable";
import { ConfirmDialog } from "./ConfirmDialog";
import { SlideOverDrawer } from "./SlideOverDrawer";

function DrawerHarness({
  initialDirty = false,
  onCloseSpy,
}: {
  initialDirty?: boolean;
  onCloseSpy: () => void;
}) {
  const [open, setOpen] = useState(false);
  const triggerRef = useRef<HTMLButtonElement | null>(null);

  return (
    <div>
      <button
        ref={triggerRef}
        type="button"
        onClick={() => setOpen(true)}
      >
        Mở Drawer
      </button>

      <SlideOverDrawer
        isOpen={open}
        title="Biểu mẫu thử nghiệm"
        isDirty={initialDirty}
        returnFocusRef={triggerRef}
        onClose={() => {
          setOpen(false);
          onCloseSpy();
        }}
        footer={({ requestClose }) => (
          <>
            <button type="button" onClick={requestClose}>
              Hủy
            </button>
            <button type="button">Lưu</button>
          </>
        )}
      >
        <input aria-label="Ô nhập đầu tiên" />
        <input aria-label="Ô nhập thứ hai" />
      </SlideOverDrawer>
    </div>
  );
}

describe("Shared Admin UI Components (Drawer, ConfirmDialog, DataTable)", () => {
  afterEach(() => {
    document.body.style.overflow = "";
  });

  it("traps focus inside SlideOverDrawer, restores focus on clean Escape close, and guards dirty discard with stacked ConfirmDialog", () => {
    const closeSpy = vi.fn();
    render(<DrawerHarness initialDirty={false} onCloseSpy={closeSpy} />);

    const openBtn = screen.getByRole("button", { name: "Mở Drawer" });
    openBtn.focus();
    fireEvent.click(openBtn);

    const dialog = screen.getByRole("dialog", { name: "Biểu mẫu thử nghiệm" });
    expect(dialog).toHaveAttribute("aria-modal", "true");
    expect(document.body.style.overflow).toBe("hidden");

    const closeBtn = within(dialog).getByRole("button", {
      name: "Đóng Biểu mẫu thử nghiệm",
    });
    const firstInput = within(dialog).getByLabelText("Ô nhập đầu tiên");
    const saveBtn = within(dialog).getByRole("button", { name: "Lưu" });

    // Focus moved inside drawer on open (first non-close input)
    expect(firstInput).toHaveFocus();

    // Tab cycles from last focusable back to first (Close button) and back with Shift+Tab
    saveBtn.focus();
    fireEvent.keyDown(window, { key: "Tab" });
    expect(closeBtn).toHaveFocus();

    fireEvent.keyDown(window, { key: "Tab", shiftKey: true });
    expect(saveBtn).toHaveFocus();

    // Clean Escape closes drawer and restores trigger focus
    fireEvent.keyDown(window, { key: "Escape" });
    expect(closeSpy).toHaveBeenCalledTimes(1);
    expect(openBtn).toHaveFocus();
    expect(document.body.style.overflow).toBe("");
  });

  it("prevents accidental close when SlideOverDrawer is dirty and handles nested Escape cleanly", () => {
    const closeSpy = vi.fn();
    render(<DrawerHarness initialDirty={true} onCloseSpy={closeSpy} />);

    fireEvent.click(screen.getByRole("button", { name: "Mở Drawer" }));
    fireEvent.keyDown(window, { key: "Escape" });

    // Nested dirty ConfirmDialog must open WITHOUT closing the drawer yet
    const dirtyAlert = screen.getByRole("alertdialog", {
      name: "Hủy các thay đổi chưa lưu?",
    });
    expect(dirtyAlert).toBeInTheDocument();
    expect(closeSpy).not.toHaveBeenCalled();

    // Pressing Escape now closes ONLY the nested ConfirmDialog, keeping drawer open
    fireEvent.keyDown(window, { key: "Escape" });
    expect(
      screen.queryByRole("alertdialog", { name: "Hủy các thay đổi chưa lưu?" }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByRole("dialog", { name: "Biểu mẫu thử nghiệm" }),
    ).toBeInTheDocument();

    // Trigger via Hủy button and confirm discard
    fireEvent.click(screen.getByRole("button", { name: "Hủy" }));
    fireEvent.click(screen.getByRole("button", { name: "Hủy thay đổi" }));
    expect(closeSpy).toHaveBeenCalledTimes(1);
  });

  it("enforces ConfirmDialog alertdialog focus trap, safe non-auto execution, and focus restoration", () => {
    const onConfirm = vi.fn();
    function ConfirmHarness() {
      const [open, setOpen] = useState(false);
      const triggerRef = useRef<HTMLButtonElement | null>(null);
      return (
        <div>
          <button
            ref={triggerRef}
            type="button"
            onClick={() => setOpen(true)}
          >
            Xóa mục
          </button>
          <ConfirmDialog
            isOpen={open}
            title="Xác nhận xóa"
            description="Thao tác không thể hoàn tác."
            confirmLabel="Đồng ý xóa"
            cancelLabel="Đóng"
            tone="danger"
            returnFocusRef={triggerRef}
            onCancel={() => setOpen(false)}
            onConfirm={onConfirm}
          />
        </div>
      );
    }

    render(<ConfirmHarness />);
    const trigger = screen.getByRole("button", { name: "Xóa mục" });
    trigger.focus();
    fireEvent.click(trigger);

    expect(onConfirm).not.toHaveBeenCalled();
    const alertDialog = screen.getByRole("alertdialog", {
      name: "Xác nhận xóa",
    });
    expect(alertDialog).toHaveAttribute("aria-modal", "true");

    const cancelBtn = within(alertDialog).getByRole("button", { name: "Đóng" });
    expect(cancelBtn).toHaveFocus();

    fireEvent.keyDown(window, { key: "Escape" });
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(trigger).toHaveFocus();
  });

  it("renders AdminDataTable loading, empty, error, responsive grid, and server pagination controls", () => {
    const onPageChange = vi.fn();
    const onPageSizeChange = vi.fn();
    const onRetry = vi.fn();

    const { rerender } = render(
      <AdminDataTable<{ id: string; name: string }>
        rows={[]}
        getRowKey={(r) => r.id}
        columns={[{ key: "name", header: "Tên", renderCell: (r) => r.name }]}
        renderCard={(r) => <div>{r.name}</div>}
        ariaLabel="Bảng thử"
        isLoading
        loadingLabel="Đang tải bảng"
        emptyState={<div>Trống</div>}
      />,
    );
    expect(screen.getByLabelText("Đang tải bảng")).toHaveAttribute(
      "aria-busy",
      "true",
    );

    rerender(
      <AdminDataTable
        rows={[]}
        getRowKey={(r: { id: string }) => r.id}
        columns={[]}
        renderCard={() => null}
        ariaLabel="Bảng thử"
        errorMessage="Lỗi tải dữ liệu"
        onRetry={onRetry}
        emptyState={<div>Trống</div>}
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: "Thử lại" }));
    expect(onRetry).toHaveBeenCalledTimes(1);

    rerender(
      <AdminDataTable
        rows={[]}
        getRowKey={(r: { id: string }) => r.id}
        columns={[]}
        renderCard={() => null}
        ariaLabel="Bảng thử"
        emptyState={<div>Trống trơn</div>}
      />,
    );
    expect(screen.getByText("Trống trơn")).toBeInTheDocument();

    rerender(
      <AdminDataTable
        rows={[{ id: "1", name: "Món A" }]}
        getRowKey={(r) => r.id}
        columns={[{ key: "name", header: "Tên", renderCell: (r) => r.name }]}
        renderCard={(r) => <div>Card: {r.name}</div>}
        ariaLabel="Bảng thử"
        emptyState={<div>Trống</div>}
        meta={{
          page: 0,
          size: 10,
          totalElements: 25,
          totalPages: 3,
          hasNext: true,
        }}
        onPageChange={onPageChange}
        onPageSizeChange={onPageSizeChange}
      />,
    );
    expect(screen.getByRole("table", { name: "Bảng thử" })).toBeInTheDocument();
    expect(screen.getByText("Card: Món A")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Trang 2" }));
    expect(onPageChange).toHaveBeenCalledWith(1);

    fireEvent.change(screen.getByLabelText("Số dòng mỗi trang"), {
      target: { value: "20" },
    });
    expect(onPageSizeChange).toHaveBeenCalledWith(20);
  });
});
