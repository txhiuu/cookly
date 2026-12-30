import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { SiteLayoutChrome } from "@/components/layout/SiteLayoutChrome";
import type { UserResponse } from "@/features/auth/types";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin");
const mockLogout = vi.fn().mockResolvedValue({ serverRevoked: true });
const mockUseAuth = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

vi.mock("@/components/providers/AuthProvider", () => ({
  useAuth: () => mockUseAuth(),
}));

import { AdminShell } from "./AdminShell";

const REAL_ADMIN: UserResponse = {
  id: "admin-shell-1",
  email: "ops.lead@cookly.vn",
  username: "ops_lead",
  fullName: "Đỗ Bảo Ngọc",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: false,
  emailVerifiedAt: null,
  lastLoginAt: "2026-12-27T01:00:00Z",
  roles: ["ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-27T01:00:00Z",
};

describe("AdminShell & SiteLayoutChrome", () => {
  beforeEach(() => {
    mockPathname.mockReturnValue("/admin");
    mockLogout.mockClear();
    mockReplace.mockReset();
    document.body.style.overflow = "";
    mockUseAuth.mockReturnValue({
      user: REAL_ADMIN,
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: mockLogout,
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });
  });

  afterEach(() => {
    document.body.style.overflow = "";
  });

  function renderShell() {
    const queryClient = new QueryClient();
    return render(
      <QueryClientProvider client={queryClient}>
        <AdminShell>
          <div>Admin Inner Body</div>
        </AdminShell>
      </QueryClientProvider>,
    );
  }

  it("1, 3, 4, 5 & 6. renders desktop sidebar, active nav, enabled admin links, real / back link, real user identity, and no fake Verified badge", () => {
    renderShell();

    // Active Dashboard link
    const dashboardLink = screen.getByRole("link", { name: "Dashboard" });
    expect(dashboardLink).toHaveAttribute("href", "/admin");
    expect(dashboardLink).toHaveAttribute("aria-current", "page");

    // Enabled Catalog & Recipes links (WP04-D2A, WP04-D2B, WP04-E1B1)
    const categoriesLink = screen.getByRole("link", { name: "Danh mục món ăn" });
    expect(categoriesLink).toHaveAttribute("href", "/admin/categories");

    const ingredientsLink = screen.getByRole("link", {
      name: "Nguyên liệu chuẩn",
    });
    expect(ingredientsLink).toHaveAttribute("href", "/admin/ingredients");

    const recipesLink = screen.getByRole("link", {
      name: "Công thức",
    });
    expect(recipesLink).toHaveAttribute("href", "/admin/recipes");

    const moderationQueueLink = screen.getByRole("link", {
      name: "Hàng đợi duyệt",
    });
    expect(moderationQueueLink).toHaveAttribute("href", "/admin/recipes/review");

    const usersLink = screen.getByRole("link", {
      name: "Người dùng",
    });
    expect(usersLink).toHaveAttribute("href", "/admin/users");

    const importLink = screen.getByRole("link", {
      name: "Nhập Excel/ZIP",
    });
    expect(importLink).toHaveAttribute("href", "/admin/import");

    const links = screen.getAllByRole("link").map((el) => el.getAttribute("href"));
    expect(links).toContain("/");
    expect(links).toContain("/profile");
    expect(links).toContain("/admin/categories");
    expect(links).toContain("/admin/ingredients");
    expect(links).toContain("/admin/recipes");
    expect(links).toContain("/admin/users");
    expect(links).toContain("/admin/import");

    // Back to Cookly real link to /
    const backLink = screen.getByRole("link", { name: "Quay lại Cookly" });
    expect(backLink).toHaveAttribute("href", "/");

    // Real user identity without prototype fixtures or fake "Verified" badge
    expect(screen.getAllByText("Đỗ Bảo Ngọc").length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText("ops.lead@cookly.vn")).toBeInTheDocument();
    expect(screen.getByText("ROLE_ADMIN")).toBeInTheDocument();
    expect(document.body.innerHTML).not.toMatch(/Nguyễn Minh Anh|Trần Minh Hiếu|Verified/i);
  });

  it("falls back safely to email when user fullName and username are blank", () => {
    mockUseAuth.mockReturnValue({
      user: { ...REAL_ADMIN, fullName: "   ", username: null },
      isAuthenticated: true,
      isHydrating: false,
      authError: null,
      login: vi.fn(),
      register: vi.fn(),
      loginWithGoogle: vi.fn(),
      logout: mockLogout,
      logoutAll: vi.fn(),
      refreshSession: vi.fn(),
    });

    renderShell();
    expect(screen.getAllByText("ops.lead@cookly.vn").length).toBeGreaterThanOrEqual(2);
  });

  it("2, 7, 8, 9 & 10. opens accessible mobile drawer with scroll lock, focus trap, 44px touch targets, Escape close, and focus restoration", () => {
    renderShell();

    const menuTrigger = screen.getByRole("button", { name: "Mở menu quản trị" });
    expect(menuTrigger).toHaveAttribute("aria-expanded", "false");
    expect(menuTrigger.className).toContain("h-11");

    menuTrigger.focus();
    fireEvent.click(menuTrigger);

    expect(menuTrigger).toHaveAttribute("aria-expanded", "true");
    expect(document.body.style.overflow).toBe("hidden");

    const dialog = screen.getByRole("dialog", {
      name: "Menu điều hướng quản trị",
    });
    expect(dialog).toHaveAttribute("aria-modal", "true");

    const drawerScope = within(dialog);
    const closeBtn = drawerScope.getByRole("button", {
      name: "Đóng menu quản trị",
    });
    expect(closeBtn).toHaveFocus();
    expect(closeBtn.className).toContain("h-11");

    // Interactive touch targets in drawer adhere to min-h-11 (>= 44px)
    const drawerDashboardLink = drawerScope.getByRole("link", { name: "Dashboard" });
    const drawerLogoutBtn = drawerScope.getByRole("button", { name: "Đăng xuất" });
    expect(drawerDashboardLink.className).toContain("min-h-11");
    expect(drawerLogoutBtn.className).toContain("min-h-11");

    // Focus trap cycles forward & backward strictly within drawer interactive controls
    const firstFocusableBrand = drawerScope.getByRole("link", {
      name: /Admin Studio/i,
    });
    expect(firstFocusableBrand.className).toContain("min-h-11");

    drawerLogoutBtn.focus();
    fireEvent.keyDown(window, { key: "Tab" });
    expect(firstFocusableBrand).toHaveFocus();

    fireEvent.keyDown(window, { key: "Tab", shiftKey: true });
    expect(drawerLogoutBtn).toHaveFocus();

    // Escape closes drawer, restores body overflow, and returns focus to menu trigger
    fireEvent.keyDown(window, { key: "Escape" });
    expect(
      screen.queryByRole("dialog", { name: "Menu điều hướng quản trị" }),
    ).not.toBeInTheDocument();
    expect(document.body.style.overflow).toBe("");
    expect(menuTrigger).toHaveFocus();
  });

  it("supports topbar Account Menu logout cleanly", async () => {
    renderShell();

    const accountBtn = screen.getByRole("button", {
      name: "Menu tài khoản Đỗ Bảo Ngọc",
    });
    fireEvent.click(accountBtn);

    const menu = screen.getByRole("menu", { name: "Tài khoản quản trị" });
    const menuScope = within(menu);
    expect(menuScope.getByRole("menuitem", { name: "Hồ sơ cá nhân" })).toHaveAttribute(
      "href",
      "/profile",
    );
    expect(menuScope.getByRole("menuitem", { name: "Quay lại Cookly" })).toHaveAttribute(
      "href",
      "/",
    );

    fireEvent.click(menuScope.getByRole("menuitem", { name: "Đăng xuất" }));
    await waitFor(() => expect(mockLogout).toHaveBeenCalledTimes(1));
  });

  it("SiteLayoutChrome hides public SiteHeader and SiteFooter on /admin while preserving them on public routes", () => {
    mockPathname.mockReturnValue("/admin/users/22222222-2222-2222-2222-222222222222");
    renderShell();
    expect(screen.getAllByText("Chi tiết người dùng").length).toBeGreaterThanOrEqual(1);
    expect(screen.getByRole("link", { name: "Người dùng" })).toHaveAttribute(
      "aria-current",
      "page",
    );

    mockPathname.mockReturnValue("/admin");
    const { rerender } = render(
      <SiteLayoutChrome
        header={<header data-testid="public-header">PublicHeader</header>}
        footer={<footer data-testid="public-footer">PublicFooter</footer>}
      >
        <div>AdminStudio</div>
      </SiteLayoutChrome>,
    );

    expect(screen.queryByTestId("public-header")).not.toBeInTheDocument();
    expect(screen.queryByTestId("public-footer")).not.toBeInTheDocument();
    expect(screen.getByRole("main")).toHaveAttribute("id", "main-content");

    mockPathname.mockReturnValue("/admin/import");
    rerender(
      <SiteLayoutChrome
        header={<header data-testid="public-header">PublicHeader</header>}
        footer={<footer data-testid="public-footer">PublicFooter</footer>}
      >
        <div>AdminImport</div>
      </SiteLayoutChrome>,
    );
    expect(screen.queryByTestId("public-header")).not.toBeInTheDocument();
    expect(screen.queryByTestId("public-footer")).not.toBeInTheDocument();

    mockPathname.mockReturnValue("/explore");
    rerender(
      <SiteLayoutChrome
        header={<header data-testid="public-header">PublicHeader</header>}
        footer={<footer data-testid="public-footer">PublicFooter</footer>}
      >
        <div>PublicContent</div>
      </SiteLayoutChrome>,
    );

    expect(screen.getByTestId("public-header")).toBeInTheDocument();
    expect(screen.getByTestId("public-footer")).toBeInTheDocument();
  });
});
