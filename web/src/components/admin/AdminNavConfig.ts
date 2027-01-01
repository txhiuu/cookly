import type { LucideIcon } from "lucide-react";
import {
  BookOpen,
  ClipboardCheck,
  FileSpreadsheet,
  Flag,
  LayoutDashboard,
  ListTree,
  Sprout,
  Users,
} from "lucide-react";

export type AdminNavBadge = "WP04-D2" | "WP04-E" | "WP04-F";

export interface AdminNavItem {
  id: string;
  label: string;
  href: string | null;
  icon: LucideIcon;
  upcomingBadge?: AdminNavBadge;
  upcomingHint?: string;
}

export interface AdminNavGroup {
  id: string;
  title: string;
  items: readonly AdminNavItem[];
}

export const ADMIN_NAV_GROUPS: readonly AdminNavGroup[] = [
  {
    id: "overview",
    title: "Tổng quan",
    items: [
      {
        id: "dashboard",
        label: "Dashboard",
        href: "/admin",
        icon: LayoutDashboard,
      },
    ],
  },
  {
    id: "catalog",
    title: "Danh mục & Từ điển",
    items: [
      {
        id: "categories",
        label: "Danh mục món ăn",
        href: "/admin/categories",
        icon: ListTree,
      },
      {
        id: "ingredients",
        label: "Nguyên liệu chuẩn",
        href: "/admin/ingredients",
        icon: Sprout,
      },
    ],
  },
  {
    id: "content",
    title: "Quản lý nội dung",
    items: [
      {
        id: "recipes",
        label: "Công thức",
        href: "/admin/recipes",
        icon: BookOpen,
      },
      {
        id: "moderation-queue",
        label: "Hàng đợi duyệt",
        href: "/admin/recipes/review",
        icon: ClipboardCheck,
      },
      {
        id: "moderation-reports",
        label: "Báo cáo vi phạm",
        href: "/admin/moderation/reports",
        icon: Flag,
      },
      {
        id: "users",
        label: "Người dùng",
        href: "/admin/users",
        icon: Users,
      },
    ],
  },
  {
    id: "import",
    title: "Nhập dữ liệu",
    items: [
      {
        id: "imports",
        label: "Nhập Excel/ZIP",
        href: "/admin/import",
        icon: FileSpreadsheet,
      },
    ],
  },
] as const;

export function isAdminNavItemActive(
  itemHref: string | null,
  pathname: string | null,
): boolean {
  if (!itemHref || !pathname) {
    return false;
  }
  if (itemHref === "/admin") {
    return pathname === "/admin";
  }
  if (itemHref === "/admin/recipes") {
    if (
      pathname === "/admin/recipes/review" ||
      pathname.startsWith("/admin/recipes/review/")
    ) {
      return false;
    }
    return pathname === "/admin/recipes" || pathname.startsWith("/admin/recipes/");
  }
  return pathname === itemHref || pathname.startsWith(`${itemHref}/`);
}

export function getAdminBreadcrumbTitle(pathname: string | null): string {
  if (!pathname || pathname === "/admin") {
    return "Tổng quan";
  }
  if (
    pathname === "/admin/categories" ||
    pathname.startsWith("/admin/categories/")
  ) {
    return "Danh mục món ăn";
  }
  if (
    pathname === "/admin/ingredients" ||
    pathname.startsWith("/admin/ingredients/")
  ) {
    return "Nguyên liệu chuẩn";
  }
  if (pathname === "/admin/recipes/review") {
    return "Hàng đợi duyệt";
  }
  if (pathname.startsWith("/admin/recipes/review/")) {
    return "Kiểm duyệt công thức";
  }
  if (
    pathname === "/admin/moderation/reports" ||
    pathname.startsWith("/admin/moderation/reports/")
  ) {
    return "Báo cáo vi phạm";
  }
  if (pathname.startsWith("/admin/moderation/reviews/")) {
    return "Khôi phục đánh giá";
  }
  if (pathname === "/admin/recipes/new") {
    return "Tạo công thức";
  }
  if (
    pathname.startsWith("/admin/recipes/") &&
    pathname.endsWith("/history")
  ) {
    return "Lịch sử kiểm duyệt";
  }
  if (
    pathname.startsWith("/admin/recipes/") &&
    pathname.endsWith("/edit")
  ) {
    return "Sửa công thức";
  }
  if (pathname.startsWith("/admin/recipes/")) {
    return "Chi tiết công thức";
  }
  if (pathname === "/admin/recipes") {
    return "Công thức";
  }
  if (pathname === "/admin/users") {
    return "Người dùng";
  }
  if (pathname.startsWith("/admin/users/")) {
    return "Chi tiết người dùng";
  }
  if (
    pathname === "/admin/import" ||
    pathname.startsWith("/admin/import/")
  ) {
    return "Nhập Excel/ZIP";
  }
  return "Quản trị";
}
