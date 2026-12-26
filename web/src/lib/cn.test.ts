import { describe, expect, it } from "vitest";
import { cn } from "./cn";

describe("cn utility", () => {
  it("merges conditional classes cleanly", () => {
    expect(cn("text-sm", false && "hidden", "font-medium")).toBe(
      "text-sm font-medium",
    );
  });

  it("resolves conflicting Tailwind utilities keeping the latest rule", () => {
    expect(cn("px-4 py-2 bg-sage", "px-6 bg-terracotta")).toBe(
      "py-2 px-6 bg-terracotta",
    );
  });
});
