import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

const routerPushMock = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: routerPushMock }),
}));

import { HomepageHero } from "./HomepageHero";

describe("HomepageHero & Hero Search Foundation", () => {
  afterEach(() => {
    routerPushMock.mockReset();
  });

  it("renders approved editorial copy, Phở bò visual frame, search input, and CTAs", () => {
    render(<HomepageHero />);

    expect(
      screen.getByRole("heading", {
        level: 1,
        name: "Biến căn bếp nhỏ thành thế giới món ngon",
      }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Khám phá hàng ngàn công thức, tìm cảm hứng/i),
    ).toBeInTheDocument();

    const searchInput = screen.getByRole("searchbox", {
      name: /Bạn muốn nấu món gì hôm nay\?/i,
    });
    expect(searchInput).toHaveAttribute(
      "placeholder",
      "Bạn muốn nấu món gì hôm nay?",
    );

    expect(
      screen.getByRole("button", { name: "Khám phá công thức" }),
    ).toBeInTheDocument();

    const shareLink = screen.getByRole("link", { name: "Chia sẻ công thức" });
    expect(shareLink).toHaveAttribute("href", "/recipes/new");

    const heroImg = screen.getByRole("img", {
      name: /Tô phở bò Hà Nội nóng hổi/i,
    });
    expect(heroImg).toBeInTheDocument();
    expect(heroImg.getAttribute("src")).toContain("hero-pho-bo.webp");
  });

  it("submits trimmed query to /search?q=..., blocks empty submit safely, clears keyword, and preserves explore CTA scroll", () => {
    const featuredSection = document.createElement("section");
    featuredSection.id = "featured-recipes";
    const scrollIntoViewMock = vi.fn();
    featuredSection.scrollIntoView = scrollIntoViewMock;
    document.body.appendChild(featuredSection);

    try {
      render(<HomepageHero />);

      const input = screen.getByRole("searchbox", {
        name: /Bạn muốn nấu món gì hôm nay\?/i,
      });

      // Whitespace-only input must not navigate to /search as a wildcard query.
      fireEvent.change(input, { target: { value: "   " } });
      fireEvent.click(
        screen.getByRole("button", { name: "Tìm công thức" }),
      );
      expect(routerPushMock).not.toHaveBeenCalled();
      expect(screen.getByRole("status")).toHaveTextContent(/Vui lòng nhập/);

      fireEvent.change(input, { target: { value: "  bún chả  " } });
      expect(input).toHaveValue("  bún chả  ");

      fireEvent.click(
        screen.getByRole("button", { name: "Tìm công thức" }),
      );
      expect(routerPushMock).toHaveBeenCalledWith(
        "/search?q=b%C3%BAn+ch%E1%BA%A3",
      );

      fireEvent.click(
        screen.getByRole("button", { name: "Xóa từ khóa tìm kiếm" }),
      );
      expect(input).toHaveValue("");

      fireEvent.click(
        screen.getByRole("button", { name: "Khám phá công thức" }),
      );
      expect(scrollIntoViewMock).toHaveBeenCalledTimes(1);
    } finally {
      document.body.removeChild(featuredSection);
    }
  });
});
