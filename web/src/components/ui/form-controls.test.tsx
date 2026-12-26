import { fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { describe, expect, it } from "vitest";
import { Checkbox } from "./checkbox";
import { FormField } from "./form-field";
import { Input } from "./input";
import { Radio, RadioGroup } from "./radio";
import { SearchInput } from "./search-input";
import { Select } from "./select";
import { Textarea } from "./textarea";

describe("Form foundation controls", () => {
  it("associates Input with FormField label and presents accessible error state", () => {
    render(
      <FormField
        label="Email đăng nhập"
        htmlFor="login-email"
        required
        error="Email không đúng định dạng"
      >
        <Input
          id="login-email"
          type="email"
          invalid
          aria-describedby="login-email-error"
        />
      </FormField>,
    );

    const input = screen.getByLabelText(/Email đăng nhập/i);
    expect(input).toHaveAttribute("aria-invalid", "true");
    const alert = screen.getByRole("alert");
    expect(alert).toHaveTextContent("Email không đúng định dạng");
    expect(input).toHaveAttribute("aria-describedby", alert.id);
  });

  it("supports Checkbox interactive toggling and disabled state", () => {
    render(
      <>
        <Checkbox label="Đồng ý điều khoản Cookly" />
        <Checkbox label="Tùy chọn khóa" disabled />
      </>,
    );

    const activeBox = screen.getByRole("checkbox", {
      name: "Đồng ý điều khoản Cookly",
    });
    expect(activeBox).not.toBeChecked();
    fireEvent.click(activeBox);
    expect(activeBox).toBeChecked();

    expect(
      screen.getByRole("checkbox", { name: "Tùy chọn khóa" }),
    ).toBeDisabled();
  });

  it("supports RadioGroup, Select, Textarea, and clearable SearchInput", () => {
    function SearchHarness() {
      const [query, setQuery] = useState("bún bò");
      return (
        <SearchInput
          aria-label="Tìm công thức"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          onClear={() => setQuery("")}
        />
      );
    }

    render(
      <div>
        <SearchHarness />
        <Select
          aria-label="Danh mục"
          defaultValue="mon-nuoc"
          options={[
            { label: "Món nước", value: "mon-nuoc" },
            { label: "Món xào", value: "mon-xao" },
          ]}
        />
        <Textarea aria-label="Ghi chú" invalid defaultValue="Nội dung" />
        <RadioGroup legend="Độ khó">
          <Radio name="diff" value="EASY" label="Dễ" defaultChecked />
          <Radio name="diff" value="HARD" label="Khó" />
        </RadioGroup>
      </div>,
    );

    const search = screen.getByRole("searchbox", { name: "Tìm công thức" });
    expect(search).toHaveValue("bún bò");
    fireEvent.click(
      screen.getByRole("button", { name: "Xóa từ khóa tìm kiếm" }),
    );
    expect(search).toHaveValue("");

    expect(screen.getByRole("textbox", { name: "Ghi chú" })).toHaveAttribute(
      "aria-invalid",
      "true",
    );
    const selectEl = screen.getByRole("combobox", { name: "Danh mục" });
    expect(selectEl).toHaveValue("mon-nuoc");
    expect(selectEl).toHaveClass("appearance-none");
    expect(selectEl.style.appearance).toBe("none");
    expect(selectEl.className).toContain("focus-visible:outline-terracotta");

    const wrapperSvgs = selectEl.parentElement?.querySelectorAll("svg") ?? [];
    expect(wrapperSvgs).toHaveLength(1);
    expect(wrapperSvgs[0]).toHaveAttribute("aria-hidden", "true");
    expect(wrapperSvgs[0].getAttribute("class")).toContain(
      "pointer-events-none",
    );

    fireEvent.change(selectEl, { target: { value: "mon-xao" } });
    expect(selectEl).toHaveValue("mon-xao");

    expect(screen.getByRole("radio", { name: "Dễ" })).toBeChecked();
  });
});
