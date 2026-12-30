import type { Metadata } from "next";
import type { ReactNode } from "react";
import { AdminShell } from "@/components/admin/AdminShell";

export const metadata: Metadata = {
  title: {
    default: "Quản trị hệ thống",
    template: "%s | Cookly Admin",
  },
  description:
    "Khu vực quản trị Cookly — theo dõi số liệu tổng quan, danh mục món ăn và từ điển nguyên liệu.",
};

export default function AdminLayout({ children }: { children: ReactNode }) {
  return <AdminShell>{children}</AdminShell>;
}
