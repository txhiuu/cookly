import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { UserResponse } from "@/features/auth/types";

const mockUseAuth = vi.fn();

const mockPathname = vi.fn(() => "/");
const mockRouterPush = vi.fn();

vi.mock("next/navigation", () => ({
  usePathname: () => mockPathname(),
  useRouter: () => ({ push: mockRouterPush }),
}));

vi.mock("@/components/providers/AuthProvider", () => ({
  useAuth: () => mockUseAuth(),
}));

import { SiteHeader } from "./SiteHeader";

const SAMPLE_USER: UserResponse = {
  id: "user-123",
  email: "minh@cookly.vn",
  username: "minh_cookly",
  fullName: "Nguyễn Minh",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-25T12:00:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T10:00:00Z",
  updatedAt: "2026-12-25T12:00:00Z",
};

describe("SiteHeader Global Navigation & Auth Integration", () => {
  afterEach(() => {
    mockUseAuth.mockReset();
    mockPathname.mockReturnValue("/");
    mockRouterPush.mockReset();
  });

  it("renders Cookly brand, exact tagline, enabled /explore link, guest auth state, and prevents dead navigation links", () => {
    mockUseAuth.mockReturnValue({
      user: null,
      isAuthenticated: false,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    render(<SiteHeader />);

    expect(screen.getByRole("link", { name: "COOKLY" })).toHaveAttribute(
      "href",
      "/",
    );
    expect(screen.getByText("Mỗi món ngon – Một câu chuyện")).toBeInTheDocument();

    const homeLink = screen.getByRole("link", { name: "Trang chủ" });
    expect(homeLink).toHaveAttribute("href", "/");
    expect(homeLink).toHaveAttribute("aria-current", "page");

    const exploreLink = screen.getByRole("link", { name: "Khám phá" });
    expect(exploreLink).toHaveAttribute("href", "/explore");
    expect(exploreLink).not.toHaveAttribute("aria-current");

    // Upcoming items stay visibly present in navigation without broken links to nonexistent routes
    // and without leaking stale completed work-package hints.
    for (const label of ["Danh mục món ăn", "Thực đơn"]) {
      const btn = screen.getByRole("button", { name: new RegExp(label, "i") });
      expect(btn).toBeDisabled();
      expect(btn).toHaveAttribute("aria-disabled", "true");
    }
    expect(
      screen.getByRole("button", { name: /Danh mục món ăn/i }),
    ).toHaveAttribute("title", "Tính năng sắp ra mắt");
    expect(
      screen.getByRole("button", { name: /Thực đơn/i }),
    ).toHaveAttribute("title", "Ra mắt ở Batch 05");
    expect(document.body.innerHTML).not.toMatch(/WP03-/i);

    const shareLink = screen.getByRole("link", { name: "Chia sẻ công thức" });
    expect(shareLink).toHaveAttribute("href", "/recipes/new");

    const links = screen.getAllByRole("link");
    const hrefs = links.map((l) => l.getAttribute("href"));
    expect(hrefs).toContain("/explore");
    expect(hrefs).toContain("/login");
    expect(hrefs).toContain("/register");
    expect(hrefs).toContain("/recipes/new");
    expect(hrefs).not.toContain("/meal-planner");

    const loginLink = screen.getByRole("link", { name: "Đăng nhập" });
    expect(loginLink).toHaveAttribute("href", "/login");
    const registerLink = screen.getByRole("link", { name: "Đăng ký" });
    expect(registerLink).toHaveAttribute("href", "/register");
  });

  it("displays authenticated user profile link, monogram/avatar, and triggers logout cleanly", async () => {
    const logoutMock = vi.fn().mockResolvedValue({ serverRevoked: true });
    mockUseAuth.mockReturnValue({
      user: SAMPLE_USER,
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: logoutMock,
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    render(<SiteHeader />);

    const profileLink = screen.getByRole("link", {
      name: "Hồ sơ cá nhân của Nguyễn Minh",
    });
    expect(profileLink).toHaveAttribute("href", "/profile");
    expect(screen.getByText("Nguyễn Minh")).toBeInTheDocument();
    expect(screen.getByText("NM")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Đăng xuất" }));
    await waitFor(() => expect(logoutMock).toHaveBeenCalledTimes(1));
  });

  it("toggles mobile drawer via button & Escape key, restores focus, and cleans up key listener", () => {
    mockUseAuth.mockReturnValue({
      user: null,
      isAuthenticated: false,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    const removeSpy = vi.spyOn(window, "removeEventListener");
    const { unmount } = render(<SiteHeader />);

    const toggleBtn = screen.getByRole("button", {
      name: "Mở menu điều hướng",
    });
    expect(toggleBtn).toHaveAttribute("aria-expanded", "false");
    expect(toggleBtn.className).toContain("lg:hidden");

    fireEvent.click(toggleBtn);
    expect(toggleBtn).toHaveAttribute("aria-expanded", "true");
    expect(
      screen.getAllByRole("button", { name: "Đóng menu điều hướng" }),
    ).toHaveLength(1);
    const drawer = screen.getByRole("region", {
      name: "Menu điều hướng di động",
    });
    expect(drawer).toBeInTheDocument();

    fireEvent.keyDown(window, { key: "Escape" });
    expect(
      screen.queryByRole("region", { name: "Menu điều hướng di động" }),
    ).not.toBeInTheDocument();
    expect(toggleBtn).toHaveFocus();

    unmount();
    expect(removeSpy).toHaveBeenCalledWith("keydown", expect.any(Function));
    removeSpy.mockRestore();
  });

  it("highlights active /explore route and routes header search button to /search when no search input is mounted", () => {
    mockPathname.mockReturnValue("/explore");
    mockUseAuth.mockReturnValue({
      user: null,
      isAuthenticated: false,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: vi.fn(),
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    render(<SiteHeader />);

    expect(screen.getByRole("link", { name: "Khám phá" })).toHaveAttribute(
      "aria-current",
      "page",
    );
    expect(
      screen.getByRole("link", { name: "Trang chủ" }),
    ).not.toHaveAttribute("aria-current");

    fireEvent.click(
      screen.getByRole("button", { name: "Chuyển tới thanh tìm kiếm công thức" }),
    );
    expect(mockRouterPush).toHaveBeenCalledWith("/search");
  });
});
