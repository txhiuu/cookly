import type { Metadata } from "next";
import { AdminUsersView } from "@/components/admin/AdminUsersView";

export const metadata: Metadata = {
  title: "Quản lý người dùng",
  description:
    "Tìm kiếm, lọc, xem chi tiết, phân quyền RBAC và cập nhật trạng thái tài khoản trong Cookly Admin Studio.",
};

export default function AdminUsersPage() {
  return <AdminUsersView />;
}
