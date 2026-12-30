import { fireEvent, render, screen, within } from "@testing-library/react";
import { useState } from "react";
import { describe, expect, it, vi } from "vitest";
import { UnitTagInput } from "./UnitTagInput";

function ControlledUnitTagHarness({
  initialDefaultUnit = "gram",
  initialAllowedUnits = ["gram"],
  onSubmitParent = vi.fn(),
}: {
  initialDefaultUnit?: string;
  initialAllowedUnits?: string[];
  onSubmitParent?: () => void;
}) {
  const [defaultUnit, setDefaultUnit] = useState(initialDefaultUnit);
  const [allowedUnits, setAllowedUnits] = useState<string[]>(initialAllowedUnits);

  return (
    <div>
      <form
        id="unit-harness-form"
        onSubmit={(event) => {
          event.preventDefault();
          onSubmitParent();
        }}
      >
        <label htmlFor="harness-default-unit">Đơn vị mặc định</label>
        <input
          id="harness-default-unit"
          value={defaultUnit}
          onChange={(event) => setDefaultUnit(event.target.value)}
        />
        <UnitTagInput
          inputId="harness-allowed-units"
          defaultUnit={defaultUnit}
          allowedUnits={allowedUnits}
          onChange={setAllowedUnits}
        />
        <div data-testid="serialized-units">{JSON.stringify(allowedUnits)}</div>
      </form>
      <button type="submit" form="unit-harness-form">
        Submit External
      </button>
    </div>
  );
}

describe("UnitTagInput", () => {
  it("adds units with Enter or Add button without submitting form and pins defaultUnit first", () => {
    const onSubmitParent = vi.fn();
    render(<ControlledUnitTagHarness onSubmitParent={onSubmitParent} />);

    const input = screen.getByPlaceholderText("VD: kg, lạng, thìa canh...");
    const addBtn = screen.getByRole("button", { name: "Thêm đơn vị" });

    expect(screen.getByText("1 / 30 đơn vị")).toBeInTheDocument();
    expect(screen.getByText("Mặc định")).toBeInTheDocument();

    // Press Enter to add "kg" — parent form must NOT submit
    fireEvent.change(input, { target: { value: "kg" } });
    fireEvent.keyDown(input, { key: "Enter" });
    expect(onSubmitParent).not.toHaveBeenCalled();
    expect(input).toHaveValue("");
    expect(screen.getByText("2 / 30 đơn vị")).toBeInTheDocument();

    // Click button to add "thìa canh"
    fireEvent.change(input, { target: { value: "thìa canh" } });
    fireEvent.click(addBtn);
    expect(screen.getByText("3 / 30 đơn vị")).toBeInTheDocument();

    const list = screen.getByRole("list", {
      name: "Danh sách đơn vị cho phép",
    });
    const items = within(list).getAllByRole("listitem");
    expect(items[0]).toHaveTextContent("gram");
    expect(items[0]).toHaveTextContent("Mặc định");
    expect(
      within(items[0]).queryByRole("button", { name: /Xóa đơn vị/i }),
    ).toBeNull();
    expect(items[1]).toHaveTextContent("kg");
    expect(items[2]).toHaveTextContent("thìa canh");

    // Verify keydown Enter is cancelled (defaultPrevented) and submits unit without submitting form
    fireEvent.change(input, { target: { value: "bó" } });
    const nativeKeydown = new KeyboardEvent("keydown", {
      key: "Enter",
      bubbles: true,
      cancelable: true,
    });
    const notPrevented = fireEvent(input, nativeKeydown);
    expect(notPrevented).toBe(false);
    expect(nativeKeydown.defaultPrevented).toBe(true);
    expect(onSubmitParent).not.toHaveBeenCalled();

    // Removing non-default unit works cleanly
    fireEvent.click(screen.getByRole("button", { name: "Xóa đơn vị kg" }));
    expect(screen.getByText("3 / 30 đơn vị")).toBeInTheDocument();
    expect(within(list).queryByText("kg")).not.toBeInTheDocument();
  });

  it("rejects empty unit, case-insensitive duplicates, and enforces 30-unit maximum", () => {
    const prefilled30 = [
      "gram",
      ...Array.from({ length: 28 }, (_, i) => `u${i + 1}`),
    ];
    render(
      <ControlledUnitTagHarness
        initialDefaultUnit="gram"
        initialAllowedUnits={prefilled30}
      />,
    );

    const input = screen.getByPlaceholderText("VD: kg, lạng, thìa canh...");
    const addBtn = screen.getByRole("button", { name: "Thêm đơn vị" });

    // Empty submission
    fireEvent.change(input, { target: { value: "   " } });
    fireEvent.click(addBtn);
    expect(input).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByRole("alert")).toHaveTextContent("không được để trống");

    // Case-insensitive duplicate against defaultUnit ("GRAM")
    fireEvent.change(input, { target: { value: "GRAM" } });
    fireEvent.click(addBtn);
    expect(screen.getByRole("alert")).toHaveTextContent("đã tồn tại");

    // Add 30th unit ("ml") succeeds and disables Add button at cap
    fireEvent.change(input, { target: { value: "ml" } });
    fireEvent.click(addBtn);
    expect(screen.getByText("30 / 30 đơn vị")).toBeInTheDocument();
    expect(addBtn).toBeDisabled();

    // Changing defaultUnit keeps existing units and puts new default first
    const defaultInput = screen.getByLabelText("Đơn vị mặc định");
    fireEvent.change(defaultInput, { target: { value: "lạng" } });
    const list = screen.getByRole("list", {
      name: "Danh sách đơn vị cho phép",
    });
    const firstItem = within(list).getAllByRole("listitem")[0];
    expect(firstItem).toHaveTextContent("lạng");
    expect(firstItem).toHaveTextContent("Mặc định");
  });
});
